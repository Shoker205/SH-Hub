package com.example.ui.runtime

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.architecture.EngineResult
import com.example.data.local.entity.ProjectEntity
import com.example.data.local.entity.RuntimeEnvironmentEntity
import com.example.data.local.model.RuntimeType
import com.example.data.repository.RuntimeRepository
import com.example.engine.runtime.InstalledRuntimeRecord
import com.example.engine.runtime.RuntimeCompatibilityReport
import com.example.engine.runtime.RuntimeDownloadSettings
import com.example.engine.runtime.RuntimeInstallProgress
import com.example.engine.runtime.RuntimeManager
import com.example.engine.runtime.RuntimePackage
import com.example.engine.runtime.RuntimeRemovalImpact
import com.example.engine.runtime.RuntimeValidationReport
import com.example.engine.runtime.WebPreviewServerState
import com.example.platform.android.AndroidPlatformContract
import com.example.platform.android.DeviceEnvironmentSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

enum class RuntimeManagerTab {
    INSTALLED,
    STORE,
    POLICIES,
}

data class InstallConfirmationPrompt(
    val pkg: RuntimePackage,
    val compatibility: RuntimeCompatibilityReport,
    val mobileNetworkWarning: String?,
)

data class RuntimeManagerUiState(
    val activeTab: RuntimeManagerTab = RuntimeManagerTab.INSTALLED,
    val selectedTypeFilter: RuntimeType? = null,
    val deviceSnapshot: DeviceEnvironmentSnapshot,
    val installedRuntimes: List<InstalledRuntimeRecord> = emptyList(),
    val catalogPackages: List<RuntimePackage> = emptyList(),
    val installProgress: Map<String, RuntimeInstallProgress> = emptyMap(),
    val downloadSettings: RuntimeDownloadSettings = RuntimeDownloadSettings(),
    val isRefreshingCatalog: Boolean = false,
    val validationReports: Map<String, RuntimeValidationReport> = emptyMap(),
)

