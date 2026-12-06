package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import com.example.data.local.entity.DependencyEntity
import com.example.data.local.entity.GitRepositoryEntity
import com.example.data.local.entity.ProjectEntity
import com.example.data.local.entity.ProjectRuntimeCrossRef
import com.example.data.local.entity.RuntimeEntity
import com.example.data.local.entity.RuntimeEnvironmentEntity
import com.example.data.local.entity.SyncConflictEntity
import com.example.data.local.entity.WorkspaceEntity
import com.example.data.local.model.ProjectStatus
import com.example.data.local.model.RuntimeType
import com.example.data.local.model.SyncState
import com.example.data.local.relation.ProjectFullBundle
import com.example.data.local.relation.WorkspaceWithConflicts
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDao {

    @Query("SELECT * FROM projects WHERE is_deleted = 0 AND is_archived = 0 ORDER BY updated_at DESC")
    fun observeActiveProjects(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE is_deleted = 0 ORDER BY updated_at DESC")
    fun observeAllNonDeletedProjects(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE id = :projectId LIMIT 1")
    fun observeById(projectId: String): Flow<ProjectEntity?>

    @Query("SELECT * FROM projects WHERE id = :projectId LIMIT 1")
    suspend fun getById(projectId: String): ProjectEntity?

    @Transaction
    @Query("SELECT * FROM projects WHERE id = :projectId LIMIT 1")
    fun observeProjectFullBundle(projectId: String): Flow<ProjectFullBundle?>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(project: ProjectEntity)

    @Update
    suspend fun update(project: ProjectEntity)

    @Query("UPDATE projects SET status = :status, updated_at = :updatedAt WHERE id = :projectId")
    suspend fun updateStatus(projectId: String, status: ProjectStatus, updatedAt: Long)

    @Query("UPDATE projects SET is_archived = :archived, updated_at = :updatedAt WHERE id = :projectId")
    suspend fun setArchived(projectId: String, archived: Boolean, updatedAt: Long)

    @Query("UPDATE projects SET is_deleted = 1, updated_at = :updatedAt WHERE id = :projectId")
    suspend fun softDelete(projectId: String, updatedAt: Long)

    @Query("DELETE FROM projects WHERE id = :projectId")
    suspend fun hardDeleteById(projectId: String)
}

@Dao
interface RuntimeDao {

    @Query("SELECT * FROM runtimes ORDER BY runtime_type ASC, version DESC")
    fun observeAllRuntimes(): Flow<List<RuntimeEntity>>

    @Query("SELECT * FROM runtimes WHERE runtime_type = :type ORDER BY version DESC")
    fun observeByType(type: RuntimeType): Flow<List<RuntimeEntity>>

    @Query("SELECT * FROM runtimes WHERE id = :runtimeId LIMIT 1")
    suspend fun getById(runtimeId: String): RuntimeEntity?

    @Query("SELECT * FROM runtimes WHERE runtime_type = :type AND version = :version AND architecture = :architecture LIMIT 1")
    suspend fun getByIdentity(type: RuntimeType, version: String, architecture: String): RuntimeEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(runtime: RuntimeEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun assignRuntimeToProject(crossRef: ProjectRuntimeCrossRef)

    @Query("DELETE FROM project_runtime_profiles WHERE project_id = :projectId AND runtime_id = :runtimeId")
    suspend fun unassignRuntimeFromProject(projectId: String, runtimeId: String)

    @Query("UPDATE project_runtime_profiles SET is_primary = 0 WHERE project_id = :projectId")
    suspend fun clearPrimaryForProject(projectId: String)

    @Query("UPDATE project_runtime_profiles SET is_primary = 1 WHERE project_id = :projectId AND runtime_id = :runtimeId")
    suspend fun markPrimaryForProject(projectId: String, runtimeId: String)

    @Query("SELECT * FROM project_runtime_profiles WHERE project_id = :projectId ORDER BY is_primary DESC, assigned_at ASC")
    fun observeProjectProfiles(projectId: String): Flow<List<ProjectRuntimeCrossRef>>

    @Query("SELECT * FROM project_runtime_profiles WHERE runtime_id = :runtimeId")
    suspend fun getProfilesForRuntime(runtimeId: String): List<ProjectRuntimeCrossRef>

    @Query(
        """
        SELECT r.* FROM runtimes r
        INNER JOIN project_runtime_profiles prp ON r.id = prp.runtime_id
        WHERE prp.project_id = :projectId
        ORDER BY prp.is_primary DESC, r.version DESC
        """,
    )
    fun observeRuntimesForProject(projectId: String): Flow<List<RuntimeEntity>>

    @Query("SELECT * FROM runtime_environments WHERE runtime_id = :runtimeId ORDER BY env_key ASC")
    fun observeEnvironmentEntries(runtimeId: String): Flow<List<RuntimeEnvironmentEntity>>

    @Query("SELECT * FROM runtime_environments WHERE runtime_id = :runtimeId ORDER BY env_key ASC")
    suspend fun getEnvironmentEntries(runtimeId: String): List<RuntimeEnvironmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEnvironmentEntry(entry: RuntimeEnvironmentEntity)

    @Query("DELETE FROM runtime_environments WHERE runtime_id = :runtimeId AND env_key = :envKey")
    suspend fun deleteEnvironmentEntry(runtimeId: String, envKey: String)

    @Query("DELETE FROM runtimes WHERE id = :runtimeId")
    suspend fun deleteById(runtimeId: String)
}

@Dao
interface WorkspaceDao {

    @Query("SELECT * FROM workspaces WHERE project_id = :projectId LIMIT 1")
    fun observeByProjectId(projectId: String): Flow<WorkspaceEntity?>

    @Query("SELECT * FROM workspaces WHERE project_id = :projectId LIMIT 1")
    suspend fun getByProjectId(projectId: String): WorkspaceEntity?

    @Transaction
    @Query("SELECT * FROM workspaces WHERE project_id = :projectId LIMIT 1")
    fun observeWorkspaceWithConflicts(projectId: String): Flow<WorkspaceWithConflicts?>

    @Upsert
    suspend fun upsert(workspace: WorkspaceEntity)

    @Query(
        """
        UPDATE workspaces
        SET sync_state = :syncState,
            last_synced_at = COALESCE(:lastSyncedAt, last_synced_at),
            conflict_summary = :conflictSummary
        WHERE project_id = :projectId
        """,
    )
    suspend fun updateSyncState(
        projectId: String,
        syncState: SyncState,
        lastSyncedAt: Long?,
        conflictSummary: String?,
    )

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConflict(conflict: SyncConflictEntity)

    @Query("SELECT * FROM sync_conflicts WHERE id = :conflictId LIMIT 1")
    suspend fun getConflictById(conflictId: String): SyncConflictEntity?

    @Query("SELECT * FROM sync_conflicts WHERE workspace_id = :workspaceId ORDER BY detected_at DESC")
    fun observeConflicts(workspaceId: String): Flow<List<SyncConflictEntity>>

    @Query("SELECT COUNT(*) FROM sync_conflicts WHERE workspace_id = :workspaceId AND resolution_state = 'OPEN'")
    suspend fun countOpenConflicts(workspaceId: String): Int
}

@Dao
interface GitRepositoryDao {

    @Query("SELECT * FROM git_repositories WHERE project_id = :projectId LIMIT 1")
    fun observeByProjectId(projectId: String): Flow<GitRepositoryEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(repository: GitRepositoryEntity)

    @Query("DELETE FROM git_repositories WHERE project_id = :projectId")
    suspend fun deleteByProjectId(projectId: String)
}

@Dao
interface DependencyDao {

    @Query("SELECT * FROM dependencies WHERE project_id = :projectId ORDER BY package_name ASC")
    fun observeByProjectId(projectId: String): Flow<List<DependencyEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(dependencies: List<DependencyEntity>)

    @Query("DELETE FROM dependencies WHERE id = :dependencyId")
    suspend fun deleteById(dependencyId: String)
}
