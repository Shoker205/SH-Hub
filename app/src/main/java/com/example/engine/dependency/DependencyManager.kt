package com.example.engine.dependency

import com.example.core.architecture.ComponentLifecycleState
import com.example.core.architecture.EngineResult
import com.example.core.filesystem.FileSystemManager
import com.example.data.local.entity.ProjectEntity
import com.example.data.local.model.RuntimeType
import com.example.engine.runtime.RuntimeManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Facade coordinating Python and Node.js dependency providers, analyzer, cache manager,
 * and Runtime Manager integration.
 */
class DependencyManager(
    private val fileSystem: FileSystemManager,
    private val runtimeManager: RuntimeManager,
) : DependencyManagerContract {

    private val _lifecycleState = MutableStateFlow(ComponentLifecycleState.READY)
    override val lifecycleState: StateFlow<ComponentLifecycleState> = _lifecycleState.asStateFlow()

    override suspend fun initialize(): EngineResult<Unit> {
        _lifecycleState.value = ComponentLifecycleState.READY
        return EngineResult.Success(Unit)
    }

    override suspend fun shutdown() {
        _lifecycleState.value = ComponentLifecycleState.STOPPED
    }

    val cacheManager = DependencyCacheManager(fileSystem)
    val analyzer = DependencyAnalyzer()
    val pythonProvider = PythonDependencyProvider(fileSystem, runtimeManager.environmentManager)
    val nodeProvider = NodeDependencyProvider(fileSystem, runtimeManager.environmentManager)

    suspend fun getInstalledPackages(project: ProjectEntity): List<DependencyItem> = withContext(Dispatchers.IO) {
        val projectDir = File(project.workingCopyPath)
        val resolution = runtimeManager.projectResolver.resolveForProject(
            project = project,
            assignedRecords = emptyList(),
            primaryAssignedId = null,
            allInstalled = runtimeManager.installedRuntimes.value,
            catalogPackages = runtimeManager.catalogPackages.value,
            defaultIds = runtimeManager.downloadSettings.value.defaultRuntimeIds,
        )
        val runtime = resolution.effectiveRuntime ?: return@withContext emptyList()

        when (runtime.entity.runtimeType) {
            RuntimeType.PYTHON -> pythonProvider.listInstalledPackages(projectDir, project.id, runtime)
            RuntimeType.NODE -> nodeProvider.listInstalledPackages(projectDir, project.id, runtime)
            else -> emptyList()
        }
    }

    suspend fun installPackage(project: ProjectEntity, packageName: String): EngineResult<DependencyOperationResult> = withContext(Dispatchers.IO) {
        val projectDir = File(project.workingCopyPath)
        val resolution = runtimeManager.projectResolver.resolveForProject(
            project = project,
            assignedRecords = emptyList(),
            primaryAssignedId = null,
            allInstalled = runtimeManager.installedRuntimes.value,
            catalogPackages = runtimeManager.catalogPackages.value,
            defaultIds = runtimeManager.downloadSettings.value.defaultRuntimeIds,
        )
        val runtime = resolution.effectiveRuntime
            ?: return@withContext EngineResult.Failure("Не найден подходящий Runtime для установки пакетов")

        val result = when (runtime.entity.runtimeType) {
            RuntimeType.PYTHON -> pythonProvider.installPackage(projectDir, packageName, runtime)
            RuntimeType.NODE -> nodeProvider.installPackage(projectDir, packageName, runtime)
            else -> DependencyOperationResult(false, "Экосистема ${runtime.entity.runtimeType} не поддерживает установку пакетов")
        }
        if (result.success) EngineResult.Success(result) else EngineResult.Failure(result.message, Throwable(result.stderr))
    }

    suspend fun uninstallPackage(project: ProjectEntity, packageName: String): EngineResult<DependencyOperationResult> = withContext(Dispatchers.IO) {
        val projectDir = File(project.workingCopyPath)
        val resolution = runtimeManager.projectResolver.resolveForProject(
            project = project,
            assignedRecords = emptyList(),
            primaryAssignedId = null,
            allInstalled = runtimeManager.installedRuntimes.value,
            catalogPackages = runtimeManager.catalogPackages.value,
            defaultIds = runtimeManager.downloadSettings.value.defaultRuntimeIds,
        )
        val runtime = resolution.effectiveRuntime
            ?: return@withContext EngineResult.Failure("Не найден подходящий Runtime")

        val result = when (runtime.entity.runtimeType) {
            RuntimeType.PYTHON -> pythonProvider.uninstallPackage(projectDir, packageName, runtime)
            RuntimeType.NODE -> nodeProvider.uninstallPackage(projectDir, packageName, runtime)
            else -> DependencyOperationResult(false, "Не поддерживается")
        }
        if (result.success) EngineResult.Success(result) else EngineResult.Failure(result.message, Throwable(result.stderr))
    }

    suspend fun installAllDeclared(project: ProjectEntity): EngineResult<DependencyOperationResult> = withContext(Dispatchers.IO) {
        val projectDir = File(project.workingCopyPath)
        val resolution = runtimeManager.projectResolver.resolveForProject(
            project = project,
            assignedRecords = emptyList(),
            primaryAssignedId = null,
            allInstalled = runtimeManager.installedRuntimes.value,
            catalogPackages = runtimeManager.catalogPackages.value,
            defaultIds = runtimeManager.downloadSettings.value.defaultRuntimeIds,
        )
        val runtime = resolution.effectiveRuntime
            ?: return@withContext EngineResult.Failure("Не найден подходящий Runtime")

        val result = when (runtime.entity.runtimeType) {
            RuntimeType.PYTHON -> {
                val req = File(projectDir, "requirements.txt")
                if (req.exists()) pythonProvider.installFromRequirements(projectDir, req, runtime)
                else pythonProvider.ensureVirtualEnv(projectDir, runtime)
            }
            RuntimeType.NODE -> nodeProvider.installAll(projectDir, runtime)
            else -> DependencyOperationResult(false, "Не поддерживается")
        }
        if (result.success) EngineResult.Success(result) else EngineResult.Failure(result.message, Throwable(result.stderr))
    }

    suspend fun analyzeProject(project: ProjectEntity): DependencyAnalysisReport = withContext(Dispatchers.IO) {
        val projectDir = File(project.workingCopyPath)
        val installed = getInstalledPackages(project)
        analyzer.analyze(projectDir, project.id, installed)
    }
}
