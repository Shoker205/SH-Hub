package com.example.engine.runtime

import com.example.core.architecture.EngineResult
import com.example.core.filesystem.FileSystemManager
import com.example.data.local.entity.RuntimeEnvironmentEntity
import com.example.data.local.model.RuntimeType
import com.example.data.repository.RuntimeRepository
import com.example.data.repository.StorageResult
import com.example.data.security.SecretSanitizer
import java.io.File
import java.util.UUID

/**
 * Manages isolated environment variables per Runtime (PATH, LD_LIBRARY_PATH, PYTHONHOME,
 * PYTHONPATH, NODE_PATH, HOME, TMPDIR), persists sanitized entries in Room, and builds
 * unified LaunchSpecs ready for Process Engine & Hosting Engine.
 */
class RuntimeEnvironmentManager(
    private val fileSystem: FileSystemManager,
    private val runtimeRepository: RuntimeRepository,
    private val providerLookup: (RuntimeType) -> RuntimeProvider?,
) {
    suspend fun buildEnvironmentMap(
        runtimeId: String,
        runtimeType: RuntimeType,
        installDir: File,
        manifest: RuntimeDiskManifest? = null,
        projectEnv: Map<String, String> = emptyMap(),
    ): Map<String, String> {
        val env = linkedMapOf<String, String>()

        val systemPath = System.getenv("PATH")?.takeIf { it.isNotBlank() } ?: "/system/bin:/system/xbin"
        val binDir = File(installDir, "bin")
        val usrBinDir = File(installDir, "usr/bin")
        val libDir = File(installDir, "lib")
        val usrLibDir = File(installDir, "usr/lib")

        val pathSegments = buildList {
            if (binDir.exists()) add(binDir.absolutePath)
            if (usrBinDir.exists()) add(usrBinDir.absolutePath)
            addAll(systemPath.split(':').filter { it.isNotBlank() })
        }.distinct()

        env["PATH"] = pathSegments.joinToString(":")
        val libSegments = buildList {
            if (libDir.exists()) add(libDir.absolutePath)
            if (usrLibDir.exists()) add(usrLibDir.absolutePath)
            System.getenv("LD_LIBRARY_PATH")?.takeIf { it.isNotBlank() }?.let { add(it) }
        }.distinct()
        if (libSegments.isNotEmpty()) {
            env["LD_LIBRARY_PATH"] = libSegments.joinToString(":")
        }

        val isolatedHome = File(installDir, ".home").apply { if (!exists()) mkdirs() }
        val isolatedTmp = fileSystem.layout.tempDir.apply { if (!exists()) mkdirs() }
        env["HOME"] = isolatedHome.absolutePath
        env["TMPDIR"] = isolatedTmp.absolutePath
        env["TERM"] = "xterm-256color"
        env["STHUB_RUNTIME_ID"] = runtimeId
        env["STHUB_RUNTIME_ROOT"] = installDir.absolutePath

        providerLookup(runtimeType)?.let { provider ->
            env.putAll(provider.buildEnvironment(installDir, manifest))
        }

        val dbEntries = runtimeRepository.getEnvironmentEntries(runtimeId)
        for (entry in dbEntries) {
            if (entry.isSecretBacked && !entry.secretRefId.isNullOrBlank()) {
                env[entry.envKey] = "{{SECRET:${entry.secretRefId}}}"
            } else {
                env[entry.envKey] = entry.envValueOrPlaceholder
            }
        }

        val sanitizedProjectEnv = SecretSanitizer.filterNonSecretEnvVars(projectEnv)
        env.putAll(sanitizedProjectEnv)
        return env
    }

    suspend fun saveCustomEnvironmentEntry(
        runtimeId: String,
        key: String,
        value: String,
        secretRefId: String? = null,
    ): EngineResult<Unit> {
        val cleanKey = key.trim()
        if (cleanKey.isEmpty() || cleanKey.contains('=')) {
            return EngineResult.Failure("Некорректное имя переменной окружения: $key")
        }
        val isSecret = secretRefId != null || SecretSanitizer.isSensitiveEnvKey(cleanKey)
        val storedValue = if (isSecret) "" else value
        val entity = RuntimeEnvironmentEntity(
            id = UUID.nameUUIDFromBytes("$runtimeId:$cleanKey".toByteArray()).toString(),
            runtimeId = runtimeId,
            envKey = cleanKey,
            envValueOrPlaceholder = storedValue,
            secretRefId = secretRefId,
            isSecretBacked = isSecret,
        )
        return when (val res = runtimeRepository.upsertEnvironmentEntry(entity)) {
            is StorageResult.Success -> EngineResult.Success(Unit)
            is StorageResult.Error -> EngineResult.Failure(res.message, res.cause)
        }
    }

    suspend fun removeCustomEnvironmentEntry(runtimeId: String, key: String): EngineResult<Unit> =
        when (val res = runtimeRepository.deleteEnvironmentEntry(runtimeId, key)) {
            is StorageResult.Success -> EngineResult.Success(Unit)
            is StorageResult.Error -> EngineResult.Failure(res.message, res.cause)
        }

    suspend fun buildLaunchSpec(
        runtime: InstalledRuntimeRecord,
        projectWorkingDir: File,
        projectConfig: ProjectRuntimeConfig,
    ): EngineResult<RuntimeLaunchSpec> {
        val provider = providerLookup(runtime.entity.runtimeType)
            ?: return EngineResult.Failure("Провайдер для ${runtime.entity.runtimeType} не зарегистрирован")

        val effectiveWorkDir = projectConfig.workingDirectoryOverride
            ?.takeIf { it.isNotBlank() }
            ?.let { override ->
                fileSystem.resolveInside(projectWorkingDir, override)
            } ?: projectWorkingDir

        val installDir = File(runtime.entity.installPath)
        val env = buildEnvironmentMap(
            runtimeId = runtime.id,
            runtimeType = runtime.entity.runtimeType,
            installDir = installDir,
            manifest = runtime.manifest,
            projectEnv = projectConfig.nonSecretEnv,
        )
        val dbSecretRefs = runtimeRepository.getEnvironmentEntries(runtime.id)
            .mapNotNull { it.secretRefId }

        val command = provider.buildProjectLaunchCommand(
            executablePath = runtime.executableFullPath,
            entryCommand = projectConfig.launchCommand,
            args = projectConfig.launchArguments,
            projectDir = effectiveWorkDir,
        )

        return EngineResult.Success(
            RuntimeLaunchSpec(
                runtimeId = runtime.id,
                runtimeType = runtime.entity.runtimeType,
                command = command,
                workingDirectory = effectiveWorkDir.absolutePath,
                environment = env,
                secretRefIds = dbSecretRefs,
            ),
        )
    }
}
