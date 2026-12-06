package com.example.engine.runtime

import com.example.core.filesystem.FileSystemManager
import com.example.data.local.entity.RuntimeEntity
import com.example.data.local.model.RuntimeInstallStatus
import com.example.data.local.model.RuntimeType
import com.example.data.repository.RuntimeRepository
import com.example.platform.android.AndroidPlatformContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import java.io.File

/**
 * Tracks installed runtimes across Room (runtimes table), disk manifests
 * (STHub/Runtime/.../sthub-runtime.json), and built-in/system runtimes (Shell & Web).
 */
class RuntimeRegistry(
    private val platformLayer: AndroidPlatformContract,
    private val fileSystem: FileSystemManager,
    private val runtimeRepository: RuntimeRepository,
    private val settingsStore: RuntimeSettingsStore,
) {
    fun observeInstalledRuntimes(
        catalogProvider: () -> List<RuntimePackage>,
        validationMapFlow: Flow<Map<String, RuntimeValidationReport>>,
    ): Flow<List<InstalledRuntimeRecord>> {
        val env = platformLayer.getEnvironmentSnapshot()
        val deviceAbis = env.abiInfo.supportedAbis.ifEmpty { listOf(env.abiInfo.primaryAbi) }
        return combine(
            runtimeRepository.observeAllRuntimes(),
            settingsStore.settings,
            validationMapFlow,
        ) { entities, settings, validations ->
            val catalog = catalogProvider()
            entities.map { entity ->
                buildRecord(
                    entity = entity,
                    settings = settings,
                    liveValidation = validations[entity.id],
                    catalog = catalog,
                    deviceAbis = deviceAbis,
                    androidApi = env.sdkInt,
                )
            }
        }.flowOn(Dispatchers.IO)
    }

    suspend fun getInstalledRecord(runtimeId: String): InstalledRuntimeRecord? {
        val entity = runtimeRepository.getRuntimeById(runtimeId) ?: return null
        val env = platformLayer.getEnvironmentSnapshot()
        val deviceAbis = env.abiInfo.supportedAbis.ifEmpty { listOf(env.abiInfo.primaryAbi) }
        return buildRecord(
            entity = entity,
            settings = settingsStore.settings.value,
            liveValidation = null,
            catalog = emptyList(),
            deviceAbis = deviceAbis,
            androidApi = env.sdkInt,
        )
    }

    suspend fun ensureBuiltInAndSystemRegistered(validator: RuntimeValidator): Map<String, RuntimeValidationReport> {
        val env = platformLayer.getEnvironmentSnapshot()
        val reports = linkedMapOf<String, RuntimeValidationReport>()
        val now = System.currentTimeMillis()

        // 1. System Shell (/system/bin/sh)
        val systemRootDir = File(fileSystem.layout.runtimeDir, "_system/shell").apply { mkdirs() }
        val existingShell = runtimeRepository.getRuntimeById(ShellRuntimeProvider.SYSTEM_SHELL_RUNTIME_ID)
        val shellEntity = existingShell ?: RuntimeEntity(
            id = ShellRuntimeProvider.SYSTEM_SHELL_RUNTIME_ID,
            runtimeType = RuntimeType.SHELL,
            version = "android-mksh",
            architecture = env.abiInfo.primaryAbi,
            installPath = systemRootDir.absolutePath,
            installSource = "system",
            checksumSha256 = "system-sh",
            installStatus = RuntimeInstallStatus.INSTALLED,
            installedAt = now,
        )
        val shellValidation = validator.validate(
            runtimeId = shellEntity.id,
            runtimeType = RuntimeType.SHELL,
            architecture = shellEntity.architecture,
            sourceKind = RuntimeSourceKind.SYSTEM,
            installDir = systemRootDir,
            executableRelativePath = ShellRuntimeProvider.SYSTEM_SH_PATH,
        )
        reports[shellEntity.id] = shellValidation
        val shellManifest = RuntimeDiskManifest(
            runtimeId = shellEntity.id,
            runtimeType = RuntimeType.SHELL,
            displayName = "Android System Shell (/system/bin/sh)",
            version = shellEntity.version,
            architecture = shellEntity.architecture,
            executableRelativePath = ShellRuntimeProvider.SYSTEM_SH_PATH,
            sourceKind = RuntimeSourceKind.SYSTEM,
            lastValidation = shellValidation,
        )
        File(systemRootDir, RuntimeInstaller.MANIFEST_FILE_NAME).writeText(shellManifest.toJsonString())
        runtimeRepository.upsertRuntime(shellEntity.copy(installStatus = shellValidation.status))

        // 2. Built-in Web Runtime
        val webRootDir = File(fileSystem.layout.runtimeDir, "_system/web").apply { mkdirs() }
        val existingWeb = runtimeRepository.getRuntimeById(WebRuntimeProvider.BUILTIN_WEB_RUNTIME_ID)
        val webEntity = existingWeb ?: RuntimeEntity(
            id = WebRuntimeProvider.BUILTIN_WEB_RUNTIME_ID,
            runtimeType = RuntimeType.WEB,
            version = WebRuntimeProvider.BUILTIN_WEB_VERSION,
            architecture = "noarch",
            installPath = webRootDir.absolutePath,
            installSource = "built-in",
            checksumSha256 = "builtin-web-static",
            installStatus = RuntimeInstallStatus.INSTALLED,
            installedAt = now,
        )
        val webValidation = validator.validate(
            runtimeId = webEntity.id,
            runtimeType = RuntimeType.WEB,
            architecture = webEntity.architecture,
            sourceKind = RuntimeSourceKind.BUILT_IN,
            installDir = webRootDir,
            executableRelativePath = "",
        )
        reports[webEntity.id] = webValidation
        val webManifest = RuntimeDiskManifest(
            runtimeId = webEntity.id,
            runtimeType = RuntimeType.WEB,
            displayName = "ST Hub Web Static Engine",
            version = webEntity.version,
            architecture = webEntity.architecture,
            executableRelativePath = "",
            sourceKind = RuntimeSourceKind.BUILT_IN,
            lastValidation = webValidation,
        )
        File(webRootDir, RuntimeInstaller.MANIFEST_FILE_NAME).writeText(webManifest.toJsonString())
        runtimeRepository.upsertRuntime(webEntity.copy(installStatus = webValidation.status))

        // Set sensible defaults if not set yet
        val defaults = settingsStore.settings.value.defaultRuntimeIds
        if (defaults[RuntimeType.SHELL] == null) {
            settingsStore.setDefaultRuntimeForType(RuntimeType.SHELL, shellEntity.id)
        }
        if (defaults[RuntimeType.WEB] == null) {
            settingsStore.setDefaultRuntimeForType(RuntimeType.WEB, webEntity.id)
        }
        return reports
    }

    suspend fun reconcileDiskConsistency(): Int {
        fileSystem.layout.runtimeDir.mkdirs()
        val entities = runtimeRepository.observeAllRuntimes().first()
        var repairedCount = 0
        for (entity in entities) {
            val isBuiltIn = entity.installSource in setOf("system", "built-in") ||
                entity.runtimeType == RuntimeType.WEB
            if (!isBuiltIn && !File(entity.installPath).exists() &&
                entity.installStatus != RuntimeInstallStatus.CORRUPTED
            ) {
                runtimeRepository.upsertRuntime(
                    entity.copy(installStatus = RuntimeInstallStatus.CORRUPTED),
                )
                repairedCount++
            }
        }
        return repairedCount
    }

    suspend fun saveValidationManifest(
        entity: RuntimeEntity,
        manifest: RuntimeDiskManifest?,
        report: RuntimeValidationReport,
    ) {
        val dir = File(entity.installPath).apply { mkdirs() }
        val updatedManifest = (manifest ?: RuntimeDiskManifest(
            runtimeId = entity.id,
            runtimeType = entity.runtimeType,
            displayName = "${entity.runtimeType.name} ${entity.version}",
            version = entity.version,
            architecture = entity.architecture,
            executableRelativePath = defaultExecRel(entity.runtimeType, entity.installSource),
            sourceKind = parseSourceKind(entity.installSource),
        )).copy(lastValidation = report)
        File(dir, RuntimeInstaller.MANIFEST_FILE_NAME).writeText(updatedManifest.toJsonString())
        runtimeRepository.upsertRuntime(entity.copy(installStatus = report.status))
    }

    private fun buildRecord(
        entity: RuntimeEntity,
        settings: RuntimeDownloadSettings,
        liveValidation: RuntimeValidationReport?,
        catalog: List<RuntimePackage>,
        deviceAbis: List<String>,
        androidApi: Int,
    ): InstalledRuntimeRecord {
        val installDir = File(entity.installPath)
        val manifestFile = File(installDir, RuntimeInstaller.MANIFEST_FILE_NAME)
        val rawManifest = if (manifestFile.exists()) {
            RuntimeDiskManifest.fromJsonString(manifestFile.readText(), deviceAbis, androidApi)
        } else {
            null
        }
        val manifest = if (liveValidation != null && rawManifest != null) {
            rawManifest.copy(lastValidation = liveValidation)
        } else {
            rawManifest
        }

        val relExec = manifest?.executableRelativePath ?: defaultExecRel(entity.runtimeType, entity.installSource)
        val exeFullPath = resolveExecutablePath(installDir, relExec, entity.runtimeType)
        val effectiveStatus = if (entity.installSource !in setOf("system", "built-in") &&
            entity.runtimeType != RuntimeType.WEB &&
            !installDir.exists()
        ) {
            RuntimeInstallStatus.CORRUPTED
        } else {
            liveValidation?.status ?: entity.installStatus
        }

        val diskSize = manifest?.installedSizeBytes?.takeIf { it > 0L }
            ?: if (entity.installSource in setOf("system", "built-in")) 0L else computeDirSize(installDir)

        val updateCandidate = catalog
            .filter { it.runtimeType == entity.runtimeType && it.architecture == entity.architecture }
            .firstOrNull { compareVersions(it.version, entity.version) > 0 && it.sourceKind != RuntimeSourceKind.BUILT_IN }

        val effectiveEntity = entity.copy(installStatus = effectiveStatus)
        return InstalledRuntimeRecord(
            entity = effectiveEntity,
            manifest = manifest,
            diskSizeBytes = diskSize,
            isDefaultForType = settings.defaultRuntimeIds[entity.runtimeType] == entity.id,
            executableFullPath = exeFullPath,
            updateCandidate = updateCandidate,
        )
    }

    private fun resolveExecutablePath(installDir: File, relPath: String, type: RuntimeType): String? {
        if (type == RuntimeType.WEB || relPath.isBlank()) return null
        val f = File(relPath)
        if (f.isAbsolute) return f.absolutePath
        val direct = File(installDir, relPath)
        if (direct.exists()) return direct.absolutePath
        val inUsr = File(installDir, "usr/$relPath")
        if (inUsr.exists()) return inUsr.absolutePath
        return direct.absolutePath
    }

    private fun defaultExecRel(type: RuntimeType, installSource: String): String = when (type) {
        RuntimeType.PYTHON -> "bin/python3"
        RuntimeType.NODE -> "bin/node"
        RuntimeType.WEB -> ""
        RuntimeType.SHELL -> if (installSource == "system") ShellRuntimeProvider.SYSTEM_SH_PATH else "bin/bash"
    }

    private fun parseSourceKind(source: String): RuntimeSourceKind = when (source.lowercase()) {
        "system" -> RuntimeSourceKind.SYSTEM
        "built-in" -> RuntimeSourceKind.BUILT_IN
        "termux_apt" -> RuntimeSourceKind.TERMUX_APT
        "local_archive" -> RuntimeSourceKind.LOCAL_ARCHIVE
        else -> RuntimeSourceKind.ARCHIVE_URL
    }

    private fun computeDirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}

internal fun compareVersions(a: String, b: String): Int {
    val pa = a.removePrefix("v").split('.', '-', '_').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
    val pb = b.removePrefix("v").split('.', '-', '_').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
    val max = maxOf(pa.size, pb.size)
    for (i in 0 until max) {
        val va = pa.getOrElse(i) { 0 }
        val vb = pb.getOrElse(i) { 0 }
        if (va != vb) return va.compareTo(vb)
    }
    return 0
}
