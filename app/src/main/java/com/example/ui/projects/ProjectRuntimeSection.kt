package com.example.ui.projects

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.entity.ProjectEntity
import com.example.data.local.model.RuntimeInstallStatus
import com.example.data.local.model.RuntimeType
import com.example.engine.runtime.InstalledRuntimeRecord
import com.example.engine.runtime.ProjectRuntimeConfig
import com.example.engine.runtime.ProjectRuntimeResolution
import com.example.engine.runtime.RuntimeAssignmentMode
import com.example.engine.runtime.RuntimeLaunchSpec
import com.example.engine.runtime.RuntimePackage
import com.example.ui.components.StHubBadge
import com.example.ui.components.StHubButton
import com.example.ui.components.StHubButtonVariant
import com.example.ui.components.StHubCard
import com.example.ui.components.StHubInAppBanner
import com.example.ui.components.StHubBottomSheet
import com.example.ui.components.StHubSegmentedControl
import com.example.ui.components.StHubStatusIndicator
import com.example.ui.components.StHubStatusTone
import com.example.ui.components.StHubSurfaceTier
import com.example.ui.components.StHubTextField
import com.example.ui.theme.StHubTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProjectRuntimeCard(
    project: ProjectEntity,
    resolution: ProjectRuntimeResolution?,
    launchSpecPreview: RuntimeLaunchSpec?,
    onOpenConfigSheet: () -> Unit,
    onOpenRuntimeManager: () -> Unit,
    onInstallSuggestedPackage: (RuntimePackage) -> Unit,
    onOpenWebPreview: () -> Unit,
    onOpenDependencyManager: () -> Unit,
) {
    val colors = StHubTheme.colors
    val spacing = StHubTheme.spacing
    val effective = resolution?.effectiveRuntime
    val isWebProject = resolution?.requirement?.detectedType == RuntimeType.WEB ||
        project.projectType.contains("web", ignoreCase = true)

    StHubCard(
        tier = StHubSurfaceTier.LEVEL_1,
        modifier = Modifier.testTag("workspace_runtime_card"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.project_runtime_section),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                )
                val mode = resolution?.config?.mode ?: RuntimeAssignmentMode.AUTO
                StHubBadge(
                    label = if (mode == RuntimeAssignmentMode.MANUAL) {
                        stringResource(R.string.project_runtime_mode_manual)
                    } else {
                        stringResource(R.string.project_runtime_mode_auto)
                    },
                    tone = StHubStatusTone.NEUTRAL,
                )
            }
            if (effective != null) {
                val tone = when (effective.entity.installStatus) {
                    RuntimeInstallStatus.VERIFIED -> StHubStatusTone.ACTIVE
                    RuntimeInstallStatus.FAILED, RuntimeInstallStatus.CORRUPTED -> StHubStatusTone.WARNING
                    else -> StHubStatusTone.INFO
                }
                StHubStatusIndicator(
                    label = effective.displayName,
                    tone = tone,
                )
            } else {
                StHubStatusIndicator(
                    label = "Не выбран",
                    tone = StHubStatusTone.WARNING,
                )
            }
        }

        resolution?.requirement?.let { req ->
            val details = buildList {
                req.detectedType?.let { add("Тип: ${it.name}") }
                req.versionConstraint?.let { add("Требование: $it") }
                req.sourceFile?.let { add("Файл: $it") }
            }
            if (details.isNotEmpty()) {
                Text(
                    text = details.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                )
            }
        }

        if (launchSpecPreview != null) {
            Text(
                text = "Команда запуска: ${launchSpecPreview.command.joinToString(" ")}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.inactive,
            )
        }

        resolution?.conflict?.takeIf { it.hasConflict }?.let { conflict ->
            StHubInAppBanner(
                title = "Несоответствие Runtime",
                message = conflict.message,
                icon = Icons.Outlined.WarningAmber,
            )
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            StHubButton(
                text = stringResource(R.string.project_runtime_configure),
                onClick = onOpenConfigSheet,
                variant = StHubButtonVariant.SECONDARY,
                leadingIcon = Icons.Outlined.Tune,
                modifier = Modifier.testTag("workspace_configure_runtime_button"),
            )
            if (isWebProject) {
                StHubButton(
                    text = stringResource(R.string.project_runtime_web_preview),
                    onClick = onOpenWebPreview,
                    variant = StHubButtonVariant.PRIMARY,
                    leadingIcon = Icons.Outlined.Language,
                    modifier = Modifier.testTag("workspace_web_preview_button"),
                )
            }
            val suggested = resolution?.recommendedInstallPackage
            if (suggested != null) {
                StHubButton(
                    text = "Установить ${suggested.version}",
                    onClick = { onInstallSuggestedPackage(suggested) },
                    variant = StHubButtonVariant.PRIMARY,
                    leadingIcon = Icons.Outlined.PlayArrow,
                    modifier = Modifier.testTag("workspace_install_suggested_runtime_button"),
                )
            }
            StHubButton(
                text = stringResource(R.string.project_runtime_open_manager),
                onClick = onOpenRuntimeManager,
                variant = StHubButtonVariant.GHOST,
                leadingIcon = Icons.Outlined.Memory,
                modifier = Modifier.testTag("workspace_open_runtime_manager_button"),
            )
            StHubButton(
                text = "Зависимости",
                onClick = onOpenDependencyManager,
                variant = StHubButtonVariant.SECONDARY,
                leadingIcon = Icons.Outlined.Extension,
                modifier = Modifier.testTag("workspace_open_dependency_manager_button"),
            )
        }
    }
}

