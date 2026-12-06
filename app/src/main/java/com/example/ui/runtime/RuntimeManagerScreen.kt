package com.example.ui.runtime

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.model.RuntimeInstallStatus
import com.example.data.local.model.RuntimeType
import com.example.engine.runtime.InstalledRuntimeRecord
import com.example.engine.runtime.RuntimeInstallPhase
import com.example.engine.runtime.RuntimeInstallProgress
import com.example.engine.runtime.RuntimePackage
import com.example.ui.components.StHubBadge
import com.example.ui.components.StHubButton
import com.example.ui.components.StHubButtonVariant
import com.example.ui.components.StHubCard
import com.example.ui.components.StHubIconButton
import com.example.ui.components.StHubInAppBanner
import com.example.ui.components.StHubLoadingIndicator
import com.example.ui.components.StHubProgressBar
import com.example.ui.components.StHubSegmentedControl
import com.example.ui.components.StHubStatusIndicator
import com.example.ui.components.StHubStatusTone
import com.example.ui.components.StHubSurfaceTier
import com.example.ui.components.StHubSwitch
import com.example.ui.theme.StHubTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun RuntimeManagerScreen(
    viewModel: RuntimeManagerViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val pendingInstall by viewModel.pendingInstallPrompt.collectAsStateWithLifecycle()
    val validationReport by viewModel.selectedValidationReport.collectAsStateWithLifecycle()
    val removalPrompt by viewModel.pendingRemovalPrompt.collectAsStateWithLifecycle()
    val envEditorRuntimeId by viewModel.envEditorRuntimeId.collectAsStateWithLifecycle()
    val envEntries by viewModel.envEditorEntries.collectAsStateWithLifecycle()

    val colors = StHubTheme.colors
    val spacing = StHubTheme.spacing

    BackHandler(onBack = onBack)

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .testTag("screen_runtime_manager"),
            contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            item(key = "runtime_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                ) {
                    StHubIconButton(
                        icon = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = stringResource(R.string.editor_back),
                        onClick = onBack,
                        modifier = Modifier.testTag("runtime_back_button"),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.runtime_manager_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.textPrimary,
                        )
                        Text(
                            text = stringResource(R.string.runtime_manager_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                    }
                    StHubBadge(
                        label = uiState.deviceSnapshot.abiInfo.primaryAbi,
                        tone = StHubStatusTone.ACCENT,
                    )
                }
            }

            item(key = "runtime_tabs_and_filters") {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    StHubSegmentedControl(
                        options = listOf(
                            RuntimeManagerTab.INSTALLED to stringResource(R.string.runtime_tab_installed),
                            RuntimeManagerTab.STORE to stringResource(R.string.runtime_tab_store),
                            RuntimeManagerTab.POLICIES to stringResource(R.string.runtime_tab_policies),
                        ),
                        selected = uiState.activeTab,
                        onSelect = viewModel::selectTab,
                        tagPrefix = "runtime_tab",
                    )

                    if (uiState.activeTab != RuntimeManagerTab.POLICIES) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TypeFilterChip(
                                label = stringResource(R.string.filter_all),
                                selected = uiState.selectedTypeFilter == null,
                                onClick = { viewModel.selectTypeFilter(null) },
                                tag = "runtime_filter_all",
                            )
                            RuntimeType.entries.forEach { type ->
                                TypeFilterChip(
                                    label = runtimeTypeLabel(type),
                                    selected = uiState.selectedTypeFilter == type,
                                    onClick = { viewModel.selectTypeFilter(type) },
                                    tag = "runtime_filter_${type.name.lowercase(Locale.US)}",
                                )
                            }
                        }
                    }
                }
            }

            if (uiState.selectedTypeFilter == RuntimeType.SHELL && uiState.activeTab != RuntimeManagerTab.POLICIES) {
                item(key = "shell_disclaimer") {
                    StHubInAppBanner(
                        title = "Android Shell",
                        message = stringResource(R.string.runtime_shell_disclaimer),
                        icon = Icons.Outlined.Terminal,
                    )
                }
            }

            when (uiState.activeTab) {
                RuntimeManagerTab.INSTALLED -> {
                    if (uiState.installedRuntimes.isEmpty()) {
                        item(key = "installed_empty") {
                            StHubCard(tier = StHubSurfaceTier.LEVEL_1) {
                                Text(
                                    text = "Нет установленных Runtime для выбранного фильтра",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.textPrimary,
                                )
                                Text(
                                    text = "Откройте вкладку «Каталог», чтобы скачать Python, Node.js или Bash, либо выберите фильтр «Все».",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary,
                                )
                            }
                        }
                    } else {
                        items(
                            items = uiState.installedRuntimes,
                            key = { it.id },
                        ) { record ->
                            InstalledRuntimeCard(
                                record = record,
                                validationReport = uiState.validationReports[record.id]
                                    ?: record.manifest?.lastValidation,
                                onVerify = { viewModel.verifyRuntime(record.id) },
                                onOpenReport = { report -> viewModel.openValidationReport(report) },
                                onSetDefault = {
                                    viewModel.setDefaultRuntime(record.entity.runtimeType, record.id)
                                },
                                onOpenEnv = { viewModel.openEnvironmentEditor(record.id) },
                                onUpdate = { candidate -> viewModel.requestInstallPackage(candidate) },
                                onRemove = { viewModel.requestRemoveRuntime(record.id) },
                            )
                        }
                    }
                }

                RuntimeManagerTab.STORE -> {
                    item(key = "store_sync_bar") {
                        StHubCard(tier = StHubSurfaceTier.LEVEL_1) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = "Каталог пакетов ST Hub",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = colors.textPrimary,
                                    )
                                    val syncText = if (uiState.downloadSettings.lastCatalogSyncEpochMs > 0L) {
                                        "Индекс синхр.: ${formatDate(uiState.downloadSettings.lastCatalogSyncEpochMs)}"
                                    } else {
                                        "Локальный каталог · SHA-256 подтягивается из индекса Termux при установке"
                                    }
                                    Text(
                                        text = syncText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.textSecondary,
                                    )
                                }
                                if (uiState.isRefreshingCatalog) {
                                    StHubLoadingIndicator()
                                } else {
                                    StHubButton(
                                        text = stringResource(R.string.runtime_sync_index),
                                        onClick = viewModel::refreshCatalog,
                                        variant = StHubButtonVariant.SECONDARY,
                                        leadingIcon = Icons.Outlined.Refresh,
                                        modifier = Modifier.testTag("runtime_sync_catalog_button"),
                                    )
                                }
                            }
                        }
                    }

                    items(
                        items = uiState.catalogPackages,
                        key = { it.id },
                    ) { pkg ->
                        val installed = uiState.installedRuntimes.firstOrNull {
                            it.entity.runtimeType == pkg.runtimeType && it.entity.version == pkg.version
                        }
                        val progress = uiState.installProgress[pkg.id]
                        CatalogPackageCard(
                            pkg = pkg,
                            installedRecord = installed,
                            progress = progress,
                            onInstall = { viewModel.requestInstallPackage(pkg) },
                            onCancel = { viewModel.cancelInstall(pkg.id) },
                        )
                    }
                }

                RuntimeManagerTab.POLICIES -> {
                    item(key = "download_policies_card") {
                        StHubCard(tier = StHubSurfaceTier.LEVEL_1) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = spacing.md),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.runtime_policy_block_mobile),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = colors.textPrimary,
                                    )
                                    Text(
                                        text = stringResource(R.string.runtime_policy_block_mobile_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textSecondary,
                                    )
                                }
                                StHubSwitch(
                                    checked = uiState.downloadSettings.blockLargeMobileDownloads,
                                    onCheckedChange = viewModel::setBlockLargeMobileDownloads,
                                    modifier = Modifier.testTag("runtime_policy_mobile_switch"),
                                )
                            }

                            HorizontalDivider(
                                color = colors.border,
                                modifier = Modifier.padding(vertical = spacing.xs),
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = spacing.md),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.runtime_policy_wifi_auto),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = colors.textPrimary,
                                    )
                                    Text(
                                        text = stringResource(R.string.runtime_policy_wifi_auto_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textSecondary,
                                    )
                                }
                                StHubSwitch(
                                    checked = uiState.downloadSettings.wifiAutoInstallIfPermitted,
                                    onCheckedChange = viewModel::setWifiAutoInstallIfPermitted,
                                    modifier = Modifier.testTag("runtime_policy_wifi_auto_switch"),
                                )
                            }
                        }
                    }

                    item(key = "runtime_storage_info") {
                        StHubCard(tier = StHubSurfaceTier.LEVEL_1) {
                            Text(
                                text = "Изолированное хранилище и совместимость",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.textPrimary,
                            )
                            Text(
                                text = "Корневой каталог: ${uiState.deviceSnapshot.storagePaths.runtimeRootPath}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary,
                            )
                            Text(
                                text = "Поддерживаемые ABI: ${uiState.deviceSnapshot.abiInfo.supportedAbis.joinToString()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary,
                            )
                            Text(
                                text = "Android API ${uiState.deviceSnapshot.sdkInt}: бинарники должны быть собраны под Bionic (/system/bin/linker64). На устройствах без root ОС применяет политику W^X (app_data_file noexec) к запускам напрямую из filesDir; проверка Runtime честно отражает реальный статус.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary,
                            )
                        }
                    }
                }
            }
        }
    }

    pendingInstall?.let { prompt ->
        InstallConfirmationDialog(
            prompt = prompt,
            onDismiss = viewModel::dismissInstallPrompt,
            onConfirm = { allowCellular ->
                viewModel.confirmInstallPackage(prompt.pkg, allowCellularOverride = allowCellular)
            },
        )
    }

    validationReport?.let { report ->
        RuntimeValidationDialog(
            report = report,
            onDismiss = viewModel::dismissValidationReport,
        )
    }

    removalPrompt?.let { impact ->
        RuntimeRemovalConfirmationDialog(
            impact = impact,
            onDismiss = viewModel::dismissRemovalPrompt,
            onConfirmForce = { viewModel.confirmRemoveRuntime(impact.runtimeId, force = true) },
        )
    }

    envEditorRuntimeId?.let { runtimeId ->
        RuntimeEnvironmentSheet(
            runtimeId = runtimeId,
            entries = envEntries,
            onAddEntry = { key, value -> viewModel.saveEnvironmentVar(runtimeId, key, value) },
            onDeleteEntry = { key -> viewModel.removeEnvironmentVar(runtimeId, key) },
            onDismiss = viewModel::dismissEnvironmentEditor,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InstalledRuntimeCard(
    record: InstalledRuntimeRecord,
    validationReport: com.example.engine.runtime.RuntimeValidationReport?,
    onVerify: () -> Unit,
    onOpenReport: (com.example.engine.runtime.RuntimeValidationReport) -> Unit,
    onSetDefault: () -> Unit,
    onOpenEnv: () -> Unit,
    onUpdate: (RuntimePackage) -> Unit,
    onRemove: () -> Unit,
) {
    val colors = StHubTheme.colors
    val spacing = StHubTheme.spacing
    val (statusLabel, statusTone) = when (record.entity.installStatus) {
        RuntimeInstallStatus.VERIFIED -> stringResource(R.string.runtime_status_verified) to StHubStatusTone.ACTIVE
        RuntimeInstallStatus.FAILED -> stringResource(R.string.runtime_status_failed) to StHubStatusTone.WARNING
        RuntimeInstallStatus.CORRUPTED -> stringResource(R.string.runtime_status_corrupted) to StHubStatusTone.WARNING
        RuntimeInstallStatus.INSTALLING -> stringResource(R.string.runtime_status_installing) to StHubStatusTone.INFO
        RuntimeInstallStatus.INSTALLED -> stringResource(R.string.runtime_status_installed) to StHubStatusTone.INFO
        RuntimeInstallStatus.NOT_INSTALLED -> stringResource(R.string.runtime_status_not_installed) to StHubStatusTone.NEUTRAL
    }

    StHubCard(
        tier = StHubSurfaceTier.LEVEL_1,
        modifier = Modifier.testTag("installed_runtime_${record.id}"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = record.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${runtimeTypeLabel(record.entity.runtimeType)} · v${record.entity.version} · ${record.entity.architecture}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                )
            }
            StHubStatusIndicator(label = statusLabel, tone = statusTone)
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (record.isDefaultForType) {
                StHubBadge(
                    label = stringResource(R.string.runtime_default_badge),
                    tone = StHubStatusTone.ACCENT,
                )
            }
            if (record.isBuiltInOrSystem) {
                StHubBadge(label = "Системный / Встроенный", tone = StHubStatusTone.INFO)
            }
            if (record.diskSizeBytes > 0L) {
                StHubBadge(label = formatSize(record.diskSizeBytes), tone = StHubStatusTone.NEUTRAL)
            }
            StHubBadge(
                label = "Дата: ${formatDate(record.entity.installedAt)}",
                tone = StHubStatusTone.NEUTRAL,
            )
        }

        validationReport?.summary?.takeIf { it.isNotBlank() }?.let { summary ->
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = if (record.entity.installStatus == RuntimeInstallStatus.VERIFIED) {
                    colors.textSecondary
                } else {
                    colors.warning
                },
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            StHubButton(
                text = stringResource(R.string.runtime_verify_btn),
                onClick = onVerify,
                variant = StHubButtonVariant.PRIMARY,
                leadingIcon = Icons.Outlined.CheckCircle,
                modifier = Modifier.testTag("verify_runtime_${record.id}"),
            )
            if (validationReport != null) {
                StHubButton(
                    text = "Отчёт",
                    onClick = { onOpenReport(validationReport) },
                    variant = StHubButtonVariant.GHOST,
                    leadingIcon = Icons.Outlined.Info,
                )
            }
            if (!record.isDefaultForType) {
                StHubButton(
                    text = stringResource(R.string.runtime_set_default_btn),
                    onClick = onSetDefault,
                    variant = StHubButtonVariant.SECONDARY,
                )
            }
            StHubButton(
                text = stringResource(R.string.runtime_env_btn),
                onClick = onOpenEnv,
                variant = StHubButtonVariant.GHOST,
                leadingIcon = Icons.Outlined.Settings,
            )
            record.updateCandidate?.let { candidate ->
                StHubButton(
                    text = "${stringResource(R.string.runtime_update_btn)} (${candidate.version})",
                    onClick = { onUpdate(candidate) },
                    variant = StHubButtonVariant.SECONDARY,
                    leadingIcon = Icons.Outlined.Refresh,
                )
            }
            if (!record.isBuiltInOrSystem) {
                StHubButton(
                    text = stringResource(R.string.runtime_remove_btn),
                    onClick = onRemove,
                    variant = StHubButtonVariant.GHOST,
                    leadingIcon = Icons.Outlined.DeleteOutline,
                    modifier = Modifier.testTag("remove_runtime_${record.id}"),
                )
            }
        }
    }
}

