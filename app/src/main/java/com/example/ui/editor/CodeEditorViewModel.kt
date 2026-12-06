package com.example.ui.editor

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.architecture.EngineResult
import com.example.engine.editor.CodeEditorManager
import com.example.engine.editor.EditorDraftSnapshot
import com.example.engine.editor.EditorLanguageDescriptor
import com.example.engine.editor.EditorRuntimeStats
import com.example.engine.editor.EditorSearchState
import com.example.engine.editor.EditorSettings
import com.example.engine.editor.EditorTabState
import com.example.engine.editor.OpenEditorFileOutcome
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface EditorClosePrompt {
    data class SingleTab(val tab: EditorTabState) : EditorClosePrompt
    data class CloseAllTabs(val dirtyCount: Int) : EditorClosePrompt
}

data class CodeEditorUiState(
    val tabs: List<EditorTabState> = emptyList(),
    val activeTab: EditorTabState? = null,
    val settings: EditorSettings = EditorSettings(),
    val searchState: EditorSearchState = EditorSearchState(),
    val runtimeStats: EditorRuntimeStats = EditorRuntimeStats(),
    val orphanDrafts: List<EditorDraftSnapshot> = emptyList(),
    val isSearchPanelVisible: Boolean = false,
    val isReplaceRowVisible: Boolean = false,
    val activeProjectId: String? = null,
    val activeProjectWorkingCopyRoot: String? = null,
    val activeDirectoryRelativePath: String = "",
)

/**
 * ViewModel for the Sora-powered ST Hub Code Editor screen.
 */
