package com.example.ui.projects

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.automirrored.outlined.NoteAdd
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.filesystem.FileEntryDetails
import com.example.core.filesystem.FileSortOrder
import com.example.core.project.SyncDirection
import com.example.data.local.entity.ProjectEntity
import com.example.data.local.entity.SyncConflictEntity
import com.example.data.local.model.ConflictResolutionState
import com.example.data.local.model.ProjectStorageType
import com.example.data.local.model.SyncState
import com.example.engine.runtime.InstalledRuntimeRecord
import com.example.engine.runtime.ProjectRuntimeConfig
import com.example.engine.runtime.ProjectRuntimeResolution
import com.example.engine.runtime.RuntimeLaunchSpec
import com.example.engine.runtime.RuntimePackage
import com.example.ui.components.StHubBadge
import com.example.ui.components.StHubBottomSheet
import com.example.ui.components.StHubButton
import com.example.ui.components.StHubButtonVariant
import com.example.ui.components.StHubCard
import com.example.ui.components.StHubDialog
import com.example.ui.components.StHubIconButton
import com.example.ui.components.StHubLoadingIndicator
import com.example.ui.components.StHubStatusIndicator
import com.example.ui.components.StHubStatusTone
import com.example.ui.components.StHubSurfaceTier
import com.example.ui.components.StHubTextField
import com.example.ui.theme.StHubTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ProjectWorkspaceScreen(
    project: ProjectEntity,
    state: WorkspaceBrowserUiState,
    onCloseWorkspace: () -> Unit,
    onNavigateBreadcrumb: (String) -> Unit,
    onNavigateUp: () -> Boolean,
    onOpenDirectory: (FileEntryDetails) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSortOrderChange: (FileSortOrder) -> Unit,
    onCreateFile: (String) -> Unit,
    onCreateFolder: (String) -> Unit,
    onRenameEntry: (String, String) -> Unit,
    onToggleSelection: (String) -> Unit,
    onClearSelection: () -> Unit,
    onStageClipboard: (List<String>, FileClipboardMode) -> Unit,
    onPasteClipboard: () -> Unit,
    onClearClipboard: () -> Unit,
    onDeleteEntries: (List<String>) -> Unit,
    onSync: (SyncDirection) -> Unit,
    onResolveConflict: (SyncConflictEntity, ConflictResolutionState) -> Unit,
    onOpenFileInEditor: (FileEntryDetails) -> Unit = {},
    onOpenEditorShortcut: () -> Unit = {},
    runtimeResolution: ProjectRuntimeResolution? = null,
    installedRuntimes: List<InstalledRuntimeRecord> = emptyList(),
    launchSpecPreview: RuntimeLaunchSpec? = null,
    onAssignRuntimeProfile: (String, Boolean) -> Unit = { _, _ -> },
    onUnassignRuntimeProfile: (String) -> Unit = {},
    onSaveRuntimeConfig: (ProjectRuntimeConfig) -> Unit = {},
    onOpenRuntimeManager: () -> Unit = {},
    onInstallSuggestedRuntime: (RuntimePackage) -> Unit = {},
    onOpenWebPreview: () -> Unit = {},
    onOpenDependencyManager: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = StHubTheme.colors
    val spacing = StHubTheme.spacing

    BackHandler {
        if (!onNavigateUp()) {
            onCloseWorkspace()
        }
    }

    var showCreateFileDialog by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<FileEntryDetails?>(null) }
    var detailsTarget by remember { mutableStateOf<FileEntryDetails?>(null) }
    var pendingDeletePaths by remember { mutableStateOf<List<String>?>(null) }
    var showConflictsSheet by remember { mutableStateOf(false) }
    var showRuntimeConfigSheet by remember { mutableStateOf(false) }
    var sortMenuExpanded by remember { mutableStateOf(false) }

    val openConflicts = remember(state.workspaceWithConflicts) {
        state.workspaceWithConflicts?.conflicts
            ?.filter { it.resolutionState == ConflictResolutionState.OPEN }
            .orEmpty()
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .testTag("screen_project_workspace"),
            contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            item(key = "workspace_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                ) {
                    StHubIconButton(
                        icon = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = stringResource(R.string.workspace_back),
                        onClick = onCloseWorkspace,
                        modifier = Modifier.testTag("workspace_back_button"),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = project.name,
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = project.workingCopyPath,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    StHubBadge(
                        label = if (project.storageType == ProjectStorageType.EXTERNAL_LINKED) {
                            stringResource(R.string.projects_storage_external)
                        } else {
                            stringResource(R.string.projects_storage_internal)
                        },
                        tone = if (project.storageType == ProjectStorageType.EXTERNAL_LINKED) {
                            StHubStatusTone.ACCENT
                        } else {
                            StHubStatusTone.NEUTRAL
                        },
                    )
                    StHubIconButton(
                        icon = Icons.Outlined.Code,
                        contentDescription = stringResource(R.string.editor_open_short),
                        onClick = onOpenEditorShortcut,
                        modifier = Modifier.testTag("workspace_open_editor_button"),
                    )
                }
            }

            if (project.storageType == ProjectStorageType.EXTERNAL_LINKED) {
                item(key = "saf_sync_card") {
                    SafSyncPanel(
                        syncState = state.workspaceWithConflicts?.workspace?.syncState ?: SyncState.IN_SYNC,
                        lastSyncedAt = state.workspaceWithConflicts?.workspace?.lastSyncedAt,
                        openConflictsCount = openConflicts.size,
                        onSync = onSync,
                        onOpenConflicts = { showConflictsSheet = true },
                    )
                }
            }

            if (runtimeResolution != null) {
                item(key = "project_runtime_card") {
                    ProjectRuntimeCard(
                        project = project,
                        resolution = runtimeResolution,
                        launchSpecPreview = launchSpecPreview,
                        onOpenConfigSheet = { showRuntimeConfigSheet = true },
                        onOpenRuntimeManager = onOpenRuntimeManager,
                        onInstallSuggestedPackage = onInstallSuggestedRuntime,
                        onOpenWebPreview = onOpenWebPreview,
                        onOpenDependencyManager = onOpenDependencyManager,
                    )
                }
            }

            item(key = "browser_controls") {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        state.breadcrumbs.forEachIndexed { index, (relPath, label) ->
                            val isCurrent = index == state.breadcrumbs.lastIndex
                            Surface(
                                color = if (isCurrent) colors.surfaceLevel3 else colors.surfaceLevel1,
                                shape = StHubTheme.radii.tag,
                                border = BorderStroke(1.dp, colors.border),
                                modifier = Modifier
                                    .heightIn(min = 38.dp)
                                    .clickable { onNavigateBreadcrumb(relPath) },
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = if (index == 0) stringResource(R.string.workspace_root_crumb) else label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isCurrent) colors.textPrimary else colors.textSecondary,
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StHubTextField(
                            value = state.fileSearchQuery,
                            onValueChange = onSearchQueryChange,
                            placeholder = stringResource(R.string.workspace_search_files_hint),
                            leadingIcon = Icons.Outlined.Search,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("workspace_search_field"),
                        )
                        Box {
                            StHubIconButton(
                                icon = Icons.AutoMirrored.Outlined.Sort,
                                contentDescription = stringResource(R.string.cd_sort_files),
                                onClick = { sortMenuExpanded = true },
                                modifier = Modifier.testTag("workspace_sort_button"),
                            )
                            DropdownMenu(
                                expanded = sortMenuExpanded,
                                onDismissRequest = { sortMenuExpanded = false },
                                containerColor = colors.surfaceLevel2,
                            ) {
                                FileSortMenuItem(
                                    text = stringResource(R.string.workspace_sort_name_asc),
                                    selected = state.sortOrder == FileSortOrder.NAME_ASC,
                                    onClick = {
                                        sortMenuExpanded = false
                                        onSortOrderChange(FileSortOrder.NAME_ASC)
                                    },
                                )
                                FileSortMenuItem(
                                    text = stringResource(R.string.workspace_sort_name_desc),
                                    selected = state.sortOrder == FileSortOrder.NAME_DESC,
                                    onClick = {
                                        sortMenuExpanded = false
                                        onSortOrderChange(FileSortOrder.NAME_DESC)
                                    },
                                )
                                FileSortMenuItem(
                                    text = stringResource(R.string.workspace_sort_size_desc),
                                    selected = state.sortOrder == FileSortOrder.SIZE_DESC,
                                    onClick = {
                                        sortMenuExpanded = false
                                        onSortOrderChange(FileSortOrder.SIZE_DESC)
                                    },
                                )
                                FileSortMenuItem(
                                    text = stringResource(R.string.workspace_sort_modified_desc),
                                    selected = state.sortOrder == FileSortOrder.MODIFIED_DESC,
                                    onClick = {
                                        sortMenuExpanded = false
                                        onSortOrderChange(FileSortOrder.MODIFIED_DESC)
                                    },
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                    ) {
                        StHubButton(
                            text = stringResource(R.string.workspace_new_file),
                            onClick = { showCreateFileDialog = true },
                            variant = StHubButtonVariant.SECONDARY,
                            leadingIcon = Icons.AutoMirrored.Outlined.NoteAdd,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("workspace_new_file_button"),
                        )
                        StHubButton(
                            text = stringResource(R.string.workspace_new_folder),
                            onClick = { showCreateFolderDialog = true },
                            variant = StHubButtonVariant.SECONDARY,
                            leadingIcon = Icons.Outlined.CreateNewFolder,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("workspace_new_folder_button"),
                        )
                    }
                }
            }

            if (state.selectedPaths.isNotEmpty()) {
                item(key = "selection_bar") {
                    StHubCard(tier = StHubSurfaceTier.LEVEL_2, borderColor = colors.accent) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.workspace_multi_selected, state.selectedPaths.size),
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.textPrimary,
                            )
                            StHubIconButton(
                                icon = Icons.Outlined.Close,
                                contentDescription = stringResource(R.string.workspace_clear_selection),
                                onClick = onClearSelection,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                        ) {
                            StHubButton(
                                text = stringResource(R.string.workspace_copy_entry),
                                onClick = {
                                    onStageClipboard(state.selectedPaths.toList(), FileClipboardMode.COPY)
                                },
                                variant = StHubButtonVariant.GHOST,
                                leadingIcon = Icons.Outlined.ContentCopy,
                                modifier = Modifier.weight(1f),
                            )
                            StHubButton(
                                text = stringResource(R.string.workspace_move_entry),
                                onClick = {
                                    onStageClipboard(state.selectedPaths.toList(), FileClipboardMode.MOVE)
                                },
                                variant = StHubButtonVariant.GHOST,
                                leadingIcon = Icons.AutoMirrored.Outlined.DriveFileMove,
                                modifier = Modifier.weight(1f),
                            )
                            StHubButton(
                                text = stringResource(R.string.workspace_delete_selected),
                                onClick = { pendingDeletePaths = state.selectedPaths.toList() },
                                variant = StHubButtonVariant.PRIMARY,
                                leadingIcon = Icons.Outlined.DeleteOutline,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            state.clipboard?.let { clip ->
                item(key = "clipboard_bar") {
                    StHubCard(tier = StHubSurfaceTier.LEVEL_2) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            StHubButton(
                                text = if (clip.mode == FileClipboardMode.COPY) {
                                    stringResource(R.string.workspace_copy_here)
                                } else {
                                    stringResource(R.string.workspace_move_here)
                                },
                                onClick = onPasteClipboard,
                                variant = StHubButtonVariant.PRIMARY,
                                modifier = Modifier.weight(1f),
                            )
                            StHubButton(
                                text = stringResource(R.string.workspace_operation_cancel),
                                onClick = onClearClipboard,
                                variant = StHubButtonVariant.GHOST,
                            )
                        }
                    }
                }
            }

            if (state.isLoadingEntries) {
                item(key = "loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = spacing.xl),
                        contentAlignment = Alignment.Center,
                    ) {
                        StHubLoadingIndicator()
                    }
                }
            } else if (state.browserError != null) {
                item(key = "error") {
                    StHubCard(tier = StHubSurfaceTier.LEVEL_1, borderColor = colors.warning) {
                        Text(
                            text = state.browserError,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.warning,
                        )
                    }
                }
            } else if (state.entries.isEmpty()) {
                item(key = "empty_dir") {
                    StHubCard(tier = StHubSurfaceTier.LEVEL_1) {
                        Text(
                            text = stringResource(R.string.workspace_empty_dir),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary,
                        )
                    }
                }
            } else {
                items(
                    items = state.entries,
                    key = { it.path },
                ) { entry ->
                    FileEntryRow(
                        entry = entry,
                        selected = entry.path in state.selectedPaths,
                        onToggleSelect = { onToggleSelection(entry.path) },
                        onClick = {
                            if (entry.isDirectory) {
                                onOpenDirectory(entry)
                            } else {
                                onOpenFileInEditor(entry)
                            }
                        },
                        onOpenInEditor = { onOpenFileInEditor(entry) },
                        onRename = { renameTarget = entry },
                        onCopy = { onStageClipboard(listOf(entry.path), FileClipboardMode.COPY) },
                        onMove = { onStageClipboard(listOf(entry.path), FileClipboardMode.MOVE) },
                        onDetails = { detailsTarget = entry },
                        onDelete = { pendingDeletePaths = listOf(entry.path) },
                    )
                }
            }
        }
    }

    if (showCreateFileDialog) {
        SingleNameInputDialog(
            title = stringResource(R.string.workspace_new_file),
            hint = stringResource(R.string.workspace_entry_name_hint),
            confirmLabel = stringResource(R.string.projects_action_create),
            onDismiss = { showCreateFileDialog = false },
            onConfirm = { name ->
                showCreateFileDialog = false
                onCreateFile(name)
            },
        )
    }

    if (showCreateFolderDialog) {
        SingleNameInputDialog(
            title = stringResource(R.string.workspace_new_folder),
            hint = stringResource(R.string.workspace_entry_name_hint),
            confirmLabel = stringResource(R.string.projects_action_create),
            onDismiss = { showCreateFolderDialog = false },
            onConfirm = { name ->
                showCreateFolderDialog = false
                onCreateFolder(name)
            },
        )
    }

    renameTarget?.let { target ->
        SingleNameInputDialog(
            title = stringResource(R.string.workspace_rename_entry),
            hint = stringResource(R.string.workspace_entry_name_hint),
            initialValue = target.name,
            confirmLabel = stringResource(R.string.workspace_rename_entry),
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                renameTarget = null
                onRenameEntry(target.path, newName)
            },
        )
    }

    pendingDeletePaths?.let { paths ->
        StHubDialog(
            title = stringResource(R.string.workspace_delete_entry),
            onDismissRequest = { pendingDeletePaths = null },
            confirmText = stringResource(R.string.projects_delete_confirm),
            onConfirm = {
                pendingDeletePaths = null
                onDeleteEntries(paths)
            },
        ) {
            Text(
                text = stringResource(R.string.workspace_confirm_delete_files, paths.size),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
            )
        }
    }

    detailsTarget?.let { entry ->
        StHubDialog(
            title = stringResource(R.string.workspace_details_title),
            onDismissRequest = { detailsTarget = null },
        ) {
            Text(entry.name, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
            Text(entry.path, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
            Text(
                text = if (entry.isDirectory) "Папка" else "Размер: ${formatByteSize(entry.sizeBytes)}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
            Text(
                text = "Изменён: ${formatTimestamp(entry.lastModifiedEpochMs)}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
            if (entry.extension.isNotEmpty()) {
                StHubBadge(label = ".${entry.extension}", tone = StHubStatusTone.NEUTRAL)
            }
        }
    }

    if (showConflictsSheet) {
        StHubBottomSheet(
            onDismissRequest = { showConflictsSheet = false },
            title = stringResource(R.string.workspace_conflicts_title),
        ) {
            if (openConflicts.isEmpty()) {
                Text(
                    text = "Открытых конфликтов нет",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                )
            } else {
                openConflicts.forEach { conflict ->
                    StHubCard(tier = StHubSurfaceTier.LEVEL_2) {
                        Text(
                            text = conflict.relativePath,
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary,
                        )
                        Text(
                            text = conflict.conflictReason,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.warning,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                        ) {
                            StHubButton(
                                text = stringResource(R.string.workspace_conflict_keep_local),
                                onClick = {
                                    onResolveConflict(conflict, ConflictResolutionState.KEEP_LOCAL)
                                },
                                variant = StHubButtonVariant.PRIMARY,
                                modifier = Modifier.weight(1f),
                            )
                            StHubButton(
                                text = stringResource(R.string.workspace_conflict_keep_source),
                                onClick = {
                                    onResolveConflict(conflict, ConflictResolutionState.KEEP_SOURCE)
                                },
                                variant = StHubButtonVariant.SECONDARY,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showRuntimeConfigSheet && runtimeResolution != null) {
        ProjectRuntimeConfigSheet(
            resolution = runtimeResolution,
            allInstalled = installedRuntimes,
            onAssignProfile = onAssignRuntimeProfile,
            onUnassignProfile = onUnassignRuntimeProfile,
            onSaveConfig = onSaveRuntimeConfig,
            onDismiss = { showRuntimeConfigSheet = false },
        )
    }
}

@Composable
private fun SafSyncPanel(
    syncState: SyncState,
    lastSyncedAt: Long?,
    openConflictsCount: Int,
    onSync: (SyncDirection) -> Unit,
    onOpenConflicts: () -> Unit,
) {
    val colors = StHubTheme.colors
    val spacing = StHubTheme.spacing
    val (label, tone) = when (syncState) {
        SyncState.IN_SYNC -> stringResource(R.string.projects_sync_in_sync) to StHubStatusTone.ACTIVE
        SyncState.PENDING_CHANGES -> "Есть изменения" to StHubStatusTone.INFO
        SyncState.SYNCING -> stringResource(R.string.projects_sync_syncing) to StHubStatusTone.INFO
        SyncState.CONFLICT -> stringResource(R.string.projects_sync_conflict, openConflictsCount) to StHubStatusTone.WARNING
        SyncState.ERROR -> stringResource(R.string.projects_sync_error) to StHubStatusTone.WARNING
    }

    StHubCard(tier = StHubSurfaceTier.LEVEL_1) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.workspace_sync_section),
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary,
            )
            StHubStatusIndicator(label = label, tone = tone)
        }
        if (lastSyncedAt != null) {
            Text(
                text = "Последняя синхронизация: ${formatTimestamp(lastSyncedAt)}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            StHubButton(
                text = stringResource(R.string.workspace_sync_bidirectional),
                onClick = { onSync(SyncDirection.BIDIRECTIONAL) },
                variant = StHubButtonVariant.PRIMARY,
                leadingIcon = Icons.Outlined.Sync,
                modifier = Modifier
                    .weight(1f)
                    .testTag("workspace_sync_button"),
            )
            StHubButton(
                text = stringResource(R.string.workspace_sync_pull),
                onClick = { onSync(SyncDirection.PULL_FROM_ORIGINAL) },
                variant = StHubButtonVariant.GHOST,
                modifier = Modifier.weight(1f),
            )
            StHubButton(
                text = stringResource(R.string.workspace_sync_push),
                onClick = { onSync(SyncDirection.PUSH_TO_ORIGINAL) },
                variant = StHubButtonVariant.GHOST,
                modifier = Modifier.weight(1f),
            )
        }
        if (openConflictsCount > 0) {
            StHubButton(
                text = stringResource(R.string.workspace_sync_conflicts_btn, openConflictsCount),
                onClick = onOpenConflicts,
                variant = StHubButtonVariant.SECONDARY,
                leadingIcon = Icons.Outlined.WarningAmber,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("workspace_conflicts_button"),
            )
        }
    }
}

@Composable
private fun FileEntryRow(
    entry: FileEntryDetails,
    selected: Boolean,
    onToggleSelect: () -> Unit,
    onClick: () -> Unit,
    onOpenInEditor: () -> Unit,
    onRename: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onDetails: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = StHubTheme.colors
    var menuExpanded by remember { mutableStateOf(false) }

    StHubCard(
        tier = if (selected) StHubSurfaceTier.LEVEL_2 else StHubSurfaceTier.LEVEL_1,
        borderColor = if (selected) colors.accent else null,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Checkbox(
                checked = selected,
                onCheckedChange = { onToggleSelect() },
                colors = CheckboxDefaults.colors(
                    checkedColor = colors.accent,
                    uncheckedColor = colors.inactive,
                    checkmarkColor = colors.onAccent,
                ),
            )
            Icon(
                imageVector = if (entry.isDirectory) {
                    Icons.Outlined.Folder
                } else {
                    Icons.AutoMirrored.Outlined.InsertDriveFile
                },
                contentDescription = null,
                tint = if (entry.isDirectory) colors.accent else colors.textSecondary,
                modifier = Modifier.size(20.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = if (entry.isDirectory) {
                    formatTimestamp(entry.lastModifiedEpochMs)
                } else {
                    "${formatByteSize(entry.sizeBytes)} · ${formatTimestamp(entry.lastModifiedEpochMs)}"
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (entry.isHidden) {
                StHubBadge(label = "hidden", tone = StHubStatusTone.NEUTRAL)
            }
            Box {
                StHubIconButton(
                    icon = Icons.Outlined.MoreVert,
                    contentDescription = stringResource(R.string.cd_file_menu),
                    onClick = { menuExpanded = true },
                )
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = colors.surfaceLevel2,
                ) {
                    if (!entry.isDirectory) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.editor_open_in_editor)) },
                            leadingIcon = { Icon(Icons.Outlined.Code, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onOpenInEditor()
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.workspace_rename_entry)) },
                        onClick = {
                            menuExpanded = false
                            onRename()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.workspace_copy_entry)) },
                        onClick = {
                            menuExpanded = false
                            onCopy()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.workspace_move_entry)) },
                        onClick = {
                            menuExpanded = false
                            onMove()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.workspace_details_entry)) },
                        leadingIcon = { Icon(Icons.Outlined.Info, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onDetails()
                        },
                    )
                    HorizontalDivider(color = colors.border)
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.workspace_delete_entry), color = colors.accent) },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun FileSortMenuItem(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = StHubTheme.colors
    DropdownMenuItem(
        text = {
            Text(
                text = text,
                color = if (selected) colors.accent else colors.textPrimary,
            )
        },
        onClick = onClick,
    )
}

@Composable
private fun SingleNameInputDialog(
    title: String,
    hint: String,
    confirmLabel: String,
    initialValue: String = "",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember(initialValue) { mutableStateOf(initialValue) }
    StHubDialog(
        title = title,
        onDismissRequest = onDismiss,
        confirmText = confirmLabel,
        onConfirm = {
            if (value.trim().isNotEmpty()) onConfirm(value.trim())
        },
    ) {
        StHubTextField(
            value = value,
            onValueChange = { value = it },
            placeholder = hint,
            modifier = Modifier.testTag("single_name_input_field"),
        )
    }
}

private fun formatByteSize(bytes: Long): String = when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
    else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}

private fun formatTimestamp(epochMs: Long): String = runCatching {
    SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(epochMs))
}.getOrDefault("--")