@Composable
private fun CatalogPackageCard(
    pkg: RuntimePackage,
    installedRecord: InstalledRuntimeRecord?,
    progress: RuntimeInstallProgress?,
    onInstall: () -> Unit,
    onCancel: () -> Unit,
) {
    val colors = StHubTheme.colors
    val spacing = StHubTheme.spacing
    val isActiveInstall = progress != null && progress.phase in setOf(
        RuntimeInstallPhase.CHECKING,
        RuntimeInstallPhase.DOWNLOADING,
        RuntimeInstallPhase.VERIFYING_CHECKSUM,
        RuntimeInstallPhase.EXTRACTING,
        RuntimeInstallPhase.VALIDATING,
        RuntimeInstallPhase.ACTIVATING,
    )

    StHubCard(
        tier = StHubSurfaceTier.LEVEL_1,
        modifier = Modifier.testTag("catalog_pkg_${pkg.id}"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = pkg.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                Text(
                    text = "v${pkg.version} · ${pkg.architecture} · API ${pkg.minAndroidApi}+",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                )
            }
            if (installedRecord != null) {
                StHubBadge(
                    label = "Установлен",
                    tone = StHubStatusTone.ACTIVE,
                )
            } else if (pkg.downloadSizeBytes > 0L) {
                StHubBadge(
                    label = formatSize(pkg.downloadSizeBytes),
                    tone = StHubStatusTone.NEUTRAL,
                )
            }
        }

        if (pkg.releaseNotes.isNotBlank()) {
            Text(
                text = pkg.releaseNotes,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
        }

        if (pkg.checksumSha256.isNotBlank() && pkg.downloadSizeBytes > 0L) {
            Text(
                text = "SHA-256: ${pkg.checksumSha256.take(16)}…",
                style = MaterialTheme.typography.labelSmall,
                color = colors.inactive,
            )
        }

        if (isActiveInstall) {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Text(
                    text = progress.message,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.accent,
                )
                StHubProgressBar(progress = progress.progressFraction)
                StHubButton(
                    text = stringResource(R.string.workspace_operation_cancel),
                    onClick = onCancel,
                    variant = StHubButtonVariant.GHOST,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else if (installedRecord == null) {
            StHubButton(
                text = stringResource(R.string.runtime_install_btn),
                onClick = onInstall,
                variant = StHubButtonVariant.PRIMARY,
                leadingIcon = Icons.Outlined.Download,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("install_pkg_${pkg.id}"),
            )
        }
    }
}

@Composable
private fun TypeFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    tag: String,
) {
    val colors = StHubTheme.colors
    Surface(
        color = if (selected) colors.accent else colors.surfaceLevel2,
        shape = StHubTheme.radii.tag,
        border = BorderStroke(1.dp, if (selected) colors.accent else colors.border),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag(tag)
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) colors.onAccent else colors.textSecondary,
            )
        }
    }
}

internal fun runtimeTypeLabel(type: RuntimeType): String = when (type) {
    RuntimeType.PYTHON -> "Python"
    RuntimeType.NODE -> "Node.js"
    RuntimeType.WEB -> "Web"
    RuntimeType.SHELL -> "Shell"
}

internal fun formatSize(bytes: Long): String = when {
    bytes <= 0L -> "0 B"
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
    else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}

private fun formatDate(epochMs: Long): String = runCatching {
    SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(epochMs))
}.getOrDefault("--")
