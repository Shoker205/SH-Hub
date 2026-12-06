package com.example.app

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.core.filesystem.FileEntryDetails
import com.example.data.local.entity.ProjectEntity
import com.example.engine.runtime.RuntimePackage
import com.example.ui.components.StHubSnackbarHost
import com.example.ui.navigation.StHubBottomNavBar
import com.example.ui.navigation.StHubNavigationRail
import com.example.ui.dependency.DependencyManagerScreen
import com.example.ui.dependency.DependencyManagerViewModel
import com.example.ui.navigation.HubDestination
import com.example.ui.editor.CodeEditorScreen
import com.example.ui.editor.CodeEditorViewModel
import com.example.ui.home.HomeScreen
import com.example.ui.home.HomeViewModel
import com.example.ui.projects.ProjectsScreen
import com.example.ui.projects.ProjectsViewModel
import com.example.ui.runtime.RuntimeManagerScreen
import com.example.ui.runtime.RuntimeManagerTab
import com.example.ui.runtime.RuntimeManagerViewModel
import com.example.ui.runtime.WebPreviewScreen
import com.example.ui.sections.ServersSectionScreen
import com.example.ui.sections.TerminalSectionScreen
import com.example.ui.settings.SettingsScreen
import com.example.ui.settings.SettingsViewModel
import com.example.ui.theme.StHubTheme
import com.example.ui.theme.ThemeMode

const val ROUTE_CODE_EDITOR = "code_editor"
const val ROUTE_RUNTIME_MANAGER = "runtime_manager"
const val ROUTE_WEB_PREVIEW = "web_preview"
const val ROUTE_DEPENDENCY_MANAGER = "dependency_manager"

