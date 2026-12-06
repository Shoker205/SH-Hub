package com.example.engine.runtime

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.core.filesystem.FileSystemManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

data class DownloadOutcome(
    val file: File,
    val sha256: String,
    val bytesDownloaded: Long,
    val resumedFromBytes: Long,
)

enum class NetworkTransportKind {
    WIFI_OR_UNMETERED,
    METERED_CELLULAR,
    LOOPBACK_OR_OFFLINE,
}

/**
 * Handles verifiable Runtime archive downloads with metered/mobile-data checks,
 * HTTP Range resume support via .part staging files, transient retries, SHA-256 verification,
 * cooperative cancellation, and automatic cleanup of corrupted files.
 */
class RuntimeDownloadManager(
    private val context: Context,
    private val fileSystem: FileSystemManager,
) {
    fun currentTransportKind(url: String): NetworkTransportKind {
        val host = runCatching { URL(url).host.lowercase() }.getOrDefault("")
        if (host == "127.0.0.1" || host == "localhost" || url.startsWith("file:", ignoreCase = true)) {
            return NetworkTransportKind.LOOPBACK_OR_OFFLINE
        }
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return NetworkTransportKind.WIFI_OR_UNMETERED
        val network = cm.activeNetwork ?: return NetworkTransportKind.LOOPBACK_OR_OFFLINE
        val caps = cm.getNetworkCapabilities(network) ?: return NetworkTransportKind.LOOPBACK_OR_OFFLINE
        val isUnmetered = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        return if (isUnmetered) NetworkTransportKind.WIFI_OR_UNMETERED else NetworkTransportKind.METERED_CELLULAR
    }

    fun checkNetworkPolicy(pkg: RuntimePackage, settings: RuntimeDownloadSettings): String? {
        if (!settings.blockLargeMobileDownloads) return null
        if (pkg.downloadSizeBytes <= settings.largeDownloadThresholdBytes) return null
        return if (currentTransportKind(pkg.downloadUrl) == NetworkTransportKind.METERED_CELLULAR) {
            val sizeMb = (pkg.downloadSizeBytes / (1024L * 1024L)).coerceAtLeast(1L)
            val limitMb = (settings.largeDownloadThresholdBytes / (1024L * 1024L)).coerceAtLeast(1L)
            "Загрузка ${pkg.displayName} (${sizeMb} МБ) заблокирована на мобильной сети (порог ${limitMb} МБ). Подключитесь к Wi-Fi или разрешите мобильные загрузки в настройках Runtime."
        } else {
            null
        }
    }

    suspend fun downloadAndVerify(
        pkg: RuntimePackage,
        destinationFile: File,
        settings: RuntimeDownloadSettings,
        allowCellularOverride: Boolean = false,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): Result<DownloadOutcome> = withContext(Dispatchers.IO) {
        runCatching {
            val expectedSha = pkg.checksumSha256.trim().lowercase()
            require(expectedSha.length == 64 && expectedSha.all { it in '0'..'9' || it in 'a'..'f' }) {
                "Отсутствует корректная контрольная сумма SHA-256 для ${pkg.displayName}. Загрузка без проверки целостности запрещена."
            }

            if (!allowCellularOverride) {
                checkNetworkPolicy(pkg, settings)?.let { reason ->
                    throw IllegalStateException(reason)
                }
            }

            destinationFile.parentFile?.mkdirs()
            val partFile = File(destinationFile.parentFile, "${destinationFile.name}.part")
            val metaFile = File(destinationFile.parentFile, "${destinationFile.name}.meta")

            if (pkg.downloadUrl.startsWith("file:", ignoreCase = true)) {
                val source = File(URL(pkg.downloadUrl).toURI())
                require(source.exists() && source.isFile) { "Локальный архив не найден: ${source.absolutePath}" }
                source.inputStream().use { input ->
                    fileSystem.writeStreamAtomically(destinationFile, input)
                }
                val actualSha = fileSystem.computeSha256(destinationFile)
                if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                    destinationFile.delete()
                    throw SecurityException("Несовпадение SHA-256: ожидалось $expectedSha, получено $actualSha")
                }
                onProgress(destinationFile.length(), destinationFile.length())
                return@runCatching DownloadOutcome(
                    file = destinationFile,
                    sha256 = actualSha,
                    bytesDownloaded = destinationFile.length(),
                    resumedFromBytes = 0L,
                )
            }

            var lastError: Throwable? = null
            var resumedBytes = 0L

            for (attempt in 1..MAX_RETRIES) {
                coroutineContext.ensureActive()
                try {
                    val existingBytes = if (partFile.exists()) partFile.length() else 0L
                    val savedTag = if (metaFile.exists()) metaFile.readText().trim() else ""

                    val connection = (URL(pkg.downloadUrl).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 12_000
                        readTimeout = 25_000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "STHub-RuntimeManager/1.0")
                        if (existingBytes > 0L) {
                            setRequestProperty("Range", "bytes=$existingBytes-")
                            if (savedTag.isNotBlank()) {
                                setRequestProperty("If-Range", savedTag)
                            }
                        }
                    }

                    try {
                        val responseCode = connection.responseCode
                        val isPartial = responseCode == HttpURLConnection.HTTP_PARTIAL && existingBytes > 0L
                        if (responseCode !in 200..299 && !isPartial) {
                            throw IOException("HTTP $responseCode при загрузке ${pkg.downloadUrl}")
                        }

                        val startOffset = if (isPartial) existingBytes else 0L
                        if (!isPartial && partFile.exists()) {
                            partFile.delete()
                        }
                        if (startOffset > 0L && resumedBytes == 0L) {
                            resumedBytes = startOffset
                        }

                        val serverTag = connection.getHeaderField("ETag")
                            ?: connection.getHeaderField("Last-Modified")
                            ?: ""
                        if (serverTag.isNotBlank()) {
                            metaFile.writeText(serverTag)
                        }

                        val contentLengthHeader = connection.getHeaderFieldLong("Content-Length", -1L)
                        val totalExpected = when {
                            isPartial && contentLengthHeader > 0L -> startOffset + contentLengthHeader
                            contentLengthHeader > 0L -> contentLengthHeader
                            pkg.downloadSizeBytes > 0L -> pkg.downloadSizeBytes
                            else -> 0L
                        }

                        var downloadedTotal = startOffset
                        val buffer = ByteArray(FileSystemManager.DEFAULT_BUFFER_BYTES)

                        connection.inputStream.use { input ->
                            FileOutputStream(partFile, isPartial).use { out ->
                                onProgress(downloadedTotal, totalExpected)
                                while (true) {
                                    coroutineContext.ensureActive()
                                    val read = input.read(buffer)
                                    if (read <= 0) break
                                    out.write(buffer, 0, read)
                                    downloadedTotal += read
                                    onProgress(downloadedTotal, totalExpected)
                                }
                                out.flush()
                            }
                        }
                        if (totalExpected > 0L && downloadedTotal < totalExpected) {
                            throw IOException("Соединение прервано: загружено $downloadedTotal из $totalExpected байт")
                        }
                    } finally {
                        connection.disconnect()
                    }

                    val actualSha = computeSha256(partFile)
                    if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                        partFile.delete()
                        metaFile.delete()
                        throw SecurityException(
                            "Повреждённый архив (несовпадение SHA-256: ожидалось ${expectedSha.take(12)}…, получено ${actualSha.take(12)}…)",
                        )
                    }

                    if (destinationFile.exists()) destinationFile.delete()
                    if (!partFile.renameTo(destinationFile)) {
                        partFile.inputStream().use { src ->
                            fileSystem.writeStreamAtomically(destinationFile, src)
                        }
                        partFile.delete()
                    }
                    metaFile.delete()

                    return@runCatching DownloadOutcome(
                        file = destinationFile,
                        sha256 = actualSha,
                        bytesDownloaded = destinationFile.length(),
                        resumedFromBytes = resumedBytes,
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (sec: SecurityException) {
                    // Never retry corrupted checksum mismatch on stale partial file — fail fast after cleanup
                    partFile.delete()
                    metaFile.delete()
                    throw sec
                } catch (t: Throwable) {
                    lastError = t
                    if (attempt < MAX_RETRIES) {
                        delay(400L * attempt)
                    }
                }
            }

            throw lastError ?: IOException("Не удалось загрузить архив")
        }
    }

    private suspend fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(FileSystemManager.DEFAULT_BUFFER_BYTES)
        file.inputStream().use { input ->
            while (true) {
                coroutineContext.ensureActive()
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val MAX_RETRIES = 3
    }
}
