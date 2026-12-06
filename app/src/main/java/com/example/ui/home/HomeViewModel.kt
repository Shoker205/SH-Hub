package com.example.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.entity.ProjectEntity
import com.example.data.local.model.ProjectStatus
import com.example.data.repository.StHubDataAccess
import com.example.platform.android.AndroidPlatformContract
import com.example.ui.components.StHubStatusTone
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

class HomeViewModel(
    platformLayer: AndroidPlatformContract,
    dataAccess: StHubDataAccess,
) : ViewModel() {

    private val environment = platformLayer.getEnvironmentSnapshot()
    private val bannerVisible = MutableStateFlow(true)

    private val defaultResourceMetrics = listOf(
        ResourceMetricUiModel(
            id = "ram",
            title = "Оперативная память",
            usageFraction = null,
            valueLabel = "-- / --",
            statusLabel = "Resource Monitor (Этап 3+)",
        ),
        ResourceMetricUiModel(
            id = "storage",
            title = "Внутреннее хранилище",
            usageFraction = null,
            valueLabel = "-- / --",
            statusLabel = "File System & Monitor (Этап 3+)",
        ),
        ResourceMetricUiModel(
            id = "load",
            title = "Нагрузка устройства",
            usageFraction = null,
            valueLabel = "--",
            statusLabel = "Process & Resource Telemetry (Этап 3+)",
        ),
    )

    val uiState: StateFlow<HomeUiState> = combine(
        dataAccess.projects.observeActiveProjects(),
        dataAccess.execution.observeActiveProcesses(),
        dataAccess.execution.observeRunningServers(),
        dataAccess.execution.observeActiveTunnels(),
        bannerVisible,
    ) { projects, activeProcesses, runningServers, activeTunnels, isBannerVisible ->
        HomeUiState(
            environment = environment,
            deviceStatus = DeviceStatusSummary(
                hubStateLabel = "Готов",
                activeProjectsCount = projects.size,
                runningProcessesCount = activeProcesses.size,
                runningServersCount = runningServers.size,
                activeTunnelsCount = activeTunnels.size,
            ),
            resourceMetrics = defaultResourceMetrics,
            projects = projects.map { it.toSummaryUiModel() },
            isFoundationBannerVisible = isBannerVisible,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = HomeUiState(
            environment = environment,
            deviceStatus = DeviceStatusSummary(
                hubStateLabel = "Готов",
                activeProjectsCount = 0,
                runningProcessesCount = 0,
                runningServersCount = 0,
                activeTunnelsCount = 0,
            ),
            resourceMetrics = defaultResourceMetrics,
            projects = emptyList(),
        ),
    )

    fun dismissFoundationBanner() {
        bannerVisible.value = false
    }

    private fun ProjectEntity.toSummaryUiModel(): ProjectSummaryUiModel {
        val (statusText, tone) = when (status) {
            ProjectStatus.READY -> "Готов" to StHubStatusTone.ACTIVE
            ProjectStatus.RUNNING -> "Активен" to StHubStatusTone.ACCENT
            ProjectStatus.INITIALIZING -> "Подготовка" to StHubStatusTone.INFO
            ProjectStatus.ARCHIVED -> "Архив" to StHubStatusTone.NEUTRAL
            ProjectStatus.ERROR -> "Ошибка" to StHubStatusTone.WARNING
        }
        return ProjectSummaryUiModel(
            id = id,
            name = name,
            projectType = projectType,
            storagePath = workingCopyPath,
            statusLabel = statusText,
            statusTone = tone,
        )
    }

    class Factory(
        private val platformLayer: AndroidPlatformContract,
        private val dataAccess: StHubDataAccess,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(HomeViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return HomeViewModel(platformLayer, dataAccess) as T
        }
    }
}
