package com.example.engine.process

import com.example.core.architecture.EngineResult
import com.example.core.architecture.ExtensionPoint
import com.example.core.architecture.StHubComponent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

data class ProcessId(val value: String)

enum class ProcessStatus {
    STARTING,
    RUNNING,
    EXITED,
    TERMINATED,
    FAILED,
}

data class ProcessSpec(
    val command: List<String>,
    val workingDirectory: String,
    val environment: Map<String, String> = emptyMap(),
    val requireForegroundService: Boolean = false,
)

data class ProcessHandle(
    val id: ProcessId,
    val pid: Int?,
    val status: ProcessStatus,
    val exitCode: Int? = null,
)

sealed interface ProcessOutputChunk {
    data class Stdout(val data: ByteArray) : ProcessOutputChunk
    data class Stderr(val data: ByteArray) : ProcessOutputChunk
}

interface ProcessSupervisorExtension : ExtensionPoint {
    val supervisorTag: String
}

/**
 * Contract for Process Engine: native process lifecycle, stream piping, and signal delivery.
 */
interface ProcessEngineContract : StHubComponent {
    val activeProcesses: StateFlow<List<ProcessHandle>>

    suspend fun launch(spec: ProcessSpec): EngineResult<ProcessHandle>
    suspend fun terminate(processId: ProcessId, force: Boolean = false): EngineResult<Unit>
    fun observeOutput(processId: ProcessId): Flow<ProcessOutputChunk>
    fun registerSupervisorExtension(extension: ProcessSupervisorExtension)
}