@OptIn(ExperimentalCoroutinesApi::class)
class RuntimeManagerViewModel(
    private val runtimeManager: RuntimeManager,
    private val runtimeRepository: RuntimeRepository,
    platformLayer: AndroidPlatformContract,
) : ViewModel() {

    private val activeTab = MutableStateFlow(RuntimeManagerTab.INSTALLED)
    private val selectedTypeFilter = MutableStateFlow<RuntimeType?>(null)
    private val deviceSnapshot = platformLayer.getEnvironmentSnapshot()

    private val _pendingInstallPrompt = MutableStateFlow<InstallConfirmationPrompt?>(null)
    val pendingInstallPrompt: StateFlow<InstallConfirmationPrompt?> = _pendingInstallPrompt.asStateFlow()

    private val _selectedValidationReport = MutableStateFlow<RuntimeValidationReport?>(null)
    val selectedValidationReport: StateFlow<RuntimeValidationReport?> = _selectedValidationReport.asStateFlow()

    private val _pendingRemovalPrompt = MutableStateFlow<RuntimeRemovalImpact?>(null)
    val pendingRemovalPrompt: StateFlow<RuntimeRemovalImpact?> = _pendingRemovalPrompt.asStateFlow()

    private val _envEditorRuntimeId = MutableStateFlow<String?>(null)
    val envEditorRuntimeId: StateFlow<String?> = _envEditorRuntimeId.asStateFlow()

    val envEditorEntries: StateFlow<List<RuntimeEnvironmentEntity>> = _envEditorRuntimeId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else runtimeRepository.observeRuntimeEnvironment(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    private val _webPreviewProject = MutableStateFlow<ProjectEntity?>(null)
    val webPreviewProject: StateFlow<ProjectEntity?> = _webPreviewProject.asStateFlow()

    val webServerState: StateFlow<WebPreviewServerState> = runtimeManager.webPreviewServer.state

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val installJobs = linkedMapOf<String, Job>()

    private val tabAndFilterFlow = combine(activeTab, selectedTypeFilter) { tab, filter -> tab to filter }
    private val installAndCatalogFlow = combine(
        runtimeManager.installedRuntimes,
        runtimeManager.catalogPackages,
        runtimeManager.installProgress,
        runtimeManager.isRefreshingCatalog,
    ) { installed, catalog, progress, refreshing ->
        Quad(installed, catalog, progress, refreshing)
    }

    val uiState: StateFlow<RuntimeManagerUiState> = combine(
        tabAndFilterFlow,
        installAndCatalogFlow,
        runtimeManager.downloadSettings,
        runtimeManager.validationReports,
    ) { tabFilter, data, settings, reports ->
        val filter = tabFilter.second
        RuntimeManagerUiState(
            activeTab = tabFilter.first,
            selectedTypeFilter = filter,
            deviceSnapshot = deviceSnapshot,
            installedRuntimes = if (filter == null) {
                data.first
            } else {
                data.first.filter { it.entity.runtimeType == filter }
            },
            catalogPackages = if (filter == null) {
                data.second
            } else {
                data.second.filter { it.runtimeType == filter }
            },
            installProgress = data.third,
            downloadSettings = settings,
            isRefreshingCatalog = data.fourth,
            validationReports = reports,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = RuntimeManagerUiState(deviceSnapshot = deviceSnapshot),
    )

    fun selectTab(tab: RuntimeManagerTab) {
        activeTab.value = tab
    }

    fun selectTypeFilter(type: RuntimeType?) {
        selectedTypeFilter.value = type
    }

    fun refreshCatalog() {
        viewModelScope.launch {
            runtimeManager.store.refreshCatalogFromRemote().fold(
                onSuccess = { _messages.tryEmit("Каталог Runtime синхронизирован") },
                onFailure = { err -> _messages.tryEmit(err.message ?: "Не удалось обновить индекс") },
            )
        }
    }

    fun requestInstallPackage(pkg: RuntimePackage) {
        val compat = runtimeManager.store.inspectCompatibility(pkg)
        val mobileWarning = runtimeManager.store.checkMobileNetworkWarning(pkg)
        _pendingInstallPrompt.value = InstallConfirmationPrompt(
            pkg = pkg,
            compatibility = compat,
            mobileNetworkWarning = mobileWarning,
        )
    }

    fun dismissInstallPrompt() {
        _pendingInstallPrompt.value = null
    }

    fun confirmInstallPackage(pkg: RuntimePackage, allowCellularOverride: Boolean = false) {
        _pendingInstallPrompt.value = null
        installJobs[pkg.id]?.cancel()
        installJobs[pkg.id] = viewModelScope.launch {
            try {
                runtimeManager.store.installPackage(
                    pkg = pkg,
                    userConfirmed = true,
                    allowCellularOverride = allowCellularOverride,
                ).fold(
                    onSuccess = { outcome ->
                        _selectedValidationReport.value = outcome.validation
                        _messages.tryEmit("Установлен ${outcome.manifest.displayName}")
                    },
                    onFailure = { err ->
                        _messages.tryEmit(err.message ?: "Ошибка установки ${pkg.displayName}")
                    },
                )
            } catch (_: CancellationException) {
                _messages.tryEmit("Установка ${pkg.displayName} отменена")
            } finally {
                installJobs.remove(pkg.id)
            }
        }
    }

    fun cancelInstall(packageId: String) {
        installJobs[packageId]?.cancel()
        installJobs.remove(packageId)
        runtimeManager.store.clearProgress(packageId)
    }

    fun verifyRuntime(runtimeId: String) {
        viewModelScope.launch {
            when (val res = runtimeManager.validateAndPersist(runtimeId)) {
                is EngineResult.Success -> _selectedValidationReport.value = res.value
                is EngineResult.Failure -> _messages.tryEmit(res.reason)
                is EngineResult.NotImplemented -> _messages.tryEmit(res.detail)
            }
        }
    }

    fun openValidationReport(report: RuntimeValidationReport) {
        _selectedValidationReport.value = report
    }

    fun dismissValidationReport() {
        _selectedValidationReport.value = null
    }

    fun setDefaultRuntime(type: RuntimeType, runtimeId: String) {
        viewModelScope.launch {
            runtimeManager.setDefaultRuntimeForType(type, runtimeId)
            _messages.tryEmit("Версия по умолчанию для ${type.name} обновлена")
        }
    }

    fun requestRemoveRuntime(runtimeId: String) {
        viewModelScope.launch {
            val impact = runtimeManager.remover.inspectRemovalImpact(runtimeId) ?: return@launch
            if (impact.isProtectedBuiltIn) {
                _messages.tryEmit("Встроенный/системный Runtime нельзя удалить")
                return@launch
            }
            if (impact.requiresConfirmation) {
                _pendingRemovalPrompt.value = impact
            } else {
                confirmRemoveRuntime(runtimeId, force = false)
            }
        }
    }

    fun dismissRemovalPrompt() {
        _pendingRemovalPrompt.value = null
    }

    fun confirmRemoveRuntime(runtimeId: String, force: Boolean) {
        _pendingRemovalPrompt.value = null
        viewModelScope.launch {
            when (val res = runtimeManager.remover.removeRuntime(runtimeId, force = force)) {
                is EngineResult.Success -> _messages.tryEmit("Runtime удалён")
                is EngineResult.Failure -> _messages.tryEmit(res.reason)
                is EngineResult.NotImplemented -> _messages.tryEmit(res.detail)
            }
        }
    }

    fun openEnvironmentEditor(runtimeId: String) {
        _envEditorRuntimeId.value = runtimeId
    }

    fun dismissEnvironmentEditor() {
        _envEditorRuntimeId.value = null
    }

    fun saveEnvironmentVar(runtimeId: String, key: String, value: String) {
        viewModelScope.launch {
            when (val res = runtimeManager.environmentManager.saveCustomEnvironmentEntry(runtimeId, key, value)) {
                is EngineResult.Success -> _messages.tryEmit("Переменная $key сохранена")
                is EngineResult.Failure -> _messages.tryEmit(res.reason)
                is EngineResult.NotImplemented -> _messages.tryEmit(res.detail)
            }
        }
    }

    fun removeEnvironmentVar(runtimeId: String, key: String) {
        viewModelScope.launch {
            runtimeManager.environmentManager.removeCustomEnvironmentEntry(runtimeId, key)
        }
    }

    fun setBlockLargeMobileDownloads(enabled: Boolean) {
        viewModelScope.launch {
            runtimeManager.settingsStore.setBlockLargeMobileDownloads(enabled)
        }
    }

    fun setWifiAutoInstallIfPermitted(enabled: Boolean) {
        viewModelScope.launch {
            runtimeManager.settingsStore.setWifiAutoInstallIfPermitted(enabled)
        }
    }

    fun openWebPreview(project: ProjectEntity) {
        _webPreviewProject.value = project
        startWebPreviewServer(project)
    }

    fun startWebPreviewServer(project: ProjectEntity? = _webPreviewProject.value) {
        val target = project ?: return
        runtimeManager.webPreviewServer.start(File(target.workingCopyPath)).onFailure { err ->
            _messages.tryEmit(err.message ?: "Ошибка запуска Web-сервера")
        }
    }

    fun stopWebPreviewServer() {
        runtimeManager.webPreviewServer.stop()
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    class Factory(
        private val runtimeManager: RuntimeManager,
        private val runtimeRepository: RuntimeRepository,
        private val platformLayer: AndroidPlatformContract,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(RuntimeManagerViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return RuntimeManagerViewModel(runtimeManager, runtimeRepository, platformLayer) as T
        }
    }
}
