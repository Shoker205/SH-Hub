package com.example.engine.dependency

import com.example.core.filesystem.FileSystemManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * Manages shared download cache for dependency archives (wheel, tarball, npm tgz),
 * computes disk footprint, verifies SHA-256 integrity, and cleans unused entries.
 */
class DependencyCacheManager(
    private val fileSystem: FileSystemManager,
) {
    val cacheDir: File = File(fileSystem.layout.cacheDir, "dependencies").apply { mkdirs() }

    suspend fun getCacheStats(): DependencyCacheStats = withContext(Dispatchers.IO) {
        cacheDir.mkdirs()
        val files = cacheDir.listFiles()?.filter { it.isFile }.orEmpty()
        var totalSize = 0L
        val list = files.map { file ->
            val size = file.length()
            totalSize += size
            CachedArchiveInfo(
                fileName = file.name,
                sizeBytes = size,
                lastModifiedEpochMs = file.lastModified(),
                sha256 = computeFileSha256Fast(file),
            )
        }.sortedByDescending { it.lastModifiedEpochMs }

        DependencyCacheStats(
            cacheDirectory = cacheDir.absolutePath,
            totalSizeBytes = totalSize,
            fileCount = files.size,
            cachedArchives = list,
        )
    }

    suspend fun clearCache(): Long = withContext(Dispatchers.IO) {
        val stats = getCacheStats()
        var deleted = 0L
        cacheDir.listFiles()?.forEach { file ->
            if (file.isFile) {
                deleted += file.length()
                file.delete()
            }
        }
        deleted
    }

    suspend fun getOrDownloadCached(
        fileName: String,
        expectedSha256: String?,
        downloader: suspend (File) -> Boolean,
    ): File? = withContext(Dispatchers.IO) {
        cacheDir.mkdirs()
        val target = File(cacheDir, fileSystem.sanitizeFileName(fileName))
        if (target.exists() && target.isFile) {
            if (expectedSha256.isNullOrBlank() || computeFileSha256Fast(target).equals(expectedSha256, ignoreCase = true)) {
                return@withContext target
            } else {
                target.delete()
            }
        }
        val temp = File(cacheDir, "${target.name}.part")
        temp.delete()
        val success = downloader(temp)
        if (!success || !temp.exists()) {
            temp.delete()
            return@withContext null
        }
        if (!expectedSha256.isNullOrBlank()) {
            val actual = computeFileSha256Fast(temp)
            if (!actual.equals(expectedSha256, ignoreCase = true)) {
                temp.delete()
                return@withContext null
            }
        }
        if (target.exists()) target.delete()
        if (temp.renameTo(target)) {
            target
        } else {
            temp.copyTo(target, overwrite = true)
            temp.delete()
            target
        }
    }

    private fun computeFileSha256Fast(file: File): String = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrDefault("")
}
