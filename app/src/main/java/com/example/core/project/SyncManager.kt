package com.example.core.project

import android.net.Uri
import com.example.core.filesystem.FileSystemManager
import com.example.data.local.entity.AccessAuditEntity
import com.example.data.local.entity.SyncConflictEntity
import com.example.data.local.model.AuditOutcome
import com.example.data.local.model.ConflictResolutionState
import com.example.data.local.model.SyncState
import com.example.data.repository.BackupAndSecurityRepository
import com.example.data.repository.ProjectRepository
import com.example.platform.android.ExternalTreeBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.coroutines.coroutineContext

enum class SyncDirection {
    PULL_FROM_ORIGINAL,
    PUSH_TO_ORIGINAL,
    BIDIRECTIONAL,
}

enum class SyncPhase {
    ANALYZING_CHANGES,
    STAGING_OPERATIONS,
    CHECKING_CONFLICTS,
    EXECUTING_SYNC,
    UPDATING_MANIFEST,
    COMPLETED,
}

data class SyncExclusionConfig(
    val excludedDirectoryNames: Set<String> = DEFAULT_EXCLUDED_DIRS,
) {
    fun isExcludedDirectory(name: String): Boolean {
        if (name == ".git") return false // Never exclude .git automatically
        return name in excludedDirectoryNames
    }

    companion object {
        val DEFAULT_EXCLUDED_DIRS = setOf(
            "node_modules",
            ".venv",
            "__pycache__",
            ".pycache",
            ".cache",
            "Temp",
            "Cache",
            "Logs",
            "Runtime",
        )
    }
}

data class SyncSummary(
    val pulledCount: Int,
    val pushedCount: Int,
    val deletedLocallyCount: Int,
    val deletedRemotelyCount: Int,
    val conflictsDetected: Int,
    val finalState: SyncState,
)

private sealed interface StagedSyncOp {
    val relativePath: String

    data class PullToWorkingCopy(override val relativePath: String) : StagedSyncOp
    data class PushToOriginal(override val relativePath: String) : StagedSyncOp
    data class DeleteFromWorkingCopy(override val relativePath: String) : StagedSyncOp
    data class DeleteFromOriginal(override val relativePath: String) : StagedSyncOp
    data class Conflict(override val relativePath: String, val reason: String) : StagedSyncOp
}

/**
 * 6-stage synchronization engine between an external SAF folder and ST Hub's internal working copy.
 */
