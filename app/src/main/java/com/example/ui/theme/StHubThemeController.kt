package com.example.ui.theme

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * In-memory appearance controller allowing instant OLED Black / Light / System switching
 * and compact bottom bar toggling without restarting the Activity.
 */
class StHubThemeController(
    initialMode: ThemeMode = ThemeMode.OLED_BLACK,
    initialCompactBottomBar: Boolean = true,
) {
    private val _themeMode = MutableStateFlow(initialMode)
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _compactBottomBar = MutableStateFlow(initialCompactBottomBar)
    val compactBottomBar: StateFlow<Boolean> = _compactBottomBar.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
    }

    fun setCompactBottomBar(compact: Boolean) {
        _compactBottomBar.value = compact
    }
}
