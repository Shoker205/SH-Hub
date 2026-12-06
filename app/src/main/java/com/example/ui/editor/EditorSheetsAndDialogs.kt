package com.example.ui.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import com.example.engine.editor.EditorLanguageDescriptor
import com.example.engine.editor.EditorSettings
import com.example.engine.editor.OpenEditorFileOutcome
import com.example.ui.components.StHubBadge
import com.example.ui.components.StHubBottomSheet
import com.example.ui.components.StHubButton
import com.example.ui.components.StHubButtonVariant
import com.example.ui.components.StHubDialog
import com.example.ui.components.StHubSegmentedControl
import com.example.ui.components.StHubStatusTone
import com.example.ui.components.StHubTextField
import com.example.ui.theme.StHubTheme
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun EditorUnsavedChangesDialog(
    prompt: EditorClosePrompt,
    onSaveAndClose: () -> Unit,
    onDiscardAndClose: () -> Unit,
    onCancel: () -> Unit,
) {
    val colors = StHubTheme.colors
    val spacing = StHubTheme.spacing
    val message = when (prompt) {
        is EditorClosePrompt.SingleTab ->
            stringResource(R.string.editor_unsaved_single, prompt.tab.fileName)
        is EditorClosePrompt.CloseAllTabs ->
            stringResource(R.string.editor_unsaved_multi, prompt.dirtyCount)
    }

    StHubDialog(
        title = stringResource(R.string.editor_unsaved_title),
        onDismissRequest = onCancel,
        dismissText = stringResource(R.string.workspace_operation_cancel),
        confirmText = stringResource(R.string.editor_save),
        onConfirm = onSaveAndClose,
        modifier = Modifier.testTag("editor_unsaved_dialog"),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = spacing.xs),
            horizontalArrangement = Arrangement.Start,
        ) {
            StHubButton(
                text = stringResource(R.string.editor_discard_changes),
                onClick = onDiscardAndClose,
                variant = StHubButtonVariant.SECONDARY,
                modifier = Modifier.testTag("editor_discard_close_button"),
            )
        }
    }
}

@Composable
fun EditorDraftRecoveryDialog(
    prompt: OpenEditorFileOutcome.DraftRecoveryAvailable,
    onRestore: () -> Unit,
    onDiscardDraft: () -> Unit,
) {
    val colors = StHubTheme.colors
    StHubDialog(
        title = stringResource(R.string.editor_draft_title),
        onDismissRequest = onDiscardDraft,
        dismissText = stringResource(R.string.editor_draft_discard),
        confirmText = stringResource(R.string.editor_draft_restore),
        onConfirm = onRestore,
        modifier = Modifier.testTag("editor_draft_recovery_dialog"),
    ) {
        Text(
            text = stringResource(R.string.editor_draft_message, prompt.loadedFile.displayName),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary,
        )
    }
}

@Composable
fun EditorLargeFileDialog(
    prompt: OpenEditorFileOutcome.LargeFileRequiresConfirmation,
    onConfirmOpen: () -> Unit,
    onCancel: () -> Unit,
) {
    val colors = StHubTheme.colors
    val formattedSize = String.format(Locale.US, "%.2f MB", prompt.sizeBytes / (1024.0 * 1024.0))
    StHubDialog(
        title = stringResource(R.string.editor_large_file_title),
        onDismissRequest = onCancel,
        dismissText = stringResource(R.string.workspace_operation_cancel),
        confirmText = stringResource(R.string.editor_large_file_confirm),
        onConfirm = onConfirmOpen,
    ) {
        Text(
            text = stringResource(R.string.editor_large_file_message, prompt.fileName, formattedSize),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary,
        )
    }
}

@Composable
fun EditorJumpToLineDialog(
    totalLines: Int,
    onJump: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var lineInput by remember { mutableStateOf("") }
    StHubDialog(
        title = stringResource(R.string.editor_jump_to_line),
        onDismissRequest = onDismiss,
        confirmText = stringResource(R.string.editor_jump_action),
        onConfirm = {
            val parsed = lineInput.trim().toIntOrNull()
            if (parsed != null && parsed >= 1) {
                onJump(parsed)
                onDismiss()
            }
        },
        modifier = Modifier.testTag("editor_jump_dialog"),
    ) {
        StHubTextField(
            value = lineInput,
            onValueChange = { raw -> lineInput = raw.filter { it.isDigit() } },
            placeholder = stringResource(R.string.editor_jump_line_hint, totalLines.coerceAtLeast(1)),
            modifier = Modifier.testTag("editor_jump_line_input"),
        )
    }
}

