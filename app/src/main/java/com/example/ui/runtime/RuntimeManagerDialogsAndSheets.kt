package com.example.ui.runtime

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.entity.RuntimeEnvironmentEntity
import com.example.data.local.model.RuntimeInstallStatus
import com.example.engine.runtime.RuntimeRemovalImpact
import com.example.engine.runtime.RuntimeValidationReport
import com.example.ui.components.StHubBottomSheet
import com.example.ui.components.StHubButton
import com.example.ui.components.StHubButtonVariant
import com.example.ui.components.StHubCard
import com.example.ui.components.StHubDialog
import com.example.ui.components.StHubIconButton
import com.example.ui.components.StHubInAppBanner
import com.example.ui.components.StHubStatusIndicator
import com.example.ui.components.StHubStatusTone
import com.example.ui.components.StHubSurfaceTier
import com.example.ui.components.StHubTextField
import com.example.ui.theme.StHubTheme

@Composable
fun InstallConfirmationDialog(
    prompt: InstallConfirmationPrompt,
    onDismiss: () -> Unit,
    onConfirm: (allowCellularOverride: Boolean) -> Unit,
) {
    val colors = StHubTheme.colors
    var allowCellular by remember(prompt.pkg.id) { mutableStateOf(false) }
    val compat = prompt.compatibility
    val canConfirm = compat.isCompatible && (prompt.mobileNetworkWarning == null || allowCellular)

    StHubDialog(
        title = stringResource(R.string.runtime_confirm_install_title),
        onDismissRequest = onDismiss,
        confirmText = if (canConfirm) stringResource(R.string.runtime_confirm_install_btn) else null,
        onConfirm = if (canConfirm) { { onConfirm(allowCellular) } } else null,
    ) {
        Text(
            text = prompt.pkg.displayName,
            style = MaterialTheme.typography.titleMedium,
            color = colors.textPrimary,
        )
        Text(
            text = "Версия: ${prompt.pkg.version} · ABI: ${prompt.pkg.architecture}",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
        )
        Text(
            text = "Размер загрузки: ${formatSize(prompt.pkg.downloadSizeBytes)} · После установки: ~${formatSize(prompt.pkg.estimatedInstalledSizeBytes)}",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
        )
        if (compat.freeSpaceBytes > 0L) {
            Text(
                text = "Свободно на диске: ${formatSize(compat.freeSpaceBytes)}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
            )
        }
        compat.blockingReasons.forEach { reason ->
            StHubInAppBanner(
                title = "Несовместимость",
                message = reason,
                icon = Icons.Outlined.WarningAmber,
            )
        }
        compat.warnings.forEach { warning ->
            Text(
                text = "• $warning",
                style = MaterialTheme.typography.labelSmall,
                color = colors.warning,
            )
        }
        prompt.mobileNetworkWarning?.let { mobileWarn ->
            StHubInAppBanner(
                title = "Мобильная сеть",
                message = mobileWarn,
                icon = Icons.Outlined.WarningAmber,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { allowCellular = !allowCellular },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Checkbox(
                    checked = allowCellular,
                    onCheckedChange = { allowCellular = it },
                    colors = CheckboxDefaults.colors(
                        checkedColor = colors.accent,
                        uncheckedColor = colors.inactive,
                        checkmarkColor = colors.onAccent,
                    ),
                )
                Text(
                    text = "Разрешить загрузку по мобильной сети для этой установки",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textPrimary,
                )
            }
        }
    }
}

