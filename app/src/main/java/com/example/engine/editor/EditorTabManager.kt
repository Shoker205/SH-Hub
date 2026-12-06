package com.example.engine.editor

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID

data class EditorTabState(
    val tabId: String,
    val fileName: String,
    val filePath: String,
    val isExternalUri: Boolean,
    val projectId: String?,
    val languageId: String,
    val isLanguageManualOverride: Boolean = false,
    val charsetName: String = StandardCharsets.UTF_8.name(),
    val content: String,
    val savedContentHash: String,
    val isDirty: Boolean,
    val cursorLine: Int = 0,
    val cursorColumn: Int = 0,
    val scrollX: Int = 0,
    val scrollY: Int = 0,
    val hasRecoveredDraft: Boolean = false,
    val isLargeFileWarning: Boolean = false,
)

/**
 * Manages open editor tabs, active tab switching, dirty state tracking,
 * cursor/scroll persistence across tabs, and close safety checks.
 */
class EditorTabManager {

    private val _tabs = MutableStateFlow<List<EditorTabState>>(emptyList())
    val tabs: StateFlow<List<EditorTabState>> = _tabs.asStateFlow()

    private val _activeTabId = MutableStateFlow<String?>(null)
    val activeTabId: StateFlow<String?> = _activeTabId.asStateFlow()

    fun activeTab(): EditorTabState? {
        val id = _activeTabId.value ?: return _tabs.value.firstOrNull()
        return _tabs.value.firstOrNull { it.tabId == id }
    }

    fun findByPath(filePath: String): EditorTabState? =
        _tabs.value.firstOrNull { it.filePath == filePath }

    fun openOrActivate(
        fileName: String,
        filePath: String,
        isExternalUri: Boolean,
        projectId: String?,
        languageId: String,
        charsetName: String,
        content: String,
        savedContent: String = content,
        cursorLine: Int = 0,
        cursorColumn: Int = 0,
        scrollX: Int = 0,
        scrollY: Int = 0,
        hasRecoveredDraft: Boolean = false,
        isLargeFileWarning: Boolean = false,
    ): EditorTabState {
        val existing = findByPath(filePath)
        if (existing != null) {
            _activeTabId.value = existing.tabId
            return existing
        }
        val savedHash = hashContent(savedContent)
        val dirty = hasRecoveredDraft || (hashContent(content) != savedHash)
        val created = EditorTabState(
            tabId = UUID.randomUUID().toString(),
            fileName = fileName,
            filePath = filePath,
            isExternalUri = isExternalUri,
            projectId = projectId,
            languageId = languageId,
            charsetName = charsetName,
            content = content,
            savedContentHash = savedHash,
            isDirty = dirty,
            cursorLine = cursorLine,
            cursorColumn = cursorColumn,
            scrollX = scrollX,
            scrollY = scrollY,
            hasRecoveredDraft = hasRecoveredDraft,
            isLargeFileWarning = isLargeFileWarning,
        )
        _tabs.value = _tabs.value + created
        _activeTabId.value = created.tabId
        return created
    }

    fun activateTab(tabId: String): EditorTabState? {
        val target = _tabs.value.firstOrNull { it.tabId == tabId } ?: return null
        _activeTabId.value = target.tabId
        return target
    }

    fun updateContent(tabId: String, newContent: String) {
        updateTab(tabId) { current ->
            if (current.content == newContent) {
                current
            } else {
                val dirty = hashContent(newContent) != current.savedContentHash
                current.copy(
                    content = newContent,
                    isDirty = dirty,
                )
            }
        }
    }

    fun updateCursorAndScroll(
        tabId: String,
        line: Int,
        column: Int,
        scrollX: Int? = null,
        scrollY: Int? = null,
    ) {
        updateTab(tabId) { current ->
            current.copy(
                cursorLine = maxOf(0, line),
                cursorColumn = maxOf(0, column),
                scrollX = scrollX ?: current.scrollX,
                scrollY = scrollY ?: current.scrollY,
            )
        }
    }

    fun setLanguageOverride(tabId: String, languageId: String) {
        updateTab(tabId) { current ->
            current.copy(
                languageId = languageId,
                isLanguageManualOverride = true,
            )
        }
    }

    fun markSaved(tabId: String, savedContent: String) {
        val hash = hashContent(savedContent)
        updateTab(tabId) { current ->
            current.copy(
                content = savedContent,
                savedContentHash = hash,
                isDirty = false,
                hasRecoveredDraft = false,
            )
        }
    }

    fun dirtyTabs(): List<EditorTabState> = _tabs.value.filter { it.isDirty }

    fun forceCloseTab(tabId: String) {
        val currentList = _tabs.value
        val idx = currentList.indexOfFirst { it.tabId == tabId }
        if (idx < 0) return
        val nextList = currentList.filterNot { it.tabId == tabId }
        _tabs.value = nextList
        if (_activeTabId.value == tabId) {
            _activeTabId.value = when {
                nextList.isEmpty() -> null
                idx < nextList.size -> nextList[idx].tabId
                else -> nextList.last().tabId
            }
        }
    }

    fun closeAllTabs() {
        _tabs.value = emptyList()
        _activeTabId.value = null
    }

    fun renameOpenPath(oldPath: String, newPath: String, newName: String) {
        _tabs.value = _tabs.value.map { tab ->
            if (tab.filePath == oldPath) {
                tab.copy(filePath = newPath, fileName = newName)
            } else {
                tab
            }
        }
    }

    private fun updateTab(tabId: String, transform: (EditorTabState) -> EditorTabState) {
        _tabs.value = _tabs.value.map { tab ->
            if (tab.tabId == tabId) transform(tab) else tab
        }
    }

    private fun hashContent(content: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(content.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
