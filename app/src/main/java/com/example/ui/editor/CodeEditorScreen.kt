package com.example.ui.editor

import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.NoteAdd
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.engine.editor.EditorDraftSnapshot
import com.example.engine.editor.EditorSearchState
import com.example.engine.editor.EditorTabState
import com.example.ui.components.StHubBadge
import com.example.ui.components.StHubButton
import com.example.ui.components.StHubButtonVariant
import com.example.ui.components.StHubCard
import com.example.ui.components.StHubIconButton
import com.example.ui.components.StHubStatusTone
import com.example.ui.components.StHubSurfaceTier
import com.example.ui.components.StHubTextField
import com.example.ui.theme.StHubTheme
import com.example.ui.theme.ThemeMode
import io.github.rosemoe.sora.widget.CodeEditor

private val QUICK_SYMBOLS = listOf(
    "TAB", "{", "}", "(", ")", "[", "]", "<", ">", "=", ";", ":", "\"", "'", "/", "\\", "_", "-", "$"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CodeEditorScreen(
    viewModel: CodeEditorViewModel,
    themeMode: ThemeMode,
    onExitEditor: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = StHubTheme.colors
    val spacing = StHubTheme.spacing
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val closePrompt by viewModel.closePrompt.collectAsStateWithLifecycle()
    val largeFilePrompt by viewModel.largeFilePrompt.collectAsStateWithLifecycle()
    val draftPrompt by viewModel.draftRecoveryPrompt.collectAsStateWithLifecycle()

    val isDarkTheme = when (themeMode) {
        ThemeMode.OLED_BLACK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    BackHandler {
        if (uiState.isSearchPanelVisible) {
            viewModel.closeSearchPanel()
        } else {
            viewModel.flushActiveDraftOnPause()
            onExitEditor()
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                viewModel.flushActiveDraftOnPause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.sessionManager.detachEditor()
        }
    }

    val imeVisible = WindowInsets.isImeVisible
    LaunchedEffect(imeVisible) {
        viewModel.restoreCursorVisible()
    }

    var menuExpanded by remember { mutableStateOf(false) }
    var showJumpDialog by remember { mutableStateOf(false) }
    var showCreateFileDialog by remember { mutableStateOf(false) }
    var showLanguageSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }

    val openExternalLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.openExternalUri(uri)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .testTag("screen_code_editor"),
    ) {
        EditorTopBar(
            activeTab = uiState.activeTab,
            cursorLine = uiState.runtimeStats.cursorLineOneBased,
            cursorColumn = uiState.runtimeStats.cursorColumnOneBased,
            canUndo = uiState.runtimeStats.canUndo,
            canRedo = uiState.runtimeStats.canRedo,
            menuExpanded = menuExpanded,
            hasActiveProject = !uiState.activeProjectWorkingCopyRoot.isNullOrBlank(),
            hasTabs = uiState.tabs.isNotEmpty(),
            onBack = {
                viewModel.flushActiveDraftOnPause()
                onExitEditor()
            },
            onSave = viewModel::saveActiveTab,
            onUndo = viewModel::undo,
            onRedo = viewModel::redo,
            onToggleMenu = { menuExpanded = it },
            onOpenSearch = { viewModel.toggleSearchPanel(showReplace = false) },
            onOpenJumpToLine = { showJumpDialog = true },
            onOpenLanguagePicker = { showLanguageSheet = true },
            onSaveAll = viewModel::saveAllTabs,
            onOpenExternal = { openExternalLauncher.launch(arrayOf("text/*", "application/*", "*/*")) },
            onCreateFile = { showCreateFileDialog = true },
            onOpenSettings = { showSettingsSheet = true },
            onCloseAllTabs = viewModel::requestCloseAllTabs,
        )

        if (uiState.tabs.isNotEmpty()) {
            EditorTabStrip(
                tabs = uiState.tabs,
                activeTabId = uiState.activeTab?.tabId,
                onSelectTab = viewModel::selectTab,
                onCloseTab = viewModel::requestCloseTab,
            )
        }

        AnimatedVisibility(visible = uiState.isSearchPanelVisible && uiState.activeTab != null) {
            EditorSearchReplacePanel(
                searchState = uiState.searchState,
                showReplaceRow = uiState.isReplaceRowVisible,
                onToggleReplace = viewModel::toggleReplaceRow,
                onQueryChange = { q -> viewModel.updateSearch(query = q) },
                onReplaceChange = { r -> viewModel.updateSearch(replaceQuery = r) },
                onToggleMatchCase = {
                    viewModel.updateSearch(matchCase = !uiState.searchState.matchCase)
                },
                onToggleWholeWord = {
                    viewModel.updateSearch(wholeWord = !uiState.searchState.wholeWord)
                },
                onToggleRegex = {
                    viewModel.updateSearch(useRegex = !uiState.searchState.useRegex)
                },
                onFindPrev = viewModel::findPrevious,
                onFindNext = viewModel::findNext,
                onReplaceOne = viewModel::replaceCurrent,
                onReplaceAll = viewModel::replaceAll,
                onClose = viewModel::closeSearchPanel,
            )
        }

        val currentTab = uiState.activeTab
        if (currentTab == null) {
            EditorEmptyState(
                orphanDrafts = uiState.orphanDrafts,
                hasProjectContext = !uiState.activeProjectWorkingCopyRoot.isNullOrBlank(),
                onOpenExternalFile = {
                    openExternalLauncher.launch(arrayOf("text/*", "application/*", "*/*"))
                },
                onCreateFile = { showCreateFileDialog = true },
                onRestoreDraft = viewModel::restoreOrphanDraft,
                onDiscardDraft = viewModel::discardOrphanDraft,
                onReturnToProjects = onExitEditor,
                modifier = Modifier.weight(1f),
            )
        } else {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                AndroidView(
                    factory = { ctx ->
                        CodeEditor(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                            viewModel.sessionManager.attachEditor(
                                editor = this,
                                settings = uiState.settings,
                                isDarkTheme = isDarkTheme,
                            )
                            viewModel.sessionManager.bindTab(
                                tab = currentTab,
                                settings = uiState.settings,
                                isDarkTheme = isDarkTheme,
                            )
                        }
                    },
                    update = { editor ->
                        viewModel.sessionManager.attachEditor(
                            editor = editor,
                            settings = uiState.settings,
                            isDarkTheme = isDarkTheme,
                        )
                        viewModel.sessionManager.bindTab(
                            tab = currentTab,
                            settings = uiState.settings,
                            isDarkTheme = isDarkTheme,
                        )
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("sora_code_editor_view"),
                )
            }

            if (uiState.settings.showSymbolBar) {
                QuickSymbolBar(
                    onInsertSymbol = viewModel::insertSymbol,
                )
            }
        }
    }

    closePrompt?.let { prompt ->
        EditorUnsavedChangesDialog(
            prompt = prompt,
            onSaveAndClose = viewModel::confirmSaveAndClosePrompt,
            onDiscardAndClose = viewModel::confirmDiscardAndClosePrompt,
            onCancel = viewModel::dismissClosePrompt,
        )
    }

    draftPrompt?.let { prompt ->
        EditorDraftRecoveryDialog(
            prompt = prompt,
            onRestore = viewModel::confirmRestoreDraft,
            onDiscardDraft = viewModel::discardDraftAndOpenOriginal,
        )
    }

    largeFilePrompt?.let { prompt ->
        EditorLargeFileDialog(
            prompt = prompt,
            onConfirmOpen = viewModel::confirmLargeFileOpen,
            onCancel = viewModel::dismissLargeFilePrompt,
        )
    }

    if (showJumpDialog) {
        EditorJumpToLineDialog(
            totalLines = uiState.runtimeStats.lineCount,
            onJump = viewModel::jumpToLine,
            onDismiss = { showJumpDialog = false },
        )
    }

    if (showCreateFileDialog) {
        EditorCreateFileDialog(
            onCreate = viewModel::createNewFile,
            onDismiss = { showCreateFileDialog = false },
        )
    }

    if (showLanguageSheet) {
        EditorLanguagePickerSheet(
            languages = viewModel.availableLanguages,
            selectedLanguageId = uiState.activeTab?.languageId,
            onSelect = { descriptor -> viewModel.selectLanguage(descriptor.id) },
            onDismiss = { showLanguageSheet = false },
        )
    }

    if (showSettingsSheet) {
        EditorSettingsSheet(
            settings = uiState.settings,
            onUpdateSettings = viewModel::updateSettings,
            onDismiss = { showSettingsSheet = false },
        )
    }
}

