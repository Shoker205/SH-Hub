package com.example.ui.dependency

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.engine.dependency.DependencyItem
import com.example.ui.components.StHubBadge
import com.example.ui.components.StHubButton
import com.example.ui.components.StHubButtonVariant
import com.example.ui.components.StHubCard
import com.example.ui.components.StHubIconButton
import com.example.ui.components.StHubInAppBanner
import com.example.ui.components.StHubStatusIndicator
import com.example.ui.components.StHubStatusTone
import com.example.ui.components.StHubSurfaceTier
import com.example.ui.components.StHubTextField
import com.example.ui.theme.StHubTheme

@Composable
fun DependencyManagerScreen(
    viewModel: DependencyManagerViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = StHubTheme.colors
    val spacing = StHubTheme.spacing
    var showInstallDialog by remember { mutableStateOf(false) }

    BackHandler(onBack = onBack)

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .testTag("screen_dependency_manager"),
            contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            item(key = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                ) {
                    StHubIconButton(
                        icon = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = stringResource(R.string.editor_back),
                        onClick = onBack,
                        modifier = Modifier.testTag("dependency_back_button"),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "Менеджер зависимостей",
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.textPrimary,
                        )
                        Text(
                            text = "Изолированное окружение, pip/npm и кэш пакетов",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                    }
                    StHubIconButton(
                        icon = Icons.Outlined.Refresh,
                        contentDescription = "Обновить",
                        onClick = viewModel::refresh,
                    )
                }
            }

            item(key = "actions_card") {
                StHubCard(tier = StHubSurfaceTier.LEVEL_1) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                    ) {
                        StHubButton(
                            text = "Установить пакет",
                            onClick = { showInstallDialog = true },
                            variant = StHubButtonVariant.PRIMARY,
                            leadingIcon = Icons.Outlined.Add,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("dependency_install_button"),
                        )
                        StHubButton(
                            text = "Установить все из файла",
                            onClick = viewModel::installAllDeclared,
                            variant = StHubButtonVariant.SECONDARY,
                            leadingIcon = Icons.Outlined.Download,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            state.analysisReport?.let { report ->
                if (report.missingPackages.isNotEmpty()) {
                    item(key = "missing_banner") {
                        StHubInAppBanner(
                            title = "Обнаружены отсутствующие пакеты",
                            message = report.missingPackages.joinToString { it.packageName },
                            icon = Icons.Outlined.WarningAmber,
                        )
                    }
                }
            }

            item(key = "search_bar") {
                StHubTextField(
                    value = state.searchQuery,
                    onValueChange = viewModel::setSearchQuery,
                    placeholder = "Поиск пакетов...",
                    leadingIcon = Icons.Outlined.Search,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            val filtered = state.installedPackages.filter {
                it.packageName.contains(state.searchQuery, ignoreCase = true)
            }

            if (filtered.isEmpty()) {
                item(key = "empty_list") {
                    StHubCard(tier = StHubSurfaceTier.LEVEL_1) {
                        Text(
                            text = "Нет установленных зависимостей",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                        )
                        Text(
                            text = "Нажмите «Установить пакет» или добавьте requirements.txt / package.json в проект.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                    }
                }
            } else {
                items(
                    items = filtered,
                    key = { it.id },
                ) { item ->
                    DependencyItemCard(
                        item = item,
                        onUninstall = { viewModel.uninstallPackage(item.packageName) },
                    )
                }
            }

            state.cacheStats?.let { stats ->
                item(key = "cache_card") {
                    StHubCard(tier = StHubSurfaceTier.LEVEL_1) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Общий кэш загрузок",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary,
                                )
                                Text(
                                    text = "Файлов: ${stats.fileCount} · Занято: ${stats.totalSizeBytes / (1024 * 1024)} МБ",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.textSecondary,
                                )
                            }
                            StHubButton(
                                text = "Очистить кэш",
                                onClick = viewModel::clearCache,
                                variant = StHubButtonVariant.GHOST,
                                leadingIcon = Icons.Outlined.DeleteOutline,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showInstallDialog) {
        InstallPackageDialog(
            onDismiss = { showInstallDialog = false },
            onConfirm = { name ->
                showInstallDialog = false
                viewModel.installPackage(name)
            },
        )
    }
}

@Composable
private fun DependencyItemCard(
    item: DependencyItem,
    onUninstall: () -> Unit,
) {
    val colors = StHubTheme.colors
    val spacing = StHubTheme.spacing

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
                    text = item.packageName,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Версия: ${item.installedVersion} · ${item.ecosystem.name}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                )
            }
            StHubStatusIndicator(label = "Установлен", tone = StHubStatusTone.ACTIVE)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            StHubButton(
                text = "Удалить",
                onClick = onUninstall,
                variant = StHubButtonVariant.GHOST,
                leadingIcon = Icons.Outlined.DeleteOutline,
            )
        }
    }
}
