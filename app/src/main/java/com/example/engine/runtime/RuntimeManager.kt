package com.example.engine.runtime

import android.content.Context
import com.example.core.architecture.ComponentLifecycleState
import com.example.core.architecture.EngineResult
import com.example.core.architecture.ModuleId
import com.example.core.filesystem.FileSystemManager
import com.example.data.local.entity.ProjectEntity
import com.example.data.local.model.RuntimeInstallStatus
import com.example.data.local.model.RuntimeType
import com.example.data.repository.ExecutionRepository
import com.example.data.repository.ProjectRepository
import com.example.data.repository.RuntimeRepository
import com.example.data.repository.StorageResult
import com.example.engine.backup.ArchiveManager
import com.example.platform.android.AndroidPlatformContract
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.io.File

/**
 * Facade implementing RuntimeManagerContract and coordinating RuntimeStore, RuntimeInstaller,
 * RuntimeRegistry, RuntimeCompatibilityChecker, RuntimeValidator, RuntimeDownloadManager,
 * RuntimeEnvironmentManager, RuntimeRemover, RuntimeProjectResolver, and WebStaticPreviewServer.
 */
class RuntimeManager(
    private val context: Context,
    private val platformLayer: AndroidPlatformContract,
    private val fileSystem: FileSystemManager,
    private val archiveManager: ArchiveManager,
    private val runtimeRepository: RuntimeRepository,
    private val projectRepository: ProjectRepository,
    private val executionRepository: ExecutionRepository,
) : RuntimeManagerContract {

    override val id: ModuleId = ModuleId.RUNTIME_MANAGER

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _lifecycleState = MutableStateFlow(ComponentLifecycleState.READY)
    override val lifecycleState: StateFlow<ComponentLifecycleState> = _lifecycleState.asStateFlow()

    private val _validationReports = MutableStateFlow<Map<String, RuntimeValidationReport>>(emptyMap())
    val validationReports: StateFlow<Map<String, RuntimeValidationReport>> = _validationReports.asStateFlow()

    val settingsStore = RuntimeSettingsStore(context)
    val downloadSettings: StateFlow<RuntimeDownloadSettings> = settingsStore.settings

    val compatibilityChecker = RuntimeCompatibilityChecker(platformLayer, fileSystem)
    val downloadManager = RuntimeDownloadManager(context, fileSystem)
    val webPreviewServer = WebStaticPreviewServer()

    private lateinit var storeInternal: RuntimeStore

    val environmentManager = RuntimeEnvironmentManager(
        fileSystem = fileSystem,
        runtimeRepository = runtimeRepository,
        providerLookup = { type -> storeInternal.getProvider(type) },
    )

    val validator = RuntimeValidator(
        compatibilityChecker = compatibilityChecker,
        environmentManager = environmentManager,
        providerLookup = { type -> storeInternal.getProvider(type) },
    )

    val installer = RuntimeInstaller(
        fileSystem = fileSystem,
        archiveManager = archiveManager,
        validator = validator,
    )

    val registry = RuntimeRegistry(
        platformLayer = platformLayer,
        fileSystem = fileSystem,
        runtimeRepository = runtimeRepository,
        settingsStore = settingsStore,
    )

    val remover = RuntimeRemover(
        fileSystem = fileSystem,
        runtimeRepository = runtimeRepository,
        projectRepository = projectRepository,
        executionRepository = executionRepository,
        settingsStore = settingsStore,
    )

    val store: RuntimeStore = RuntimeStore(
        platformLayer = platformLayer,
        fileSystem = fileSystem,
        compatibilityChecker = compatibilityChecker,
        downloadManager = downloadManager,
        installer = installer,
        registry = registry,
        runtimeRepository = runtimeRepository,
        settingsStore = settingsStore,
    ).also {
        storeInternal = it
        it.registerProvider(PythonRuntimeProvider())
        it.registerProvider(NodeJsRuntimeProvider())
        it.registerProvider(WebRuntimeProvider())
        it.registerProvider(ShellRuntimeProvider())
    }

    val projectResolver = RuntimeProjectResolver { store.allProviders() }

    val catalogPackages: StateFlow<List<RuntimePackage>> = store.catalogPackages
    val installProgress: StateFlow<Map<String, RuntimeInstallProgress>> = store.installProgress
    val isRefreshingCatalog: StateFlow<Boolean> = store.isRefreshingCatalog

    val installedRuntimes: StateFlow<List<InstalledRuntimeRecord>> = registry
        .observeInstalledRuntimes(
            catalogProvider = { store.catalogPackages.value },
            validationMapFlow = _validationReports,
        )
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = emptyList(),
        )

    override val availableRuntimes: StateFlow<List<RuntimeDescriptor>> = installedRuntimes
        .map { records ->
            records.map { record ->
                RuntimeDescriptor(
                    id = record.id,
                    name = record.displayName,
                    version = record.entity.version,
                    targetAbi = record.entity.architecture,
                    executablePath = record.executableFullPath,
                    state = when (record.entity.installStatus) {
                        RuntimeInstallStatus.VERIFIED -> RuntimeInstallState.VERIFIED
                        RuntimeInstallStatus.NOT_INSTALLED -> RuntimeInstallState.NOT_INSTALLED
                        RuntimeInstallStatus.CORRUPTED,
                        RuntimeInstallStatus.FAILED,
                        -> RuntimeInstallState.CORRUPTED
                        RuntimeInstallStatus.INSTALLING,
                        RuntimeInstallStatus.INSTALLED,
                        -> RuntimeInstallState.NOT_INSTALLED
                    },
                )
            }
        }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = emptyList(),
        )

    override suspend fun initialize(): EngineResult<Unit> = runCatching {
        fileSystem.layout.runtimeDir.mkdirs()
        store.rebuildStaticCatalog()
        val systemReports = registry.ensureBuiltInAndSystemRegistered(validator)
        _validationReports.update { it + systemReports }
        _lifecycleState.value = ComponentLifecycleState.READY
    }.fold(
        onSuccess = { EngineResult.Success(Unit) },
        onFailure = { EngineResult.Failure(it.message ?: "Ошибка инициализации RuntimeManager", it) },
    )

    override suspend fun shutdown() {
        webPreviewServer.stop()
        _lifecycleState.value = ComponentLifecycleState.STOPPED
    }

    override suspend fun verifyRuntime(runtimeId: String): EngineResult<RuntimeDescriptor> {
        val reportResult = validateAndPersist(runtimeId)
        val report = when (reportResult) {
            is EngineResult.Success -> reportResult.value
            is EngineResult.Failure -> return EngineResult.Failure(reportResult.reason, reportResult.cause)
            is EngineResult.NotImplemented -> return EngineResult.Failure(reportResult.detail)
        }
        val descriptor = availableRuntimes.value.firstOrNull { it.id == runtimeId }
            ?: return EngineResult.Failure("Runtime descriptor not found after verify")
        return if (report.status == RuntimeInstallStatus.VERIFIED) {
            EngineResult.Success(descriptor)
        } else {
            EngineResult.Failure(report.summary, null)
        }
    }

    suspend fun validateAndPersist(runtimeId: String): EngineResult<RuntimeValidationReport> {
        val record = registry.getInstalledRecord(runtimeId)
            ?: return EngineResult.Failure("Runtime $runtimeId не найден")
        val sourceKind = record.manifest?.sourceKind ?: when (record.entity.installSource) {
            "system" -> RuntimeSourceKind.SYSTEM
            "built-in" -> RuntimeSourceKind.BUILT_IN
            else -> RuntimeSourceKind.ARCHIVE_URL
        }
        val execRel = record.manifest?.executableRelativePath ?: when (record.entity.runtimeType) {
            RuntimeType.PYTHON -> "bin/python3"
            RuntimeType.NODE -> "bin/node"
            RuntimeType.WEB -> ""
            RuntimeType.SHELL -> if (sourceKind == RuntimeSourceKind.SYSTEM) ShellRuntimeProvider.SYSTEM_SH_PATH else "bin/bash"
        }
        val report = validator.validate(
            runtimeId = record.id,
            runtimeType = record.entity.runtimeType,
            architecture = record.entity.architecture,
            sourceKind = sourceKind,
            installDir = File(record.entity.installPath),
            executableRelativePath = execRel,
            manifest = record.manifest,
        )
        registry.saveValidationManifest(record.entity, record.manifest, report)
        _validationReports.update { it + (runtimeId to report) }
        return EngineResult.Success(report)
    }

    override suspend fun buildEnvironment(runtimeId: String): EngineResult<Map<String, String>> {
        val record = registry.getInstalledRecord(runtimeId)
            ?: return EngineResult.Failure("Runtime $runtimeId не найден")
        val env = environmentManager.buildEnvironmentMap(
            runtimeId = runtimeId,
            runtimeType = record.entity.runtimeType,
            installDir = File(record.entity.installPath),
            manifest = record.manifest,
        )
        return EngineResult.Success(env)
    }

    override fun registerRuntimeProvider(extension: RuntimeProviderExtension) {
        if (extension is RuntimeProvider) {
            store.registerProvider(extension)
        }
    }

    fun observeProjectResolution(project: ProjectEntity): Flow<ProjectRuntimeResolution> = combine(
        runtimeRepository.observeProjectProfiles(project.id),
        installedRuntimes,
        catalogPackages,
        downloadSettings,
    ) { profiles, allInstalled, catalog, settings ->
        val recordById = allInstalled.associateBy { it.id }
        val assigned = profiles.mapNotNull { recordById[it.runtimeId] }
        val primaryId = profiles.firstOrNull { it.isPrimary }?.runtimeId
        projectResolver.resolveForProject(
            project = project,
            assignedRecords = assigned,
            primaryAssignedId = primaryId,
            allInstalled = allInstalled,
            catalogPackages = catalog,
            defaultIds = settings.defaultRuntimeIds,
        )
    }

    suspend fun assignRuntimeProfileToProject(
        projectId: String,
        runtimeId: String,
        makePrimary: Boolean,
    ): EngineResult<Unit> {
        val res = if (makePrimary) {
            runtimeRepository.setPrimaryRuntimeForProject(projectId, runtimeId)
        } else {
            runtimeRepository.assignRuntimeToProject(projectId, runtimeId, isPrimary = false)
        }
        return when (res) {
            is StorageResult.Success -> {
                if (makePrimary) {
                    val project = projectRepository.getProjectById(projectId)
                    if (project != null) {
                        val currentCfg = ProjectRuntimeConfig.fromProjectSettingsJson(project.settingsJson)
                        val updatedJson = ProjectRuntimeConfig.mergeIntoProjectSettingsJson(
                            project.settingsJson,
                            currentCfg.copy(primaryRuntimeId = runtimeId),
                        )
                        projectRepository.updateProject(
                            project.copy(
                                settingsJson = updatedJson,
                                updatedAt = System.currentTimeMillis(),
                            ),
                        )
                    }
                }
                EngineResult.Success(Unit)
            }

            is StorageResult.Error -> EngineResult.Failure(res.message, res.cause)
        }
    }

    suspend fun unassignRuntimeProfileFromProject(
        projectId: String,
        runtimeId: String,
    ): EngineResult<Unit> {
        return when (val res = runtimeRepository.unassignRuntimeFromProject(projectId, runtimeId)) {
            is StorageResult.Success -> EngineResult.Success(Unit)
            is StorageResult.Error -> EngineResult.Failure(res.message, res.cause)
        }
    }

    suspend fun updateProjectRuntimeConfig(
        projectId: String,
        config: ProjectRuntimeConfig,
    ): EngineResult<Unit> {
        val project = projectRepository.getProjectById(projectId)
            ?: return EngineResult.Failure("Проект $projectId не найден")
        val mergedJson = ProjectRuntimeConfig.mergeIntoProjectSettingsJson(project.settingsJson, config)
        return when (
            val res = projectRepository.updateProject(
                project.copy(
                    settingsJson = mergedJson,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
        ) {
            is StorageResult.Success -> EngineResult.Success(Unit)
            is StorageResult.Error -> EngineResult.Failure(res.message, res.cause)
        }
    }

    suspend fun buildLaunchSpecForProject(project: ProjectEntity): EngineResult<RuntimeLaunchSpec> {
        val allInstalled = installedRuntimes.value
        val recordById = allInstalled.associateBy { it.id }
        val profiles = runtimeRepository.observeProjectProfiles(project.id).first()
        val assigned = profiles.mapNotNull { recordById[it.runtimeId] }
        val primaryId = profiles.firstOrNull { it.isPrimary }?.runtimeId
        val resolution = projectResolver.resolveForProject(
            project = project,
            assignedRecords = assigned,
            primaryAssignedId = primaryId,
            allInstalled = allInstalled,
            catalogPackages = catalogPackages.value,
            defaultIds = downloadSettings.value.defaultRuntimeIds,
        )
        val targetRuntime = resolution.effectiveRuntime
            ?: return EngineResult.Failure(
                resolution.conflict?.message ?: "Подходящий Runtime для проекта «${project.name}» не найден",
            )
        return environmentManager.buildLaunchSpec(
            runtime = targetRuntime,
            projectWorkingDir = File(project.workingCopyPath),
            projectConfig = resolution.config,
        )
    }

    suspend fun setDefaultRuntimeForType(type: RuntimeType, runtimeId: String) {
        settingsStore.setDefaultRuntimeForType(type, runtimeId)
    }
}
