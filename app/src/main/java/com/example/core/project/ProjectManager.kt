package com.example.core.project

import android.net.Uri
import com.example.core.architecture.ComponentLifecycleState
import com.example.core.architecture.EngineResult
import com.example.core.architecture.ModuleId
import com.example.core.filesystem.FileSystemManager
import com.example.data.local.entity.AccessAuditEntity
import com.example.data.local.entity.ProjectEntity
import com.example.data.local.entity.WorkspaceEntity
import com.example.data.local.model.AuditOutcome
import com.example.data.local.model.ProjectStatus
import com.example.data.local.model.ProjectStorageType
import com.example.data.local.model.SyncState
import com.example.data.repository.BackupAndSecurityRepository
import com.example.data.repository.ProjectDeletionImpact
import com.example.data.repository.ProjectRepository
import com.example.data.repository.StorageResult
import com.example.platform.android.ExternalTreeBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

enum class ProjectTemplateType(val displayName: String) {
    PYTHON("Python"),
    NODE("Node.js"),
    WEB("Web"),
    SHELL("Shell"),
    EMPTY("Empty / Other"),
}

/**
 * Coordinates project creation (with minimal template scaffolding), external SAF folder
 * attachment, working copy management, rename, archive/restore, and safe deletion.
 */
class ProjectManager(
    private val fileSystem: FileSystemManager,
    private val safBridge: ExternalTreeBridge,
    private val workingCopyManager: WorkingCopyManager,
    private val syncManager: SyncManager,
    private val projectRepository: ProjectRepository,
    private val auditRepository: BackupAndSecurityRepository,
) : ProjectCoreContract {

    override val id: ModuleId = ModuleId.PROJECT_CORE

    private val _lifecycleState = MutableStateFlow(ComponentLifecycleState.READY)
    override val lifecycleState: StateFlow<ComponentLifecycleState> = _lifecycleState.asStateFlow()

    private val _projects = MutableStateFlow<List<ProjectDescriptor>>(emptyList())
    override val projects: StateFlow<List<ProjectDescriptor>> = _projects.asStateFlow()

    private val _activeWorkspace = MutableStateFlow<WorkspaceProfile?>(null)
    override val activeWorkspace: StateFlow<WorkspaceProfile?> = _activeWorkspace.asStateFlow()

    private val templateExtensions = CopyOnWriteArrayList<ProjectTemplateExtension>()

    override suspend fun initialize(): EngineResult<Unit> {
        fileSystem.layout.ensureCreated()
        _lifecycleState.value = ComponentLifecycleState.READY
        return EngineResult.Success(Unit)
    }

    override suspend fun shutdown() {
        _lifecycleState.value = ComponentLifecycleState.STOPPED
    }

    override suspend fun openProject(id: ProjectId): EngineResult<ProjectDescriptor> =
        withContext(Dispatchers.IO) {
            val entity = projectRepository.getProjectById(id.value)
                ?: return@withContext EngineResult.Failure("Project not found: ${id.value}")
            val descriptor = ProjectDescriptor(
                id = ProjectId(entity.id),
                name = entity.name,
                rootPath = entity.workingCopyPath,
                runtimeIds = emptyList(),
                createdAtEpochMs = entity.createdAt,
                updatedAtEpochMs = entity.updatedAt,
            )
            _activeWorkspace.value = WorkspaceProfile(
                activeProjectId = ProjectId(entity.id),
                workspaceBasePath = entity.workingCopyPath,
            )
            EngineResult.Success(descriptor)
        }

    override suspend fun closeActiveProject(): EngineResult<Unit> {
        _activeWorkspace.value = null
        return EngineResult.Success(Unit)
    }

    override fun registerTemplateExtension(extension: ProjectTemplateExtension) {
        templateExtensions.add(extension)
    }

    suspend fun createInternalProject(
        name: String,
        type: ProjectTemplateType,
        description: String = "",
    ): Result<ProjectEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmedName = name.trim()
            require(trimmedName.isNotEmpty()) { "Название проекта не может быть пустым" }
            val projectDir = fileSystem.allocateProjectDirectory(trimmedName)
            try {
                writeStarterTemplate(projectDir, trimmedName, type)
                val now = System.currentTimeMillis()
                val projectId = UUID.randomUUID().toString()
                val entity = ProjectEntity(
                    id = projectId,
                    name = trimmedName,
                    description = description.trim(),
                    projectType = type.displayName,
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
                when (val dbRes = projectRepository.createProject(entity, workspace)) {
                    is StorageResult.Success -> {
                        auditRepository.recordAudit(
                            AccessAuditEntity(
                                id = UUID.randomUUID().toString(),
                                projectId = projectId,
                                actorModule = "PROJECT_MANAGER",
                                action = "CREATE_INTERNAL",
                                targetResource = projectDir.absolutePath,
                                outcome = AuditOutcome.ALLOWED,
                                timestamp = now,
                            ),
                        )
                        entity
                    }

                    is StorageResult.Error -> throw IllegalStateException(dbRes.message, dbRes.cause)
                }
            } catch (t: Throwable) {
                if (fileSystem.isInsideProjectsRoot(projectDir)) {
                    projectDir.deleteRecursively()
                }
                throw t
            }
        }
    }

    suspend fun connectExternalSafProject(
        treeUri: Uri,
        customName: String? = null,
        description: String = "",
    ): Result<ProjectEntity> = withContext(Dispatchers.IO) {
        runCatching {
            safBridge.takePersistablePermissions(treeUri)
            require(safBridge.isTreeAccessible(treeUri)) {
                "Выбранная папка недоступна через SAF"
            }

            val folderName = customName?.trim()?.takeIf { it.isNotEmpty() }
                ?: safBridge.getDisplayName(treeUri)
            val workingCopyDir = workingCopyManager.ensureWorkingCopyDirectory(folderName)
            val now = System.currentTimeMillis()
            val projectId = UUID.randomUUID().toString()
            val workspaceId = UUID.randomUUID().toString()

            val entity = ProjectEntity(
                id = projectId,
                name = folderName,
                description = description.trim().ifEmpty { "Внешний проект (SAF)" },
                projectType = "External / SAF",
                originalFolderPath = treeUri.toString(),
                workingCopyPath = workingCopyDir.absolutePath,
                storageType = ProjectStorageType.EXTERNAL_LINKED,
                status = ProjectStatus.INITIALIZING,
                createdAt = now,
                updatedAt = now,
            )
            val workspace = WorkspaceEntity(
                id = workspaceId,
                projectId = projectId,
                sourceFolderUri = treeUri.toString(),
                workingCopyPath = workingCopyDir.absolutePath,
                lastSyncedAt = null,
                syncState = SyncState.SYNCING,
            )

            when (val res = projectRepository.createProject(entity, workspace)) {
                is StorageResult.Success -> Unit
                is StorageResult.Error -> {
                    if (fileSystem.isInsideProjectsRoot(workingCopyDir)) {
                        workingCopyDir.deleteRecursively()
                    }
                    throw IllegalStateException(res.message, res.cause)
                }
            }

            // Initial pull synchronization from original SAF folder into internal working copy
            val syncOutcome = syncManager.synchronize(
                projectId = projectId,
                workspaceId = workspaceId,
                workingCopyRoot = workingCopyDir,
                externalTreeUri = treeUri,
                direction = SyncDirection.PULL_FROM_ORIGINAL,
            )

            syncOutcome.fold(
                onSuccess = {
                    val detectedType = detectTypeOrDefault(workingCopyDir)
                    val readyEntity = entity.copy(
                        projectType = detectedType,
                        status = ProjectStatus.READY,
                        updatedAt = System.currentTimeMillis(),
                    )
                    projectRepository.updateProject(readyEntity)
                    readyEntity
                },
                onFailure = { error ->
                    projectRepository.updateStatus(projectId, ProjectStatus.ERROR)
                    throw error
                },
            )
        }
    }

    suspend fun renameProject(projectId: String, newName: String): Result<Unit> = runCatching {
        val trimmed = newName.trim()
        require(trimmed.isNotEmpty()) { "Название проекта не может быть пустым" }
        when (val res = projectRepository.renameProject(projectId, trimmed)) {
            is StorageResult.Success -> Unit
            is StorageResult.Error -> throw IllegalStateException(res.message, res.cause)
        }
    }

    suspend fun archiveProject(projectId: String): Result<Unit> = runCatching {
        when (val res = projectRepository.setArchived(projectId, archived = true)) {
            is StorageResult.Success -> Unit
            is StorageResult.Error -> throw IllegalStateException(res.message, res.cause)
        }
    }

    suspend fun restoreProject(projectId: String): Result<Unit> = runCatching {
        when (val res = projectRepository.setArchived(projectId, archived = false)) {
            is StorageResult.Success -> Unit
            is StorageResult.Error -> throw IllegalStateException(res.message, res.cause)
        }
    }

    suspend fun inspectDeletionImpact(projectId: String): ProjectDeletionImpact =
        projectRepository.inspectDeletionImpact(projectId)

    /**
     * Safely deletes a project from ST Hub.
     * - External original SAF folders are NEVER deleted.
     * - Internal working copy is deleted only if [deleteWorkingCopy] is true and lies strictly inside STHub/Projects/.
     * - Backups, audit entries, and SecretReference records are preserved in Room.
     */
    suspend fun deleteProject(
        projectId: String,
        deleteWorkingCopy: Boolean,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val project = projectRepository.getProjectById(projectId)
                ?: throw IllegalStateException("Project not found")
            val workingDir = File(project.workingCopyPath)

            when (val res = projectRepository.hardDeleteProjectSafely(projectId)) {
                is StorageResult.Success -> Unit
                is StorageResult.Error -> throw IllegalStateException(res.message, res.cause)
            }

            if (deleteWorkingCopy && workingDir.exists()) {
                require(fileSystem.isInsideProjectsRoot(workingDir)) {
                    "Refusing to delete directory outside STHub/Projects: ${workingDir.absolutePath}"
                }
                workingDir.deleteRecursively()
            }
            workingCopyManager.deleteManifestAndConflicts(projectId)
            if (_activeWorkspace.value?.activeProjectId?.value == projectId) {
                _activeWorkspace.value = null
            }
        }
    }

    private suspend fun writeStarterTemplate(
        projectDir: File,
        projectName: String,
        type: ProjectTemplateType,
    ) {
        when (type) {
            ProjectTemplateType.PYTHON -> {
                fileSystem.writeStreamAtomically(
                    File(projectDir, "main.py"),
                    "def main():\n    print(\"Hello from $projectName\")\n\n\nif __name__ == \"__main__\":\n    main()\n".byteInputStream(),
                )
            }

            ProjectTemplateType.NODE -> {
                val safePkg = fileSystem.sanitizeFileName(projectName).lowercase().replace(' ', '-')
                val pkgJson = """
                    {
                      "name": "$safePkg",
                      "version": "1.0.0",
                      "main": "index.js",
                      "scripts": {
                        "start": "node index.js"
                      }
                    }
                """.trimIndent() + "\n"
                fileSystem.writeStreamAtomically(File(projectDir, "package.json"), pkgJson.byteInputStream())
                fileSystem.writeStreamAtomically(
                    File(projectDir, "index.js"),
                    "console.log(\"Hello from $projectName\");\n".byteInputStream(),
                )
            }

            ProjectTemplateType.WEB -> {
                val html = """
                    <!DOCTYPE html>
                    <html lang="en">
                    <head>
                      <meta charset="UTF-8" />
                      <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                      <title>$projectName</title>
                      <link rel="stylesheet" href="style.css" />
                    </head>
                    <body>
                      <main>
                        <h1>$projectName</h1>
                      </main>
                      <script src="script.js"></script>
                    </body>
                    </html>
                """.trimIndent() + "\n"
                val css = "body {\n  font-family: sans-serif;\n  margin: 2rem;\n}\n"
                val js = "console.log(\"$projectName loaded\");\n"
                fileSystem.writeStreamAtomically(File(projectDir, "index.html"), html.byteInputStream())
                fileSystem.writeStreamAtomically(File(projectDir, "style.css"), css.byteInputStream())
                fileSystem.writeStreamAtomically(File(projectDir, "script.js"), js.byteInputStream())
            }

            ProjectTemplateType.SHELL -> {
                val script = "#!/usr/bin/env sh\necho \"Hello from $projectName\"\n"
                fileSystem.writeStreamAtomically(File(projectDir, "main.sh"), script.byteInputStream())
            }

            ProjectTemplateType.EMPTY -> Unit
        }
    }

    private fun detectTypeOrDefault(dir: File): String {
        val names = dir.listFiles()?.map { it.name.lowercase() }?.toSet().orEmpty()
        return when {
            "package.json" in names -> "Node.js"
            names.any { it.endsWith(".py") } || "requirements.txt" in names -> "Python"
            "index.html" in names -> "Web"
            names.any { it.endsWith(".sh") } -> "Shell"
            else -> "External / SAF"
        }
    }
}
