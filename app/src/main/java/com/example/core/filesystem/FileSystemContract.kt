package com.example.core.filesystem

import com.example.core.architecture.EngineResult
import com.example.core.architecture.ExtensionPoint
import com.example.core.architecture.StHubComponent
import kotlinx.coroutines.flow.Flow

enum class NodeType {
    FILE,
    DIRECTORY,
    SYMLINK,
}

data class WorkspaceNode(
    val path: String,
    val name: String,
    val type: NodeType,
    val sizeBytes: Long,
    val lastModifiedEpochMs: Long,
)

sealed interface FileChangeEvent {
    val path: String

    data class Created(override val path: String) : FileChangeEvent
    data class Modified(override val path: String) : FileChangeEvent
    data class Deleted(override val path: String) : FileChangeEvent
}

interface StorageBridgeExtension : ExtensionPoint {
    val scheme: String
}

/**
 * Contract for File System: sandboxed local I/O, tree inspection, and change observation.
 */
interface FileSystemContract : StHubComponent {
    suspend fun listChildren(directoryPath: String): EngineResult<List<WorkspaceNode>>
    suspend fun readBytes(filePath: String): EngineResult<ByteArray>
    suspend fun writeBytes(filePath: String, content: ByteArray): EngineResult<Unit>
    fun observeChanges(directoryPath: String): Flow<FileChangeEvent>
    fun registerStorageBridge(extension: StorageBridgeExtension)
}
