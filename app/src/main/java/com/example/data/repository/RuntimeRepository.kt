package com.example.data.repository

import androidx.room.withTransaction
import com.example.data.local.dao.DependencyDao
import com.example.data.local.dao.RuntimeDao
import com.example.data.local.db.StHubDatabase
import com.example.data.local.entity.DependencyEntity
import com.example.data.local.entity.ProjectRuntimeCrossRef
import com.example.data.local.entity.RuntimeEntity
import com.example.data.local.entity.RuntimeEnvironmentEntity
import com.example.data.local.model.RuntimeType
import com.example.data.security.SecretSanitizer
import kotlinx.coroutines.flow.Flow

class RuntimeRepository(
    private val database: StHubDatabase,
    private val runtimeDao: RuntimeDao,
    private val dependencyDao: DependencyDao,
) {
    fun observeAllRuntimes(): Flow<List<RuntimeEntity>> =
        runtimeDao.observeAllRuntimes()

    fun observeRuntimesByType(type: RuntimeType): Flow<List<RuntimeEntity>> =
        runtimeDao.observeByType(type)

    fun observeProjectRuntimes(projectId: String): Flow<List<RuntimeEntity>> =
        runtimeDao.observeRuntimesForProject(projectId)

    fun observeProjectProfiles(projectId: String): Flow<List<ProjectRuntimeCrossRef>> =
        runtimeDao.observeProjectProfiles(projectId)

    fun observeRuntimeEnvironment(runtimeId: String): Flow<List<RuntimeEnvironmentEntity>> =
        runtimeDao.observeEnvironmentEntries(runtimeId)

    fun observeProjectDependencies(projectId: String): Flow<List<DependencyEntity>> =
        dependencyDao.observeByProjectId(projectId)

    suspend fun getRuntimeById(runtimeId: String): RuntimeEntity? =
        runtimeDao.getById(runtimeId)

    suspend fun getRuntimeByIdentity(
        type: RuntimeType,
        version: String,
        architecture: String,
    ): RuntimeEntity? = runtimeDao.getByIdentity(type, version, architecture)

    suspend fun getProjectProfilesForRuntime(runtimeId: String): List<ProjectRuntimeCrossRef> =
        runtimeDao.getProfilesForRuntime(runtimeId)

    suspend fun getEnvironmentEntries(runtimeId: String): List<RuntimeEnvironmentEntity> =
        runtimeDao.getEnvironmentEntries(runtimeId)

    suspend fun upsertRuntime(runtime: RuntimeEntity): StorageResult<Unit> = safeStorageCall {
        runtimeDao.upsert(runtime)
    }

    suspend fun deleteRuntimeById(runtimeId: String): StorageResult<Unit> = safeStorageCall {
        runtimeDao.deleteById(runtimeId)
    }

    suspend fun assignRuntimeToProject(
        projectId: String,
        runtimeId: String,
        isPrimary: Boolean = false,
        assignedAt: Long = System.currentTimeMillis(),
    ): StorageResult<Unit> = safeStorageCall {
        database.withTransaction {
            if (isPrimary) {
                runtimeDao.clearPrimaryForProject(projectId)
            }
            runtimeDao.assignRuntimeToProject(
                ProjectRuntimeCrossRef(
                    projectId = projectId,
                    runtimeId = runtimeId,
                    isPrimary = isPrimary,
                    assignedAt = assignedAt,
                ),
            )
        }
    }

    suspend fun setPrimaryRuntimeForProject(
        projectId: String,
        runtimeId: String,
    ): StorageResult<Unit> = safeStorageCall {
        database.withTransaction {
            runtimeDao.clearPrimaryForProject(projectId)
            runtimeDao.assignRuntimeToProject(
                ProjectRuntimeCrossRef(
                    projectId = projectId,
                    runtimeId = runtimeId,
                    isPrimary = true,
                    assignedAt = System.currentTimeMillis(),
                ),
            )
        }
    }

    suspend fun unassignRuntimeFromProject(
        projectId: String,
        runtimeId: String,
    ): StorageResult<Unit> = safeStorageCall {
        runtimeDao.unassignRuntimeFromProject(projectId, runtimeId)
    }

    suspend fun upsertEnvironmentEntry(entry: RuntimeEnvironmentEntity): StorageResult<Unit> =
        safeStorageCall {
            val sanitized = if (SecretSanitizer.isSensitiveEnvKey(entry.envKey) && !entry.isSecretBacked) {
                entry.copy(
                    envValueOrPlaceholder = "",
                    isSecretBacked = true,
                )
            } else {
                entry
            }
            runtimeDao.upsertEnvironmentEntry(sanitized)
        }

    suspend fun deleteEnvironmentEntry(
        runtimeId: String,
        envKey: String,
    ): StorageResult<Unit> = safeStorageCall {
        runtimeDao.deleteEnvironmentEntry(runtimeId, envKey)
    }

    suspend fun upsertDependencies(dependencies: List<DependencyEntity>): StorageResult<Unit> =
        safeStorageCall {
            database.withTransaction {
                dependencyDao.upsertAll(dependencies)
            }
        }
}
