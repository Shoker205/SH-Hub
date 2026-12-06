package com.example.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.core.architecture.ModuleStatus
import com.example.platform.android.StHubServiceContract
import com.example.ui.components.StHubBadge
import com.example.ui.components.StHubBottomSheet
import com.example.ui.components.StHubButton
import com.example.ui.components.StHubButtonVariant
import com.example.ui.components.StHubCard
import com.example.ui.components.StHubDialog
import com.example.ui.components.StHubListItem
import com.example.ui.components.StHubSectionHeader
import com.example.ui.components.StHubSegmentedControl
import com.example.ui.components.StHubStatusIndicator
import com.example.ui.components.StHubStatusTone
import com.example.ui.components.StHubSurfaceTier
import com.example.ui.components.StHubSwitch
import com.example.ui.theme.StHubTheme
import com.example.ui.theme.ThemeMode

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpenRuntimeManager: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = StHubTheme.colors
    val spacing = StHubTheme.spacing

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .testTag("screen_settings"),
            contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.lg),
        ) {
            item(key = "settings_header") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.nav_settings),
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = stringResource(R.string.settings_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }
            }

            item(key = "appearance_section") {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    StHubSectionHeader(
                        title = stringResource(R.string.settings_section_appearance),
                        icon = Icons.Outlined.Palette,
                    )

                    StHubCard(tier = StHubSurfaceTier.LEVEL_1) {
                        Text(
                            text = stringResource(R.string.settings_theme_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary,
                        )

                        StHubSegmentedControl(
                            options = listOf(
                                ThemeMode.OLED_BLACK to stringResource(R.string.settings_theme_oled),
                                ThemeMode.LIGHT to stringResource(R.string.settings_theme_light),
                                ThemeMode.SYSTEM to stringResource(R.string.settings_theme_system),
                            ),
                            selected = uiState.themeMode,
                            onSelect = viewModel::setThemeMode,
                            tagPrefix = "theme_mode",
                        )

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
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_accent_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary,
                                )
                                Text(
                                    text = stringResource(R.string.settings_accent_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary,
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(colors.accent),
                                )
                                StHubBadge(label = "#E53945", tone = StHubStatusTone.ACCENT)
                            }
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
                                    text = stringResource(R.string.settings_compact_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary,
                                )
                                Text(
                                    text = stringResource(R.string.settings_compact_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary,
                                )
                            }
                            StHubSwitch(
                                checked = uiState.compactBottomBar,
                                onCheckedChange = viewModel::setCompactBottomBar,
                                modifier = Modifier.testTag("settings_compact_nav_switch"),
                            )
                        }
                    }
                }
            }

            item(key = "platform_and_sections") {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    StHubSectionHeader(
                        title = stringResource(R.string.settings_section_app),
                        icon = Icons.Outlined.Tune,
                    )

                    StHubCard(tier = StHubSurfaceTier.LEVEL_1) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            StHubListItem(
                                title = stringResource(R.string.runtime_settings_entry_title),
                                subtitle = stringResource(R.string.runtime_settings_entry_subtitle),
                                leadingIcon = Icons.Outlined.Memory,
                                onClick = onOpenRuntimeManager,
                                modifier = Modifier.testTag("settings_item_runtime_manager"),
                            )
                            HorizontalDivider(color = colors.border)
                            StHubListItem(
                                title = stringResource(R.string.settings_app_info_title),
                                subtitle = stringResource(R.string.settings_app_info_subtitle),
                                leadingIcon = Icons.Outlined.Info,
                                onClick = { viewModel.openDetailSheet(SettingsDetailSheet.APP_INFO) },
                                modifier = Modifier.testTag("settings_item_app_info"),
                            )
                            HorizontalDivider(color = colors.border)
                            StHubListItem(
                                title = stringResource(R.string.settings_notifications_title),
                                subtitle = stringResource(R.string.settings_notifications_subtitle),
                                leadingIcon = Icons.Outlined.Notifications,
                                onClick = { viewModel.openDetailSheet(SettingsDetailSheet.NOTIFICATIONS) },
                                modifier = Modifier.testTag("settings_item_notifications"),
                            )
                            HorizontalDivider(color = colors.border)
                            StHubListItem(
                                title = stringResource(R.string.settings_integrations_title),
                                subtitle = stringResource(R.string.settings_integrations_subtitle),
                                leadingIcon = Icons.Outlined.Extension,
                                onClick = { viewModel.openDetailSheet(SettingsDetailSheet.INTEGRATIONS) },
                                modifier = Modifier.testTag("settings_item_integrations"),
                            )
                            HorizontalDivider(color = colors.border)
                            StHubListItem(
                                title = stringResource(R.string.settings_security_title),
                                subtitle = stringResource(R.string.settings_security_subtitle),
                                leadingIcon = Icons.Outlined.Security,
                                onClick = { viewModel.openDetailSheet(SettingsDetailSheet.SECURITY) },
                                modifier = Modifier.testTag("settings_item_security"),
                            )
                        }
                    }
                }
            }
        }
    }

    uiState.activeSheet?.let { sheet ->
        SettingsSheetHost(
            sheet = sheet,
            uiState = uiState,
            onDismiss = viewModel::dismissDetailSheet,
            onOpenArchitecture = viewModel::openArchitectureDialog,
        )
    }

    if (uiState.showArchitectureDialog) {
        ArchitectureBlueprintDialog(
            uiState = uiState,
            onDismiss = viewModel::dismissArchitectureDialog,
        )
    }
}

