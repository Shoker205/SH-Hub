package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.entity.AccessAuditEntity
import com.example.data.local.entity.BackupEntity
import com.example.data.local.entity.DeviceCapabilityEntity
import com.example.data.local.entity.ProjectPermissionEntity
import com.example.data.local.entity.ScheduledTaskEntity
import com.example.data.local.entity.SecretReferenceEntity
import com.example.data.local.model.IntegrityStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface BackupDao {

    @Query("SELECT * FROM backups ORDER BY created_at DESC")
    fun observeAllBackups(): Flow<List<BackupEntity>>

    @Query("SELECT * FROM backups WHERE project_id = :projectId ORDER BY created_at DESC")
    fun observeByProjectId(projectId: String): Flow<List<BackupEntity>>

    @Query("SELECT * FROM backups WHERE project_id IS NULL ORDER BY created_at DESC")
    fun observeDetachedBackups(): Flow<List<BackupEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(backup: BackupEntity)

    @Query("UPDATE backups SET integrity_status = :status WHERE id = :backupId")
    suspend fun updateIntegrityStatus(backupId: String, status: IntegrityStatus)

    @Query("DELETE FROM backups WHERE id = :backupId")
    suspend fun deleteById(backupId: String)
}

@Dao
interface ScheduledTaskDao {

    @Query("SELECT * FROM scheduled_tasks WHERE is_active = 1 ORDER BY next_run_at ASC")
    fun observeActiveTasks(): Flow<List<ScheduledTaskEntity>>

    @Query("SELECT * FROM scheduled_tasks WHERE project_id = :projectId ORDER BY next_run_at ASC")
    fun observeByProjectId(projectId: String): Flow<List<ScheduledTaskEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(task: ScheduledTaskEntity)

    @Query("DELETE FROM scheduled_tasks WHERE id = :taskId")
    suspend fun deleteById(taskId: String)
}

@Dao
interface SecretReferenceDao {

    @Query("SELECT * FROM secret_references ORDER BY updated_at DESC")
    fun observeAllReferences(): Flow<List<SecretReferenceEntity>>

    @Query("SELECT * FROM secret_references WHERE id = :secretRefId LIMIT 1")
    suspend fun getById(secretRefId: String): SecretReferenceEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(reference: SecretReferenceEntity)

    @Query("DELETE FROM secret_references WHERE id = :secretRefId")
    suspend fun deleteById(secretRefId: String)
}

@Dao
interface GovernanceDao {

    @Query("SELECT * FROM device_capabilities ORDER BY capability_key ASC")
    fun observeCapabilities(): Flow<List<DeviceCapabilityEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCapabilities(capabilities: List<DeviceCapabilityEntity>)

    @Query("SELECT * FROM project_permissions WHERE project_id = :projectId ORDER BY permission_key ASC")
    fun observePermissionsForProject(projectId: String): Flow<List<ProjectPermissionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPermission(permission: ProjectPermissionEntity)

    @Query("SELECT * FROM access_audit ORDER BY timestamp DESC LIMIT :limit")
    fun observeRecentAudit(limit: Int = 100): Flow<List<AccessAuditEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun recordAudit(entry: AccessAuditEntity)
}
