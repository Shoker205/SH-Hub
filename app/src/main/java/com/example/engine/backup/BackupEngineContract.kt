package com.example.engine.backup

import com.example.core.architecture.EngineResult
import com.example.core.architecture.ExtensionPoint
import com.example.core.architecture.StHubComponent
import com.example.core.project.ProjectId

data class BackupSnapshot(
    val snapshotId: String,
    val projectId: ProjectId,
    val archivePath: String,
    val checksumSha256: String,
    val createdAtEpochMs: Long,
)

interface ArchiveCodecExtension : ExtensionPoint {
    val formatExtension: String
}

/**
 * Contract for Backup Engine: workspace snapshots, checksum verification, and restore plans.
 */
interface BackupEngineContract : StHubComponent {
    suspend fun createSnapshot(projectId: ProjectId, destinationPath: String): EngineResult<BackupSnapshot>
    suspend fun restoreSnapshot(snapshot: BackupSnapshot, targetDirectory: String): EngineResult<Unit>
    fun registerArchiveCodec(extension: ArchiveCodecExtension)
}