@Composable
fun ProjectRuntimeConfigSheet(
    resolution: ProjectRuntimeResolution,
    allInstalled: List<InstalledRuntimeRecord>,
    onAssignProfile: (runtimeId: String, makePrimary: Boolean) -> Unit,
    onUnassignProfile: (runtimeId: String) -> Unit,
    onSaveConfig: (ProjectRuntimeConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = StHubTheme.colors
    val spacing = StHubTheme.spacing
    val cfg = resolution.config

    var mode by remember(resolution.projectId, cfg.mode) { mutableStateOf(cfg.mode) }
    var workingDirOverride by remember(resolution.projectId, cfg.workingDirectoryOverride) {
        mutableStateOf(cfg.workingDirectoryOverride.orEmpty())
    }
    var launchCommand by remember(resolution.projectId, cfg.launchCommand) {
        mutableStateOf(cfg.launchCommand.orEmpty())
    }
    var launchArgsText by remember(resolution.projectId, cfg.launchArguments) {
        mutableStateOf(cfg.launchArguments.joinToString(" "))
    }
    var envText by remember(resolution.projectId, cfg.nonSecretEnv) {
        mutableStateOf(cfg.nonSecretEnv.entries.joinToString("\n") { "${it.key}=${it.value}" })
    }
    var selectedPrimaryId by remember(resolution.projectId, resolution.primaryRuntimeId) {
        mutableStateOf(resolution.primaryRuntimeId)
    }

    val assignedIds = resolution.assignedProfiles.map { it.id }.toSet()

    StHubBottomSheet(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.project_runtime_configure),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Text(
                text = "Режим выбора Runtime",
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary,
            )
            StHubSegmentedControl(
                options = listOf(
                    RuntimeAssignmentMode.AUTO to stringResource(R.string.project_runtime_mode_auto),
                    RuntimeAssignmentMode.MANUAL to stringResource(R.string.project_runtime_mode_manual),
                ),
                selected = mode,
                onSelect = { mode = it },
                tagPrefix = "project_runtime_mode",
            )

            Text(
                text = "Установленные Runtime (можно назначить несколько профилей и выбрать основной):",
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary,
            )
            if (allInstalled.isEmpty()) {
                Text(
                    text = "Нет установленных сред. Откройте Runtime Manager, чтобы добавить Python или Node.js.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            } else {
                allInstalled.forEach { record ->
                    val isAssigned = record.id in assignedIds
                    val isPrimary = selectedPrimaryId == record.id
                    Surface(
                        color = if (isPrimary) colors.surfaceLevel3 else colors.surfaceLevel2,
                        shape = StHubTheme.radii.control,
                        border = BorderStroke(1.dp, if (isPrimary) colors.accent else colors.border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selectedPrimaryId = record.id
                                onAssignProfile(record.id, true)
                            },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Checkbox(
                                    checked = isAssigned || isPrimary,
                                    onCheckedChange = { checked ->
                                        if (checked) {
                                            onAssignProfile(record.id, selectedPrimaryId == null)
                                            if (selectedPrimaryId == null) selectedPrimaryId = record.id
                                        } else {
                                            onUnassignProfile(record.id)
                                            if (selectedPrimaryId == record.id) selectedPrimaryId = null
                                        }
                                    },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = colors.accent,
                                        uncheckedColor = colors.inactive,
                                        checkmarkColor = colors.onAccent,
                                    ),
                                )
                                Column {
                                    Text(
                                        text = record.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.textPrimary,
                                    )
                                    Text(
                                        text = "v${record.entity.version} · ${record.entity.installStatus.name}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.textSecondary,
                                    )
                                }
                            }
                            if (isPrimary) {
                                StHubBadge(label = "Основной", tone = StHubStatusTone.ACCENT)
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = colors.border)

            StHubTextField(
                value = workingDirOverride,
                onValueChange = { workingDirOverride = it },
                label = "Относительная рабочая директория (необязательно)",
                placeholder = "Например: src",
            )
            StHubTextField(
                value = launchCommand,
                onValueChange = { launchCommand = it },
                label = "Команда запуска по умолчанию",
                placeholder = "Например: main.py или server.js",
            )
            StHubTextField(
                value = launchArgsText,
                onValueChange = { launchArgsText = it },
                label = "Аргументы запуска (через пробел)",
                placeholder = "--port 8080",
            )
            StHubTextField(
                value = envText,
                onValueChange = { envText = it },
                label = "Несекретные переменные окружения (KEY=VALUE построчно)",
                placeholder = "PORT=8080\nENV=dev",
            )

            StHubButton(
                text = "Сохранить параметры запуска",
                onClick = {
                    val parsedEnv = envText.lines()
                        .mapNotNull { line ->
                            val idx = line.indexOf('=')
                            if (idx <= 0) null else line.substring(0, idx).trim() to line.substring(idx + 1).trim()
                        }
                        .toMap()
                    val parsedArgs = launchArgsText.trim()
                        .split(Regex("\\s+"))
                        .filter { it.isNotBlank() }
                    onSaveConfig(
                        ProjectRuntimeConfig(
                            mode = mode,
                            primaryRuntimeId = selectedPrimaryId,
                            workingDirectoryOverride = workingDirOverride.trim().ifBlank { null },
                            launchCommand = launchCommand.trim().ifBlank { null },
                            launchArguments = parsedArgs,
                            nonSecretEnv = parsedEnv,
                        ),
                    )
                    onDismiss()
                },
                variant = StHubButtonVariant.PRIMARY,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("project_runtime_save_config_button"),
            )
        }
    }
}
