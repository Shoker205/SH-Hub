package com.example.ui.shell

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.core.architecture.ModuleDescriptor
import com.example.core.architecture.ModuleId
import com.example.core.architecture.ModuleLayer
import com.example.core.architecture.ModuleRegistry
import com.example.platform.android.AndroidPlatformContract
import com.example.platform.android.DeviceEnvironmentSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class StHubShellUiState(
    val environment: DeviceEnvironmentSnapshot,
    val allModules: List<ModuleDescriptor>,
    val selectedLayer: ModuleLayer? = null,
    val expandedModuleIds: Set<ModuleId> = emptySet(),
    val registeredModuleIds: Set<ModuleId> = emptySet(),
) {
    val visibleModules: List<ModuleDescriptor>
        get() = if (selectedLayer == null) {
            allModules
        } else {
            allModules.filter { it.layer == selectedLayer }
        }
}

class StHubShellViewModel(
    platformLayer: AndroidPlatformContract,
    moduleRegistry: ModuleRegistry,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        StHubShellUiState(
            environment = platformLayer.getEnvironmentSnapshot(),
            allModules = moduleRegistry.descriptors,
            registeredModuleIds = moduleRegistry.registeredModuleIds(),
        ),
    )
    val uiState: StateFlow<StHubShellUiState> = _uiState.asStateFlow()

    fun selectLayerFilter(layer: ModuleLayer?) {
        _uiState.update { it.copy(selectedLayer = layer) }
    }

    fun toggleModuleExpanded(moduleId: ModuleId) {
        _uiState.update { state ->
            val updated = state.expandedModuleIds.toMutableSet()
            if (!updated.add(moduleId)) {
                updated.remove(moduleId)
            }
            state.copy(expandedModuleIds = updated)
        }
    }

    class Factory(
        private val platformLayer: AndroidPlatformContract,
        private val moduleRegistry: ModuleRegistry,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(StHubShellViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return StHubShellViewModel(platformLayer, moduleRegistry) as T
        }
    }
}
