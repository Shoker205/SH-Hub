package com.example.engine.terminal

import com.example.core.architecture.EngineResult
import com.example.core.architecture.ExtensionPoint
import com.example.core.architecture.StHubComponent
import com.example.engine.process.ProcessId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

data class TerminalSessionId(val value: String)

data class TerminalSize(
    val columns: Int,
    val rows: Int,
)

data class TerminalSession(
    val id: TerminalSessionId,
    val title: String,
    val workingDirectory: String,
    val attachedProcessId: ProcessId?,
    val size: TerminalSize,
)

interface PtyBackendExtension : ExtensionPoint {
    val backendName: String
}

/**
 * Contract for Terminal Engine: independent session management and PTY/stream abstraction.
 */
interface TerminalEngineContract : StHubComponent {
    val sessions: StateFlow<List<TerminalSession>>

    suspend fun createSession(workingDirectory: String, size: TerminalSize): EngineResult<TerminalSession>
    suspend fun writeInput(sessionId: TerminalSessionId, input: ByteArray): EngineResult<Unit>
    suspend fun resizeSession(sessionId: TerminalSessionId, size: TerminalSize): EngineResult<Unit>
    suspend fun closeSession(sessionId: TerminalSessionId): EngineResult<Unit>
    fun observeOutput(sessionId: TerminalSessionId): Flow<ByteArray>
    fun registerPtyBackend(extension: PtyBackendExtension)
}
