package com.example.engine.runtime

import com.example.core.filesystem.FileSystemManager
import com.example.data.local.entity.RuntimeEntity
import com.example.data.local.model.RuntimeInstallStatus
import com.example.data.local.model.RuntimeType
import com.example.engine.backup.ArchiveManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.tukaani.xz.XZInputStream
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Paths
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlin.coroutines.coroutineContext

data class InstallOutcome(
    val entity: RuntimeEntity,
    val manifest: RuntimeDiskManifest,
    val validation: RuntimeValidationReport,
)

class RuntimeValidationFailedException(
    val report: RuntimeValidationReport,
    message: String,
) : IllegalStateException(message)

/**
 * Installs Runtime archives (.zip, .tar.gz/.tgz, .tar, .deb) into an isolated staging
 * directory, checks structure/ELF/execution via RuntimeValidator BEFORE atomic activation
 * into STHub/Runtime/<type>/<version>/, and preserves/rolls back prior versions on failure.
 */
class RuntimeInstaller(
    private val fileSystem: FileSystemManager,
    private val archiveManager: ArchiveManager,
    private val validator: RuntimeValidator,
) {
    suspend fun installFromArchive(
        pkg: RuntimePackage,
        archiveFile: File,
        verifiedSha256: String,
        onPhase: (RuntimeInstallPhase, String) -> Unit = { _, _ -> },
    ): Result<InstallOutcome> = withContext(Dispatchers.IO) {
        val stagingDir = fileSystem.createTempSubdir("rt_stage_${pkg.runtimeType.name.lowercase(Locale.US)}")
        val targetDir = resolveInstallDir(pkg.runtimeType, pkg.version)
        val backupDir = if (targetDir.exists()) {
            fileSystem.createTempSubdir("rt_backup_${pkg.runtimeType.name.lowercase(Locale.US)}")
        } else {
            null
        }

        try {
            onPhase(RuntimeInstallPhase.EXTRACTING, "Распаковка во временную директорию…")
            extractArchiveIntoStaging(pkg, archiveFile, stagingDir)
            normalizeAndChmodExecutables(stagingDir, pkg.executableRelativePath)

            val manifestDraft = RuntimeDiskManifest(
                runtimeId = pkg.id,
                runtimeType = pkg.runtimeType,
                displayName = pkg.displayName,
                version = pkg.version,
                architecture = pkg.architecture,
                executableRelativePath = pkg.executableRelativePath,
                downloadSizeBytes = pkg.downloadSizeBytes,
                installedSizeBytes = computeDirSize(stagingDir),
                sourceKind = pkg.sourceKind,
            )

            onPhase(RuntimeInstallPhase.VALIDATING, "Проверка структуры, ELF/ABI и тестовый запуск…")
            val validation = validator.validate(
                runtimeId = pkg.id,
                runtimeType = pkg.runtimeType,
                architecture = pkg.architecture,
                sourceKind = pkg.sourceKind,
                installDir = stagingDir,
                executableRelativePath = pkg.executableRelativePath,
                manifest = manifestDraft,
            )

            if (validation.status != RuntimeInstallStatus.VERIFIED) {
                throw RuntimeValidationFailedException(
                    report = validation,
                    message = validation.summary.ifBlank {
                        "Проверка Runtime в staging завершилась со статусом ${validation.status}"
                    },
                )
            }

            onPhase(RuntimeInstallPhase.ACTIVATING, "Активация в STHub/Runtime…")
            val finalManifest = manifestDraft.copy(lastValidation = validation)
            File(stagingDir, MANIFEST_FILE_NAME).writeText(finalManifest.toJsonString())

            targetDir.parentFile?.mkdirs()
            if (targetDir.exists() && backupDir != null) {
                backupDir.deleteRecursively()
                if (!targetDir.renameTo(backupDir)) {
                    targetDir.deleteRecursively()
                }
            }

            if (!stagingDir.renameTo(targetDir)) {
                copyDirectoryRecursively(stagingDir, targetDir)
                normalizeAndChmodExecutables(targetDir, pkg.executableRelativePath)
            }

            // Re-validate final path if execution path changed after staging rename
            val finalValidation = validator.validate(
                runtimeId = pkg.id,
                runtimeType = pkg.runtimeType,
                architecture = pkg.architecture,
                sourceKind = pkg.sourceKind,
                installDir = targetDir,
                executableRelativePath = pkg.executableRelativePath,
                manifest = finalManifest,
            )
            val savedManifest = finalManifest.copy(
                installedSizeBytes = computeDirSize(targetDir),
                lastValidation = finalValidation,
            )
            File(targetDir, MANIFEST_FILE_NAME).writeText(savedManifest.toJsonString())

            if (finalValidation.status != RuntimeInstallStatus.VERIFIED) {
                targetDir.deleteRecursively()
                if (backupDir != null && backupDir.exists()) {
                    backupDir.renameTo(targetDir)
                }
                throw RuntimeValidationFailedException(
                    report = finalValidation,
                    message = finalValidation.summary,
                )
            }

            backupDir?.let { fileSystem.deleteTempEntry(it) }

            val now = System.currentTimeMillis()
            val entity = RuntimeEntity(
                id = pkg.id,
                runtimeType = pkg.runtimeType,
                version = pkg.version,
                architecture = pkg.architecture,
                installPath = targetDir.absolutePath,
                installSource = pkg.sourceKind.name.lowercase(Locale.US),
                checksumSha256 = verifiedSha256,
                installStatus = finalValidation.status,
                installedAt = now,
            )
            Result.success(
                InstallOutcome(entity = entity, manifest = savedManifest, validation = finalValidation),
            )
        } catch (ce: CancellationException) {
            restoreBackupIfNeeded(targetDir, backupDir)
            throw ce
        } catch (t: Throwable) {
            restoreBackupIfNeeded(targetDir, backupDir)
            Result.failure(t)
        } finally {
            fileSystem.deleteTempEntry(stagingDir)
            backupDir?.let { if (it.exists()) fileSystem.deleteTempEntry(it) }
        }
    }

    fun resolveInstallDir(type: RuntimeType, version: String): File {
        val safeType = fileSystem.sanitizeFileName(type.name.lowercase(Locale.US))
        val safeVersion = fileSystem.sanitizeFileName(version).ifBlank { "default" }
        return File(File(fileSystem.layout.runtimeDir, safeType), safeVersion)
    }

    private fun restoreBackupIfNeeded(targetDir: File, backupDir: File?) {
        if (backupDir != null && backupDir.exists() && !targetDir.exists()) {
            backupDir.renameTo(targetDir)
        }
    }

    private suspend fun extractArchiveIntoStaging(
        pkg: RuntimePackage,
        archiveFile: File,
        stagingDir: File,
    ) {
        val lowerName = (archiveFile.name + " " + pkg.downloadUrl).lowercase(Locale.US)
        when {
            lowerName.contains(".deb") || hasMagic(archiveFile, "!<arch>\n".toByteArray()) ->
                extractDebArchive(archiveFile, stagingDir)
            lowerName.contains(".tar.gz") || lowerName.contains(".tgz") || hasGzipMagic(archiveFile) ->
                BufferedInputStream(FileInputStream(archiveFile)).use { raw ->
                    GZIPInputStream(raw).use { gz ->
                        extractTarStreamSafely(gz, stagingDir)
                    }
                }
            lowerName.contains(".tar.xz") || hasXzMagic(archiveFile) ->
                BufferedInputStream(FileInputStream(archiveFile)).use { raw ->
                    XZInputStream(raw).use { xz ->
                        extractTarStreamSafely(xz, stagingDir)
                    }
                }
            lowerName.contains(".tar") ->
                BufferedInputStream(FileInputStream(archiveFile)).use { raw ->
                    extractTarStreamSafely(raw, stagingDir)
                }
            else ->
                archiveManager.extractZipSafely(
                    zipInputProvider = { FileInputStream(archiveFile) },
                    destinationDir = stagingDir,
                    requiredFreeBytesHint = pkg.estimatedInstalledSizeBytes,
                )
        }
    }

    private suspend fun extractDebArchive(debFile: File, stagingDir: File) {
        BufferedInputStream(FileInputStream(debFile)).use { input ->
            val magic = ByteArray(8)
            if (readFullyCount(input, magic) != 8 || String(magic, Charsets.US_ASCII) != "!<arch>\n") {
                throw IllegalArgumentException("Некорректный заголовок .deb (ar)")
            }
            var extractedData = false
            val header = ByteArray(60)
            while (true) {
                coroutineContext.ensureActive()
                val read = readFullyCount(input, header)
                if (read == 0) break
                if (read < 60) throw IllegalArgumentException("Повреждённый ar-заголовок внутри .deb")

                val memberName = String(header, 0, 16, Charsets.US_ASCII).trim().trimEnd('/')
                val sizeStr = String(header, 48, 10, Charsets.US_ASCII).trim()
                val memberSize = sizeStr.toLongOrNull()
                    ?: throw IllegalArgumentException("Некорректный размер члена ar: $sizeStr")

                val bounded = BoundedInputStream(input, memberSize)
                when {
                    memberName == "data.tar.xz" -> {
                        XZInputStream(bounded).use { xz -> extractTarStreamSafely(xz, stagingDir) }
                        extractedData = true
                    }
                    memberName == "data.tar.gz" -> {
                        GZIPInputStream(bounded).use { gz -> extractTarStreamSafely(gz, stagingDir) }
                        extractedData = true
                    }
                    memberName == "data.tar" -> {
                        extractTarStreamSafely(bounded, stagingDir)
                        extractedData = true
                    }
                    else -> bounded.drainRemaining()
                }
                if ((memberSize % 2L) == 1L) {
                    input.read()
                }
                if (extractedData) break
            }
            if (!extractedData) {
                throw IllegalArgumentException("Архив .deb не содержит data.tar(.xz/.gz)")
            }
        }
    }

    private suspend fun extractTarStreamSafely(input: InputStream, stagingDir: File) {
        val canonicalRoot = stagingDir.canonicalFile
        val rootPrefix = canonicalRoot.path + File.separator
        val header = ByteArray(512)
        val buffer = ByteArray(FileSystemManager.DEFAULT_BUFFER_BYTES)
        var gnuLongName: String? = null
        var gnuLongLink: String? = null
        var sawEntries = false

        while (true) {
            coroutineContext.ensureActive()
            val n = readFullyCount(input, header)
            if (n == 0 || header.all { it == 0.toByte() }) break
            if (n < 512) throw IllegalArgumentException("Повреждённый заголовок TAR")
            sawEntries = true

            val rawName = readTarString(header, 0, 100)
            val prefix = readTarString(header, 345, 155)
            val size = parseTarOctal(header, 124, 12)
            val typeFlag = header[156].toInt().toChar()
            val mode = parseTarOctal(header, 100, 8)
            val linkTarget = gnuLongLink ?: readTarString(header, 157, 100)
            gnuLongLink = null

            val combinedName = gnuLongName ?: if (prefix.isNotEmpty()) "$prefix/$rawName" else rawName
            gnuLongName = null

            if (typeFlag == 'L' || typeFlag == 'K') {
                val longBytes = readExactBytes(input, size)
                val str = String(longBytes, Charsets.UTF_8).trimEnd('\u0000', '\n', '\r')
                if (typeFlag == 'L') gnuLongName = str else gnuLongLink = str
                skipTarPadding(input, size)
                continue
            }

            val cleanRel = sanitizeArchivePath(combinedName)
            if (cleanRel.isEmpty()) {
                skipExactly(input, size)
                skipTarPadding(input, size)
                continue
            }

            val resolved = File(canonicalRoot, cleanRel).canonicalFile
            if (resolved.path != canonicalRoot.path && !resolved.path.startsWith(rootPrefix)) {
                throw SecurityException("TAR path traversal detected: $combinedName")
            }

            when (typeFlag) {
                '5' -> {
                    resolved.mkdirs()
                }
                '2' -> {
                    resolved.parentFile?.mkdirs()
                    // Create intra-archive symlink only if its target resolves inside staging
                    val parentCanonical = resolved.parentFile?.canonicalFile ?: canonicalRoot
                    val targetResolved = File(parentCanonical, linkTarget).canonicalFile
                    if (targetResolved.path == canonicalRoot.path || targetResolved.path.startsWith(rootPrefix)) {
                        runCatching {
                            if (resolved.exists()) resolved.delete()
                            Files.createSymbolicLink(resolved.toPath(), Paths.get(linkTarget))
                        }
                    }
                }
                '0', '\u0000' -> {
                    resolved.parentFile?.mkdirs()
                    FileOutputStream(resolved).use { out ->
                        var remaining = size
                        while (remaining > 0L) {
                            coroutineContext.ensureActive()
                            val chunk = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                            if (chunk <= 0) throw IllegalArgumentException("Неожиданный конец TAR-записи $cleanRel")
                            out.write(buffer, 0, chunk)
                            remaining -= chunk
                        }
                        out.flush()
                    }
                    if ((mode and 73L) != 0L) { // 0111 octal executable bits
                        runCatching { resolved.setExecutable(true, true) }
                    }
                }
                else -> skipExactly(input, size)
            }
            skipTarPadding(input, size)
        }
        if (!sawEntries) {
            throw IllegalArgumentException("TAR-архив пуст")
        }
    }

    private fun sanitizeArchivePath(rawPath: String): String {
        var clean = rawPath.replace('\\', '/').trim()
        while (clean.startsWith("./")) clean = clean.removePrefix("./")
        clean = clean.trimStart('/')
        if (clean.contains('\u0000')) throw SecurityException("Null byte in archive path")
        if (clean.split('/').any { it == ".." }) {
            throw SecurityException("Path traversal in archive entry: $rawPath")
        }
        val termuxPrefix = "data/data/com.termux/files/usr/"
        if (clean.startsWith(termuxPrefix)) {
            clean = clean.removePrefix(termuxPrefix)
        } else if (clean == "data/data/com.termux/files/usr") {
            clean = ""
        }
        return clean
    }

    private fun normalizeAndChmodExecutables(dir: File, exeRelPath: String) {
        val candidates = buildList {
            if (exeRelPath.isNotBlank()) {
                add(File(dir, exeRelPath))
                add(File(dir, "usr/$exeRelPath"))
            }
        }
        candidates.forEach { f ->
            if (f.exists() && f.isFile) {
                runCatching { f.setExecutable(true, true) }
            }
        }
        listOf(File(dir, "bin"), File(dir, "usr/bin")).forEach { bin ->
            if (bin.exists() && bin.isDirectory) {
                bin.listFiles()?.forEach { child ->
                    if (child.isFile) runCatching { child.setExecutable(true, true) }
                }
            }
        }
    }

    private fun computeDirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun copyDirectoryRecursively(src: File, dst: File) {
        dst.mkdirs()
        src.listFiles()?.forEach { child ->
            val target = File(dst, child.name)
            if (child.isDirectory) {
                copyDirectoryRecursively(child, target)
            } else {
                child.inputStream().use { input ->
                    FileOutputStream(target).use { output -> input.copyTo(output) }
                }
                if (child.canExecute()) runCatching { target.setExecutable(true, true) }
            }
        }
    }

    private fun hasMagic(file: File, expected: ByteArray): Boolean = runCatching {
        FileInputStream(file).use { input ->
            val buf = ByteArray(expected.size)
            readFullyCount(input, buf) == expected.size && buf.contentEquals(expected)
        }
    }.getOrDefault(false)

    private fun hasGzipMagic(file: File): Boolean =
        hasMagic(file, byteArrayOf(0x1F.toByte(), 0x8B.toByte()))

    private fun hasXzMagic(file: File): Boolean =
        hasMagic(file, byteArrayOf(0xFD.toByte(), '7'.code.toByte(), 'z'.code.toByte(), 'X'.code.toByte(), 'Z'.code.toByte(), 0x00))

    private fun readFullyCount(input: InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val read = input.read(buffer, total, buffer.size - total)
            if (read <= 0) break
            total += read
        }
        return total
    }

    private fun readExactBytes(input: InputStream, length: Long): ByteArray {
        val clamped = length.coerceAtMost(1024L * 1024L).toInt()
        val out = ByteArrayOutputStream(clamped)
        val buf = ByteArray(4096)
        var rem = length
        while (rem > 0L) {
            val r = input.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
            if (r <= 0) break
            out.write(buf, 0, r)
            rem -= r
        }
        return out.toByteArray()
    }

    private fun skipExactly(input: InputStream, bytes: Long) {
        var rem = bytes
        val buf = ByteArray(4096)
        while (rem > 0L) {
            val r = input.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
            if (r <= 0) break
            rem -= r
        }
    }

    private fun skipTarPadding(input: InputStream, size: Long) {
        val rem = (512L - (size % 512L)) % 512L
        if (rem > 0L) skipExactly(input, rem)
    }

    private fun readTarString(header: ByteArray, offset: Int, length: Int): String {
        val end = minOf(header.size, offset + length)
        var len = 0
        while (offset + len < end && header[offset + len] != 0.toByte()) len++
        return String(header, offset, len, Charsets.UTF_8)
    }

    private fun parseTarOctal(header: ByteArray, offset: Int, length: Int): Long {
        val raw = readTarString(header, offset, length).trim().trimStart('0')
        if (raw.isEmpty()) return 0L
        return raw.toLongOrNull(8) ?: 0L
    }

    private class BoundedInputStream(
        private val delegate: InputStream,
        private var remaining: Long,
    ) : InputStream() {
        override fun read(): Int {
            if (remaining <= 0L) return -1
            val b = delegate.read()
            if (b >= 0) remaining--
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0L) return -1
            val maxRead = minOf(len.toLong(), remaining).toInt()
            val n = delegate.read(b, off, maxRead)
            if (n > 0) remaining -= n
            return n
        }

        fun drainRemaining() {
            val buf = ByteArray(4096)
            while (remaining > 0L) {
                if (read(buf, 0, buf.size) <= 0) break
            }
        }
    }

    companion object {
        const val MANIFEST_FILE_NAME = "sthub-runtime.json"
    }
}
