package com.example.engine.runtime

import com.example.core.architecture.EngineResult
import com.example.core.filesystem.FileSystemManager
import com.example.data.repository.ExecutionRepository
import com.example.data.repository.ProjectRepository
import com.example.data.repository.RuntimeRepository
import com.example.data.repository.StorageResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Safely deletes installed Runtimes after verifying active Process Engine usage
 * and Project assignments, preventing accidental removal of active dependencies.
 */
class RuntimeRemover(
    private val fileSystem: FileSystemManager,
    private val runtimeRepository: RuntimeRepository,
    private val projectRepository: ProjectRepository,
    private val executionRepository: ExecutionRepository,
    private val settingsStore: RuntimeSettingsStore,
) {
    suspend fun inspectRemovalImpact(runtimeId: String): RuntimeRemovalImpact? =
        withContext(Dispatchers.IO) {
            val entity = runtimeRepository.getRuntimeById(runtimeId) ?: return@withContext null
            val profiles = runtimeRepository.getProjectProfilesForRuntime(runtimeId)
            val projectIds = profiles.map { it.projectId }.distinct()
            val projectNames = projectIds.mapNotNull { pid ->
                projectRepository.getProjectById(pid)?.name ?: pid
            }
            val activeProcessNames = executionRepository.getActiveProcessNamesByRuntimeId(runtimeId)
            val protectedBuiltIn = entity.installSource in setOf("system", "built-in")
            RuntimeRemovalImpact(
                runtimeId = runtimeId,
                displayName = "${entity.runtimeType.name} ${entity.version}",
                assignedProjectIds = projectIds,
                assignedProjectNames = projectNames,
                activeProcessNames = activeProcessNames,
                isProtectedBuiltIn = protectedBuiltIn,
            )
        }

    suspend fun removeRuntime(
        runtimeId: String,
        force: Boolean = false,
    ): EngineResult<Unit> = withContext(Dispatchers.IO) {
        val entity = runtimeRepository.getRuntimeById(runtimeId)
            ?: return@withContext EngineResult.Failure("Runtime $runtimeId не найден")

        val impact = inspectRemovalImpact(runtimeId)
        if (impact != null && impact.isProtectedBuiltIn) {
            return@withContext EngineResult.Failure(
                "Встроенный/системный Runtime (${impact.displayName}) нельзя удалить",
            )
        }
        if (!force && impact != null && impact.requiresConfirmation) {
            val reason = buildString {
                if (impact.activeProcessNames.isNotEmpty()) {
                    append("Используется активными процессами: ${impact.activeProcessNames.joinToString()}. ")
                }
                if (impact.assignedProjectNames.isNotEmpty()) {
                    append("Назначен проектам: ${impact.assignedProjectNames.joinToString()}.")
                }
            }
            return@withContext EngineResult.Failure(reason.trim())
        }

        when (val res = runtimeRepository.deleteRuntimeById(runtimeId)) {
            is StorageResult.Error -> return@withContext EngineResult.Failure(res.message, res.cause)
            is StorageResult.Success -> Unit
        }

        if (settingsStore.settings.value.defaultRuntimeIds[entity.runtimeType] == runtimeId) {
            settingsStore.setDefaultRuntimeForType(entity.runtimeType, null)
        }

        val dir = File(entity.installPath)
        val runtimeRootCanonical = fileSystem.layout.runtimeDir.canonicalFile
        runCatching {
            val dirCanonical = dir.canonicalFile
            if (dir.exists() && dirCanonical.path.startsWith(runtimeRootCanonical.path + File.separator)) {
                dirCanonical.deleteRecursively()
            }
        }
        EngineResult.Success(Unit)
    }
}
