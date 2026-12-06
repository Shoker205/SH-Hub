package com.example.engine.editor

import com.example.core.architecture.ComponentLifecycleState
import com.example.core.architecture.EngineResult
import com.example.core.architecture.ModuleId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.concurrent.CopyOnWriteArrayList

sealed interface OpenEditorFileOutcome {
    data class Opened(val tab: EditorTabState) : OpenEditorFileOutcome
    data class LargeFileRequiresConfirmation(
        val pathOrUri: String,
        val fileName: String,
        val sizeBytes: Long,
        val projectId: String?,
    ) : OpenEditorFileOutcome
    data class DraftRecoveryAvailable(
        val loadedFile: LoadedEditorFile,
        val draft: EditorDraftSnapshot,
        val projectId: String?,
    ) : OpenEditorFileOutcome
    data class Failed(val reason: String) : OpenEditorFileOutcome
}

/**
 * Primary Code Editor coordinator implementing [CodeEditorContract].
 * Unifies multi-tab management, language detection, TextMate syntax highlighting,
 * atomic saves, crash draft recovery, and future Tree-sitter / LSP extension slots.
 */
class CodeEditorManager(
    val languageRegistry: LanguageRegistry,
    val syntaxHighlightManager: SyntaxHighlightManager,
    val fileRepository: EditorFileRepository,
    val draftRecoveryManager: DraftRecoveryManager,
    val settingsRepository: EditorSettingsRepository,
    val tabManager: EditorTabManager,
    val sessionManager: EditorSessionManager,
) : CodeEditorContract {

    override val id: ModuleId = ModuleId.CODE_EDITOR

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _lifecycleState = MutableStateFlow(ComponentLifecycleState.READY)
    override val lifecycleState: StateFlow<ComponentLifecycleState> = _lifecycleState.asStateFlow()

    override val openBuffers: StateFlow<List<EditorBufferSession>> = tabManager.tabs
        .map { list -> list.map { it.toBufferSession() } }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val tokenizerExtensions = CopyOnWriteArrayList<SyntaxTokenizerExtension>()
    private val treeSitterProviders = CopyOnWriteArrayList<TreeSitterLanguageProvider>()
    private val lspBridges = CopyOnWriteArrayList<LspClientBridge>()
    private val completionContributors = CopyOnWriteArrayList<CompletionContributor>()
    private val diagnosticsProviders = CopyOnWriteArrayList<DiagnosticsProvider>()
    private val formatterProviders = CopyOnWriteArrayList<CodeFormatterProvider>()

    private val draftDebounceJobs = mutableMapOf<String, Job>()

    init {
        sessionManager.setOnContentEditedListener { tabId ->
            scheduleDraftAutosave(tabId)
        }
    }

    override suspend fun initialize(): EngineResult<Unit> {
        syntaxHighlightManager.ensureInitialized()
        _lifecycleState.value = ComponentLifecycleState.READY
        return EngineResult.Success(Unit)
    }

    override suspend fun shutdown() {
        draftDebounceJobs.values.forEach { it.cancel() }
        draftDebounceJobs.clear()
        sessionManager.detachEditor()
        scope.cancel()
        _lifecycleState.value = ComponentLifecycleState.STOPPED
    }

    override suspend fun openBuffer(filePath: String): EngineResult<EditorBufferSession> {
        return when (val outcome = openFile(pathOrUri = filePath, projectId = null, forceLargeLoad = false)) {
            is OpenEditorFileOutcome.Opened -> EngineResult.Success(outcome.tab.toBufferSession())
            is OpenEditorFileOutcome.DraftRecoveryAvailable -> {
                val restored = openWithRecoveredDraft(outcome.loadedFile, outcome.draft, outcome.projectId)
                EngineResult.Success(restored.toBufferSession())
            }
            is OpenEditorFileOutcome.LargeFileRequiresConfirmation -> {
                EngineResult.Failure("Файл слишком большой для автоматического открытия: ${outcome.fileName}")
            }
            is OpenEditorFileOutcome.Failed -> EngineResult.Failure(outcome.reason)
        }
    }

    override suspend fun saveBuffer(bufferId: EditorBufferId): EngineResult<Unit> =
        saveTab(bufferId.value)

    override suspend fun closeBuffer(bufferId: EditorBufferId): EngineResult<Unit> {
        val target = tabManager.tabs.value.firstOrNull { it.tabId == bufferId.value }
            ?: return EngineResult.Failure("Вкладка не найдена")
        if (target.isDirty) {
            return EngineResult.Failure("В файле ${target.fileName} есть несохранённые изменения")
        }
        tabManager.forceCloseTab(target.tabId)
        return EngineResult.Success(Unit)
    }

    override fun registerSyntaxExtension(extension: SyntaxTokenizerExtension) {
        tokenizerExtensions.add(extension)
    }

    fun registerTreeSitterProvider(provider: TreeSitterLanguageProvider) {
        treeSitterProviders.add(provider)
    }

    fun registerLspBridge(bridge: LspClientBridge) {
        lspBridges.add(bridge)
    }

    fun registerCompletionContributor(contributor: CompletionContributor) {
        completionContributors.add(contributor)
    }

    fun registerDiagnosticsProvider(provider: DiagnosticsProvider) {
        diagnosticsProviders.add(provider)
    }

    fun registerFormatterProvider(provider: CodeFormatterProvider) {
        formatterProviders.add(provider)
    }

    fun extensionSnapshot(): EditorExtensionRegistrySnapshot = EditorExtensionRegistrySnapshot(
        tokenizerExtensionsCount = tokenizerExtensions.size,
        treeSitterProvidersCount = treeSitterProviders.size,
        lspBridgesCount = lspBridges.size,
        completionContributorsCount = completionContributors.size,
        diagnosticsProvidersCount = diagnosticsProviders.size,
        formattersCount = formatterProviders.size,
    )

    suspend fun openFile(
        pathOrUri: String,
        projectId: String? = null,
        forceLargeLoad: Boolean = false,
        checkDraft: Boolean = true,
    ): OpenEditorFileOutcome {
        val existing = tabManager.findByPath(pathOrUri)
        if (existing != null) {
            tabManager.activateTab(existing.tabId)
            return OpenEditorFileOutcome.Opened(existing)
        }

        return when (val loaded = fileRepository.readFile(pathOrUri, forceLargeLoad)) {
            is EngineResult.Success -> {
                val file = loaded.value
                val pendingDraft = if (checkDraft) {
                    draftRecoveryManager.findDraft(file.canonicalPathOrUri)
                } else {
                    null
                }
                if (pendingDraft != null && pendingDraft.content != file.content) {
                    OpenEditorFileOutcome.DraftRecoveryAvailable(
                        loadedFile = file,
                        draft = pendingDraft,
                        projectId = projectId,
                    )
                } else {
                    if (pendingDraft != null) {
                        draftRecoveryManager.deleteDraft(file.canonicalPathOrUri)
                    }
                    val lang = languageRegistry.detectForFile(file.displayName)
                    val opened = tabManager.openOrActivate(
                        fileName = file.displayName,
                        filePath = file.canonicalPathOrUri,
                        isExternalUri = file.isExternalUri,
                        projectId = projectId,
                        languageId = lang.id,
                        charsetName = file.charsetName,
                        content = file.content,
                        savedContent = file.content,
                        isLargeFileWarning = file.isLargeFileWarning,
                    )
                    OpenEditorFileOutcome.Opened(opened)
                }
            }
            is EngineResult.Failure -> {
                if (loaded.reason.startsWith(EditorFileRepository.LARGE_FILE_CONFIRM_PREFIX)) {
                    val parts = loaded.reason.split(":")
                    val name = parts.getOrNull(1) ?: pathOrUri.substringAfterLast('/')
                    val size = parts.getOrNull(2)?.toLongOrNull() ?: 0L
                    OpenEditorFileOutcome.LargeFileRequiresConfirmation(
                        pathOrUri = pathOrUri,
                        fileName = name,
                        sizeBytes = size,
                        projectId = projectId,
                    )
                } else {
                    OpenEditorFileOutcome.Failed(loaded.reason)
                }
            }
            is EngineResult.NotImplemented -> OpenEditorFileOutcome.Failed(loaded.detail)
        }
    }

    suspend fun openWithRecoveredDraft(
        loadedFile: LoadedEditorFile,
        draft: EditorDraftSnapshot,
        projectId: String?,
    ): EditorTabState {
        val lang = languageRegistry.detectForFile(loadedFile.displayName, draft.languageId)
        return tabManager.openOrActivate(
            fileName = loadedFile.displayName,
            filePath = loadedFile.canonicalPathOrUri,
            isExternalUri = loadedFile.isExternalUri,
            projectId = projectId,
            languageId = lang.id,
            charsetName = loadedFile.charsetName,
            content = draft.content,
            savedContent = loadedFile.content,
            cursorLine = draft.cursorLine,
            cursorColumn = draft.cursorColumn,
            scrollX = draft.scrollX,
            scrollY = draft.scrollY,
            hasRecoveredDraft = true,
            isLargeFileWarning = loadedFile.isLargeFileWarning,
        )
    }

    suspend fun openOriginalAndDiscardDraft(
        loadedFile: LoadedEditorFile,
        projectId: String?,
    ): EditorTabState {
        draftRecoveryManager.deleteDraft(loadedFile.canonicalPathOrUri)
        val lang = languageRegistry.detectForFile(loadedFile.displayName)
        return tabManager.openOrActivate(
            fileName = loadedFile.displayName,
            filePath = loadedFile.canonicalPathOrUri,
            isExternalUri = loadedFile.isExternalUri,
            projectId = projectId,
            languageId = lang.id,
            charsetName = loadedFile.charsetName,
            content = loadedFile.content,
            savedContent = loadedFile.content,
            isLargeFileWarning = loadedFile.isLargeFileWarning,
        )
    }

    suspend fun createAndOpenFile(
        projectWorkingCopyRoot: String,
        parentRelativeDir: String,
        fileName: String,
        projectId: String?,
    ): OpenEditorFileOutcome {
        return when (
            val created = fileRepository.createFileInProject(
                projectWorkingCopyRoot = projectWorkingCopyRoot,
                parentRelativeDir = parentRelativeDir,
                fileName = fileName,
            )
        ) {
            is EngineResult.Success -> {
                val file = created.value
                val lang = languageRegistry.detectForFile(file.displayName)
                val tab = tabManager.openOrActivate(
                    fileName = file.displayName,
                    filePath = file.canonicalPathOrUri,
                    isExternalUri = false,
                    projectId = projectId,
                    languageId = lang.id,
                    charsetName = file.charsetName,
                    content = file.content,
                    savedContent = file.content,
                )
                OpenEditorFileOutcome.Opened(tab)
            }
            is EngineResult.Failure -> OpenEditorFileOutcome.Failed(created.reason)
            is EngineResult.NotImplemented -> OpenEditorFileOutcome.Failed(created.detail)
        }
    }

    suspend fun saveTab(tabId: String): EngineResult<Unit> {
        val tab = tabManager.tabs.value.firstOrNull { it.tabId == tabId }
            ?: return EngineResult.Failure("Вкладка не найдена")
        return when (val saved = fileRepository.saveFile(tab.filePath, tab.content, tab.charsetName)) {
            is EngineResult.Success -> {
                draftDebounceJobs.remove(tab.tabId)?.cancel()
                tabManager.markSaved(tab.tabId, tab.content)
                draftRecoveryManager.deleteDraft(tab.filePath)
                EngineResult.Success(Unit)
            }
            is EngineResult.Failure -> saved
            is EngineResult.NotImplemented -> saved
        }
    }

    suspend fun saveAllDirtyTabs(): EngineResult<Int> {
        val dirty = tabManager.dirtyTabs()
        var savedCount = 0
        for (tab in dirty) {
            when (val res = saveTab(tab.tabId)) {
                is EngineResult.Success -> savedCount++
                is EngineResult.Failure -> return res
                is EngineResult.NotImplemented -> return res
            }
        }
        return EngineResult.Success(savedCount)
    }

    suspend fun discardTabChangesAndClose(tabId: String) {
        val tab = tabManager.tabs.value.firstOrNull { it.tabId == tabId } ?: return
        draftDebounceJobs.remove(tabId)?.cancel()
        draftRecoveryManager.deleteDraft(tab.filePath)
        tabManager.forceCloseTab(tabId)
    }

    suspend fun discardAllAndCloseAllTabs() {
        val all = tabManager.tabs.value
        all.forEach { tab ->
            draftDebounceJobs.remove(tab.tabId)?.cancel()
            draftRecoveryManager.deleteDraft(tab.filePath)
        }
        tabManager.closeAllTabs()
    }

    suspend fun restoreOrphanDraft(draft: EditorDraftSnapshot): OpenEditorFileOutcome {
        return when (val loaded = fileRepository.readFile(draft.filePath, forceLargeLoad = true)) {
            is EngineResult.Success -> {
                val tab = openWithRecoveredDraft(loaded.value, draft, draft.projectId)
                OpenEditorFileOutcome.Opened(tab)
            }
            is EngineResult.Failure -> OpenEditorFileOutcome.Failed(loaded.reason)
            is EngineResult.NotImplemented -> OpenEditorFileOutcome.Failed(loaded.detail)
        }
    }

    suspend fun flushDraftNow(tabId: String) {
        val tab = tabManager.tabs.value.firstOrNull { it.tabId == tabId } ?: return
        if (!tab.isDirty) {
            draftRecoveryManager.deleteDraft(tab.filePath)
            return
        }
        draftRecoveryManager.writeDraft(
            EditorDraftSnapshot(
                filePath = tab.filePath,
                fileName = tab.fileName,
                projectId = tab.projectId,
                languageId = tab.languageId,
                charsetName = tab.charsetName,
                content = tab.content,
                cursorLine = tab.cursorLine,
                cursorColumn = tab.cursorColumn,
                scrollX = tab.scrollX,
                scrollY = tab.scrollY,
                updatedAtEpochMs = System.currentTimeMillis(),
            ),
        )
    }

    private fun scheduleDraftAutosave(tabId: String) {
        if (!settingsRepository.settings.value.autoSaveEnabled) return
        draftDebounceJobs.remove(tabId)?.cancel()
        val delayMs = settingsRepository.settings.value.autoSaveDelayMs
        draftDebounceJobs[tabId] = scope.launch {
            delay(delayMs)
            flushDraftNow(tabId)
        }
    }

    private fun EditorTabState.toBufferSession(): EditorBufferSession = EditorBufferSession(
        bufferId = EditorBufferId(tabId),
        filePath = filePath,
        languageId = languageId,
        isDirty = isDirty,
        cursor = EditorCursor(line = cursorLine, column = cursorColumn),
    )
}
