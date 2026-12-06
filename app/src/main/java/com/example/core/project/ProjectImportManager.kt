package com.example.core.project

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.core.filesystem.FileSystemManager
import com.example.data.local.entity.AccessAuditEntity
import com.example.data.local.entity.ProjectEntity
import com.example.data.local.entity.WorkspaceEntity
import com.example.data.local.model.AuditOutcome
import com.example.data.local.model.ProjectStatus
import com.example.data.local.model.ProjectStorageType
import com.example.data.local.model.SyncState
import com.example.data.repository.BackupAndSecurityRepository
import com.example.data.repository.ProjectRepository
import com.example.data.repository.StorageResult
import com.example.engine.backup.ArchiveManager
import com.example.engine.backup.ArchiveProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.UUID

data class ImportProjectResult(
    val project: ProjectEntity,
    val extractedFilesCount: Int,
    val totalBytesExtracted: Long,
)

/**
 * Imports ZIP archives via Android File Picker URI or local archive file into an isolated
 * ST Hub project directory with Zip Slip protection, free-space validation, and cleanup on failure.
 */
class ProjectImportManager(
    context: Context,
    private val fileSystem: FileSystemManager,
    private val archiveManager: ArchiveManager,
    private val projectRepository: ProjectRepository,
    private val auditRepository: BackupAndSecurityRepository,
) {
    private val appContext = context.applicationContext

    suspend fun importFromUri(
        zipUri: Uri,
        projectNameOverride: String? = null,
        onProgress: (ArchiveProgress) -> Unit = {},
    ): Result<ImportProjectResult> {
        val resolvedName = projectNameOverride?.takeIf { it.isNotBlank() }
            ?: resolveDisplayName(zipUri).removeSuffix(".zip").ifBlank { "Imported Project" }
        return importFromStreamProvider(
            suggestedName = resolvedName,
            sourceLabel = zipUri.toString(),
            streamProvider = {
                appContext.contentResolver.openInputStream(zipUri)
                    ?: throw IllegalStateException("Cannot open selected ZIP archive")
            },
            onProgress = onProgress,
        )
    }

    suspend fun importFromFile(
        zipFile: File,
        projectNameOverride: String? = null,
        onProgress: (ArchiveProgress) -> Unit = {},
    ): Result<ImportProjectResult> {
        val resolvedName = projectNameOverride?.takeIf { it.isNotBlank() }
            ?: zipFile.nameWithoutExtension.ifBlank { "Imported Project" }
        return importFromStreamProvider(
            suggestedName = resolvedName,
            sourceLabel = zipFile.absolutePath,
            streamProvider = { FileInputStream(zipFile) },
            onProgress = onProgress,
        )
    }

    private suspend fun importFromStreamProvider(
        suggestedName: String,
        sourceLabel: String,
        streamProvider: () -> InputStream,
        onProgress: (ArchiveProgress) -> Unit,
    ): Result<ImportProjectResult> = withContext(Dispatchers.IO) {
        val tempDir = fileSystem.createTempSubdir("zip_import")
        var allocatedProjectDir: File? = null
        try {
            val summary = archiveManager.extractZipSafely(
                zipInputProvider = streamProvider,
                destinationDir = tempDir,
                onProgress = onProgress,
            )

            // If ZIP contains a single top-level folder (common GitHub/IDE export), unwrap it cleanly
            val contentRoot = unwrapSingleTopLevelDirectory(tempDir)
            val projectDir = fileSystem.allocateProjectDirectory(suggestedName)
            allocatedProjectDir = projectDir

            copyExtractedContent(contentRoot, projectDir)

            val now = System.currentTimeMillis()
            val projectId = UUID.randomUUID().toString()
            val detectedType = detectProjectType(projectDir)
            val project = ProjectEntity(
                id = projectId,
                name = suggestedName.trim(),
                description = "Импортирован из ZIP",
                projectType = detectedType,
                originalFolderPath = null,
                workingCopyPath = projectDir.absolutePath,
                storageType = ProjectStorageType.INTERNAL,
                status = ProjectStatus.READY,
                createdAt = now,
                updatedAt = now,
            )
            val workspace = WorkspaceEntity(
                id = UUID.randomUUID().toString(),
                projectId = projectId,
                sourceFolderUri = null,
                workingCopyPath = projectDir.absolutePath,
                lastSyncedAt = now,
                syncState = SyncState.IN_SYNC,
            )

            when (val res = projectRepository.createProject(project, workspace)) {
                is StorageResult.Success -> {
                    auditRepository.recordAudit(
                        AccessAuditEntity(
                            id = UUID.randomUUID().toString(),
                            projectId = projectId,
                            actorModule = "PROJECT_IMPORT",
                            action = "IMPORT_ZIP",
                            targetResource = sourceLabel,
                            outcome = AuditOutcome.ALLOWED,
                            timestamp = now,
                        ),
                    )
                    Result.success(
                        ImportProjectResult(
                            project = project,
                            extractedFilesCount = summary.extractedFilesCount,
                            totalBytesExtracted = summary.totalBytesExtracted,
                        ),
                    )
                }

                is StorageResult.Error -> {
                    throw IllegalStateException(res.message, res.cause)
                }
            }
        } catch (ce: CancellationException) {
            allocatedProjectDir?.let { dir ->
                if (fileSystem.isInsideProjectsRoot(dir)) dir.deleteRecursively()
            }
            throw ce
        } catch (t: Throwable) {
            allocatedProjectDir?.let { dir ->
                if (fileSystem.isInsideProjectsRoot(dir)) dir.deleteRecursively()
            }
            Result.failure(t)
        } finally {
            fileSystem.deleteTempEntry(tempDir)
        }
    }

    private fun unwrapSingleTopLevelDirectory(dir: File): File {
        val entries = dir.listFiles() ?: return dir
        return if (entries.size == 1 && entries[0].isDirectory) entries[0] else dir
    }

    private suspend fun copyExtractedContent(sourceDir: File, targetDir: File) {
        val children = sourceDir.listFiles() ?: return
        for (child in children) {
            val dest = File(targetDir, child.name)
            if (child.isDirectory) {
                dest.mkdirs()
                copyExtractedContent(child, dest)
            } else {
                FileInputStream(child).use { input ->
                    fileSystem.writeStreamAtomically(dest, input)
                }
            }
        }
    }

    private fun detectProjectType(dir: File): String {
        val names = dir.listFiles()?.map { it.name.lowercase() }?.toSet().orEmpty()
        return when {
            "package.json" in names -> "Node.js"
            names.any { it.endsWith(".py") } || "requirements.txt" in names || "pyproject.toml" in names -> "Python"
            "index.html" in names -> "Web"
            names.any { it.endsWith(".sh") } -> "Shell"
            else -> "Empty / Other"
        }
    }

    private fun resolveDisplayName(uri: Uri): String = runCatching {
        appContext.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull().orEmpty()
}
