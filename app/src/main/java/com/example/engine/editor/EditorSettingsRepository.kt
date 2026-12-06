package com.example.engine.editor

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private val Context.editorSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "sthub_editor_settings",
)

data class EditorSettings(
    val fontSizeSp: Float = DEFAULT_FONT_SIZE_SP,
    val wordWrap: Boolean = false,
    val tabSize: Int = DEFAULT_TAB_SIZE,
    val autoClosePairs: Boolean = true,
    val autoCompleteEnabled: Boolean = true,
    val highlightCurrentLine: Boolean = true,
    val lineNumbersEnabled: Boolean = true,
    val autoSaveEnabled: Boolean = true,
    val autoSaveDelayMs: Long = DEFAULT_AUTOSAVE_DELAY_MS,
    val showSymbolBar: Boolean = true,
) {
    companion object {
        const val MIN_FONT_SIZE_SP = 10f
        const val MAX_FONT_SIZE_SP = 24f
        const val DEFAULT_FONT_SIZE_SP = 14f
        const val DEFAULT_TAB_SIZE = 4
        const val DEFAULT_AUTOSAVE_DELAY_MS = 1800L
    }
}

/**
 * Persists user editor settings via Jetpack DataStore and exposes reactive [StateFlow].
 */
class EditorSettingsRepository(context: Context) {

    private val dataStore = context.applicationContext.editorSettingsDataStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _settings = MutableStateFlow(EditorSettings())
    val settings: StateFlow<EditorSettings> = _settings.asStateFlow()

    init {
        scope.launch {
            dataStore.data
                .map { prefs ->
                    EditorSettings(
                        fontSizeSp = (prefs[KEY_FONT_SIZE] ?: EditorSettings.DEFAULT_FONT_SIZE_SP)
                            .coerceIn(EditorSettings.MIN_FONT_SIZE_SP, EditorSettings.MAX_FONT_SIZE_SP),
                        wordWrap = prefs[KEY_WORD_WRAP] ?: false,
                        tabSize = (prefs[KEY_TAB_SIZE] ?: EditorSettings.DEFAULT_TAB_SIZE)
                            .coerceIn(2, 8),
                        autoClosePairs = prefs[KEY_AUTO_CLOSE_PAIRS] ?: true,
                        autoCompleteEnabled = prefs[KEY_AUTO_COMPLETE] ?: true,
                        highlightCurrentLine = prefs[KEY_HIGHLIGHT_CURRENT_LINE] ?: true,
                        lineNumbersEnabled = prefs[KEY_LINE_NUMBERS] ?: true,
                        autoSaveEnabled = prefs[KEY_AUTO_SAVE] ?: true,
                        autoSaveDelayMs = prefs[KEY_AUTO_SAVE_DELAY_MS]
                            ?: EditorSettings.DEFAULT_AUTOSAVE_DELAY_MS,
                        showSymbolBar = prefs[KEY_SHOW_SYMBOL_BAR] ?: true,
                    )
                }
                .collect { loaded ->
                    _settings.value = loaded
                }
        }
    }

    suspend fun update(transform: (EditorSettings) -> EditorSettings) {
        val next = transform(_settings.value).let { raw ->
            raw.copy(
                fontSizeSp = raw.fontSizeSp.coerceIn(
                    EditorSettings.MIN_FONT_SIZE_SP,
                    EditorSettings.MAX_FONT_SIZE_SP,
                ),
                tabSize = raw.tabSize.coerceIn(2, 8),
                autoSaveDelayMs = raw.autoSaveDelayMs.coerceIn(500L, 15_000L),
            )
        }
        _settings.value = next
        dataStore.edit { prefs ->
            prefs[KEY_FONT_SIZE] = next.fontSizeSp
            prefs[KEY_WORD_WRAP] = next.wordWrap
            prefs[KEY_TAB_SIZE] = next.tabSize
            prefs[KEY_AUTO_CLOSE_PAIRS] = next.autoClosePairs
            prefs[KEY_AUTO_COMPLETE] = next.autoCompleteEnabled
            prefs[KEY_HIGHLIGHT_CURRENT_LINE] = next.highlightCurrentLine
            prefs[KEY_LINE_NUMBERS] = next.lineNumbersEnabled
            prefs[KEY_AUTO_SAVE] = next.autoSaveEnabled
            prefs[KEY_AUTO_SAVE_DELAY_MS] = next.autoSaveDelayMs
            prefs[KEY_SHOW_SYMBOL_BAR] = next.showSymbolBar
        }
    }

    suspend fun setFontSize(sizeSp: Float) = update { it.copy(fontSizeSp = sizeSp) }
    suspend fun setWordWrap(enabled: Boolean) = update { it.copy(wordWrap = enabled) }
    suspend fun setTabSize(tabSize: Int) = update { it.copy(tabSize = tabSize) }
    suspend fun setAutoClosePairs(enabled: Boolean) = update { it.copy(autoClosePairs = enabled) }
    suspend fun setAutoCompleteEnabled(enabled: Boolean) = update { it.copy(autoCompleteEnabled = enabled) }
    suspend fun setHighlightCurrentLine(enabled: Boolean) = update { it.copy(highlightCurrentLine = enabled) }
    suspend fun setLineNumbersEnabled(enabled: Boolean) = update { it.copy(lineNumbersEnabled = enabled) }
    suspend fun setAutoSaveEnabled(enabled: Boolean) = update { it.copy(autoSaveEnabled = enabled) }
    suspend fun setShowSymbolBar(enabled: Boolean) = update { it.copy(showSymbolBar = enabled) }

    private companion object {
        val KEY_FONT_SIZE = floatPreferencesKey("font_size_sp")
        val KEY_WORD_WRAP = booleanPreferencesKey("word_wrap")
        val KEY_TAB_SIZE = intPreferencesKey("tab_size")
        val KEY_AUTO_CLOSE_PAIRS = booleanPreferencesKey("auto_close_pairs")
        val KEY_AUTO_COMPLETE = booleanPreferencesKey("auto_complete")
        val KEY_HIGHLIGHT_CURRENT_LINE = booleanPreferencesKey("highlight_current_line")
        val KEY_LINE_NUMBERS = booleanPreferencesKey("line_numbers")
        val KEY_AUTO_SAVE = booleanPreferencesKey("auto_save")
        val KEY_AUTO_SAVE_DELAY_MS = longPreferencesKey("auto_save_delay_ms")
        val KEY_SHOW_SYMBOL_BAR = booleanPreferencesKey("show_symbol_bar")
    }
}
