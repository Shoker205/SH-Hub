package com.example.ui.projects

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.architecture.EngineResult
import com.example.core.filesystem.FileBrowserRepository
import com.example.core.filesystem.FileEntryDetails
import com.example.core.filesystem.FileSortOrder
import com.example.core.project.ProjectExportManager
import com.example.core.project.ProjectId
import com.example.core.project.ProjectImportManager
import com.example.core.project.ProjectManager
import com.example.core.project.ProjectTemplateType
import com.example.core.project.SyncConflictResolver
import com.example.core.project.SyncDirection
import com.example.core.project.SyncManager
import com.example.core.project.SyncPhase
import com.example.data.local.entity.ProjectEntity
import com.example.data.local.entity.SyncConflictEntity
import com.example.data.local.model.ConflictResolutionState
import com.example.data.local.relation.WorkspaceWithConflicts
import com.example.data.repository.ProjectDeletionImpact
import com.example.data.repository.ProjectRepository
import com.example.data.repository.StorageResult
import com.example.engine.backup.ExportFilterConfig
import com.example.engine.runtime.InstalledRuntimeRecord
import com.example.engine.runtime.ProjectRuntimeConfig
import com.example.engine.runtime.ProjectRuntimeResolution
import com.example.engine.runtime.RuntimeLaunchSpec
import com.example.engine.runtime.RuntimeManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

enum class ProjectsFilterTab {
    ACTIVE,
    ARCHIVED,
}

enum class FileClipboardMode {
    COPY,
    MOVE,
}

data class FileClipboardState(
    val sourcePaths: List<String>,
    val mode: FileClipboardMode,
)

data class OperationProgressUi(
    val title: String,
    val detail: String,
    val processedCount: Int = 0,
    val processedBytes: Long = 0L,
)

data class DeletionPromptUi(
    val project: ProjectEntity,
    val impact: ProjectDeletionImpact,
)

data class ProjectsListUiState(
    val selectedTab: ProjectsFilterTab = ProjectsFilterTab.ACTIVE,
    val searchQuery: String = "",
    val activeCount: Int = 0,
    val archivedCount: Int = 0,
    val visibleProjects: List<ProjectEntity> = emptyList(),
)