@Composable
private fun EditorTopBar(
    activeTab: EditorTabState?,
    cursorLine: Int,
    cursorColumn: Int,
    canUndo: Boolean,
    canRedo: Boolean,
    menuExpanded: Boolean,
    hasActiveProject: Boolean,
    hasTabs: Boolean,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onToggleMenu: (Boolean) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenJumpToLine: () -> Unit,
    onOpenLanguagePicker: () -> Unit,
    onSaveAll: () -> Unit,
    onOpenExternal: () -> Unit,
    onCreateFile: () -> Unit,
    onOpenSettings: () -> Unit,
    onCloseAllTabs: () -> Unit,
) {
    val colors = StHubTheme.colors
    Surface(
        color = colors.surfaceLevel1,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                StHubIconButton(
                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = stringResource(R.string.editor_back),
                    onClick = onBack,
                    modifier = Modifier.testTag("editor_back_button"),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = if (activeTab != null) {
                                if (activeTab.isDirty) "• ${activeTab.fileName}" else activeTab.fileName
                            } else {
                                stringResource(R.string.editor_title_empty)
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = if (activeTab?.isDirty == true) colors.accent else colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    if (activeTab != null) {
                        Text(
                            text = "${activeTab.languageId} · Ln $cursorLine, Col $cursorColumn · ${activeTab.charsetName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (activeTab != null) {
                    IconButton(
                        onClick = onUndo,
                        enabled = canUndo,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("editor_undo_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Undo,
                            contentDescription = stringResource(R.string.editor_undo),
                            tint = if (canUndo) colors.textPrimary else colors.inactive,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = onRedo,
                        enabled = canRedo,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("editor_redo_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Redo,
                            contentDescription = stringResource(R.string.editor_redo),
                            tint = if (canRedo) colors.textPrimary else colors.inactive,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = onSave,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("editor_save_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Save,
                            contentDescription = stringResource(R.string.editor_save),
                            tint = if (activeTab.isDirty) colors.accent else colors.textSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Box {
                    StHubIconButton(
                        icon = Icons.Outlined.MoreVert,
                        contentDescription = stringResource(R.string.editor_more),
                        onClick = { onToggleMenu(true) },
                        modifier = Modifier.testTag("editor_more_button"),
                    )
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { onToggleMenu(false) },
                        containerColor = colors.surfaceLevel2,
                    ) {
                        if (activeTab != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.editor_search_replace)) },
                                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                                onClick = {
                                    onToggleMenu(false)
                                    onOpenSearch()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.editor_jump_to_line)) },
                                onClick = {
                                    onToggleMenu(false)
                                    onOpenJumpToLine()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.editor_language)) },
                                leadingIcon = { Icon(Icons.Outlined.Code, contentDescription = null) },
                                onClick = {
                                    onToggleMenu(false)
                                    onOpenLanguagePicker()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.editor_save_all)) },
                                leadingIcon = { Icon(Icons.Outlined.Save, contentDescription = null) },
                                onClick = {
                                    onToggleMenu(false)
                                    onSaveAll()
                                },
                            )
                            HorizontalDivider(color = colors.border)
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.editor_open_external)) },
                            leadingIcon = { Icon(Icons.Outlined.FolderOpen, contentDescription = null) },
                            onClick = {
                                onToggleMenu(false)
                                onOpenExternal()
                            },
                        )
                        if (hasActiveProject) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.editor_new_file)) },
                                leadingIcon = {
                                    Icon(Icons.AutoMirrored.Outlined.NoteAdd, contentDescription = null)
                                },
                                onClick = {
                                    onToggleMenu(false)
                                    onCreateFile()
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.editor_settings)) },
                            leadingIcon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
                            onClick = {
                                onToggleMenu(false)
                                onOpenSettings()
                            },
                        )
                        if (hasTabs) {
                            HorizontalDivider(color = colors.border)
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = stringResource(R.string.editor_close_all_tabs),
                                        color = colors.accent,
                                    )
                                },
                                onClick = {
                                    onToggleMenu(false)
                                    onCloseAllTabs()
                                },
                            )
                        }
                    }
                }
            }
            HorizontalDivider(color = colors.border)
        }
    }
}

