package com.example.ui.projects

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.filesystem.FileEntryDetails
import com.example.core.project.ProjectTemplateType
import com.example.data.local.entity.ProjectEntity
import com.example.data.local.model.ProjectStatus
import com.example.data.local.model.ProjectStorageType
import com.example.engine.runtime.RuntimePackage
import com.example.ui.components.StHubBadge
import com.example.ui.components.StHubButton
import com.example.ui.components.StHubButtonVariant
import com.example.ui.components.StHubCard
import com.example.ui.components.StHubDialog
import com.example.ui.components.StHubIconButton
import com.example.ui.components.StHubInAppBanner
import com.example.ui.components.StHubProgressBar
import com.example.ui.components.StHubSegmentedControl
import com.example.ui.components.StHubStatusIndicator
import com.example.ui.components.StHubStatusTone
import com.example.ui.components.StHubSurfaceTier
import com.example.ui.components.StHubTextField
import com.example.ui.theme.StHubTheme

private enum class CreateProjectMode {
    INTERNAL,
    EXTERNAL_SAF,
}

@Composable
fun ProjectsScreen(
    viewModel: ProjectsViewModel,
    onOpenFileInEditor: (ProjectEntity, String, FileEntryDetails) -> Unit = { _, _, _ -> },
    onOpenEditor: (ProjectEntity?, String) -> Unit = { _, _ -> },
    onOpenRuntimeManager: () -> Unit = {},
    onInstallSuggestedRuntime: (RuntimePackage) -> Unit = {},
    onOpenWebPreview: (ProjectEntity) -> Unit = {},
    onOpenDependencyManager: (ProjectEntity) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val listState by viewModel.listUiState.collectAsStateWithLifecycle()
    val workspaceState by viewModel.workspaceUiState.collectAsStateWithLifecycle()
    val operationProgress by viewModel.operationProgress.collectAsStateWithLifecycle()
    val deletionPrompt by viewModel.deletionPrompt.collectAsStateWithLifecycle()
    val runtimeResolution by viewModel.projectRuntimeResolution.collectAsStateWithLifecycle()
    val installedRuntimes by viewModel.installedRuntimes.collectAsStateWithLifecycle()
    val launchSpecPreview by viewModel.launchSpecPreview.collectAsStateWithLifecycle()

    var showCreateDialog by remember { mutableStateOf(false) }
    var pendingSafCustomName by remember { mutableStateOf("") }
    var pendingSafDescription by remember { mutableStateOf("") }
    var renameProjectTarget by remember { mutableStateOf<ProjectEntity?>(null) }
    var exportProjectTarget by remember { mutableStateOf<ProjectEntity?>(null) }
    var exportExcludeHeavy by remember { mutableStateOf(true) }

    val zipImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importZipFromUri(uri)
        }
    }

    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.connectExternalSafProject(
                treeUri = uri,
                customName = pendingSafCustomName.takeIf { it.isNotBlank() },
                description = pendingSafDescription,
            )
            pendingSafCustomName = ""
            pendingSafDescription = ""
        }
    }

    val zipExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri: Uri? ->
        val project = exportProjectTarget
        if (uri != null && project != null) {
            viewModel.exportProjectToUri(project, uri, exportExcludeHeavy)
            exportProjectTarget = null
        }
    }

    val openedProject = workspaceState.project
    if (openedProject != null) {
        ProjectWorkspaceScreen(
            project = openedProject,
            state = workspaceState,
            onCloseWorkspace = viewModel::closeWorkspace,
            onNavigateBreadcrumb = viewModel::navigateToBreadcrumb,
            onNavigateUp = viewModel::navigateUp,
            onOpenDirectory = viewModel::openDirectory,
            onSearchQueryChange = viewModel::setFileSearchQuery,
            onSortOrderChange = viewModel::setFileSortOrder,
            onCreateFile = viewModel::createFile,
            onCreateFolder = viewModel::createFolder,
            onRenameEntry = viewModel::renameEntry,
            onToggleSelection = viewModel::toggleSelection,
            onClearSelection = viewModel::clearSelection,
            onStageClipboard = viewModel::stageClipboard,
            onPasteClipboard = viewModel::pasteClipboardHere,
            onClearClipboard = viewModel::clearClipboard,
            onDeleteEntries = viewModel::deleteEntries,
            onSync = viewModel::syncWorkspace,
            onResolveConflict = viewModel::resolveConflict,
            onOpenFileInEditor = { file ->
                onOpenFileInEditor(openedProject, workspaceState.currentRelativeDir, file)
            },
            onOpenEditorShortcut = {
                onOpenEditor(openedProject, workspaceState.currentRelativeDir)
            },
            runtimeResolution = runtimeResolution,
            installedRuntimes = installedRuntimes,
            launchSpecPreview = launchSpecPreview,
            onAssignRuntimeProfile = viewModel::assignRuntimeProfile,
            onUnassignRuntimeProfile = viewModel::unassignRuntimeProfile,
            onSaveRuntimeConfig = viewModel::updateProjectRuntimeConfig,
            onOpenRuntimeManager = onOpenRuntimeManager,
            onInstallSuggestedRuntime = onInstallSuggestedRuntime,
            onOpenWebPreview = { onOpenWebPreview(openedProject) },
            onOpenDependencyManager = { onOpenDependencyManager(openedProject) },
            modifier = modifier,
        )
    } else {
        ProjectsListContent(
            state = listState,
            onSelectTab = viewModel::selectTab,
            onSearchQueryChange = viewModel::setProjectSearchQuery,
            onOpenCreate = { showCreateDialog = true },
            onImportZip = {
                zipImportLauncher.launch(
                    arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"),
                )
            },
            onConnectSaf = { safFolderLauncher.launch(null) },
            onOpenEditorStandalone = { onOpenEditor(null, "") },
            onOpenProject = viewModel::openProject,
            onRenameProject = { renameProjectTarget = it },
            onExportProject = { exportProjectTarget = it },
            onArchiveProject = { viewModel.archiveProject(it.id) },
            onRestoreProject = { viewModel.restoreProject(it.id) },
            onDeleteProject = viewModel::requestDeleteProject,
            modifier = modifier,
        )
    }

    if (showCreateDialog) {
        CreateProjectDialog(
            onDismiss = { showCreateDialog = false },
            onCreateInternal = { name, type, desc ->
                showCreateDialog = false
                viewModel.createInternalProject(name, type, desc)
            },
            onPickSafFolder = { name, desc ->
                showCreateDialog = false
                pendingSafCustomName = name
                pendingSafDescription = desc
                safFolderLauncher.launch(null)
            },
        )
    }

    renameProjectTarget?.let { project ->
        var newName by remember(project.id) { mutableStateOf(project.name) }
        StHubDialog(
            title = stringResource(R.string.projects_rename_title),
            onDismissRequest = { renameProjectTarget = null },
            confirmText = stringResource(R.string.workspace_rename_entry),
            onConfirm = {
                if (newName.trim().isNotEmpty()) {
                    viewModel.renameProject(project.id, newName.trim())
                    renameProjectTarget = null
                }
            },
        ) {
            StHubTextField(
                value = newName,
                onValueChange = { newName = it },
                placeholder = stringResource(R.string.projects_field_name_hint),
                modifier = Modifier.testTag("rename_project_field"),
            )
        }
    }

    exportProjectTarget?.let { project ->
        val colors = StHubTheme.colors
        val spacing = StHubTheme.spacing
        StHubDialog(
            title = stringResource(R.string.projects_export_title),
            onDismissRequest = { exportProjectTarget = null },
        ) {
            Text(
                text = project.name,
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { exportExcludeHeavy = !exportExcludeHeavy },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Checkbox(
                    checked = exportExcludeHeavy,
                    onCheckedChange = { exportExcludeHeavy = it },
                    colors = CheckboxDefaults.colors(
                        checkedColor = colors.accent,
                        uncheckedColor = colors.inactive,
                        checkmarkColor = colors.onAccent,
                    ),
                )
                Text(
                    text = stringResource(R.string.projects_export_exclude_heavy),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }
            Text(
                text = stringResource(R.string.projects_export_git_preserved),
                style = MaterialTheme.typography.labelSmall,
                color = colors.inactive,
            )
            Column(
                modifier = Modifier.padding(top = spacing.xs),
                verticalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                StHubButton(
                    text = stringResource(R.string.projects_export_to_picker),
                    onClick = { zipExportLauncher.launch("${project.name}.zip") },
                    variant = StHubButtonVariant.PRIMARY,
                    modifier = Modifier.fillMaxWidth(),
                )
                StHubButton(
                    text = stringResource(R.string.projects_export_to_downloads),
                    onClick = {
                        exportProjectTarget = null
                        viewModel.exportProjectToDownloads(project, exportExcludeHeavy)
                    },
                    variant = StHubButtonVariant.SECONDARY,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    deletionPrompt?.let { prompt ->
        val colors = StHubTheme.colors
        var deleteWorkingCopy by remember(prompt.project.id) { mutableStateOf(true) }
        StHubDialog(
            title = stringResource(R.string.projects_delete_title),
            onDismissRequest = viewModel::dismissDeletePrompt,
            confirmText = stringResource(R.string.projects_delete_confirm),
            onConfirm = {
                viewModel.confirmDeleteProject(prompt.project.id, deleteWorkingCopy)
            },
        ) {
            Text(
                text = prompt.project.name,
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
            )
            if (prompt.impact.activeProcessCount > 0 || prompt.impact.serverCount > 0) {
                StHubInAppBanner(
                    title = "Связанные ресурсы",
                    message = stringResource(
                        R.string.projects_delete_warning_links,
                        prompt.impact.activeProcessCount,
                        prompt.impact.serverCount,
                    ),
                    icon = Icons.Outlined.WarningAmber,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { deleteWorkingCopy = !deleteWorkingCopy },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Checkbox(
                    checked = deleteWorkingCopy,
                    onCheckedChange = { deleteWorkingCopy = it },
                    colors = CheckboxDefaults.colors(
                        checkedColor = colors.accent,
                        uncheckedColor = colors.inactive,
                        checkmarkColor = colors.onAccent,
                    ),
                )
                Text(
                    text = stringResource(R.string.projects_delete_working_copy),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textPrimary,
                )
            }
            Text(
                text = stringResource(R.string.projects_delete_external_safe),
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
            )
        }
    }

    operationProgress?.let { op ->
        val colors = StHubTheme.colors
        StHubDialog(
            title = op.title,
            onDismissRequest = {},
            dismissText = stringResource(R.string.workspace_operation_cancel),
            confirmText = null,
            onConfirm = null,
        ) {
            Text(
                text = op.detail,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            StHubProgressBar(progress = null)
            if (op.processedCount > 0) {
                Text(
                    text = "Файлов: ${op.processedCount}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inactive,
                )
            }
            StHubButton(
                text = stringResource(R.string.workspace_operation_cancel),
                onClick = viewModel::cancelActiveOperation,
                variant = StHubButtonVariant.GHOST,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ProjectsListContent(
    state: ProjectsListUiState,
    onSelectTab: (ProjectsFilterTab) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onOpenCreate: () -> Unit,
    onImportZip: () -> Unit,
    onConnectSaf: () -> Unit,
    onOpenEditorStandalone: () -> Unit,
    onOpenProject: (ProjectEntity) -> Unit,
    onRenameProject: (ProjectEntity) -> Unit,
    onExportProject: (ProjectEntity) -> Unit,
    onArchiveProject: (ProjectEntity) -> Unit,
    onRestoreProject: (ProjectEntity) -> Unit,
    onDeleteProject: (ProjectEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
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
                .testTag("screen_projects"),
            contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            item(key = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.nav_projects),
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.textPrimary,
                        )
                        Text(
                            text = stringResource(R.string.projects_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                    }
                    StHubButton(
                        text = stringResource(R.string.editor_open_short),
                        onClick = onOpenEditorStandalone,
                        variant = StHubButtonVariant.GHOST,
                        leadingIcon = Icons.Outlined.Code,
                        modifier = Modifier.testTag("projects_open_editor_button"),
                    )
                }
            }

            item(key = "actions_bar") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                ) {
                    StHubButton(
                        text = stringResource(R.string.projects_action_create),
                        onClick = onOpenCreate,
                        variant = StHubButtonVariant.PRIMARY,
                        leadingIcon = Icons.Outlined.Add,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("projects_create_button"),
                    )
                    StHubButton(
                        text = stringResource(R.string.projects_action_import_zip),
                        onClick = onImportZip,
                        variant = StHubButtonVariant.SECONDARY,
                        leadingIcon = Icons.Outlined.FolderZip,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("projects_import_zip_button"),
                    )
                }
            }

            item(key = "saf_quick_connect") {
                StHubButton(
                    text = stringResource(R.string.projects_action_connect_saf),
                    onClick = onConnectSaf,
                    variant = StHubButtonVariant.GHOST,
                    leadingIcon = Icons.Outlined.CreateNewFolder,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("projects_connect_saf_button"),
                )
            }

            item(key = "search_and_tabs") {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    StHubTextField(
                        value = state.searchQuery,
                        onValueChange = onSearchQueryChange,
                        placeholder = stringResource(R.string.projects_search_hint),
                        leadingIcon = Icons.Outlined.Search,
                        modifier = Modifier.testTag("projects_filter_field"),
                    )
                    StHubSegmentedControl(
                        options = listOf(
                            ProjectsFilterTab.ACTIVE to stringResource(R.string.projects_tab_active, state.activeCount),
                            ProjectsFilterTab.ARCHIVED to stringResource(R.string.projects_tab_archived, state.archivedCount),
                        ),
                        selected = state.selectedTab,
                        onSelect = onSelectTab,
                        tagPrefix = "projects_tab",
                    )
                }
            }

            if (state.visibleProjects.isEmpty()) {
                item(key = "empty_projects") {
                    val (title, desc) = when {
                        state.searchQuery.isNotBlank() ->
                            stringResource(R.string.projects_empty_search_title) to
                                stringResource(R.string.projects_empty_search_desc)
                        state.selectedTab == ProjectsFilterTab.ARCHIVED ->
                            stringResource(R.string.projects_empty_archived_title) to
                                stringResource(R.string.projects_empty_archived_desc)
                        else ->
                            stringResource(R.string.projects_empty_active_title) to
                                stringResource(R.string.projects_empty_active_desc)
                    }
                    StHubCard(tier = StHubSurfaceTier.LEVEL_1) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                        )
                        Text(
                            text = desc,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                    }
                }
            } else {
                items(
                    items = state.visibleProjects,
                    key = { it.id },
                ) { project ->
                    ProjectCardItem(
                        project = project,
                        onOpen = { onOpenProject(project) },
                        onRename = { onRenameProject(project) },
                        onExport = { onExportProject(project) },
                        onArchiveOrRestore = {
                            if (project.isArchived) onRestoreProject(project) else onArchiveProject(project)
                        },
                        onDelete = { onDeleteProject(project) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ProjectCardItem(
    project: ProjectEntity,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onExport: () -> Unit,
    onArchiveOrRestore: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = StHubTheme.colors
    var menuExpanded by remember { mutableStateOf(false) }

    val (statusLabel, statusTone) = when (project.status) {
        ProjectStatus.READY -> stringResource(R.string.status_ready) to StHubStatusTone.ACTIVE
        ProjectStatus.RUNNING -> stringResource(R.string.status_active) to StHubStatusTone.ACCENT
        ProjectStatus.INITIALIZING -> "Инициализация" to StHubStatusTone.INFO
        ProjectStatus.ARCHIVED -> "Архив" to StHubStatusTone.NEUTRAL
        ProjectStatus.ERROR -> "Ошибка" to StHubStatusTone.WARNING
    }

    StHubCard(
        tier = StHubSurfaceTier.LEVEL_1,
        onClick = onOpen,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("project_card_${project.id}"),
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
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = project.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    StHubBadge(label = project.projectType, tone = StHubStatusTone.NEUTRAL)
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
                }
                if (project.description.isNotBlank()) {
                    Text(
                        text = project.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = project.workingCopyPath,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.inactive,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                StHubStatusIndicator(label = statusLabel, tone = statusTone)
                Box {
                    StHubIconButton(
                        icon = Icons.Outlined.MoreVert,
                        contentDescription = stringResource(R.string.cd_project_menu),
                        onClick = { menuExpanded = true },
                    )
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        containerColor = colors.surfaceLevel2,
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.projects_rename_title)) },
                            onClick = {
                                menuExpanded = false
                                onRename()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.projects_export_title)) },
                            leadingIcon = { Icon(Icons.Outlined.FolderZip, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onExport()
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (project.isArchived) {
                                        stringResource(R.string.projects_restore_action)
                                    } else {
                                        stringResource(R.string.projects_archive_action)
                                    },
                                )
                            },
                            leadingIcon = { Icon(Icons.Outlined.Archive, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onArchiveOrRestore()
                            },
                        )
                        HorizontalDivider(color = colors.border)
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.projects_delete_confirm), color = colors.accent) },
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreateProjectDialog(
    onDismiss: () -> Unit,
    onCreateInternal: (String, ProjectTemplateType, String) -> Unit,
    onPickSafFolder: (String, String) -> Unit,
) {
    val colors = StHubTheme.colors
    var mode by remember { mutableStateOf(CreateProjectMode.INTERNAL) }
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf(ProjectTemplateType.PYTHON) }

    StHubDialog(
        title = stringResource(R.string.projects_create_title),
        onDismissRequest = onDismiss,
        confirmText = if (mode == CreateProjectMode.INTERNAL) {
            stringResource(R.string.projects_action_create)
        } else {
            stringResource(R.string.projects_saf_pick_folder)
        },
        onConfirm = {
            if (mode == CreateProjectMode.INTERNAL) {
                if (name.trim().isNotEmpty()) {
                    onCreateInternal(name.trim(), selectedType, description.trim())
                }
            } else {
                onPickSafFolder(name.trim(), description.trim())
            }
        },
    ) {
        StHubSegmentedControl(
            options = listOf(
                CreateProjectMode.INTERNAL to stringResource(R.string.projects_create_mode_internal),
                CreateProjectMode.EXTERNAL_SAF to stringResource(R.string.projects_create_mode_saf),
            ),
            selected = mode,
            onSelect = { mode = it },
            tagPrefix = "create_mode",
        )
        StHubTextField(
            value = name,
            onValueChange = { name = it },
            label = stringResource(R.string.projects_field_name),
            placeholder = stringResource(R.string.projects_field_name_hint),
            modifier = Modifier.testTag("create_project_name_field"),
        )
        StHubTextField(
            value = description,
            onValueChange = { description = it },
            label = stringResource(R.string.projects_field_desc),
            placeholder = stringResource(R.string.projects_field_desc_hint),
        )
        if (mode == CreateProjectMode.INTERNAL) {
            Text(
                text = stringResource(R.string.projects_field_type),
                style = MaterialTheme.typography.labelMedium,
                color = colors.textSecondary,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProjectTemplateType.entries.forEach { type ->
                    val selected = type == selectedType
                    Surface(
                        color = if (selected) colors.accent else colors.surfaceLevel2,
                        shape = StHubTheme.radii.tag,
                        border = BorderStroke(1.dp, if (selected) colors.accent else colors.border),
                        modifier = Modifier
                            .testTag("create_type_${type.name.lowercase()}")
                            .clickable { selectedType = type },
                    ) {
                        Text(
                            text = type.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) colors.onAccent else colors.textSecondary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        } else {
            Text(
                text = stringResource(R.string.projects_saf_connect_note),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
        }
    }
}
