package com.example.engine.editor

import android.content.Context
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import com.example.R
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.event.PublishSearchResultEvent
import io.github.rosemoe.sora.event.ScrollEvent
import io.github.rosemoe.sora.event.SelectionChangeEvent
import io.github.rosemoe.sora.event.SubscriptionReceipt
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.EditorSearcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class EditorSearchState(
    val query: String = "",
    val replaceQuery: String = "",
    val matchCase: Boolean = false,
    val wholeWord: Boolean = false,
    val useRegex: Boolean = false,
    val currentMatchIndex: Int = -1,
    val totalMatches: Int = 0,
)

data class EditorRuntimeStats(
    val cursorLineOneBased: Int = 1,
    val cursorColumnOneBased: Int = 1,
    val lineCount: Int = 1,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
)

/**
 * Manages the active Sora [CodeEditor] instance: binds tab buffers, restores cursor and scroll
 * position across tab switches and IME changes, drives undo/redo, search/replace, and symbol input.
 */
class EditorSessionManager(
    context: Context,
    private val tabManager: EditorTabManager,
    private val languageRegistry: LanguageRegistry,
    private val syntaxHighlightManager: SyntaxHighlightManager,
) {
    private val appContext = context.applicationContext
    private var attachedEditor: CodeEditor? = null
    private var boundTabId: String? = null
    private var boundLanguageId: String? = null
    private var boundAutoComplete: Boolean? = null
    private var boundTabSize: Int? = null
    private var isDarkApplied: Boolean? = null
    private var isProgrammaticTextChange = false

    private var onTabContentEdited: ((String) -> Unit)? = null
    private val receipts = mutableListOf<SubscriptionReceipt<*>>()

    private val _searchState = MutableStateFlow(EditorSearchState())
    val searchState: StateFlow<EditorSearchState> = _searchState.asStateFlow()

    private val _runtimeStats = MutableStateFlow(EditorRuntimeStats())
    val runtimeStats: StateFlow<EditorRuntimeStats> = _runtimeStats.asStateFlow()

    private val codeTypeface: Typeface by lazy {
        runCatching { ResourcesCompat.getFont(appContext, R.font.jetbrains_mono) }
            .getOrNull() ?: Typeface.MONOSPACE
    }

    fun setOnContentEditedListener(listener: (String) -> Unit) {
        onTabContentEdited = listener
    }

    fun attachEditor(editor: CodeEditor, settings: EditorSettings, isDarkTheme: Boolean) {
        if (attachedEditor === editor) {
            applyVisualSettings(settings, isDarkTheme)
            return
        }
        detachEditor()
        attachedEditor = editor
        boundTabId = null
        boundLanguageId = null
        isDarkApplied = null

        editor.typefaceText = codeTypeface
        editor.typefaceLineNumber = codeTypeface
        editor.isScalable = true
        editor.props.stickyScroll = false
        editor.props.overScrollEnabled = false

        applyVisualSettings(settings, isDarkTheme)

        receipts += editor.subscribeEvent(ContentChangeEvent::class.java) { _, _ ->
            if (isProgrammaticTextChange) return@subscribeEvent
            val tabId = boundTabId ?: return@subscribeEvent
            val currentText = editor.text.toString()
            tabManager.updateContent(tabId, currentText)
            refreshRuntimeStats(editor)
            onTabContentEdited?.invoke(tabId)
        }

        receipts += editor.subscribeEvent(SelectionChangeEvent::class.java) { _, _ ->
            if (isProgrammaticTextChange) return@subscribeEvent
            val tabId = boundTabId ?: return@subscribeEvent
            val cursor = editor.cursor
            tabManager.updateCursorAndScroll(
                tabId = tabId,
                line = cursor.leftLine,
                column = cursor.leftColumn,
                scrollX = editor.offsetX,
                scrollY = editor.offsetY,
            )
            refreshRuntimeStats(editor)
        }

        receipts += editor.subscribeEvent(ScrollEvent::class.java) { event, _ ->
            if (isProgrammaticTextChange) return@subscribeEvent
            val tabId = boundTabId ?: return@subscribeEvent
            val cursor = editor.cursor
            tabManager.updateCursorAndScroll(
                tabId = tabId,
                line = cursor.leftLine,
                column = cursor.leftColumn,
                scrollX = event.endX,
                scrollY = event.endY,
            )
        }

        receipts += editor.subscribeEvent(PublishSearchResultEvent::class.java) { _, _ ->
            val searcher = editor.searcher
            _searchState.value = _searchState.value.copy(
                currentMatchIndex = searcher.currentMatchedPositionIndex,
                totalMatches = searcher.matchedPositionCount,
            )
        }
    }

    fun bindTab(tab: EditorTabState?, settings: EditorSettings, isDarkTheme: Boolean) {
        val editor = attachedEditor ?: return
        applyVisualSettings(settings, isDarkTheme)

        if (tab == null) {
            boundTabId = null
            boundLanguageId = null
            isProgrammaticTextChange = true
            try {
                editor.setText("")
            } finally {
                isProgrammaticTextChange = false
            }
            _runtimeStats.value = EditorRuntimeStats()
            return
        }

        val needsNewBuffer = boundTabId != tab.tabId
        val needsLanguageUpdate = boundLanguageId != tab.languageId ||
            boundAutoComplete != settings.autoCompleteEnabled ||
            boundTabSize != settings.tabSize

        if (needsNewBuffer) {
            saveCurrentScrollAndCursorToTab()
            boundTabId = tab.tabId
            isProgrammaticTextChange = true
            try {
                editor.setText(tab.content)
            } finally {
                isProgrammaticTextChange = false
            }
        }

        if (needsNewBuffer || needsLanguageUpdate) {
            val descriptor = languageRegistry.findById(tab.languageId)
            syntaxHighlightManager.applyLanguage(editor, descriptor, settings)
            boundLanguageId = descriptor.id
            boundAutoComplete = settings.autoCompleteEnabled
            boundTabSize = settings.tabSize
        }

        if (needsNewBuffer) {
            val targetLine = tab.cursorLine
            val targetCol = tab.cursorColumn
            val targetScrollX = tab.scrollX
            val targetScrollY = tab.scrollY
            editor.post {
                if (attachedEditor !== editor || boundTabId != tab.tabId) return@post
                restoreCursorAndScroll(editor, targetLine, targetCol, targetScrollX, targetScrollY)
                refreshRuntimeStats(editor)
            }
            if (_searchState.value.query.isNotEmpty()) {
                runSearch(_searchState.value.query)
            }
        } else {
            refreshRuntimeStats(editor)
        }
    }

    fun applyVisualSettings(settings: EditorSettings, isDarkTheme: Boolean) {
        val editor = attachedEditor ?: return
        if (isDarkApplied != isDarkTheme) {
            syntaxHighlightManager.applyTheme(editor, isDarkTheme)
            isDarkApplied = isDarkTheme
        }
        editor.setTextSize(settings.fontSizeSp)
        editor.isWordwrap = settings.wordWrap
        editor.tabWidth = settings.tabSize
        editor.isLineNumberEnabled = settings.lineNumbersEnabled
        editor.isHighlightCurrentLine = settings.highlightCurrentLine
        editor.props.symbolPairAutoCompletion = settings.autoClosePairs
        editor.editorLanguage.let { lang ->
            if (lang is io.github.rosemoe.sora.langs.textmate.TextMateLanguage) {
                lang.tabSize = settings.tabSize
                lang.isAutoCompleteEnabled = settings.autoCompleteEnabled
            }
        }
    }

    fun undo() {
        val editor = attachedEditor ?: return
        if (editor.canUndo()) {
            editor.undo()
            refreshRuntimeStats(editor)
        }
    }

    fun redo() {
        val editor = attachedEditor ?: return
        if (editor.canRedo()) {
            editor.redo()
            refreshRuntimeStats(editor)
        }
    }

    fun jumpToLine(oneBasedLine: Int): Boolean {
        val editor = attachedEditor ?: return false
        val totalLines = editor.text.lineCount.coerceAtLeast(1)
        val zeroBased = (oneBasedLine - 1).coerceIn(0, totalLines - 1)
        editor.jumpToLine(zeroBased)
        editor.ensureSelectionVisible()
        editor.requestFocus()
        refreshRuntimeStats(editor)
        return true
    }

    fun insertQuickSymbol(symbol: String) {
        val editor = attachedEditor ?: return
        if (symbol.isEmpty()) return
        editor.requestFocus()
        if (symbol == "TAB") {
            val spaces = " ".repeat(editor.tabWidth.coerceIn(2, 8))
            editor.commitText(spaces)
        } else {
            editor.commitText(symbol)
        }
        editor.ensureSelectionVisible()
        refreshRuntimeStats(editor)
    }

    fun restoreActiveCursorVisible() {
        val editor = attachedEditor ?: return
        editor.post {
            if (attachedEditor === editor) {
                editor.ensureSelectionVisible()
            }
        }
    }

    fun updateSearchOptions(
        query: String = _searchState.value.query,
        replaceQuery: String = _searchState.value.replaceQuery,
        matchCase: Boolean = _searchState.value.matchCase,
        wholeWord: Boolean = _searchState.value.wholeWord,
        useRegex: Boolean = _searchState.value.useRegex,
    ) {
        _searchState.value = _searchState.value.copy(
            query = query,
            replaceQuery = replaceQuery,
            matchCase = matchCase,
            wholeWord = wholeWord,
            useRegex = useRegex,
        )
        runSearch(query)
    }

    fun findNext(): Boolean {
        val editor = attachedEditor ?: return false
        val moved = runCatching { editor.searcher.gotoNext() }.getOrDefault(false)
        _searchState.value = _searchState.value.copy(
            currentMatchIndex = editor.searcher.currentMatchedPositionIndex,
            totalMatches = editor.searcher.matchedPositionCount,
        )
        return moved
    }

    fun findPrevious(): Boolean {
        val editor = attachedEditor ?: return false
        val moved = runCatching { editor.searcher.gotoPrevious() }.getOrDefault(false)
        _searchState.value = _searchState.value.copy(
            currentMatchIndex = editor.searcher.currentMatchedPositionIndex,
            totalMatches = editor.searcher.matchedPositionCount,
        )
        return moved
    }

    fun replaceCurrent() {
        val editor = attachedEditor ?: return
        if (!_searchState.value.query.isNotEmpty()) return
        runCatching {
            if (!editor.searcher.isMatchedPositionSelected) {
                editor.searcher.gotoNext()
            }
            editor.searcher.replaceCurrentMatch(_searchState.value.replaceQuery)
        }
    }

    fun replaceAll() {
        val editor = attachedEditor ?: return
        if (_searchState.value.query.isEmpty()) return
        runCatching {
            editor.searcher.replaceAll(_searchState.value.replaceQuery)
        }
    }

    fun stopSearch() {
        attachedEditor?.let { editor ->
            runCatching { editor.searcher.stopSearch() }
        }
        _searchState.value = EditorSearchState()
    }

    fun detachEditor() {
        saveCurrentScrollAndCursorToTab()
        receipts.forEach { runCatching { it.unsubscribe() } }
        receipts.clear()
        attachedEditor?.let { editor ->
            runCatching { editor.searcher.stopSearch() }
            runCatching { editor.release() }
        }
        attachedEditor = null
        boundTabId = null
        boundLanguageId = null
        isDarkApplied = null
    }

    private fun runSearch(query: String) {
        val editor = attachedEditor ?: return
        if (query.isEmpty()) {
            runCatching { editor.searcher.stopSearch() }
            _searchState.value = _searchState.value.copy(
                currentMatchIndex = -1,
                totalMatches = 0,
            )
            return
        }
        val state = _searchState.value
        val type = when {
            state.useRegex -> EditorSearcher.SearchOptions.TYPE_REGULAR_EXPRESSION
            state.wholeWord -> EditorSearcher.SearchOptions.TYPE_WHOLE_WORD
            else -> EditorSearcher.SearchOptions.TYPE_NORMAL
        }
        runCatching {
            editor.searcher.search(
                query,
                EditorSearcher.SearchOptions(type, !state.matchCase),
            )
        }
    }

    private fun saveCurrentScrollAndCursorToTab() {
        val editor = attachedEditor ?: return
        val tabId = boundTabId ?: return
        val cursor = editor.cursor
        tabManager.updateCursorAndScroll(
            tabId = tabId,
            line = cursor.leftLine,
            column = cursor.leftColumn,
            scrollX = editor.offsetX,
            scrollY = editor.offsetY,
        )
    }

    private fun restoreCursorAndScroll(
        editor: CodeEditor,
        targetLine: Int,
        targetCol: Int,
        targetScrollX: Int,
        targetScrollY: Int,
    ) {
        val text = editor.text
        val safeLine = targetLine.coerceIn(0, (text.lineCount - 1).coerceAtLeast(0))
        val lineLen = text.getColumnCount(safeLine)
        val safeCol = targetCol.coerceIn(0, lineLen.coerceAtLeast(0))
        isProgrammaticTextChange = true
        try {
            editor.setSelection(safeLine, safeCol, false)
            if (targetScrollX > 0 || targetScrollY > 0) {
                val maxX = editor.scrollMaxX.coerceAtLeast(0)
                val maxY = editor.scrollMaxY.coerceAtLeast(0)
                val clampedX = targetScrollX.coerceIn(0, maxX)
                val clampedY = targetScrollY.coerceIn(0, maxY)
                editor.scroller.forceFinished(true)
                editor.scroller.startScroll(
                    editor.offsetX,
                    editor.offsetY,
                    clampedX - editor.offsetX,
                    clampedY - editor.offsetY,
                    0,
                )
                editor.scroller.abortAnimation()
                editor.invalidate()
            } else {
                editor.ensureSelectionVisible()
            }
        } finally {
            isProgrammaticTextChange = false
        }
    }

    private fun refreshRuntimeStats(editor: CodeEditor) {
        val cursor = editor.cursor
        _runtimeStats.value = EditorRuntimeStats(
            cursorLineOneBased = cursor.leftLine + 1,
            cursorColumnOneBased = cursor.leftColumn + 1,
            lineCount = editor.text.lineCount.coerceAtLeast(1),
            canUndo = editor.canUndo(),
            canRedo = editor.canRedo(),
        )
    }
}
