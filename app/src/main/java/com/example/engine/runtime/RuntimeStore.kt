package com.example.engine.runtime

import com.example.core.filesystem.FileSystemManager
import com.example.data.local.model.RuntimeType
import com.example.data.repository.RuntimeRepository
import com.example.platform.android.AndroidPlatformContract
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Central Runtime Store managing registered RuntimeProviders, catalog syncing,
 * compatibility & free-space checks, verifiable download/install pipelines,
 * and side-by-side multi-version updates.
 */
class RuntimeStore(
    private val platformLayer: AndroidPlatformContract,
    private val fileSystem: FileSystemManager,
    private val compatibilityChecker: RuntimeCompatibilityChecker,
    private val downloadManager: RuntimeDownloadManager,
    private val installer: RuntimeInstaller,
    private val registry: RuntimeRegistry,
    private val runtimeRepository: RuntimeRepository,
    private val settingsStore: RuntimeSettingsStore,
) {
    private val providers = CopyOnWriteArrayList<RuntimeProvider>()

    private val _catalogPackages = MutableStateFlow<List<RuntimePackage>>(emptyList())
    val catalogPackages: StateFlow<List<RuntimePackage>> = _catalogPackages.asStateFlow()

    private val _installProgress = MutableStateFlow<Map<String, RuntimeInstallProgress>>(emptyMap())
    val installProgress: StateFlow<Map<String, RuntimeInstallProgress>> = _installProgress.asStateFlow()

    private val _isRefreshingCatalog = MutableStateFlow(false)
    val isRefreshingCatalog: StateFlow<Boolean> = _isRefreshingCatalog.asStateFlow()

    fun registerProvider(provider: RuntimeProvider) {
        if (providers.none { it.runtimeType == provider.runtimeType }) {
            providers.add(provider)
            rebuildStaticCatalog()
        }
    }

    fun getProvider(type: RuntimeType): RuntimeProvider? =
        providers.firstOrNull { it.runtimeType == type }

    fun allProviders(): List<RuntimeProvider> = providers.toList()

    fun rebuildStaticCatalog() {
        val env = platformLayer.getEnvironmentSnapshot()
        _catalogPackages.value = providers.flatMap { it.catalogPackages(env) }
    }

    suspend fun refreshCatalogFromRemote(): Result<List<RuntimePackage>> = withContext(Dispatchers.IO) {
        _isRefreshingCatalog.value = true
        try {
            val env = platformLayer.getEnvironmentSnapshot()
            val refreshed = mutableListOf<RuntimePackage>()
            var anyRemoteSuccess = false
            for (provider in providers) {
                val list = runCatching { provider.refreshRemoteCatalog(env) }
                    .onSuccess { anyRemoteSuccess = true }
                    .getOrElse { provider.catalogPackages(env) }
                refreshed += list
            }
            _catalogPackages.value = refreshed
            if (anyRemoteSuccess) {
                settingsStore.recordCatalogSyncTimestamp()
            }
            Result.success(refreshed)
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            _isRefreshingCatalog.value = false
        }
    }

    fun inspectCompatibility(pkg: RuntimePackage): RuntimeCompatibilityReport =
        compatibilityChecker.checkPackageForDevice(pkg)

    fun checkMobileNetworkWarning(pkg: RuntimePackage): String? =
        downloadManager.checkNetworkPolicy(pkg, settingsStore.settings.value)

    suspend fun installPackage(
        pkg: RuntimePackage,
        userConfirmed: Boolean,
        allowCellularOverride: Boolean = false,
    ): Result<InstallOutcome> {
        val settings = settingsStore.settings.value
        val transport = downloadManager.currentTransportKind(pkg.downloadUrl)
        val canAutoInstallWifi = settings.wifiAutoInstallIfPermitted &&
            transport == NetworkTransportKind.WIFI_OR_UNMETERED

        if (!userConfirmed && !canAutoInstallWifi && pkg.sourceKind != RuntimeSourceKind.BUILT_IN && pkg.sourceKind != RuntimeSourceKind.SYSTEM) {
            return Result.failure(
                IllegalStateException("Установка Runtime требует явного подтверждения пользователя"),
            )
        }

        if (pkg.sourceKind == RuntimeSourceKind.BUILT_IN || pkg.sourceKind == RuntimeSourceKind.SYSTEM) {
            return Result.failure(IllegalStateException("Встроенный/системный Runtime уже зарегистрирован"))
        }

        emitProgress(
            RuntimeInstallProgress(
                packageId = pkg.id,
                phase = RuntimeInstallPhase.CHECKING,
                message = "Проверка совместимости и свободного места…",
            ),
        )

        var resolvedPkg = pkg
        if (resolvedPkg.requiresIndexSyncForChecksum && resolvedPkg.checksumSha256.isBlank()) {
            val synced = runCatching {
                refreshCatalogFromRemote().getOrNull()
                    ?.firstOrNull {
                        it.runtimeType == pkg.runtimeType &&
                            it.architecture == pkg.architecture &&
                            it.checksumSha256.isNotBlank()
                    }
            }.getOrNull()
            if (synced != null) {
                resolvedPkg = synced
            } else {
                val msg = "Не удалось получить SHA-256 из официального индекса для ${pkg.displayName}. Подключитесь к сети и синхронизируйте каталог."
                emitProgress(
                    RuntimeInstallProgress(
                        packageId = pkg.id,
                        phase = RuntimeInstallPhase.FAILED,
                        message = msg,
                    ),
                )
                return Result.failure(IllegalStateException(msg))
            }
        }

        val compat = compatibilityChecker.checkPackageForDevice(resolvedPkg)
        if (!compat.isCompatible) {
            val reason = compat.blockingReasons.joinToString("; ")
            emitProgress(
                RuntimeInstallProgress(
                    packageId = pkg.id,
                    phase = RuntimeInstallPhase.FAILED,
                    message = reason,
                ),
            )
            return Result.failure(IllegalStateException(reason))
        }

        val tempDownloadFile = File(
            fileSystem.layout.tempDir,
            "dl_${resolvedPkg.runtimeType.name.lowercase()}_${resolvedPkg.version}_${resolvedPkg.id.hashCode().toUInt()}.pkg",
        )

        return try {
            emitProgress(
                RuntimeInstallProgress(
                    packageId = pkg.id,
                    phase = RuntimeInstallPhase.DOWNLOADING,
                    totalBytes = resolvedPkg.downloadSizeBytes,
                    message = "Загрузка ${resolvedPkg.displayName}…",
                ),
            )

            val downloadRes = downloadManager.downloadAndVerify(
                pkg = resolvedPkg,
                destinationFile = tempDownloadFile,
                settings = settings,
                allowCellularOverride = allowCellularOverride,
                onProgress = { downloaded, total ->
                    val fraction = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else null
                    emitProgress(
                        RuntimeInstallProgress(
                            packageId = pkg.id,
                            phase = RuntimeInstallPhase.DOWNLOADING,
                            downloadedBytes = downloaded,
                            totalBytes = total,
                            progressFraction = fraction,
                            message = "Загрузка архива…",
                        ),
                    )
                },
            )

            val downloaded = downloadRes.getOrElse { err ->
                throw err
            }

            emitProgress(
                RuntimeInstallProgress(
                    packageId = pkg.id,
                    phase = RuntimeInstallPhase.EXTRACTING,
                    progressFraction = 1f,
                    message = "Распаковка во временную директорию…",
                ),
            )

            val installRes = installer.installFromArchive(
                pkg = resolvedPkg,
                archiveFile = downloaded.file,
                verifiedSha256 = downloaded.sha256,
                onPhase = { phase, detail ->
                    emitProgress(
                        RuntimeInstallProgress(
                            packageId = pkg.id,
                            phase = phase,
                            progressFraction = null,
                            message = detail,
                        ),
                    )
                },
            )

            val outcome = installRes.getOrElse { err -> throw err }
            runtimeRepository.upsertRuntime(outcome.entity)
            registry.saveValidationManifest(outcome.entity, outcome.manifest, outcome.validation)

            if (settingsStore.settings.value.defaultRuntimeIds[outcome.entity.runtimeType] == null) {
                settingsStore.setDefaultRuntimeForType(outcome.entity.runtimeType, outcome.entity.id)
            }

            emitProgress(
                RuntimeInstallProgress(
                    packageId = pkg.id,
                    phase = RuntimeInstallPhase.COMPLETED,
                    progressFraction = 1f,
                    message = "Установлен и проверен: ${outcome.manifest.displayName}",
                ),
            )
            Result.success(outcome)
        } catch (ce: CancellationException) {
            tempDownloadFile.delete()
            emitProgress(
                RuntimeInstallProgress(
                    packageId = pkg.id,
                    phase = RuntimeInstallPhase.CANCELLED,
                    message = "Установка отменена",
                ),
            )
            throw ce
        } catch (t: Throwable) {
            tempDownloadFile.delete()
            emitProgress(
                RuntimeInstallProgress(
                    packageId = pkg.id,
                    phase = RuntimeInstallPhase.FAILED,
                    message = t.message ?: "Ошибка установки Runtime",
                ),
            )
            Result.failure(t)
        } finally {
            if (tempDownloadFile.exists()) {
                tempDownloadFile.delete()
            }
        }
    }

    fun clearProgress(packageId: String) {
        _installProgress.update { it - packageId }
    }

    private fun emitProgress(progress: RuntimeInstallProgress) {
        _installProgress.update { it + (progress.packageId to progress) }
    }
}