@Composable
private fun SettingsSheetHost(
    sheet: SettingsDetailSheet,
    uiState: SettingsUiState,
    onDismiss: () -> Unit,
    onOpenArchitecture: () -> Unit,
) {
    val colors = StHubTheme.colors

    val title = when (sheet) {
        SettingsDetailSheet.APP_INFO -> stringResource(R.string.settings_app_info_title)
        SettingsDetailSheet.NOTIFICATIONS -> stringResource(R.string.settings_notifications_title)
        SettingsDetailSheet.INTEGRATIONS -> stringResource(R.string.settings_integrations_title)
        SettingsDetailSheet.SECURITY -> stringResource(R.string.settings_security_title)
    }

    StHubBottomSheet(
        onDismissRequest = onDismiss,
        title = title,
    ) {
        when (sheet) {
            SettingsDetailSheet.APP_INFO -> {
                SheetInfoRow("Приложение", "${stringResource(R.string.app_name)} (${stringResource(R.string.app_full_name)})")
                SheetInfoRow("Разработчик", stringResource(R.string.app_vendor))
                SheetInfoRow("Версия", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                SheetInfoRow("Package ID", BuildConfig.APPLICATION_ID)
                SheetInfoRow("Android API", "API ${uiState.environment.sdkInt} (${uiState.environment.releaseVersion})")
                SheetInfoRow("Primary ABI", uiState.environment.abiInfo.primaryAbi)
                StHubButton(
                    text = stringResource(R.string.action_architecture),
                    onClick = onOpenArchitecture,
                    variant = StHubButtonVariant.SECONDARY,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_open_architecture_button"),
                )
            }

            SettingsDetailSheet.NOTIFICATIONS -> {
                Text(
                    text = "Каналы уведомлений зарезервированы в StHubServiceContract для будущих Foreground Services:",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
                SheetInfoRow("Process Supervisor", StHubServiceContract.CHANNEL_PROCESS_SUPERVISOR)
                SheetInfoRow("Hosting Server", StHubServiceContract.CHANNEL_HOSTING_SERVER)
                SheetInfoRow("Tunnel Link", StHubServiceContract.CHANNEL_TUNNEL_LINK)
            }

            SettingsDetailSheet.INTEGRATIONS -> {
                Text(
                    text = "Запланированные интеграции подключаются к контрактам этапа 1 без привязки к Termux:",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
                SheetInfoRow("Git Manager", "GitManagerContract · статус, коммиты, диффы")
                SheetInfoRow("Runtime Manager", "Активен · Python, Node.js, Web, Shell")
                SheetInfoRow("Tunnel Engine", "TunnelEngineContract · безопасные туннели")
                SheetInfoRow("Device Integration", "DeviceIntegrationContract · OEM-мосты и датчики")
            }

            SettingsDetailSheet.SECURITY -> {
                Text(
                    text = "Изолированная модель хранения в приватной песочнице приложения (без broad storage permissions):",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
                SheetInfoRow("Workspaces", uiState.environment.storagePaths.workspaceRootPath)
                SheetInfoRow("Runtimes", uiState.environment.storagePaths.runtimeRootPath)
                SheetInfoRow("Backups", uiState.environment.storagePaths.backupRootPath)
            }
        }
    }
}

@Composable
private fun SheetInfoRow(
    label: String,
    value: String,
) {
    val colors = StHubTheme.colors
    StHubCard(tier = StHubSurfaceTier.LEVEL_2) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textPrimary,
        )
    }
}

@Composable
private fun ArchitectureBlueprintDialog(
    uiState: SettingsUiState,
    onDismiss: () -> Unit,
) {
    val colors = StHubTheme.colors
    StHubDialog(
        title = stringResource(R.string.action_architecture),
        onDismissRequest = onDismiss,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 360.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(
                items = uiState.modules,
                key = { it.id.name },
            ) { module ->
                StHubCard(tier = StHubSurfaceTier.LEVEL_2) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${module.id.code} · ${module.title}",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary,
                        )
                        StHubStatusIndicator(
                            label = if (module.status == ModuleStatus.PLATFORM_ACTIVE) {
                                stringResource(R.string.status_active)
                            } else {
                                stringResource(R.string.status_contract)
                            },
                            tone = if (module.status == ModuleStatus.PLATFORM_ACTIVE) {
                                StHubStatusTone.ACTIVE
                            } else {
                                StHubStatusTone.NEUTRAL
                            },
                        )
                    }
                    Text(
                        text = module.responsibility,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }
            }
        }
    }
}
