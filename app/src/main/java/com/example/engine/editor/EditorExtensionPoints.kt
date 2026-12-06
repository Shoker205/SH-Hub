package com.example.engine.editor

import com.example.core.architecture.ExtensionPoint

/**
 * Future extension slot for Tree-sitter incremental AST parsers (stage beyond TextMate).
 */
interface TreeSitterLanguageProvider : ExtensionPoint {
    val languageId: String
    val fileExtensions: Set<String>
}

/**
 * Future extension slot for Language Server Protocol (LSP) client bridges.
 * Reserved by architecture; full LSP protocol is intentionally not implemented in Stage 5.
 */
interface LspClientBridge : ExtensionPoint {
    val serverId: String
    val supportedLanguageIds: Set<String>
    val isConnected: Boolean
}

data class CompletionCandidate(
    val label: String,
    val detail: String = "",
    val insertText: String = label,
)

/**
 * Extension slot for external/AI/LSP code completion contributors.
 */
interface CompletionContributor : ExtensionPoint {
    val contributorId: String
    suspend fun suggest(languageId: String, prefix: String, lineText: String): List<CompletionCandidate>
}

enum class DiagnosticSeverity {
    INFO,
    WARNING,
    ERROR,
}

data class EditorDiagnosticItem(
    val line: Int,
    val column: Int,
    val message: String,
    val severity: DiagnosticSeverity,
)

/**
 * Extension slot for linters, compilers, and LSP diagnostics providers.
 */
interface DiagnosticsProvider : ExtensionPoint {
    val providerId: String
    suspend fun analyze(languageId: String, filePath: String, content: String): List<EditorDiagnosticItem>
}

/**
 * Extension slot for external formatters (ktfmt, black, prettier, clang-format, etc.).
 */
interface CodeFormatterProvider : ExtensionPoint {
    val formatterId: String
    val supportedLanguageIds: Set<String>
    suspend fun format(languageId: String, content: String): Result<String>
}

data class EditorExtensionRegistrySnapshot(
    val tokenizerExtensionsCount: Int = 0,
    val treeSitterProvidersCount: Int = 0,
    val lspBridgesCount: Int = 0,
    val completionContributorsCount: Int = 0,
    val diagnosticsProvidersCount: Int = 0,
    val formattersCount: Int = 0,
)
