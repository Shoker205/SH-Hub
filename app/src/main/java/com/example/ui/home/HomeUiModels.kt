package com.example.ui.home

import com.example.platform.android.DeviceEnvironmentSnapshot
import com.example.ui.components.StHubStatusTone

/**
 * Presentation model for device and ST Hub status panel on the Home screen.
 */
data class DeviceStatusSummary(
    val hubStateLabel: String,
    val activeProjectsCount: Int,
    val runningProcessesCount: Int,
    val runningServersCount: Int,
    val activeTunnelsCount: Int,
)

/**
 * Presentation model for resource monitoring cards prior to Stage 3+ Resource Monitor wiring.
 */
data class ResourceMetricUiModel(
    val id: String,
    val title: String,
    val usageFraction: Float?,
    val valueLabel: String,
    val statusLabel: String,
)

/**
 * Presentation model for a project item, ready to be mapped directly from ProjectCoreContract later.
 */
data class ProjectSummaryUiModel(
    val id: String,
    val name: String,
    val projectType: String,
    val storagePath: String,
    val statusLabel: String,
    val statusTone: StHubStatusTone,
)

data class HomeUiState(
    val environment: DeviceEnvironmentSnapshot,
    val deviceStatus: DeviceStatusSummary,
    val resourceMetrics: List<ResourceMetricUiModel>,
    val projects: List<ProjectSummaryUiModel> = emptyList(),
    val isFoundationBannerVisible: Boolean = true,
)
