package com.example.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.components.StHubBadge
import com.example.ui.components.StHubButton
import com.example.ui.components.StHubButtonVariant
import com.example.ui.components.StHubCard
import com.example.ui.components.StHubIconButton
import com.example.ui.components.StHubInAppBanner
import com.example.ui.components.StHubMetricCard
import com.example.ui.components.StHubProgressBar
import com.example.ui.components.StHubSectionHeader
import com.example.ui.components.StHubStatusIndicator
import com.example.ui.components.StHubStatusTone
import com.example.ui.components.StHubSurfaceTier
import com.example.ui.theme.StHubTheme

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onOpenProjects: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val spacing = StHubTheme.spacing

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .testTag("screen_home"),
            contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.lg),
        ) {
            item(key = "home_header") {
                HomeHeader(
                    abiBadge = uiState.environment.abiInfo.primaryAbi,
                    apiBadge = "API ${uiState.environment.sdkInt}",
                )
            }

            if (uiState.isFoundationBannerVisible) {
                item(key = "home_banner") {
                    StHubInAppBanner(
                        title = stringResource(R.string.stage_badge),
                        message = stringResource(R.string.home_subtitle),
                        onDismiss = viewModel::dismissFoundationBanner,
                    )
                }
            }

            item(key = "device_status_panel") {
                DeviceStatusPanel(status = uiState.deviceStatus)
            }

            item(key = "resource_monitor_panel") {
                ResourceMonitoringPanel(metrics = uiState.resourceMetrics)
            }

            item(key = "projects_section_header") {
                StHubSectionHeader(
                    title = stringResource(R.string.home_section_projects),
                    icon = Icons.Outlined.Folder,
                    trailingActionText = stringResource(R.string.home_projects_open_all),
                    onTrailingActionClick = onOpenProjects,
                )
            }

            if (uiState.projects.isEmpty()) {
                item(key = "projects_empty_state") {
                    ProjectsEmptyStateCard(onOpenProjects = onOpenProjects)
                }
            } else {
                items(
                    items = uiState.projects,
                    key = { it.id },
                ) { project ->
                    ProjectSummaryCard(
                        project = project,
                        onOpen = onOpenProjects,
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeHeader(
    abiBadge: String,
    apiBadge: String,
) {
    val colors = StHubTheme.colors
    val emblemCd = stringResource(R.string.cd_hub_emblem)

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Canvas(
                modifier = Modifier
                    .size(34.dp)
                    .semantics { contentDescription = emblemCd },
            ) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val r = size.minDimension * 0.4f
                val hexPath = Path().apply {
                    for (i in 0 until 6) {
                        val angle = Math.toRadians((60 * i - 30).toDouble())
                        val x = cx + (r * kotlin.math.cos(angle)).toFloat()
                        val y = cy + (r * kotlin.math.sin(angle)).toFloat()
                        if (i == 0) moveTo(x, y) else lineTo(x, y)
                    }
                    close()
                }
                drawPath(
                    path = hexPath,
                    color = colors.textPrimary,
                    style = Stroke(width = 2.5f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
                drawCircle(
                    color = colors.accent,
                    radius = size.minDimension * 0.11f,
                    center = Offset(cx, cy),
                )
            }

            Column {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.textPrimary,
                )
                Text(
                    text = stringResource(R.string.app_full_name),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StHubBadge(label = abiBadge, tone = StHubStatusTone.NEUTRAL)
            StHubBadge(label = apiBadge, tone = StHubStatusTone.ACCENT)
        }
    }
}

@Composable
private fun DeviceStatusPanel(
    status: DeviceStatusSummary,
) {
    val colors = StHubTheme.colors
    val spacing = StHubTheme.spacing

    Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        StHubSectionHeader(
            title = stringResource(R.string.home_section_device_status),
            icon = Icons.Outlined.Hub,
        )

        StHubCard(tier = StHubSurfaceTier.LEVEL_1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                StHubStatusIndicator(
                    label = stringResource(R.string.home_hub_state_ready),
                    tone = StHubStatusTone.ACTIVE,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                StHubMetricCard(
                    label = stringResource(R.string.home_metric_projects),
                    value = status.activeProjectsCount.toString(),
                    icon = Icons.Outlined.Folder,
                    modifier = Modifier.weight(1f),
                )
                StHubMetricCard(
                    label = stringResource(R.string.home_metric_processes),
                    value = status.runningProcessesCount.toString(),
                    icon = Icons.Outlined.Terminal,
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                StHubMetricCard(
                    label = stringResource(R.string.home_metric_servers),
                    value = status.runningServersCount.toString(),
                    icon = Icons.Outlined.Dns,
                    modifier = Modifier.weight(1f),
                )
                StHubMetricCard(
                    label = stringResource(R.string.home_metric_tunnels),
                    value = status.activeTunnelsCount.toString(),
                    icon = Icons.Outlined.Hub,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ResourceMonitoringPanel(
    metrics: List<ResourceMetricUiModel>,
) {
    val colors = StHubTheme.colors
    val spacing = StHubTheme.spacing

    Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        StHubSectionHeader(
            title = stringResource(R.string.home_section_resources),
            icon = Icons.Outlined.Memory,
        )

        StHubCard(tier = StHubSurfaceTier.LEVEL_1) {
            metrics.forEachIndexed { index, metric ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = metric.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary,
                        )
                        Text(
                            text = metric.valueLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textSecondary,
                        )
                    }
                    StHubProgressBar(progress = metric.usageFraction)
                    Text(
                        text = metric.statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.inactive,
                    )
                }
                if (index < metrics.lastIndex) {
                    HorizontalDivider(
                        color = colors.border,
                        modifier = Modifier.padding(vertical = spacing.xs),
                    )
                }
            }
        }
    }
}

@Composable
private fun ProjectsEmptyStateCard(
    onOpenProjects: () -> Unit,
) {
    val colors = StHubTheme.colors
    val spacing = StHubTheme.spacing

    StHubCard(tier = StHubSurfaceTier.LEVEL_1) {
        Text(
            text = stringResource(R.string.home_projects_empty_title),
            style = MaterialTheme.typography.titleMedium,
            color = colors.textPrimary,
        )
        Text(
            text = stringResource(R.string.home_projects_empty_desc),
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
        )
        StHubButton(
            text = stringResource(R.string.home_projects_go_to_section),
            onClick = onOpenProjects,
            variant = StHubButtonVariant.SECONDARY,
            leadingIcon = Icons.AutoMirrored.Outlined.ArrowForward,
            modifier = Modifier
                .padding(top = spacing.xs)
                .testTag("home_go_projects_button"),
        )
    }
}

@Composable
fun ProjectSummaryCard(
    project: ProjectSummaryUiModel,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = StHubTheme.colors

    StHubCard(
        modifier = modifier.fillMaxWidth(),
        tier = StHubSurfaceTier.LEVEL_1,
        onClick = onOpen,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = project.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    StHubBadge(label = project.projectType, tone = StHubStatusTone.NEUTRAL)
                }
                Text(
                    text = project.storagePath,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                StHubStatusIndicator(
                    label = project.statusLabel,
                    tone = project.statusTone,
                )
                StHubIconButton(
                    icon = Icons.AutoMirrored.Outlined.ArrowForward,
                    contentDescription = stringResource(R.string.cd_open_project),
                    onClick = onOpen,
                )
            }
        }
    }
}
