package com.example.core.project

import android.net.Uri
import com.example.core.filesystem.FileSystemManager
import com.example.data.local.entity.SyncConflictEntity
import com.example.data.local.model.ConflictResolutionState
import com.example.data.local.model.SyncState
import com.example.data.repository.ProjectRepository
import com.example.data.repository.StorageResult
import com.example.platform.android.ExternalTreeBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Resolves bidirectional synchronization conflicts between internal working copy
 * and external SAF original folder by letting the user explicitly pick the winning version.
 */
class SyncConflictResolver(
    private val fileSystem: FileSystemManager,
    private val safBridge: ExternalTreeBridge,
    private val workingCopyManager: WorkingCopyManager,
    private val projectRepository: ProjectRepository,
) {
    suspend fun resolveConflict(
        projectId: String,
        conflict: SyncConflictEntity,
        workingCopyRoot: File,
        externalTreeUri: Uri,
        resolution: ConflictResolutionState,
    ): StorageResult<Unit> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val localFile = fileSystem.resolveInside(workingCopyRoot, conflict.relativePath)

        return@withContext runCatching {
            when (resolution) {
                ConflictResolutionState.KEEP_LOCAL -> {
                    if (localFile.exists()) {
                        safBridge.writeFile(externalTreeUri, conflict.relativePath) {
                            localFile.inputStream()
                        }
                    } else {
                        safBridge.deleteFile(externalTreeUri, conflict.relativePath)
                    }
                }

                ConflictResolutionState.KEEP_SOURCE -> {
                    safBridge.openInputStream(externalTreeUri, conflict.relativePath).use { input ->
                        fileSystem.writeStreamAtomically(localFile, input)
                    }
                }

                ConflictResolutionState.MERGED -> {
                    if (localFile.exists()) {
                        safBridge.writeFile(externalTreeUri, conflict.relativePath) {
                            localFile.inputStream()
                        }
                    }
                }

                ConflictResolutionState.OPEN -> Unit
            }

            // Update baseline manifest for this path if file exists locally
            val currentManifest = workingCopyManager.loadManifest(projectId).toMutableMap()
            if (localFile.exists()) {
                currentManifest[conflict.relativePath] = SyncBaselineEntry(
                    relativePath = conflict.relativePath,
                    sizeBytes = localFile.length(),
                    lastModifiedEpochMs = localFile.lastModified(),
                    sha256 = fileSystem.computeSha256(localFile),
                )
            } else {
                currentManifest.remove(conflict.relativePath)
            }
            workingCopyManager.saveManifest(projectId, currentManifest)

            val updatedConflict = conflict.copy(
                resolutionState = resolution,
                resolvedAt = now,
            )
            projectRepository.saveSyncConflict(updatedConflict)

            val remainingOpen = projectRepository.countOpenConflicts(conflict.workspaceId)
            val newState = if (remainingOpen == 0) SyncState.IN_SYNC else SyncState.CONFLICT
            val summary = if (remainingOpen == 0) null else "$remainingOpen unresolved conflict(s)"
            projectRepository.updateWorkspaceSyncState(
                projectId = projectId,
                syncState = newState,
                lastSyncedAt = now,
                conflictSummary = summary,
            )
        }.fold(
            onSuccess = { StorageResult.Success(Unit) },
            onFailure = { StorageResult.Error(it.message ?: "Failed to resolve conflict", it) },
        )
    }
}
