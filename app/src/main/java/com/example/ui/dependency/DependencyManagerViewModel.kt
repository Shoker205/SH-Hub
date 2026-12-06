package com.example.ui.dependency

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.architecture.EngineResult
import com.example.data.local.entity.ProjectEntity
import com.example.engine.dependency.DependencyAnalysisReport
import com.example.engine.dependency.DependencyCacheStats
import com.example.engine.dependency.DependencyItem
import com.example.engine.dependency.DependencyManager
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DependencyUiState(
    val isLoading: Boolean = false,
    val installedPackages: List<DependencyItem> = emptyList(),
    val analysisReport: DependencyAnalysisReport? = null,
    val cacheStats: DependencyCacheStats? = null,
    val searchQuery: String = "",
)

class DependencyManagerViewModel(
    private val dependencyManager: DependencyManager,
) : ViewModel() {

    private val _project = MutableStateFlow<ProjectEntity?>(null)
    val project: StateFlow<ProjectEntity?> = _project.asStateFlow()

    private val _uiState = MutableStateFlow(DependencyUiState())
    val uiState: StateFlow<DependencyUiState> = _uiState.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    fun openProject(project: ProjectEntity) {
        _project.value = project
        refresh()
    }

    fun refresh() {
        val proj = _project.value ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val installed = dependencyManager.getInstalledPackages(proj)
            val analysis = dependencyManager.analyzeProject(proj)
            val stats = dependencyManager.cacheManager.getCacheStats()
            _uiState.update {
                it.copy(
                    isLoading = false,
                    installedPackages = installed,
                    analysisReport = analysis,
                    cacheStats = stats,
                )
            }
        }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun installPackage(packageName: String) {
        val proj = _project.value ?: return
        if (packageName.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            when (val res = dependencyManager.installPackage(proj, packageName.trim())) {
                is EngineResult.Success -> {
                    _messages.tryEmit("Пакет $packageName установлен")
                    refresh()
                }
                is EngineResult.Failure -> {
                    _messages.tryEmit(res.reason)
                    _uiState.update { it.copy(isLoading = false) }
                }
                is EngineResult.NotImplemented -> {
                    _messages.tryEmit(res.detail)
                    _uiState.update { it.copy(isLoading = false) }
                }
            }
        }
    }

    fun uninstallPackage(packageName: String) {
        val proj = _project.value ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            when (val res = dependencyManager.uninstallPackage(proj, packageName)) {
                is EngineResult.Success -> {
                    _messages.tryEmit("Пакет $packageName удален")
                    refresh()
                }
                is EngineResult.Failure -> {
                    _messages.tryEmit(res.reason)
                    _uiState.update { it.copy(isLoading = false) }
                }
                is EngineResult.NotImplemented -> {
                    _messages.tryEmit(res.detail)
                    _uiState.update { it.copy(isLoading = false) }
                }
            }
        }
    }

    fun installAllDeclared() {
        val proj = _project.value ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            when (val res = dependencyManager.installAllDeclared(proj)) {
                is EngineResult.Success -> {
                    _messages.tryEmit("Все зависимости успешно установлены")
                    refresh()
                }
                is EngineResult.Failure -> {
                    _messages.tryEmit(res.reason)
                    _uiState.update { it.copy(isLoading = false) }
                }
                is EngineResult.NotImplemented -> {
                    _messages.tryEmit(res.detail)
                    _uiState.update { it.copy(isLoading = false) }
                }
            }
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            val cleared = dependencyManager.cacheManager.clearCache()
            _messages.tryEmit("Кэш очищен (удалено ${cleared / (1024 * 1024)} МБ)")
            val stats = dependencyManager.cacheManager.getCacheStats()
            _uiState.update { it.copy(cacheStats = stats) }
        }
    }

    class Factory(
        private val dependencyManager: DependencyManager,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(DependencyManagerViewModel::class.java)) {
                "Unknown ViewModel: ${modelClass.name}"
            }
            return DependencyManagerViewModel(dependencyManager) as T
        }
    }
}