@Composable
private fun EditorTabStrip(
    tabs: List<EditorTabState>,
    activeTabId: String?,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
) {
    val colors = StHubTheme.colors
    val radii = StHubTheme.radii

    Surface(
        color = colors.surfaceLevel1,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("editor_tab_strip"),
    ) {
        Column {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(tabs, key = { it.tabId }) { tab ->
                    val isActive = tab.tabId == activeTabId
                    Surface(
                        color = if (isActive) colors.surfaceLevel3 else colors.surfaceLevel2,
                        shape = radii.control,
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (isActive) colors.accent else colors.border,
                        ),
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .testTag("editor_tab_${tab.fileName}")
                            .clickable { onSelectTab(tab.tabId) },
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 10.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (tab.isDirty) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(colors.accent),
                                )
                            }
                            Text(
                                text = tab.fileName,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isActive) colors.textPrimary else colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            IconButton(
                                onClick = { onCloseTab(tab.tabId) },
                                modifier = Modifier
                                    .size(32.dp)
                                    .testTag("editor_tab_close_${tab.fileName}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.editor_close_tab),
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                    }
                }
            }
            HorizontalDivider(color = colors.border)
        }
    }
}

@Composable
private fun EditorSearchReplacePanel(
    searchState: EditorSearchState,
    showReplaceRow: Boolean,
    onToggleReplace: () -> Unit,
    onQueryChange: (String) -> Unit,
    onReplaceChange: (String) -> Unit,
    onToggleMatchCase: () -> Unit,
    onToggleWholeWord: () -> Unit,
    onToggleRegex: () -> Unit,
    onFindPrev: () -> Unit,
    onFindNext: () -> Unit,
    onReplaceOne: () -> Unit,
    onReplaceAll: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = StHubTheme.colors
    val radii = StHubTheme.radii
    val spacing = StHubTheme.spacing

    Surface(
        color = colors.surfaceLevel2,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("editor_search_panel"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.md, vertical = spacing.sm),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StHubTextField(
                    value = searchState.query,
                    onValueChange = onQueryChange,
                    placeholder = stringResource(R.string.editor_search_hint),
                    leadingIcon = Icons.Outlined.Search,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("editor_search_input"),
                )
                IconButton(
                    onClick = onFindPrev,
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("editor_search_prev"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowUp,
                        contentDescription = stringResource(R.string.editor_find_prev),
                        tint = colors.textPrimary,
                    )
                }
                IconButton(
                    onClick = onFindNext,
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("editor_search_next"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.editor_find_next),
                        tint = colors.textPrimary,
                    )
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("editor_search_close"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = colors.textSecondary,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val matchText = if (searchState.totalMatches > 0 && searchState.currentMatchIndex >= 0) {
                    "${searchState.currentMatchIndex + 1}/${searchState.totalMatches}"
                } else {
                    "${searchState.totalMatches}"
                }
                StHubBadge(label = matchText, tone = StHubStatusTone.NEUTRAL)

                SearchOptionChip(
                    label = "Aa",
                    active = searchState.matchCase,
                    onClick = onToggleMatchCase,
                )
                SearchOptionChip(
                    label = "W",
                    active = searchState.wholeWord,
                    onClick = onToggleWholeWord,
                )
                SearchOptionChip(
                    label = ".*",
                    active = searchState.useRegex,
                    onClick = onToggleRegex,
                )
                Surface(
                    color = if (showReplaceRow) colors.surfaceLevel3 else colors.surfaceLevel1,
                    shape = radii.tag,
                    border = BorderStroke(1.dp, colors.border),
                    modifier = Modifier.clickable(onClick = onToggleReplace),
                ) {
                    Text(
                        text = stringResource(R.string.editor_replace_one),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (showReplaceRow) colors.accent else colors.textSecondary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            AnimatedVisibility(visible = showReplaceRow) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StHubTextField(
                        value = searchState.replaceQuery,
                        onValueChange = onReplaceChange,
                        placeholder = stringResource(R.string.editor_replace_hint),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("editor_replace_input"),
                    )
                    StHubButton(
                        text = stringResource(R.string.editor_replace_one),
                        onClick = onReplaceOne,
                        variant = StHubButtonVariant.SECONDARY,
                        modifier = Modifier.testTag("editor_replace_one_button"),
                    )
                    StHubButton(
                        text = stringResource(R.string.editor_replace_all),
                        onClick = onReplaceAll,
                        variant = StHubButtonVariant.GHOST,
                        modifier = Modifier.testTag("editor_replace_all_button"),
                    )
                }
            }
        }
        HorizontalDivider(color = colors.border)
    }
}