@Composable
fun EditorCreateFileDialog(
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    StHubDialog(
        title = stringResource(R.string.editor_new_file),
        onDismissRequest = onDismiss,
        confirmText = stringResource(R.string.projects_action_create),
        onConfirm = {
            if (name.trim().isNotEmpty()) {
                onCreate(name.trim())
                onDismiss()
            }
        },
    ) {
        StHubTextField(
            value = name,
            onValueChange = { name = it },
            placeholder = stringResource(R.string.workspace_entry_name_hint),
            modifier = Modifier.testTag("editor_new_file_input"),
        )
    }
}

@Composable
fun EditorLanguagePickerSheet(
    languages: List<EditorLanguageDescriptor>,
    selectedLanguageId: String?,
    onSelect: (EditorLanguageDescriptor) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = StHubTheme.colors
    val radii = StHubTheme.radii

    StHubBottomSheet(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.editor_language),
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 380.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(languages, key = { it.id }) { lang ->
                val isSelected = lang.id.equals(selectedLanguageId, ignoreCase = true)
                Surface(
                    color = if (isSelected) colors.surfaceLevel3 else colors.surfaceLevel2,
                    shape = radii.control,
                    border = BorderStroke(1.dp, if (isSelected) colors.accent else colors.border),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("editor_lang_${lang.id}")
                        .clickable {
                            onSelect(lang)
                            onDismiss()
                        },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = lang.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary,
                        )
                        StHubBadge(
                            label = lang.extensions.take(3).joinToString(" ") { ".$it" }
                                .ifBlank { "text" },
                            tone = if (isSelected) StHubStatusTone.ACCENT else StHubStatusTone.NEUTRAL,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun EditorSettingsSheet(
    settings: EditorSettings,
    onUpdateSettings: ((EditorSettings) -> EditorSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = StHubTheme.colors
    val spacing = StHubTheme.spacing

    StHubBottomSheet(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.editor_settings),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Text(
                text = stringResource(R.string.editor_setting_font_size, settings.fontSizeSp.roundToInt()),
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary,
            )
            Slider(
                value = settings.fontSizeSp,
                onValueChange = { value ->
                    val rounded = value.roundToInt().toFloat()
                    onUpdateSettings { it.copy(fontSizeSp = rounded) }
                },
                valueRange = EditorSettings.MIN_FONT_SIZE_SP..EditorSettings.MAX_FONT_SIZE_SP,
                colors = SliderDefaults.colors(
                    thumbColor = colors.accent,
                    activeTrackColor = colors.accent,
                    inactiveTrackColor = colors.surfaceLevel3,
                ),
            )

            Text(
                text = stringResource(R.string.editor_setting_tab_size),
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary,
            )
            StHubSegmentedControl(
                options = listOf(2 to "2", 4 to "4", 8 to "8"),
                selected = settings.tabSize,
                onSelect = { size -> onUpdateSettings { it.copy(tabSize = size) } },
                tagPrefix = "editor_tab_size",
            )

            EditorSettingToggleRow(
                title = stringResource(R.string.editor_setting_word_wrap),
                checked = settings.wordWrap,
                onCheckedChange = { v -> onUpdateSettings { it.copy(wordWrap = v) } },
            )
            EditorSettingToggleRow(
                title = stringResource(R.string.editor_setting_line_numbers),
                checked = settings.lineNumbersEnabled,
                onCheckedChange = { v -> onUpdateSettings { it.copy(lineNumbersEnabled = v) } },
            )
            EditorSettingToggleRow(
                title = stringResource(R.string.editor_setting_highlight_line),
                checked = settings.highlightCurrentLine,
                onCheckedChange = { v -> onUpdateSettings { it.copy(highlightCurrentLine = v) } },
            )
            EditorSettingToggleRow(
                title = stringResource(R.string.editor_setting_auto_pairs),
                checked = settings.autoClosePairs,
                onCheckedChange = { v -> onUpdateSettings { it.copy(autoClosePairs = v) } },
            )
            EditorSettingToggleRow(
                title = stringResource(R.string.editor_setting_autocomplete),
                checked = settings.autoCompleteEnabled,
                onCheckedChange = { v -> onUpdateSettings { it.copy(autoCompleteEnabled = v) } },
            )
            EditorSettingToggleRow(
                title = stringResource(R.string.editor_setting_autosave),
                checked = settings.autoSaveEnabled,
                onCheckedChange = { v -> onUpdateSettings { it.copy(autoSaveEnabled = v) } },
            )
            EditorSettingToggleRow(
                title = stringResource(R.string.editor_setting_symbol_bar),
                checked = settings.showSymbolBar,
                onCheckedChange = { v -> onUpdateSettings { it.copy(showSymbolBar = v) } },
            )
        }
    }
}

@Composable
private fun EditorSettingToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = StHubTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.onAccent,
                checkedTrackColor = colors.accent,
                uncheckedThumbColor = colors.textSecondary,
                uncheckedTrackColor = colors.surfaceLevel3,
            ),
        )
    }
}
