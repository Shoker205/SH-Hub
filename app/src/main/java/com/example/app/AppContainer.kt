package com.example.app

import android.content.Context
import com.example.core.architecture.ModuleRegistry
import com.example.core.filesystem.FileBrowserRepository
import com.example.core.filesystem.FileSystemManager
import com.example.core.project.ProjectExportManager
import com.example.core.project.ProjectImportManager
import com.example.core.project.ProjectManager
import com.example.core.project.SyncConflictResolver
import com.example.core.project.SyncManager
import com.example.core.project.WorkingCopyManager
import com.example.data.repository.StHubDataAccess
import com.example.engine.backup.ArchiveManager
import com.example.engine.editor.CodeEditorManager
import com.example.engine.editor.DraftRecoveryManager
import com.example.engine.editor.EditorFileRepository
import com.example.engine.editor.EditorSessionManager
import com.example.engine.editor.EditorSettingsRepository
import com.example.engine.editor.EditorTabManager
import com.example.engine.editor.LanguageRegistry
import com.example.engine.editor.SyntaxHighlightManager
import com.example.engine.runtime.RuntimeManager
import com.example.platform.android.AndroidPlatformContract
import com.example.platform.android.AndroidPlatformProvider
import com.example.platform.android.ExternalTreeBridge
import com.example.platform.android.SafStorageProvider
import com.example.ui.theme.StHubThemeController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Lightweight dependency container providing clean constructor-injection boundaries
 * without introducing heavy DI frameworks.
 */
class AppContainer(context: Context) {

    private val appContext = context.applicationContext
    private val containerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val platformLayer: AndroidPlatformContract = AndroidPlatformProvider(appContext)

    val themeController: StHubThemeController = StHubThemeController()

    val dataAccess: StHubDataAccess = StHubDataAccess.createDefault(appContext)

    val fileSystemManager: FileSystemManager = FileSystemManager(
        layout = FileSystemManager.defaultLayout(appContext),
    )

    val fileBrowserRepository: FileBrowserRepository = FileBrowserRepository(
        fileSystem = fileSystemManager,
    )

    val archiveManager: ArchiveManager = ArchiveManager(
        fileSystem = fileSystemManager,
    )

    val safStorageProvider: ExternalTreeBridge = SafStorageProvider(
        context = appContext,
        fileSystem = fileSystemManager,
    )

    val workingCopyManager: WorkingCopyManager = WorkingCopyManager(
        fileSystem = fileSystemManager,
    )

    val syncManager: SyncManager = SyncManager(
        fileSystem = fileSystemManager,
        safBridge = safStorageProvider,
        workingCopyManager = workingCopyManager,
        projectRepository = dataAccess.projects,
        auditRepository = dataAccess.backupAndSecurity,
    )

    val syncConflictResolver: SyncConflictResolver = SyncConflictResolver(
        fileSystem = fileSystemManager,
        safBridge = safStorageProvider,
        workingCopyManager = workingCopyManager,
        projectRepository = dataAccess.projects,
    )

    val projectImportManager: ProjectImportManager = ProjectImportManager(
        context = appContext,
        fileSystem = fileSystemManager,
        archiveManager = archiveManager,
        projectRepository = dataAccess.projects,
        auditRepository = dataAccess.backupAndSecurity,
    )

    val projectExportManager: ProjectExportManager = ProjectExportManager(
        context = appContext,
        fileSystem = fileSystemManager,
        archiveManager = archiveManager,
    )

    val projectManager: ProjectManager = ProjectManager(
        fileSystem = fileSystemManager,
        safBridge = safStorageProvider,
        workingCopyManager = workingCopyManager,
        syncManager = syncManager,
        projectRepository = dataAccess.projects,
        auditRepository = dataAccess.backupAndSecurity,
    )

    val editorLanguageRegistry: LanguageRegistry = LanguageRegistry()

    val editorSyntaxHighlightManager: SyntaxHighlightManager = SyntaxHighlightManager(
        context = appContext,
    )

    val editorSettingsRepository: EditorSettingsRepository = EditorSettingsRepository(
        context = appContext,
    )

    val editorFileRepository: EditorFileRepository = EditorFileRepository(
        context = appContext,
        fileSystem = fileSystemManager,
        fileBrowserRepository = fileBrowserRepository,
    )

    val editorDraftRecoveryManager: DraftRecoveryManager = DraftRecoveryManager(
        fileSystem = fileSystemManager,
    )

    val editorTabManager: EditorTabManager = EditorTabManager()

    val editorSessionManager: EditorSessionManager = EditorSessionManager(
        context = appContext,
        tabManager = editorTabManager,
        languageRegistry = editorLanguageRegistry,
        syntaxHighlightManager = editorSyntaxHighlightManager,
    )

    val codeEditorManager: CodeEditorManager = CodeEditorManager(
        languageRegistry = editorLanguageRegistry,
        syntaxHighlightManager = editorSyntaxHighlightManager,
        fileRepository = editorFileRepository,
        draftRecoveryManager = editorDraftRecoveryManager,
        settingsRepository = editorSettingsRepository,
        tabManager = editorTabManager,
        sessionManager = editorSessionManager,
    )

    val runtimeManager: RuntimeManager = RuntimeManager(
        context = appContext,
        platformLayer = platformLayer,
        fileSystem = fileSystemManager,
        archiveManager = archiveManager,
        runtimeRepository = dataAccess.runtimes,
        projectRepository = dataAccess.projects,
        executionRepository = dataAccess.execution,
    )

    val dependencyManager: com.example.engine.dependency.DependencyManager =
        com.example.engine.dependency.DependencyManager(
            fileSystem = fileSystemManager,
            runtimeManager = runtimeManager,
        )

    val moduleRegistry: ModuleRegistry = ModuleRegistry().apply {
        registerComponent(platformLayer)
        registerComponent(fileSystemManager)
        registerComponent(projectManager)
        registerComponent(codeEditorManager)
        registerComponent(runtimeManager)
        registerComponent(dependencyManager)
    }

    init {
        containerScope.launch {
            runtimeManager.initialize()
        }
    }
}