class SyncManager(
    private val fileSystem: FileSystemManager,
    private val safBridge: ExternalTreeBridge,
    private val workingCopyManager: WorkingCopyManager,
    private val projectRepository: ProjectRepository,
    private val auditRepository: BackupAndSecurityRepository,
) {
    suspend fun synchronize(
        projectId: String,
        workspaceId: String,
        workingCopyRoot: File,
        externalTreeUri: Uri,
        direction: SyncDirection = SyncDirection.BIDIRECTIONAL,
        exclusions: SyncExclusionConfig = SyncExclusionConfig(),
        onPhase: (SyncPhase) -> Unit = {},
    ): Result<SyncSummary> = withContext(Dispatchers.IO) {
        runCatching {
            require(safBridge.isTreeAccessible(externalTreeUri)) {
                "External SAF folder is no longer accessible. Re-authorize folder permissions."
            }
            projectRepository.updateWorkspaceSyncState(
                projectId = projectId,
                syncState = SyncState.SYNCING,
                lastSyncedAt = null,
                conflictSummary = null,
            )

            // 1. Analysis of changes
            onPhase(SyncPhase.ANALYZING_CHANGES)
            val baseline = workingCopyManager.loadManifest(projectId)
            val remoteEntries = safBridge.listFilesRecursively(externalTreeUri) { dirName ->
                exclusions.isExcludedDirectory(dirName)
            }.associateBy { it.relativePath }

            val localFiles = collectLocalFiles(workingCopyRoot, exclusions)
            val localHashes = HashMap<String, String>(localFiles.size)
            for ((rel, file) in localFiles) {
                coroutineContext.ensureActive()
                localHashes[rel] = fileSystem.computeSha256(file)
            }

            val remoteHashes = HashMap<String, String>(remoteEntries.size)
            for ((rel, _) in remoteEntries) {
                coroutineContext.ensureActive()
                remoteHashes[rel] = safBridge.computeSha256(externalTreeUri, rel)
            }

            // 2. Staging operation list
            onPhase(SyncPhase.STAGING_OPERATIONS)
            val allPaths = (baseline.keys + localFiles.keys + remoteEntries.keys).toSortedSet()
            val stagedOps = mutableListOf<StagedSyncOp>()

            for (rel in allPaths) {
                coroutineContext.ensureActive()
                val baseHash = baseline[rel]?.sha256
                val localHash = localHashes[rel]
                val remoteHash = remoteHashes[rel]

                val op = planOperationForPath(
                    relativePath = rel,
                    baseHash = baseHash,
                    localHash = localHash,
                    remoteHash = remoteHash,
                    direction = direction,
                )
                if (op != null) {
                    stagedOps.add(op)
                }
            }

            // 3. Conflict checking & preservation
            onPhase(SyncPhase.CHECKING_CONFLICTS)
            val conflicts = stagedOps.filterIsInstance<StagedSyncOp.Conflict>()
            val now = System.currentTimeMillis()
            for (conflict in conflicts) {
                coroutineContext.ensureActive()
                val localFile = localFiles[conflict.relativePath]
                workingCopyManager.preserveConflictVersions(
                    projectId = projectId,
                    relativePath = conflict.relativePath,
                    workingCopyFile = localFile,
                    sourceInputProvider = if (conflict.relativePath in remoteEntries) {
                        { safBridge.openInputStream(externalTreeUri, conflict.relativePath) }
                    } else {
                        null
                    },
                    timestamp = now,
                )
                projectRepository.saveSyncConflict(
                    SyncConflictEntity(
                        id = UUID.randomUUID().toString(),
                        workspaceId = workspaceId,
                        relativePath = conflict.relativePath,
                        conflictReason = conflict.reason,
                        resolutionState = ConflictResolutionState.OPEN,
                        detectedAt = now,
                    ),
                )
            }

            // 4. Executing non-conflicting sync operations
            onPhase(SyncPhase.EXECUTING_SYNC)
            var pulled = 0
            var pushed = 0
            var deletedLocal = 0
            var deletedRemote = 0

            for (op in stagedOps) {
                coroutineContext.ensureActive()
                when (op) {
                    is StagedSyncOp.PullToWorkingCopy -> {
                        val destFile = fileSystem.resolveInside(workingCopyRoot, op.relativePath)
                        safBridge.openInputStream(externalTreeUri, op.relativePath).use { input ->
                            fileSystem.writeStreamAtomically(destFile, input)
                        }
                        pulled++
                    }

                    is StagedSyncOp.PushToOriginal -> {
                        val srcFile = localFiles[op.relativePath] ?: continue
                        safBridge.writeFile(externalTreeUri, op.relativePath) {
                            srcFile.inputStream()
                        }
                        pushed++
                    }

                    is StagedSyncOp.DeleteFromWorkingCopy -> {
                        val target = fileSystem.resolveInside(workingCopyRoot, op.relativePath)
                        if (target.exists() && target.delete()) {
                            deletedLocal++
                        }
                    }

                    is StagedSyncOp.DeleteFromOriginal -> {
                        if (safBridge.deleteFile(externalTreeUri, op.relativePath)) {
                            deletedRemote++
                        }
                    }

                    is StagedSyncOp.Conflict -> Unit
                }
            }

            // 5. Updating manifest for non-conflicting files
            onPhase(SyncPhase.UPDATING_MANIFEST)
            val conflictedPaths = conflicts.map { it.relativePath }.toSet()
            val refreshedLocal = collectLocalFiles(workingCopyRoot, exclusions)
            val newManifest = LinkedHashMap<String, SyncBaselineEntry>()
            for ((rel, file) in refreshedLocal) {
                if (rel in conflictedPaths) {
                    baseline[rel]?.let { newManifest[rel] = it }
                } else {
                    newManifest[rel] = SyncBaselineEntry(
                        relativePath = rel,
                        sizeBytes = file.length(),
                        lastModifiedEpochMs = file.lastModified(),
                        sha256 = fileSystem.computeSha256(file),
                    )
                }
            }
            workingCopyManager.saveManifest(projectId, newManifest)

            // 6. Completing operation
            onPhase(SyncPhase.COMPLETED)
            val openConflictsCount = projectRepository.countOpenConflicts(workspaceId)
            val finalState = if (openConflictsCount > 0) SyncState.CONFLICT else SyncState.IN_SYNC
            val conflictSummary = if (openConflictsCount > 0) {
                "$openConflictsCount конфликт(ов) синхронизации"
            } else {
                null
            }
            projectRepository.updateWorkspaceSyncState(
                projectId = projectId,
                syncState = finalState,
                lastSyncedAt = now,
                conflictSummary = conflictSummary,
            )
            auditRepository.recordAudit(
                AccessAuditEntity(
                    id = UUID.randomUUID().toString(),
                    projectId = projectId,
                    actorModule = "SYNC_MANAGER",
                    action = "SYNC_${direction.name}",
                    targetResource = externalTreeUri.toString(),
                    outcome = AuditOutcome.ALLOWED,
                    timestamp = now,
                ),
            )

            SyncSummary(
                pulledCount = pulled,
                pushedCount = pushed,
                deletedLocallyCount = deletedLocal,
                deletedRemotelyCount = deletedRemote,
                conflictsDetected = conflicts.size,
                finalState = finalState,
            )
        }.onFailure { error ->
            projectRepository.updateWorkspaceSyncState(
                projectId = projectId,
                syncState = SyncState.ERROR,
                lastSyncedAt = null,
                conflictSummary = error.message,
            )
        }
    }

    private fun planOperationForPath(
        relativePath: String,
        baseHash: String?,
        localHash: String?,
        remoteHash: String?,
        direction: SyncDirection,
    ): StagedSyncOp? {
        if (localHash == remoteHash) return null

        return when (direction) {
            SyncDirection.PULL_FROM_ORIGINAL -> when {
                remoteHash != null && localHash != null && baseHash != null &&
                    localHash != baseHash && remoteHash != baseHash ->
                    StagedSyncOp.Conflict(relativePath, "Изменён одновременно в оригинале и рабочей копии")
                remoteHash != null -> StagedSyncOp.PullToWorkingCopy(relativePath)
                localHash != null && baseHash != null -> StagedSyncOp.DeleteFromWorkingCopy(relativePath)
                else -> null
            }

            SyncDirection.PUSH_TO_ORIGINAL -> when {
                remoteHash != null && localHash != null && baseHash != null &&
                    localHash != baseHash && remoteHash != baseHash ->
                    StagedSyncOp.Conflict(relativePath, "Изменён одновременно в оригинале и рабочей копии")
                localHash != null -> StagedSyncOp.PushToOriginal(relativePath)
                remoteHash != null && baseHash != null -> StagedSyncOp.DeleteFromOriginal(relativePath)
                else -> null
            }

            SyncDirection.BIDIRECTIONAL -> when {
                // Both sides exist and differ
                localHash != null && remoteHash != null -> when {
                    baseHash == null -> StagedSyncOp.Conflict(relativePath, "Создан с разным содержимым с обеих сторон")
                    localHash == baseHash -> StagedSyncOp.PullToWorkingCopy(relativePath)
                    remoteHash == baseHash -> StagedSyncOp.PushToOriginal(relativePath)
                    else -> StagedSyncOp.Conflict(relativePath, "Изменён одновременно в оригинале и рабочей копии")
                }

                // Only exists locally
                localHash != null && remoteHash == null -> when {
                    baseHash == null -> StagedSyncOp.PushToOriginal(relativePath)
                    localHash == baseHash -> StagedSyncOp.DeleteFromWorkingCopy(relativePath)
                    else -> StagedSyncOp.Conflict(relativePath, "Удалён в оригинале, но изменён в рабочей копии")
                }

                // Only exists remotely
                localHash == null && remoteHash != null -> when {
                    baseHash == null -> StagedSyncOp.PullToWorkingCopy(relativePath)
                    remoteHash == baseHash -> StagedSyncOp.DeleteFromOriginal(relativePath)
                    else -> StagedSyncOp.Conflict(relativePath, "Удалён в рабочей копии, но изменён в оригинале")
                }

                else -> null
            }
        }
    }

    private fun collectLocalFiles(
        root: File,
        exclusions: SyncExclusionConfig,
    ): Map<String, File> {
        val result = LinkedHashMap<String, File>()
        if (!root.exists() || !root.isDirectory) return result
        val rootPath = root.canonicalPath
        fun walk(dir: File) {
            val children = dir.listFiles() ?: return
            for (child in children) {
                if (child.isDirectory) {
                    if (!exclusions.isExcludedDirectory(child.name)) {
                        walk(child)
                    }
                } else {
                    val rel = child.canonicalPath
                        .removePrefix(rootPath)
                        .trimStart(File.separatorChar)
                        .replace(File.separatorChar, '/')
                    result[rel] = child
                }
            }
        }
        walk(root)
        return result
    }
}
