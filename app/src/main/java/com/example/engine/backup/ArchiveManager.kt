package com.example.engine.backup

import com.example.core.filesystem.FileSystemManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext

data class ArchiveProgress(
    val processedEntries: Int,
    val processedBytes: Long,
    val currentEntryName: String,
)

data class ExportFilterConfig(
    val excludeDefaults: Boolean = true,
    val manuallyIncludedDirs: Set<String> = emptySet(),
) {
    fun shouldExcludeDirectory(dirName: String): Boolean {
        if (!excludeDefaults) return false
        if (dirName in manuallyIncludedDirs) return false
        return dirName in DEFAULT_EXCLUDED_DIRS
    }

    companion object {
        val DEFAULT_EXCLUDED_DIRS = setOf(
            "node_modules",
            ".venv",
            "__pycache__",
            ".pycache",
            ".cache",
            "Temp",
            "temp",
            ".tmp",
            "Cache",
        )
    }
}

data class ZipExtractionSummary(
    val extractedFilesCount: Int,
    val totalBytesExtracted: Long,
)

data class ZipCompressionSummary(
    val archivedFilesCount: Int,
    val totalBytesArchived: Long,
)

/**
 * Streaming ZIP archive manager with Zip Slip protection, free-space guards,
 * cancellation cleanup, and configurable directory exclusions.
 */
class ArchiveManager(
    private val fileSystem: FileSystemManager,
) {
    suspend fun extractZipSafely(
        zipInputProvider: () -> InputStream,
        destinationDir: File,
        requiredFreeBytesHint: Long = MIN_FREE_SPACE_BYTES,
        onProgress: (ArchiveProgress) -> Unit = {},
    ): ZipExtractionSummary = withContext(Dispatchers.IO) {
        if (!destinationDir.exists()) {
            destinationDir.mkdirs()
        }
        val availableBytes = fileSystem.availableSpaceBytes(destinationDir)
        if (availableBytes in 1 until requiredFreeBytesHint) {
            throw IllegalStateException("Insufficient storage space (${availableBytes} bytes free)")
        }

        val destCanonical = destinationDir.canonicalFile
        val destPrefix = destCanonical.path + File.separator
        val buffer = ByteArray(FileSystemManager.DEFAULT_BUFFER_BYTES)

        var fileCount = 0
        var totalBytes = 0L
        var sawAnyEntry = false

        try {
            ZipInputStream(BufferedInputStream(zipInputProvider())).use { zis ->
                while (true) {
                    coroutineContext.ensureActive()
                    val entry: ZipEntry = zis.nextEntry ?: break
                    sawAnyEntry = true
                    val entryName = entry.name
                    validateZipEntryName(entryName)

                    val resolved = File(destCanonical, entryName).canonicalFile
                    if (resolved.path != destCanonical.path && !resolved.path.startsWith(destPrefix)) {
                        throw SecurityException("Zip Slip detected: $entryName")
                    }

                    if (entry.isDirectory) {
                        if (!resolved.exists() && !resolved.mkdirs()) {
                            throw IllegalStateException("Failed to create directory: $entryName")
                        }
                    } else {
                        val parent = resolved.parentFile
                        if (parent != null && !parent.exists() && !parent.mkdirs()) {
                            throw IllegalStateException("Failed to create parent for: $entryName")
                        }
                        if (fileCount % 25 == 0) {
                            val currentFree = fileSystem.availableSpaceBytes(destCanonical)
                            if (currentFree in 1 until MIN_FREE_SPACE_BYTES) {
                                throw IllegalStateException("Insufficient storage space during extraction")
                            }
                        }
                        FileOutputStream(resolved).use { out ->
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = zis.read(buffer)
                                if (read <= 0) break
                                out.write(buffer, 0, read)
                                totalBytes += read
                                if (totalBytes > MAX_EXTRACTION_BYTES) {
                                    throw IllegalStateException("Archive exceeds safe extraction limit")
                                }
                            }
                            out.flush()
                        }
                        fileCount++
                        onProgress(ArchiveProgress(fileCount, totalBytes, entryName))
                    }
                    zis.closeEntry()
                }
            }
            if (!sawAnyEntry) {
                throw IllegalArgumentException("ZIP archive is empty or invalid")
            }
            ZipExtractionSummary(fileCount, totalBytes)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            throw t
        }
    }

    suspend fun compressDirectoryToZip(
        sourceDir: File,
        outputStream: OutputStream,
        filterConfig: ExportFilterConfig = ExportFilterConfig(),
        onProgress: (ArchiveProgress) -> Unit = {},
    ): ZipCompressionSummary = withContext(Dispatchers.IO) {
        val rootCanonical = sourceDir.canonicalFile
        require(rootCanonical.exists() && rootCanonical.isDirectory) {
            "Source directory does not exist: ${sourceDir.absolutePath}"
        }

        val buffer = ByteArray(FileSystemManager.DEFAULT_BUFFER_BYTES)
        var fileCount = 0
        var totalBytes = 0L

        ZipOutputStream(BufferedOutputStream(outputStream)).use { zos ->
            suspend fun walk(dir: File, relativePrefix: String) {
                val children = dir.listFiles()?.sortedBy { it.name } ?: return
                for (child in children) {
                    coroutineContext.ensureActive()
                    if (child.isDirectory) {
                        if (filterConfig.shouldExcludeDirectory(child.name)) continue
                        val dirEntryPath = if (relativePrefix.isEmpty()) "${child.name}/" else "$relativePrefix${child.name}/"
                        zos.putNextEntry(ZipEntry(dirEntryPath))
                        zos.closeEntry()
                        walk(child, dirEntryPath)
                    } else {
                        val fileEntryPath = "$relativePrefix${child.name}"
                        zos.putNextEntry(ZipEntry(fileEntryPath))
                        FileInputStream(child).use { input ->
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buffer)
                                if (read <= 0) break
                                zos.write(buffer, 0, read)
                                totalBytes += read
                            }
                        }
                        zos.closeEntry()
                        fileCount++
                        onProgress(ArchiveProgress(fileCount, totalBytes, fileEntryPath))
                    }
                }
            }
            walk(rootCanonical, "")
            zos.finish()
        }

        ZipCompressionSummary(fileCount, totalBytes)
    }

    private fun validateZipEntryName(name: String) {
        if (name.isBlank() || name.contains('\u0000')) {
            throw SecurityException("Invalid ZIP entry name")
        }
        if (name.startsWith("/") || name.startsWith("\\")) {
            throw SecurityException("Absolute path in ZIP entry is forbidden: $name")
        }
        val segments = name.split('/', '\\')
        if (segments.any { it == ".." }) {
            throw SecurityException("Path traversal in ZIP entry is forbidden: $name")
        }
    }

    companion object {
        const val MIN_FREE_SPACE_BYTES = 16L * 1024L * 1024L
        const val MAX_EXTRACTION_BYTES = 2L * 1024L * 1024L * 1024L
    }
}
