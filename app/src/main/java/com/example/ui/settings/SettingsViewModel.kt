package com.example.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.core.architecture.ModuleDescriptor
import com.example.core.architecture.ModuleRegistry
import com.example.platform.android.AndroidPlatformContract
import com.example.platform.android.DeviceEnvironmentSnapshot
import com.example.ui.theme.StHubThemeController
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class SettingsDetailSheet {
    APP_INFO,
    NOTIFICATIONS,
    INTEGRATIONS,
    SECURITY,
}

data class SettingsUiState(
    val themeMode: ThemeMode,
    val compactBottomBar: Boolean = true,
    val environment: DeviceEnvironmentSnapshot,
    val modules: List<ModuleDescriptor>,
    val activeSheet: SettingsDetailSheet? = null,
    val showArchitectureDialog: Boolean = false,
)

class SettingsViewModel(
    private val themeController: StHubThemeController,
    platformLayer: AndroidPlatformContract,
    moduleRegistry: ModuleRegistry,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        SettingsUiState(
            themeMode = themeController.themeMode.value,
            compactBottomBar = themeController.compactBottomBar.value,
            environment = platformLayer.getEnvironmentSnapshot(),
            modules = moduleRegistry.descriptors,
        ),
    )
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        themeController.setThemeMode(mode)
        _uiState.update { it.copy(themeMode = mode) }
    }

    fun setCompactBottomBar(enabled: Boolean) {
        themeController.setCompactBottomBar(enabled)
        _uiState.update { it.copy(compactBottomBar = enabled) }
    }

    fun openDetailSheet(sheet: SettingsDetailSheet) {
        _uiState.update { it.copy(activeSheet = sheet) }
    }

    fun dismissDetailSheet() {
        _uiState.update { it.copy(activeSheet = null) }
    }

    fun openArchitectureDialog() {
        _uiState.update { it.copy(activeSheet = null, showArchitectureDialog = true) }
    }

    fun dismissArchitectureDialog() {
        _uiState.update { it.copy(showArchitectureDialog = false) }
    }

    class Factory(
        private val themeController: StHubThemeController,
        private val platformLayer: AndroidPlatformContract,
        private val moduleRegistry: ModuleRegistry,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(SettingsViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return SettingsViewModel(themeController, platformLayer, moduleRegistry) as T
        }
    }
}