@Composable
fun StHubApp(
    container: AppContainer,
) {
    val themeMode by container.themeController.themeMode.collectAsStateWithLifecycle()
    val compactBottomBar by container.themeController.compactBottomBar.collectAsStateWithLifecycle()

    StHubTheme(themeMode = themeMode) {
        val navController = rememberNavController()
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = backStackEntry?.destination?.route
        val isFullScreenOverlay = currentRoute == ROUTE_CODE_EDITOR ||
            currentRoute == ROUTE_RUNTIME_MANAGER ||
            currentRoute == ROUTE_WEB_PREVIEW ||
            currentRoute == ROUTE_DEPENDENCY_MANAGER
        val snackbarHostState = remember { SnackbarHostState() }

        val homeViewModel: HomeViewModel = viewModel(
            factory = HomeViewModel.Factory(
                platformLayer = container.platformLayer,
                dataAccess = container.dataAccess,
            ),
        )
        val projectsViewModel: ProjectsViewModel = viewModel(
            factory = ProjectsViewModel.Factory(
                projectManager = container.projectManager,
                projectImportManager = container.projectImportManager,
                projectExportManager = container.projectExportManager,
                projectRepository = container.dataAccess.projects,
                fileBrowserRepository = container.fileBrowserRepository,
                syncManager = container.syncManager,
                syncConflictResolver = container.syncConflictResolver,
                runtimeManager = container.runtimeManager,
            ),
        )
        val settingsViewModel: SettingsViewModel = viewModel(
            factory = SettingsViewModel.Factory(
                themeController = container.themeController,
                platformLayer = container.platformLayer,
                moduleRegistry = container.moduleRegistry,
            ),
        )
        val codeEditorViewModel: CodeEditorViewModel = viewModel(
            factory = CodeEditorViewModel.Factory(
                editorManager = container.codeEditorManager,
            ),
        )
        val runtimeManagerViewModel: RuntimeManagerViewModel = viewModel(
            factory = RuntimeManagerViewModel.Factory(
                runtimeManager = container.runtimeManager,
                runtimeRepository = container.dataAccess.runtimes,
                platformLayer = container.platformLayer,
            ),
        )
        val dependencyManagerViewModel: DependencyManagerViewModel = viewModel(
            factory = DependencyManagerViewModel.Factory(
                dependencyManager = container.dependencyManager,
            ),
        )

        LaunchedEffect(projectsViewModel, snackbarHostState) {
            projectsViewModel.messages.collect { message ->
                snackbarHostState.showSnackbar(message)
            }
        }
        LaunchedEffect(codeEditorViewModel, snackbarHostState) {
            codeEditorViewModel.messages.collect { message ->
                snackbarHostState.showSnackbar(message)
            }
        }
        LaunchedEffect(runtimeManagerViewModel, snackbarHostState) {
            runtimeManagerViewModel.messages.collect { message ->
                snackbarHostState.showSnackbar(message)
            }
        }
        LaunchedEffect(dependencyManagerViewModel, snackbarHostState) {
            dependencyManagerViewModel.messages.collect { message ->
                snackbarHostState.showSnackbar(message)
            }
        }

        val navigateTopLevel: (HubDestination) -> Unit = { destination ->
            navController.navigate(destination.route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }

        val openEditorRoute: () -> Unit = {
            navController.navigate(ROUTE_CODE_EDITOR) {
                launchSingleTop = true
            }
        }
        val openRuntimeManagerRoute: () -> Unit = {
            navController.navigate(ROUTE_RUNTIME_MANAGER) {
                launchSingleTop = true
            }
        }
        val openWebPreviewRoute: (ProjectEntity) -> Unit = { project ->
            runtimeManagerViewModel.openWebPreview(project)
            navController.navigate(ROUTE_WEB_PREVIEW) {
                launchSingleTop = true
            }
        }
        val openDependencyManagerRoute: (ProjectEntity) -> Unit = { project ->
            dependencyManagerViewModel.openProject(project)
            navController.navigate(ROUTE_DEPENDENCY_MANAGER) {
                launchSingleTop = true
            }
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 600.dp

            Row(modifier = Modifier.fillMaxSize()) {
                if (useNavigationRail && !isFullScreenOverlay) {
                    StHubNavigationRail(
                        currentRoute = currentRoute,
                        onNavigate = navigateTopLevel,
                    )
                }

                Scaffold(
                    modifier = Modifier.weight(1f),
                    containerColor = StHubTheme.colors.background,
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { StHubSnackbarHost(hostState = snackbarHostState) },
                    bottomBar = {
                        if (!useNavigationRail && !isFullScreenOverlay) {
                            StHubBottomNavBar(
                                currentRoute = currentRoute,
                                onNavigate = navigateTopLevel,
                                compactFloatingStyle = compactBottomBar,
                            )
                        }
                    },
                ) { innerPadding ->
                    StHubNavHost(
                        navController = navController,
                        homeViewModel = homeViewModel,
                        projectsViewModel = projectsViewModel,
                        settingsViewModel = settingsViewModel,
                        codeEditorViewModel = codeEditorViewModel,
                        runtimeManagerViewModel = runtimeManagerViewModel,
                        dependencyManagerViewModel = dependencyManagerViewModel,
                        themeMode = themeMode,
                        onOpenProjects = { navigateTopLevel(HubDestination.PROJECTS) },
                        onOpenRuntimeManager = openRuntimeManagerRoute,
                        onInstallSuggestedRuntime = { pkg ->
                            runtimeManagerViewModel.selectTab(RuntimeManagerTab.STORE)
                            runtimeManagerViewModel.selectTypeFilter(pkg.runtimeType)
                            runtimeManagerViewModel.requestInstallPackage(pkg)
                            openRuntimeManagerRoute()
                        },
                        onOpenWebPreview = openWebPreviewRoute,
                        onOpenDependencyManager = openDependencyManagerRoute,
                        onOpenFileInEditor = { project, relDir, entry ->
                            codeEditorViewModel.openFile(
                                pathOrUri = entry.path,
                                projectId = project.id,
                                workingCopyRoot = project.workingCopyPath,
                                relativeDir = relDir,
                                onOpened = openEditorRoute,
                            )
                        },
                        onOpenEditor = { project, relDir ->
                            codeEditorViewModel.setProjectContext(
                                projectId = project?.id,
                                workingCopyRoot = project?.workingCopyPath,
                                relativeDir = relDir,
                            )
                            codeEditorViewModel.refreshOrphanDrafts()
                            openEditorRoute()
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                    )
                }
            }
        }
    }
}

@Composable
private fun StHubNavHost(
    navController: NavHostController,
    homeViewModel: HomeViewModel,
    projectsViewModel: ProjectsViewModel,
    settingsViewModel: SettingsViewModel,
    codeEditorViewModel: CodeEditorViewModel,
    runtimeManagerViewModel: RuntimeManagerViewModel,
    dependencyManagerViewModel: DependencyManagerViewModel,
    themeMode: ThemeMode,
    onOpenProjects: () -> Unit,
    onOpenRuntimeManager: () -> Unit,
    onInstallSuggestedRuntime: (RuntimePackage) -> Unit,
    onOpenWebPreview: (ProjectEntity) -> Unit,
    onOpenDependencyManager: (ProjectEntity) -> Unit,
    onOpenFileInEditor: (ProjectEntity, String, FileEntryDetails) -> Unit,
    onOpenEditor: (ProjectEntity?, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    NavHost(
        navController = navController,
        startDestination = HubDestination.HOME.route,
        enterTransition = { fadeIn(animationSpec = tween(180)) },
        exitTransition = { fadeOut(animationSpec = tween(180)) },
        popEnterTransition = { fadeIn(animationSpec = tween(180)) },
        popExitTransition = { fadeOut(animationSpec = tween(180)) },
        modifier = modifier,
    ) {
        composable(HubDestination.HOME.route) {
            HomeScreen(
                viewModel = homeViewModel,
                onOpenProjects = onOpenProjects,
            )
        }
        composable(HubDestination.PROJECTS.route) {
            ProjectsScreen(
                viewModel = projectsViewModel,
                onOpenFileInEditor = onOpenFileInEditor,
                onOpenEditor = onOpenEditor,
                onOpenRuntimeManager = onOpenRuntimeManager,
                onInstallSuggestedRuntime = onInstallSuggestedRuntime,
                onOpenWebPreview = onOpenWebPreview,
                onOpenDependencyManager = onOpenDependencyManager,
            )
        }
        composable(HubDestination.TERMINAL.route) {
            TerminalSectionScreen()
        }
        composable(HubDestination.SERVERS.route) {
            ServersSectionScreen()
        }
        composable(HubDestination.SETTINGS.route) {
            SettingsScreen(
                viewModel = settingsViewModel,
                onOpenRuntimeManager = onOpenRuntimeManager,
            )
        }
        composable(ROUTE_CODE_EDITOR) {
            CodeEditorScreen(
                viewModel = codeEditorViewModel,
                themeMode = themeMode,
                onExitEditor = { navController.popBackStack() },
            )
        }
        composable(ROUTE_RUNTIME_MANAGER) {
            RuntimeManagerScreen(
                viewModel = runtimeManagerViewModel,
                onBack = { navController.popBackStack() },
            )
        }
        composable(ROUTE_WEB_PREVIEW) {
            WebPreviewScreen(
                viewModel = runtimeManagerViewModel,
                onBack = { navController.popBackStack() },
            )
        }
        composable(ROUTE_DEPENDENCY_MANAGER) {
            DependencyManagerScreen(
                viewModel = dependencyManagerViewModel,
                onBack = { navController.popBackStack() },
            )
        }
    }
}