class CodeEditorViewModel(
    private val editorManager: CodeEditorManager,
) : ViewModel() {

    private val _orphanDrafts = MutableStateFlow<List<EditorDraftSnapshot>>(emptyList())
    private val _isSearchVisible = MutableStateFlow(false)
    private val _isReplaceVisible = MutableStateFlow(false)
    private val _activeProjectContext = MutableStateFlow<Pair<String?, String?>?>(null)
    private val _activeDirRelative = MutableStateFlow("")

    private val _closePrompt = MutableStateFlow<EditorClosePrompt?>(null)
    val closePrompt: StateFlow<EditorClosePrompt?> = _closePrompt.asStateFlow()

    private val _largeFilePrompt =
        MutableStateFlow<OpenEditorFileOutcome.LargeFileRequiresConfirmation?>(null)
    val largeFilePrompt: StateFlow<OpenEditorFileOutcome.LargeFileRequiresConfirmation?> =
        _largeFilePrompt.asStateFlow()

    private val _draftRecoveryPrompt =
        MutableStateFlow<OpenEditorFileOutcome.DraftRecoveryAvailable?>(null)
    val draftRecoveryPrompt: StateFlow<OpenEditorFileOutcome.DraftRecoveryAvailable?> =
        _draftRecoveryPrompt.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    val availableLanguages: List<EditorLanguageDescriptor>
        get() = editorManager.languageRegistry.allLanguages()

    val uiState: StateFlow<CodeEditorUiState> = combine(
        combine(
            editorManager.tabManager.tabs,
            editorManager.tabManager.activeTabId,
            editorManager.settingsRepository.settings,
            editorManager.sessionManager.searchState,
            editorManager.sessionManager.runtimeStats,
        ) { tabs, activeId, settings, searchState, stats ->
            val activeTab = tabs.firstOrNull { it.tabId == activeId } ?: tabs.firstOrNull()
            CodeEditorUiState(
                tabs = tabs,
                activeTab = activeTab,
                settings = settings,
                searchState = searchState,
                runtimeStats = stats,
            )
        },
        combine(
            _orphanDrafts,
            _isSearchVisible,
            _isReplaceVisible,
            _activeProjectContext,
            _activeDirRelative,
        ) { drafts, searchVisible, replaceVisible, projectCtx, dirRel ->
            UiOverlayMeta(
                orphanDrafts = drafts,
                searchVisible = searchVisible,
                replaceVisible = replaceVisible,
                projectId = projectCtx?.first,
                workingCopyRoot = projectCtx?.second,
                dirRel = dirRel,
            )
        },
    ) { base, meta ->
        base.copy(
            orphanDrafts = meta.orphanDrafts,
            isSearchPanelVisible = meta.searchVisible,
            isReplaceRowVisible = meta.replaceVisible,
            activeProjectId = meta.projectId,
            activeProjectWorkingCopyRoot = meta.workingCopyRoot,
            activeDirectoryRelativePath = meta.dirRel,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, CodeEditorUiState())

    private data class UiOverlayMeta(
        val orphanDrafts: List<EditorDraftSnapshot>,
        val searchVisible: Boolean,
        val replaceVisible: Boolean,
        val projectId: String?,
        val workingCopyRoot: String?,
        val dirRel: String,
    )

    init {
        viewModelScope.launch {
            editorManager.initialize()
            refreshOrphanDrafts()
        }
    }

    fun setProjectContext(
        projectId: String?,
        workingCopyRoot: String?,
        relativeDir: String = "",
    ) {
        _activeProjectContext.value = projectId to workingCopyRoot
        _activeDirRelative.value = relativeDir
    }

    fun refreshOrphanDrafts() {
        viewModelScope.launch {
            val openPaths = editorManager.tabManager.tabs.value.map { it.filePath }.toSet()
            _orphanDrafts.value = editorManager.draftRecoveryManager.listAllDrafts()
                .filterNot { it.filePath in openPaths }
        }
    }

    fun openFile(
        pathOrUri: String,
        projectId: String? = null,
        workingCopyRoot: String? = null,
        relativeDir: String = "",
        forceLargeLoad: Boolean = false,
        onOpened: () -> Unit = {},
    ) {
        if (projectId != null || workingCopyRoot != null) {
            setProjectContext(projectId, workingCopyRoot, relativeDir)
        }
        viewModelScope.launch {
            when (
                val outcome = editorManager.openFile(
                    pathOrUri = pathOrUri,
                    projectId = projectId ?: _activeProjectContext.value?.first,
                    forceLargeLoad = forceLargeLoad,
                )
            ) {
                is OpenEditorFileOutcome.Opened -> {
                    refreshOrphanDrafts()
                    onOpened()
                }
                is OpenEditorFileOutcome.LargeFileRequiresConfirmation -> {
                    _largeFilePrompt.value = outcome
                    onOpened()
                }
                is OpenEditorFileOutcome.DraftRecoveryAvailable -> {
                    _draftRecoveryPrompt.value = outcome
                    onOpened()
                }
                is OpenEditorFileOutcome.Failed -> {
                    _messages.emit(outcome.reason)
                }
            }
        }
    }

    fun openExternalUri(uri: Uri, onOpened: () -> Unit = {}) {
        openFile(pathOrUri = uri.toString(), projectId = null, forceLargeLoad = false, onOpened = onOpened)
    }

    fun createNewFile(fileName: String) {
        val root = _activeProjectContext.value?.second
        val projectId = _activeProjectContext.value?.first
        val relDir = _activeDirRelative.value
        if (root.isNullOrBlank()) {
            viewModelScope.launch {
                _messages.emit("Откройте проект, чтобы создать файл в рабочей копии")
            }
            return
        }
        viewModelScope.launch {
            when (val res = editorManager.createAndOpenFile(root, relDir, fileName, projectId)) {
                is OpenEditorFileOutcome.Opened -> {
                    _messages.emit("Создан файл ${res.tab.fileName}")
                }
                is OpenEditorFileOutcome.Failed -> {
                    _messages.emit(res.reason)
                }
                else -> Unit
            }
        }
    }

    fun confirmLargeFileOpen() {
        val prompt = _largeFilePrompt.value ?: return
        _largeFilePrompt.value = null
        openFile(
            pathOrUri = prompt.pathOrUri,
            projectId = prompt.projectId,
            forceLargeLoad = true,
        )
    }

    fun dismissLargeFilePrompt() {
        _largeFilePrompt.value = null
    }

    fun confirmRestoreDraft() {
        val prompt = _draftRecoveryPrompt.value ?: return
        _draftRecoveryPrompt.value = null
        viewModelScope.launch {
            editorManager.openWithRecoveredDraft(prompt.loadedFile, prompt.draft, prompt.projectId)
            refreshOrphanDrafts()
            _messages.emit("Черновик восстановлен")
        }
    }

    fun discardDraftAndOpenOriginal() {
        val prompt = _draftRecoveryPrompt.value ?: return
        _draftRecoveryPrompt.value = null
        viewModelScope.launch {
            editorManager.openOriginalAndDiscardDraft(prompt.loadedFile, prompt.projectId)
            refreshOrphanDrafts()
        }
    }

    fun restoreOrphanDraft(draft: EditorDraftSnapshot) {
        viewModelScope.launch {
            when (val res = editorManager.restoreOrphanDraft(draft)) {
                is OpenEditorFileOutcome.Opened -> {
                    refreshOrphanDrafts()
                    _messages.emit("Восстановлен черновик ${res.tab.fileName}")
                }
                is OpenEditorFileOutcome.Failed -> _messages.emit(res.reason)
                else -> Unit
            }
        }
    }

    fun discardOrphanDraft(draft: EditorDraftSnapshot) {
        viewModelScope.launch {
            editorManager.draftRecoveryManager.deleteDraft(draft.filePath)
            refreshOrphanDrafts()
        }
    }

    fun selectTab(tabId: String) {
        editorManager.tabManager.activateTab(tabId)
    }

    fun requestCloseTab(tabId: String) {
        val tab = editorManager.tabManager.tabs.value.firstOrNull { it.tabId == tabId } ?: return
        if (tab.isDirty) {
            _closePrompt.value = EditorClosePrompt.SingleTab(tab)
        } else {
            editorManager.tabManager.forceCloseTab(tabId)
        }
    }

    fun requestCloseAllTabs() {
        val dirtyCount = editorManager.tabManager.dirtyTabs().size
        if (dirtyCount > 0) {
            _closePrompt.value = EditorClosePrompt.CloseAllTabs(dirtyCount)
        } else {
            editorManager.tabManager.closeAllTabs()
        }
    }

    fun confirmSaveAndClosePrompt() {
        val prompt = _closePrompt.value ?: return
        _closePrompt.value = null
        viewModelScope.launch {
            when (prompt) {
                is EditorClosePrompt.SingleTab -> {
                    when (val res = editorManager.saveTab(prompt.tab.tabId)) {
                        is EngineResult.Success -> {
                            editorManager.tabManager.forceCloseTab(prompt.tab.tabId)
                            _messages.emit("Файл ${prompt.tab.fileName} сохранён")
                        }
                        is EngineResult.Failure -> _messages.emit(res.reason)
                        is EngineResult.NotImplemented -> _messages.emit(res.detail)
                    }
                }
                is EditorClosePrompt.CloseAllTabs -> {
                    when (val res = editorManager.saveAllDirtyTabs()) {
                        is EngineResult.Success -> {
                            editorManager.tabManager.closeAllTabs()
                            _messages.emit("Сохранено файлов: ${res.value}")
                        }
                        is EngineResult.Failure -> _messages.emit(res.reason)
                        is EngineResult.NotImplemented -> _messages.emit(res.detail)
                    }
                }
            }
        }
    }

    fun confirmDiscardAndClosePrompt() {
        val prompt = _closePrompt.value ?: return
        _closePrompt.value = null
        viewModelScope.launch {
            when (prompt) {
                is EditorClosePrompt.SingleTab -> editorManager.discardTabChangesAndClose(prompt.tab.tabId)
                is EditorClosePrompt.CloseAllTabs -> editorManager.discardAllAndCloseAllTabs()
            }
            refreshOrphanDrafts()
        }
    }

    fun dismissClosePrompt() {
        _closePrompt.value = null
    }

    fun saveActiveTab() {
        val tab = uiState.value.activeTab ?: return
        viewModelScope.launch {
            when (val res = editorManager.saveTab(tab.tabId)) {
                is EngineResult.Success -> {
                    refreshOrphanDrafts()
                    _messages.emit("Сохранено: ${tab.fileName}")
                }
                is EngineResult.Failure -> _messages.emit(res.reason)
                is EngineResult.NotImplemented -> _messages.emit(res.detail)
            }
        }
    }

    fun saveAllTabs() {
        viewModelScope.launch {
            when (val res = editorManager.saveAllDirtyTabs()) {
                is EngineResult.Success -> {
                    refreshOrphanDrafts()
                    _messages.emit(
                        if (res.value > 0) "Сохранено файлов: ${res.value}" else "Нет несохранённых изменений",
                    )
                }
                is EngineResult.Failure -> _messages.emit(res.reason)
                is EngineResult.NotImplemented -> _messages.emit(res.detail)
            }
        }
    }

    fun selectLanguage(languageId: String) {
        val tab = uiState.value.activeTab ?: return
        editorManager.tabManager.setLanguageOverride(tab.tabId, languageId)
    }

    fun toggleSearchPanel(showReplace: Boolean = false) {
        _isSearchVisible.value = true
        _isReplaceVisible.value = showReplace
    }

    fun closeSearchPanel() {
        _isSearchVisible.value = false
        _isReplaceVisible.value = false
        editorManager.sessionManager.stopSearch()
    }

    fun toggleReplaceRow() {
        _isReplaceVisible.value = !_isReplaceVisible.value
    }

    fun updateSearch(
        query: String = uiState.value.searchState.query,
        replaceQuery: String = uiState.value.searchState.replaceQuery,
        matchCase: Boolean = uiState.value.searchState.matchCase,
        wholeWord: Boolean = uiState.value.searchState.wholeWord,
        useRegex: Boolean = uiState.value.searchState.useRegex,
    ) {
        editorManager.sessionManager.updateSearchOptions(
            query = query,
            replaceQuery = replaceQuery,
            matchCase = matchCase,
            wholeWord = wholeWord,
            useRegex = useRegex,
        )
    }

    fun findNext() = editorManager.sessionManager.findNext()
    fun findPrevious() = editorManager.sessionManager.findPrevious()
    fun replaceCurrent() = editorManager.sessionManager.replaceCurrent()
    fun replaceAll() = editorManager.sessionManager.replaceAll()

    fun undo() = editorManager.sessionManager.undo()
    fun redo() = editorManager.sessionManager.redo()
    fun jumpToLine(oneBasedLine: Int) = editorManager.sessionManager.jumpToLine(oneBasedLine)
    fun insertSymbol(symbol: String) = editorManager.sessionManager.insertQuickSymbol(symbol)
    fun restoreCursorVisible() = editorManager.sessionManager.restoreActiveCursorVisible()

    fun updateSettings(transform: (EditorSettings) -> EditorSettings) {
        viewModelScope.launch {
            editorManager.settingsRepository.update(transform)
        }
    }

    fun flushActiveDraftOnPause() {
        val tab = uiState.value.activeTab ?: return
        if (!tab.isDirty) return
        viewModelScope.launch {
            editorManager.flushDraftNow(tab.tabId)
        }
    }

    val sessionManager get() = editorManager.sessionManager

    class Factory(
        private val editorManager: CodeEditorManager,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CodeEditorViewModel(editorManager) as T
        }
    }
}