@Composable
fun RuntimeValidationDialog(
    report: RuntimeValidationReport,
    onDismiss: () -> Unit,
) {
    val colors = StHubTheme.colors
    val tone = if (report.status == RuntimeInstallStatus.VERIFIED) StHubStatusTone.ACTIVE else StHubStatusTone.WARNING
    StHubDialog(
        title = stringResource(R.string.runtime_verification_title),
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = report.runtimeId,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textSecondary,
                    modifier = Modifier.weight(1f),
                )
                StHubStatusIndicator(
                    label = report.status.name,
                    tone = tone,
                )
            }
            Text(
                text = report.summary,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textPrimary,
            )
            report.compatibility.elfSummary?.let { elf ->
                Text(
                    text = "Формат бинарника: $elf",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                )
            }
            Text(
                text = "Файл: ${if (report.executableExists) "найден" else "нет"} · Чтение: ${report.executableReadable} · +x: ${report.executableFlagSet}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
            )
            if (report.commandExecuted.isNotEmpty()) {
                StHubCard(tier = StHubSurfaceTier.LEVEL_2) {
                    Text(
                        text = "Команда: ${report.commandExecuted.joinToString(" ")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = "Код выхода: ${report.exitCode?.toString() ?: "не запущен"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary,
                    )
                    if (report.stdoutPreview.isNotBlank()) {
                        Text(
                            text = "STDOUT:\n${report.stdoutPreview}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.success,
                        )
                    }
                    if (report.stderrPreview.isNotBlank()) {
                        Text(
                            text = "STDERR:\n${report.stderrPreview}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.warning,
                        )
                    }
                }
            }
            if (report.availableSystemCommands.isNotEmpty()) {
                Text(
                    text = "Доступные системные утилиты: ${report.availableSystemCommands.joinToString(", ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                )
            }
        }
    }
}

@Composable
fun RuntimeRemovalConfirmationDialog(
    impact: RuntimeRemovalImpact,
    onDismiss: () -> Unit,
    onConfirmForce: () -> Unit,
) {
    val colors = StHubTheme.colors
    StHubDialog(
        title = stringResource(R.string.runtime_remove_confirm_title),
        onDismissRequest = onDismiss,
        confirmText = stringResource(R.string.runtime_remove_force_btn),
        onConfirm = onConfirmForce,
    ) {
        Text(
            text = impact.displayName,
            style = MaterialTheme.typography.titleMedium,
            color = colors.textPrimary,
        )
        if (impact.activeProcessNames.isNotEmpty()) {
            StHubInAppBanner(
                title = "Активные процессы",
                message = "Используется процессами: ${impact.activeProcessNames.joinToString()}",
                icon = Icons.Outlined.WarningAmber,
            )
        }
        if (impact.assignedProjectNames.isNotEmpty()) {
            StHubInAppBanner(
                title = "Назначено проектам",
                message = "Привязано к проектам: ${impact.assignedProjectNames.joinToString()}",
                icon = Icons.Outlined.WarningAmber,
            )
        }
    }
}

@Composable
fun RuntimeEnvironmentSheet(
    runtimeId: String,
    entries: List<RuntimeEnvironmentEntity>,
    onAddEntry: (key: String, value: String) -> Unit,
    onDeleteEntry: (key: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = StHubTheme.colors
    var keyInput by remember(runtimeId) { mutableStateOf("") }
    var valueInput by remember(runtimeId) { mutableStateOf("") }

    StHubBottomSheet(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.runtime_env_title),
    ) {
        Text(
            text = "Переменные окружения для $runtimeId (чувствительные ключи скрываются через SecretSanitizer).",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StHubTextField(
                value = keyInput,
                onValueChange = { keyInput = it },
                placeholder = "KEY (напр. FLASK_ENV)",
                modifier = Modifier
                    .weight(1f)
                    .testTag("runtime_env_key_input"),
            )
            StHubTextField(
                value = valueInput,
                onValueChange = { valueInput = it },
                placeholder = "VALUE",
                modifier = Modifier
                    .weight(1f)
                    .testTag("runtime_env_value_input"),
            )
        }
        StHubButton(
            text = stringResource(R.string.runtime_env_add),
            onClick = {
                if (keyInput.isNotBlank()) {
                    onAddEntry(keyInput.trim(), valueInput)
                    keyInput = ""
                    valueInput = ""
                }
            },
            variant = StHubButtonVariant.PRIMARY,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("runtime_env_add_button"),
        )
        HorizontalDivider(color = colors.border)
        if (entries.isEmpty()) {
            Text(
                text = "Пользовательские переменные пока не заданы.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
        } else {
            entries.forEach { entry ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = entry.envKey,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textPrimary,
                        )
                        Text(
                            text = if (entry.isSecretBacked) "••• (Secret-ссылка)" else entry.envValueOrPlaceholder,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                        )
                    }
                    StHubIconButton(
                        icon = Icons.Outlined.DeleteOutline,
                        contentDescription = stringResource(R.string.workspace_delete_entry),
                        onClick = { onDeleteEntry(entry.envKey) },
                    )
                }
            }
        }
    }
}
