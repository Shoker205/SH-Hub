package com.example.engine.editor

import com.example.core.architecture.EngineResult
import com.example.core.architecture.ExtensionPoint
import com.example.core.architecture.StHubComponent
import kotlinx.coroutines.flow.StateFlow

data class EditorBufferId(val value: String)

data class EditorCursor(
    val line: Int,
    val column: Int,
)

data class EditorBufferSession(
    val bufferId: EditorBufferId,
    val filePath: String,
    val languageId: String?,
    val isDirty: Boolean,
    val cursor: EditorCursor,
)

interface SyntaxTokenizerExtension : ExtensionPoint {
    val supportedExtensions: Set<String>
}

/**
 * Contract for Code Editor: buffer sessions, cursor state, persistence hooks, and syntax extensions.
 */
interface CodeEditorContract : StHubComponent {
    val openBuffers: StateFlow<List<EditorBufferSession>>

    suspend fun openBuffer(filePath: String): EngineResult<EditorBufferSession>
    suspend fun saveBuffer(bufferId: EditorBufferId): EngineResult<Unit>
    suspend fun closeBuffer(bufferId: EditorBufferId): EngineResult<Unit>
    fun registerSyntaxExtension(extension: SyntaxTokenizerExtension)
}