data class WorkspaceBrowserUiState(
    val project: ProjectEntity? = null,
    val workspaceWithConflicts: WorkspaceWithConflicts? = null,
    val currentRelativeDir: String = "",
    val breadcrumbs: List<Pair<String, String>> = listOf("" to "Корень"),
    val sortOrder: FileSortOrder = FileSortOrder.NAME_ASC,
    val fileSearchQuery: String = "",
    val entries: List<FileEntryDetails> = emptyList(),
    val isLoadingEntries: Boolean = false,
    val selectedPaths: Set<String> = emptySet(),
    val clipboard: FileClipboardState? = null,
    val browserError: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class ProjectsViewModel(
    private val projectManager: ProjectManager,
    private val projectImportManager: ProjectImportManager,
    private val projectExportManager: ProjectExportManager,
    private val projectRepository: ProjectRepository,
    private val fileBrowserRepository: FileBrowserRepository,
    private val syncManager: SyncManager,
    private val syncConflictResolver: SyncConflictResolver,
    private val runtimeManager: RuntimeManager? = null,
) : ViewModel() {

    private val selectedTab = MutableStateFlow(ProjectsFilterTab.ACTIVE)
    private val projectSearchQuery = MutableStateFlow("")

    private val selectedProjectId = MutableStateFlow<String?>(null)
    private val currentRelativeDir = MutableStateFlow("")
    private val fileSortOrder = MutableStateFlow(FileSortOrder.NAME_ASC)
    private val fileSearchQuery = MutableStateFlow("")
    private val fileEntries = MutableStateFlow<List<FileEntryDetails>>(emptyList())
    private val isLoadingEntries = MutableStateFlow(false)
    private val selectedEntryPaths = MutableStateFlow<Set<String>>(emptySet())
    private val fileClipboard = MutableStateFlow<FileClipboardState?>(null)
    private val browserError = MutableStateFlow<String?>(null)

    private val _operationProgress = MutableStateFlow<OperationProgressUi?>(null)
    val operationProgress: StateFlow<OperationProgressUi?> = _operationProgress.asStateFlow()

    private val _deletionPrompt = MutableStateFlow<DeletionPromptUi?>(null)
    val deletionPrompt: StateFlow<DeletionPromptUi?> = _deletionPrompt.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private var activeJob: Job? = null

    val listUiState: StateFlow<ProjectsListUiState> = combine(
        projectRepository.observeActiveProjects(),
        projectRepository.observeArchivedProjects(),
        selectedTab,
        projectSearchQuery,
    ) { active, archived, tab, query ->
        val source = when (tab) {
            ProjectsFilterTab.ACTIVE -> active
            ProjectsFilterTab.ARCHIVED -> archived
        }
        val trimmed = query.trim()
        val filtered = if (trimmed.isEmpty()) {
            source
        } else {
            source.filter { project ->
                project.name.contains(trimmed, ignoreCase = true) ||
                    project.projectType.contains(trimmed, ignoreCase = true) ||
                    project.workingCopyPath.contains(trimmed, ignoreCase = true)
            }
        }
        ProjectsListUiState(
            selectedTab = tab,
            searchQuery = query,
            activeCount = active.size,
            archivedCount = archived.size,
            visibleProjects = filtered,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ProjectsListUiState(),
    )

    private val selectedProjectFlow = selectedProjectId.flatMapLatest { id ->
        if (id == null) flowOf(null) else projectRepository.observeProjectById(id)
    }

    private val selectedWorkspaceFlow = selectedProjectId.flatMapLatest { id ->
        if (id == null) flowOf(null) else projectRepository.observeWorkspaceWithConflicts(id)
    }

    private val browserControlsFlow = combine(
        currentRelativeDir,
        fileSortOrder,
        fileSearchQuery,
        fileEntries,
        isLoadingEntries,
    ) { relDir, sort, query, entries, loading ->
        BrowserSnapshot(relDir, sort, query, entries, loading)
    }

    private val selectionControlsFlow = combine(
        selectedEntryPaths,
        fileClipboard,
        browserError,
    ) { selected, clipboard, err ->
        Triple(selected, clipboard, err)
    }

    val workspaceUiState: StateFlow<WorkspaceBrowserUiState> = combine(
        selectedProjectFlow,
        selectedWorkspaceFlow,
        browserControlsFlow,
        selectionControlsFlow,
    ) { project, workspaceWithConflicts, browser, selection ->
        WorkspaceBrowserUiState(
            project = project,
            workspaceWithConflicts = workspaceWithConflicts,
            currentRelativeDir = browser.relDir,
            breadcrumbs = buildBreadcrumbs(browser.relDir),
            sortOrder = browser.sortOrder,
            fileSearchQuery = browser.query,
            entries = browser.entries,
            isLoadingEntries = browser.loading,
            selectedPaths = selection.first,
            clipboard = selection.second,
            browserError = selection.third,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = WorkspaceBrowserUiState(),
    )

    val installedRuntimes: StateFlow<List<InstalledRuntimeRecord>> =
        runtimeManager?.installedRuntimes
            ?: MutableStateFlow(emptyList())

    val projectRuntimeResolution: StateFlow<ProjectRuntimeResolution?> = selectedProjectFlow
        .flatMapLatest { project ->
            if (project == null || runtimeManager == null) {
                flowOf(null)
            } else {
                runtimeManager.observeProjectResolution(project)
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = null,
        )

    private val _launchSpecPreview = MutableStateFlow<RuntimeLaunchSpec?>(null)
    val launchSpecPreview: StateFlow<RuntimeLaunchSpec?> = _launchSpecPreview.asStateFlow()

    init {
        viewModelScope.launch {
            combine(selectedProjectFlow, projectRuntimeResolution) { proj, res -> proj to res }
                .collect { (proj, res) ->
                    val mgr = runtimeManager
                    if (proj == null || mgr == null || res?.effectiveRuntime == null) {
                        _launchSpecPreview.value = null
                    } else {
                        when (val specRes = mgr.buildLaunchSpecForProject(proj)) {
                            is EngineResult.Success -> _launchSpecPreview.value = specRes.value
                            else -> _launchSpecPreview.value = null
                        }
                    }
                }
        }
    }

    fun assignRuntimeProfile(runtimeId: String, makePrimary: Boolean) {
        val projectId = selectedProjectId.value ?: return
        val mgr = runtimeManager ?: return
        viewModelScope.launch {
            when (val res = mgr.assignRuntimeProfileToProject(projectId, runtimeId, makePrimary)) {
                is EngineResult.Success -> _messages.tryEmit("Runtime назначен проекту")
                is EngineResult.Failure -> _messages.tryEmit(res.reason)
                is EngineResult.NotImplemented -> _messages.tryEmit(res.detail)
            }
        }
    }

    fun unassignRuntimeProfile(runtimeId: String) {
        val projectId = selectedProjectId.value ?: return
        val mgr = runtimeManager ?: return
        viewModelScope.launch {
            when (val res = mgr.unassignRuntimeProfileFromProject(projectId, runtimeId)) {
                is EngineResult.Success -> _messages.tryEmit("Профиль Runtime отвязан")
                is EngineResult.Failure -> _messages.tryEmit(res.reason)
                is EngineResult.NotImplemented -> _messages.tryEmit(res.detail)
            }
        }
    }

    fun updateProjectRuntimeConfig(config: ProjectRuntimeConfig) {
        val projectId = selectedProjectId.value ?: return
        val mgr = runtimeManager ?: return
        viewModelScope.launch {
            when (val res = mgr.updateProjectRuntimeConfig(projectId, config)) {
                is EngineResult.Success -> _messages.tryEmit("Конфигурация запуска сохранена")
                is EngineResult.Failure -> _messages.tryEmit(res.reason)
                is EngineResult.NotImplemented -> _messages.tryEmit(res.detail)
            }
        }
    }

    fun selectTab(tab: ProjectsFilterTab) {
        selectedTab.value = tab
    }

    fun setProjectSearchQuery(query: String) {
        projectSearchQuery.value = query
    }

    fun createInternalProject(
        name: String,
        type: ProjectTemplateType,
        description: String,
    ) {
        viewModelScope.launch {
            projectManager.createInternalProject(name, type, description).fold(
                onSuccess = { created ->
                    _messages.tryEmit("Проект «${created.name}» создан")
                },
                onFailure = { error ->
                    _messages.tryEmit(error.message ?: "Не удалось создать проект")
                },
            )
        }
    }

    fun connectExternalSafProject(
        treeUri: Uri,
        customName: String?,
        description: String,
    ) {
        launchCancellableOperation(
            title = "Подключение внешней папки",
            initialDetail = "Первичная синхронизация через SAF...",
        ) {
            projectManager.connectExternalSafProject(
                treeUri = treeUri,
                customName = customName,
                description = description,
            ).fold(
                onSuccess = { project ->
                    _messages.tryEmit("Внешний проект «${project.name}» подключён")
                },
                onFailure = { error ->
                    _messages.tryEmit(error.message ?: "Ошибка подключения SAF")
                },
            )
        }
    }

    fun importZipFromUri(zipUri: Uri) {
        launchCancellableOperation(
            title = "Импорт ZIP-архива",
            initialDetail = "Распаковка проекта...",
        ) {
            projectImportManager.importFromUri(
                zipUri = zipUri,
                onProgress = { progress ->
                    _operationProgress.value = OperationProgressUi(
                        title = "Импорт ZIP-архива",
                        detail = progress.currentEntryName,
                        processedCount = progress.processedEntries,
                        processedBytes = progress.processedBytes,
                    )
                },
            ).fold(
                onSuccess = { result ->
                    _messages.tryEmit(
                        "Импортирован «${result.project.name}» (${result.extractedFilesCount} файлов)",
                    )
                },
                onFailure = { error ->
                    _messages.tryEmit(error.message ?: "Ошибка импорта ZIP")
                },
            )
        }
    }

    fun exportProjectToUri(
        project: ProjectEntity,
        destinationUri: Uri,
        excludeHeavyDirs: Boolean,
    ) {
        launchCancellableOperation(
            title = "Экспорт «${project.name}»",
            initialDetail = "Архивация файлов...",
        ) {
            projectExportManager.exportToUri(
                project = project,
                destinationUri = destinationUri,
                filterConfig = ExportFilterConfig(excludeDefaults = excludeHeavyDirs),
                onProgress = { progress ->
                    _operationProgress.value = OperationProgressUi(
                        title = "Экспорт «${project.name}»",
                        detail = progress.currentEntryName,
                        processedCount = progress.processedEntries,
                        processedBytes = progress.processedBytes,
                    )
                },
            ).fold(
                onSuccess = { res ->
                    _messages.tryEmit("Экспортировано файлов: ${res.archivedFilesCount}")
                },
                onFailure = { error ->
                    _messages.tryEmit(error.message ?: "Ошибка экспорта")
                },
            )
        }
    }

    fun exportProjectToDownloads(
        project: ProjectEntity,
        excludeHeavyDirs: Boolean,
    ) {
        launchCancellableOperation(
            title = "Экспорт в STHub/Downloads",
            initialDetail = "Архивация «${project.name}»...",
        ) {
            projectExportManager.exportToDownloads(
                project = project,
                filterConfig = ExportFilterConfig(excludeDefaults = excludeHeavyDirs),
                onProgress = { progress ->
                    _operationProgress.value = OperationProgressUi(
                        title = "Экспорт в STHub/Downloads",
                        detail = progress.currentEntryName,
                        processedCount = progress.processedEntries,
                        processedBytes = progress.processedBytes,
                    )
                },
            ).fold(
                onSuccess = { res ->
                    val name = res.archiveFilePath?.substringAfterLast('/') ?: "archive.zip"
                    _messages.tryEmit("Сохранено в STHub/Downloads/$name")
                },
                onFailure = { error ->
                    _messages.tryEmit(error.message ?: "Ошибка сохранения архива")
                },
            )
        }
    }

    fun renameProject(projectId: String, newName: String) {
        viewModelScope.launch {
            projectManager.renameProject(projectId, newName).fold(
                onSuccess = { _messages.tryEmit("Проект переименован") },
                onFailure = { _messages.tryEmit(it.message ?: "Не удалось переименовать проект") },
            )
        }
    }

    fun archiveProject(projectId: String) {
        viewModelScope.launch {
            projectManager.archiveProject(projectId).fold(
                onSuccess = {
                    if (selectedProjectId.value == projectId) closeWorkspace()
                    _messages.tryEmit("Проект перемещён в архив")
                },
                onFailure = { _messages.tryEmit(it.message ?: "Ошибка архивации") },
            )
        }
    }

    fun restoreProject(projectId: String) {
        viewModelScope.launch {
            projectManager.restoreProject(projectId).fold(
                onSuccess = { _messages.tryEmit("Проект восстановлен из архива") },
                onFailure = { _messages.tryEmit(it.message ?: "Ошибка восстановления") },
            )
        }
    }

    fun requestDeleteProject(project: ProjectEntity) {
        viewModelScope.launch {
            val impact = projectManager.inspectDeletionImpact(project.id)
            _deletionPrompt.value = DeletionPromptUi(project = project, impact = impact)
        }
    }

    fun dismissDeletePrompt() {
        _deletionPrompt.value = null
    }

    fun confirmDeleteProject(projectId: String, deleteWorkingCopy: Boolean) {
        _deletionPrompt.value = null
        viewModelScope.launch {
            projectManager.deleteProject(projectId, deleteWorkingCopy).fold(
                onSuccess = {
                    if (selectedProjectId.value == projectId) closeWorkspace()
                    _messages.tryEmit("Проект удалён")
                },
                onFailure = { _messages.tryEmit(it.message ?: "Ошибка удаления проекта") },
            )
        }
    }

    fun openProject(project: ProjectEntity) {
        selectedProjectId.value = project.id
        currentRelativeDir.value = ""
        fileSearchQuery.value = ""
        selectedEntryPaths.value = emptySet()
        fileClipboard.value = null
        browserError.value = null
        viewModelScope.launch {
            projectManager.openProject(ProjectId(project.id))
            refreshDirectory(File(project.workingCopyPath), "")
        }
    }

    fun closeWorkspace() {
        selectedProjectId.value = null
        currentRelativeDir.value = ""
        fileSearchQuery.value = ""
        fileEntries.value = emptyList()
        selectedEntryPaths.value = emptySet()
        fileClipboard.value = null
        browserError.value = null
        viewModelScope.launch {
            projectManager.closeActiveProject()
        }
    }

    fun refreshWorkspaceFiles() {
        val project = workspaceUiState.value.project ?: return
        viewModelScope.launch {
            val root = File(project.workingCopyPath)
            val query = fileSearchQuery.value.trim()
            if (query.isNotEmpty()) {
                runFileSearch(root, query)
            } else {
                refreshDirectory(root, currentRelativeDir.value)
            }
        }
    }

    fun openDirectory(entry: FileEntryDetails) {
        if (!entry.isDirectory) return
        val project = workspaceUiState.value.project ?: return
        val rootPath = File(project.workingCopyPath).canonicalPath
        val targetPath = File(entry.path).canonicalPath
        val rel = targetPath.removePrefix(rootPath).trimStart(File.separatorChar)
            .replace(File.separatorChar, '/')
        fileSearchQuery.value = ""
        currentRelativeDir.value = rel
        selectedEntryPaths.value = emptySet()
        viewModelScope.launch {
            refreshDirectory(File(project.workingCopyPath), rel)
        }
    }

    fun navigateToBreadcrumb(relativeDir: String) {
        val project = workspaceUiState.value.project ?: return
        fileSearchQuery.value = ""
        currentRelativeDir.value = relativeDir
        selectedEntryPaths.value = emptySet()
        viewModelScope.launch {
            refreshDirectory(File(project.workingCopyPath), relativeDir)
        }
    }

    fun navigateUp(): Boolean {
        val current = currentRelativeDir.value
        if (current.isEmpty()) return false
        val parent = current.substringBeforeLast('/', "")
        navigateToBreadcrumb(parent)
        return true
    }

    fun setFileSortOrder(order: FileSortOrder) {
        fileSortOrder.value = order
        refreshWorkspaceFiles()
    }

    fun setFileSearchQuery(query: String) {
        fileSearchQuery.value = query
        val project = workspaceUiState.value.project ?: return
        viewModelScope.launch {
            val root = File(project.workingCopyPath)
            if (query.isBlank()) {
                refreshDirectory(root, currentRelativeDir.value)
            } else {
                runFileSearch(root, query)
            }
        }
    }

    fun createFile(fileName: String) {
        val project = workspaceUiState.value.project ?: return
        viewModelScope.launch {
            when (
                val res = fileBrowserRepository.createFile(
                    projectRoot = File(project.workingCopyPath),
                    parentRelativePath = currentRelativeDir.value,
                    fileName = fileName,
                )
            ) {
                is EngineResult.Success -> {
                    _messages.tryEmit("Файл «${res.value.name}» создан")
                    refreshWorkspaceFiles()
                }

                is EngineResult.Failure -> _messages.tryEmit(res.reason)
                is EngineResult.NotImplemented -> _messages.tryEmit(res.detail)
            }
        }
    }

    fun createFolder(folderName: String) {
        val project = workspaceUiState.value.project ?: return
        viewModelScope.launch {
            when (
                val res = fileBrowserRepository.createDirectory(
                    projectRoot = File(project.workingCopyPath),
                    parentRelativePath = currentRelativeDir.value,
                    folderName = folderName,
                )
            ) {
                is EngineResult.Success -> {
                    _messages.tryEmit("Папка «${res.value.name}» создана")
                    refreshWorkspaceFiles()
                }

                is EngineResult.Failure -> _messages.tryEmit(res.reason)
                is EngineResult.NotImplemented -> _messages.tryEmit(res.detail)
            }
        }
    }

    fun renameEntry(targetPath: String, newName: String) {
        val project = workspaceUiState.value.project ?: return
        viewModelScope.launch {
            when (
                val res = fileBrowserRepository.rename(
                    projectRoot = File(project.workingCopyPath),
                    targetPath = targetPath,
                    newName = newName,
                )
            ) {
                is EngineResult.Success -> {
                    _messages.tryEmit("Переименовано в «${res.value.name}»")
                    selectedEntryPaths.value = selectedEntryPaths.value - targetPath
                    refreshWorkspaceFiles()
                }

                is EngineResult.Failure -> _messages.tryEmit(res.reason)
                is EngineResult.NotImplemented -> _messages.tryEmit(res.detail)
            }
        }
    }

    fun toggleSelection(path: String) {
        val current = selectedEntryPaths.value
        selectedEntryPaths.value = if (path in current) current - path else current + path
    }

    fun clearSelection() {
        selectedEntryPaths.value = emptySet()
    }

    fun stageClipboard(paths: List<String>, mode: FileClipboardMode) {
        if (paths.isEmpty()) return
        fileClipboard.value = FileClipboardState(sourcePaths = paths, mode = mode)
        selectedEntryPaths.value = emptySet()
        val label = if (mode == FileClipboardMode.COPY) "копирования" else "перемещения"
        _messages.tryEmit("Выбрано для $label: ${paths.size}")
    }

    fun clearClipboard() {
        fileClipboard.value = null
    }

    fun pasteClipboardHere() {
        val project = workspaceUiState.value.project ?: return
        val clip = fileClipboard.value ?: return
        viewModelScope.launch {
            val root = File(project.workingCopyPath)
            val destRel = currentRelativeDir.value
            val result = when (clip.mode) {
                FileClipboardMode.COPY -> fileBrowserRepository.copyEntries(root, clip.sourcePaths, destRel)
                FileClipboardMode.MOVE -> fileBrowserRepository.moveEntries(root, clip.sourcePaths, destRel)
            }
            when (result) {
                is EngineResult.Success -> {
                    fileClipboard.value = null
                    _messages.tryEmit("Обработано элементов: ${result.value}")
                    refreshWorkspaceFiles()
                }

                is EngineResult.Failure -> _messages.tryEmit(result.reason)
                is EngineResult.NotImplemented -> _messages.tryEmit(result.detail)
            }
        }
    }

    fun deleteEntries(paths: List<String>) {
        val project = workspaceUiState.value.project ?: return
        viewModelScope.launch {
            when (val res = fileBrowserRepository.deleteEntries(File(project.workingCopyPath), paths)) {
                is EngineResult.Success -> {
                    selectedEntryPaths.value = selectedEntryPaths.value - paths.toSet()
                    _messages.tryEmit("Удалено элементов: ${res.value}")
                    refreshWorkspaceFiles()
                }

                is EngineResult.Failure -> _messages.tryEmit(res.reason)
                is EngineResult.NotImplemented -> _messages.tryEmit(res.detail)
            }
        }
    }

    fun syncWorkspace(direction: SyncDirection) {
        val state = workspaceUiState.value
        val project = state.project ?: return
        val workspace = state.workspaceWithConflicts?.workspace ?: return
        val uriString = workspace.sourceFolderUri ?: project.originalFolderPath ?: return
        val treeUri = Uri.parse(uriString)

        launchCancellableOperation(
            title = "Синхронизация SAF",
            initialDetail = "Анализ изменений...",
        ) {
            syncManager.synchronize(
                projectId = project.id,
                workspaceId = workspace.id,
                workingCopyRoot = File(project.workingCopyPath),
                externalTreeUri = treeUri,
                direction = direction,
                onPhase = { phase ->
                    _operationProgress.value = OperationProgressUi(
                        title = "Синхронизация SAF",
                        detail = phaseLabel(phase),
                    )
                },
            ).fold(
                onSuccess = { summary ->
                    refreshWorkspaceFiles()
                    val msg = if (summary.conflictsDetected > 0) {
                        "Синхронизация: обнаружены конфликты (${summary.conflictsDetected})"
                    } else {
                        "Синхронизация завершена (↓${summary.pulledCount} / ↑${summary.pushedCount})"
                    }
                    _messages.tryEmit(msg)
                },
                onFailure = { error ->
                    _messages.tryEmit(error.message ?: "Ошибка синхронизации")
                },
            )
        }
    }

    fun resolveConflict(conflict: SyncConflictEntity, resolution: ConflictResolutionState) {
        val state = workspaceUiState.value
        val project = state.project ?: return
        val workspace = state.workspaceWithConflicts?.workspace ?: return
        val uriString = workspace.sourceFolderUri ?: project.originalFolderPath ?: return

        viewModelScope.launch {
            when (
                val res = syncConflictResolver.resolveConflict(
                    projectId = project.id,
                    conflict = conflict,
                    workingCopyRoot = File(project.workingCopyPath),
                    externalTreeUri = Uri.parse(uriString),
                    resolution = resolution,
                )
            ) {
                is StorageResult.Success -> {
                    _messages.tryEmit("Конфликт «${conflict.relativePath}» разрешён")
                    refreshWorkspaceFiles()
                }

                is StorageResult.Error -> _messages.tryEmit(res.message)
            }
        }
    }

    fun cancelActiveOperation() {
        activeJob?.cancel()
        activeJob = null
        _operationProgress.value = null
        _messages.tryEmit("Операция отменена")
    }

    private fun launchCancellableOperation(
        title: String,
        initialDetail: String,
        block: suspend () -> Unit,
    ) {
        activeJob?.cancel()
        _operationProgress.value = OperationProgressUi(title = title, detail = initialDetail)
        activeJob = viewModelScope.launch {
            try {
                block()
            } catch (_: CancellationException) {
                // Cancellation already cleans up temp/staging state inside managers
            } finally {
                _operationProgress.value = null
                activeJob = null
            }
        }
    }

    private suspend fun refreshDirectory(root: File, relativeDir: String) {
        isLoadingEntries.value = true
        browserError.value = null
        when (
            val res = fileBrowserRepository.listDirectory(
                projectRoot = root,
                relativeDir = relativeDir,
                sortOrder = fileSortOrder.value,
                includeHidden = true,
            )
        ) {
            is EngineResult.Success -> fileEntries.value = res.value
            is EngineResult.Failure -> {
                fileEntries.value = emptyList()
                browserError.value = res.reason
            }
            is EngineResult.NotImplemented -> {
                fileEntries.value = emptyList()
                browserError.value = res.detail
            }
        }
        isLoadingEntries.value = false
    }

    private suspend fun runFileSearch(root: File, query: String) {
        isLoadingEntries.value = true
        browserError.value = null
        when (val res = fileBrowserRepository.search(root, query, includeHidden = true)) {
            is EngineResult.Success -> fileEntries.value = res.value
            is EngineResult.Failure -> {
                fileEntries.value = emptyList()
                browserError.value = res.reason
            }
            is EngineResult.NotImplemented -> {
                fileEntries.value = emptyList()
                browserError.value = res.detail
            }
        }
        isLoadingEntries.value = false
    }

    private fun buildBreadcrumbs(relativeDir: String): List<Pair<String, String>> {
        val list = mutableListOf("" to "Корень")
        if (relativeDir.isBlank()) return list
        var acc = ""
        for (segment in relativeDir.split('/').filter { it.isNotBlank() }) {
            acc = if (acc.isEmpty()) segment else "$acc/$segment"
            list.add(acc to segment)
        }
        return list
    }

    private fun phaseLabel(phase: SyncPhase): String = when (phase) {
        SyncPhase.ANALYZING_CHANGES -> "1/6 · Анализ изменений"
        SyncPhase.STAGING_OPERATIONS -> "2/6 · Формирование плана"
        SyncPhase.CHECKING_CONFLICTS -> "3/6 · Проверка конфликтов"
        SyncPhase.EXECUTING_SYNC -> "4/6 · Копирование файлов"
        SyncPhase.UPDATING_MANIFEST -> "5/6 · Обновление манифеста"
        SyncPhase.COMPLETED -> "6/6 · Завершение"
    }

    private data class BrowserSnapshot(
        val relDir: String,
        val sortOrder: FileSortOrder,
        val query: String,
        val entries: List<FileEntryDetails>,
        val loading: Boolean,
    )

    class Factory(
        private val projectManager: ProjectManager,
        private val projectImportManager: ProjectImportManager,
        private val projectExportManager: ProjectExportManager,
        private val projectRepository: ProjectRepository,
        private val fileBrowserRepository: FileBrowserRepository,
        private val syncManager: SyncManager,
        private val syncConflictResolver: SyncConflictResolver,
        private val runtimeManager: RuntimeManager? = null,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(ProjectsViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return ProjectsViewModel(
                projectManager = projectManager,
                projectImportManager = projectImportManager,
                projectExportManager = projectExportManager,
                projectRepository = projectRepository,
                fileBrowserRepository = fileBrowserRepository,
                syncManager = syncManager,
                syncConflictResolver = syncConflictResolver,
                runtimeManager = runtimeManager,
            ) as T
        }
    }
}