@Composable
private fun SearchOptionChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val colors = StHubTheme.colors
    val radii = StHubTheme.radii
    Surface(
        color = if (active) colors.accent else colors.surfaceLevel1,
        shape = radii.tag,
        border = BorderStroke(1.dp, if (active) colors.accent else colors.border),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (active) colors.onAccent else colors.textSecondary,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun QuickSymbolBar(
    onInsertSymbol: (String) -> Unit,
) {
    val colors = StHubTheme.colors
    val radii = StHubTheme.radii
    Surface(
        color = colors.surfaceLevel1,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("editor_symbol_bar"),
    ) {
        Column {
            HorizontalDivider(color = colors.border)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QUICK_SYMBOLS.forEach { symbol ->
                    Surface(
                        color = colors.surfaceLevel2,
                        shape = radii.tag,
                        border = BorderStroke(1.dp, colors.border),
                        modifier = Modifier
                            .height(40.dp)
                            .widthIn(min = 42.dp)
                            .testTag("editor_symbol_${symbol.hashCode()}")
                            .clickable { onInsertSymbol(symbol) },
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 10.dp),
                        ) {
                            Text(
                                text = symbol,
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textPrimary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorEmptyState(
    orphanDrafts: List<EditorDraftSnapshot>,
    hasProjectContext: Boolean,
    onOpenExternalFile: () -> Unit,
    onCreateFile: () -> Unit,
    onRestoreDraft: (EditorDraftSnapshot) -> Unit,
    onDiscardDraft: (EditorDraftSnapshot) -> Unit,
    onReturnToProjects: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = StHubTheme.colors
    val spacing = StHubTheme.spacing

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(spacing.xl),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            item(key = "empty_main") {
                StHubCard(tier = StHubSurfaceTier.LEVEL_1) {
                    Icon(
                        imageVector = Icons.Outlined.Code,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(28.dp),
                    )
                    Text(
                        text = stringResource(R.string.editor_title_empty),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = stringResource(R.string.editor_empty_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                    ) {
                        StHubButton(
                            text = stringResource(R.string.editor_open_external),
                            onClick = onOpenExternalFile,
                            variant = StHubButtonVariant.PRIMARY,
                            leadingIcon = Icons.Outlined.FolderOpen,
                            modifier = Modifier.weight(1f),
                        )
                        if (hasProjectContext) {
                            StHubButton(
                                text = stringResource(R.string.editor_new_file),
                                onClick = onCreateFile,
                                variant = StHubButtonVariant.SECONDARY,
                                leadingIcon = Icons.AutoMirrored.Outlined.NoteAdd,
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            StHubButton(
                                text = stringResource(R.string.nav_projects),
                                onClick = onReturnToProjects,
                                variant = StHubButtonVariant.SECONDARY,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            if (orphanDrafts.isNotEmpty()) {
                item(key = "orphan_drafts_header") {
                    Text(
                        text = stringResource(R.string.editor_orphan_drafts_title, orphanDrafts.size),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.accent,
                    )
                }
                items(orphanDrafts, key = { it.filePath }) { draft ->
                    StHubCard(tier = StHubSurfaceTier.LEVEL_2, borderColor = colors.border) {
                        Text(
                            text = draft.fileName,
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary,
                        )
                        Text(
                            text = draft.filePath,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                        ) {
                            StHubButton(
                                text = stringResource(R.string.editor_draft_restore),
                                onClick = { onRestoreDraft(draft) },
                                variant = StHubButtonVariant.PRIMARY,
                                modifier = Modifier.weight(1f),
                            )
                            StHubButton(
                                text = stringResource(R.string.editor_discard_changes),
                                onClick = { onDiscardDraft(draft) },
                                variant = StHubButtonVariant.GHOST,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}
