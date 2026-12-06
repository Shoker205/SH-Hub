package com.example.data.repository

import com.example.data.local.dao.BackupDao
import com.example.data.local.dao.GovernanceDao
import com.example.data.local.dao.ScheduledTaskDao
import com.example.data.local.dao.SecretReferenceDao
import com.example.data.local.entity.AccessAuditEntity
import com.example.data.local.entity.BackupEntity
import com.example.data.local.entity.DeviceCapabilityEntity
import com.example.data.local.entity.ProjectPermissionEntity
import com.example.data.local.entity.ScheduledTaskEntity
import com.example.data.local.entity.SecretReferenceEntity
import com.example.data.local.model.IntegrityStatus
import kotlinx.coroutines.flow.Flow

class BackupAndSecurityRepository(
    private val backupDao: BackupDao,
    private val scheduledTaskDao: ScheduledTaskDao,
    private val secretReferenceDao: SecretReferenceDao,
    private val governanceDao: GovernanceDao,
) {
    fun observeAllBackups(): Flow<List<BackupEntity>> =
        backupDao.observeAllBackups()

    fun observeBackupsForProject(projectId: String): Flow<List<BackupEntity>> =
        backupDao.observeByProjectId(projectId)

    fun observeDetachedBackups(): Flow<List<BackupEntity>> =
        backupDao.observeDetachedBackups()

    fun observeActiveScheduledTasks(): Flow<List<ScheduledTaskEntity>> =
        scheduledTaskDao.observeActiveTasks()

    fun observeSecretReferences(): Flow<List<SecretReferenceEntity>> =
        secretReferenceDao.observeAllReferences()

    fun observeCapabilities(): Flow<List<DeviceCapabilityEntity>> =
        governanceDao.observeCapabilities()

    fun observePermissionsForProject(projectId: String): Flow<List<ProjectPermissionEntity>> =
        governanceDao.observePermissionsForProject(projectId)

    fun observeRecentAudit(limit: Int = 100): Flow<List<AccessAuditEntity>> =
        governanceDao.observeRecentAudit(limit)

    suspend fun recordBackup(backup: BackupEntity): StorageResult<Unit> = safeStorageCall {
        backupDao.upsert(backup)
    }

    suspend fun updateBackupIntegrity(backupId: String, status: IntegrityStatus): StorageResult<Unit> =
        safeStorageCall {
            backupDao.updateIntegrityStatus(backupId, status)
        }

    suspend fun upsertScheduledTask(task: ScheduledTaskEntity): StorageResult<Unit> = safeStorageCall {
        scheduledTaskDao.upsert(task)
    }

    suspend fun registerSecretReference(reference: SecretReferenceEntity): StorageResult<Unit> =
        safeStorageCall {
            secretReferenceDao.insert(reference)
        }

    suspend fun recordAudit(entry: AccessAuditEntity): StorageResult<Unit> = safeStorageCall {
        governanceDao.recordAudit(entry)
    }

    suspend fun upsertPermission(permission: ProjectPermissionEntity): StorageResult<Unit> =
        safeStorageCall {
            governanceDao.upsertPermission(permission)
        }
}
