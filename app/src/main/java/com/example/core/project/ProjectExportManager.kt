package com.example.core.project

import android.content.Context
import android.net.Uri
import com.example.core.filesystem.FileSystemManager
import com.example.data.local.entity.ProjectEntity
import com.example.engine.backup.ArchiveManager
import com.example.engine.backup.ArchiveProgress
import com.example.engine.backup.ExportFilterConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class ExportProjectResult(
    val archiveFilePath: String?,
    val archivedFilesCount: Int,
    val totalBytesArchived: Long,
)

/**
 * Exports a project's working copy to a ZIP archive via SAF CreateDocument URI or STHub/Downloads
 * without mutating the source project directory.
 */
class ProjectExportManager(
    context: Context,
    private val fileSystem: FileSystemManager,
    private val archiveManager: ArchiveManager,
) {
    private val appContext = context.applicationContext

    suspend fun exportToUri(
        project: ProjectEntity,
        destinationUri: Uri,
        filterConfig: ExportFilterConfig = ExportFilterConfig(),
        onProgress: (ArchiveProgress) -> Unit = {},
    ): Result<ExportProjectResult> = withContext(Dispatchers.IO) {
        val tempDir = fileSystem.createTempSubdir("zip_export")
        val stagedZip = File(tempDir, "${fileSystem.sanitizeFileName(project.name)}.zip")
        try {
            val sourceDir = File(project.workingCopyPath)
            val summary = FileOutputStream(stagedZip).use { out ->
                archiveManager.compressDirectoryToZip(
                    sourceDir = sourceDir,
                    outputStream = out,
                    filterConfig = filterConfig,
                    onProgress = onProgress,
                )
            }
            appContext.contentResolver.openOutputStream(destinationUri, "wt")?.use { targetOut ->
                FileInputStream(stagedZip).use { input ->
                    fileSystem.copyStream(input, targetOut)
                }
            } ?: throw IllegalStateException("Cannot write to selected export destination")

            Result.success(
                ExportProjectResult(
                    archiveFilePath = destinationUri.toString(),
                    archivedFilesCount = summary.archivedFilesCount,
                    totalBytesArchived = summary.totalBytesArchived,
                ),
            )
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            fileSystem.deleteTempEntry(tempDir)
        }
    }

    suspend fun exportToDownloads(
        project: ProjectEntity,
        filterConfig: ExportFilterConfig = ExportFilterConfig(),
        onProgress: (ArchiveProgress) -> Unit = {},
    ): Result<ExportProjectResult> = withContext(Dispatchers.IO) {
        val tempDir = fileSystem.createTempSubdir("zip_export")
        val safeName = fileSystem.sanitizeFileName(project.name).ifBlank { "project" }
        val stagedZip = File(tempDir, "$safeName.zip")
        try {
            fileSystem.layout.ensureCreated()
            val sourceDir = File(project.workingCopyPath)
            val summary = FileOutputStream(stagedZip).use { out ->
                archiveManager.compressDirectoryToZip(
                    sourceDir = sourceDir,
                    outputStream = out,
                    filterConfig = filterConfig,
                    onProgress = onProgress,
                )
            }
            val destFile = resolveUniqueDownloadFile("${safeName}.zip")
            FileInputStream(stagedZip).use { input ->
                fileSystem.writeStreamAtomically(destFile, input)
            }
            Result.success(
                ExportProjectResult(
                    archiveFilePath = destFile.absolutePath,
                    archivedFilesCount = summary.archivedFilesCount,
                    totalBytesArchived = summary.totalBytesArchived,
                ),
            )
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            fileSystem.deleteTempEntry(tempDir)
        }
    }

    private fun resolveUniqueDownloadFile(fileName: String): File {
        val base = fileName.removeSuffix(".zip")
        var candidate = File(fileSystem.layout.downloadsDir, fileName)
        var idx = 1
        while (candidate.exists()) {
            candidate = File(fileSystem.layout.downloadsDir, "${base}_$idx.zip")
            idx++
        }
        return candidate
    }
}
