package com.example.data.repository

import androidx.room.withTransaction
import com.example.data.local.dao.GitRepositoryDao
import com.example.data.local.dao.ProcessDao
import com.example.data.local.dao.ProjectDao
import com.example.data.local.dao.ServerDao
import com.example.data.local.dao.WorkspaceDao
import com.example.data.local.db.StHubDatabase
import com.example.data.local.entity.GitRepositoryEntity
import com.example.data.local.entity.ProjectEntity
import com.example.data.local.entity.SyncConflictEntity
import com.example.data.local.entity.WorkspaceEntity
import com.example.data.local.model.ProjectStatus
import com.example.data.local.model.SyncState
import com.example.data.local.relation.ProjectFullBundle
import com.example.data.local.relation.WorkspaceWithConflicts
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class ProjectDeletionImpact(
    val activeProcessCount: Int,
    val serverCount: Int,
)

class ProjectRepository(
    private val database: StHubDatabase,
    private val projectDao: ProjectDao,
    private val workspaceDao: WorkspaceDao,
    private val gitRepositoryDao: GitRepositoryDao,
    private val processDao: ProcessDao,
    private val serverDao: ServerDao,
) {
    fun observeActiveProjects(): Flow<List<ProjectEntity>> =
        projectDao.observeActiveProjects()

    fun observeAllNonDeletedProjects(): Flow<List<ProjectEntity>> =
        projectDao.observeAllNonDeletedProjects()

    fun observeArchivedProjects(): Flow<List<ProjectEntity>> =
        projectDao.observeAllNonDeletedProjects().map { list ->
            list.filter { it.isArchived }
        }

    fun observeProjectById(projectId: String): Flow<ProjectEntity?> =
        projectDao.observeById(projectId)

    suspend fun getProjectById(projectId: String): ProjectEntity? =
        projectDao.getById(projectId)

    fun observeProjectFullBundle(projectId: String): Flow<ProjectFullBundle?> =
        projectDao.observeProjectFullBundle(projectId)

    fun observeWorkspace(projectId: String): Flow<WorkspaceEntity?> =
        workspaceDao.observeByProjectId(projectId)

    fun observeWorkspaceWithConflicts(projectId: String): Flow<WorkspaceWithConflicts?> =
        workspaceDao.observeWorkspaceWithConflicts(projectId)

    fun observeGitRepository(projectId: String): Flow<GitRepositoryEntity?> =
        gitRepositoryDao.observeByProjectId(projectId)

    suspend fun createProject(
        project: ProjectEntity,
        workspace: WorkspaceEntity,
        gitRepository: GitRepositoryEntity? = null,
    ): StorageResult<Unit> = safeStorageCall {
        database.withTransaction {
            projectDao.insert(project)
            workspaceDao.upsert(workspace)
            if (gitRepository != null) {
                gitRepositoryDao.upsert(gitRepository)
            }
        }
    }

    suspend fun updateProject(project: ProjectEntity): StorageResult<Unit> = safeStorageCall {
        projectDao.update(project)
    }

    suspend fun renameProject(
        projectId: String,
        newName: String,
        updatedAt: Long = System.currentTimeMillis(),
    ): StorageResult<Unit> = safeStorageCall {
        val current = projectDao.getById(projectId)
            ?: throw IllegalStateException("Project not found: $projectId")
        projectDao.update(current.copy(name = newName.trim(), updatedAt = updatedAt))
    }

    suspend fun updateStatus(
        projectId: String,
        status: ProjectStatus,
        updatedAt: Long = System.currentTimeMillis(),
    ): StorageResult<Unit> = safeStorageCall {
        projectDao.updateStatus(projectId, status, updatedAt)
    }

    suspend fun setArchived(
        projectId: String,
        archived: Boolean,
        updatedAt: Long = System.currentTimeMillis(),
    ): StorageResult<Unit> = safeStorageCall {
        val current = projectDao.getById(projectId)
        database.withTransaction {
            projectDao.setArchived(projectId, archived, updatedAt)
            if (current != null) {
                val targetStatus = if (archived) ProjectStatus.ARCHIVED else ProjectStatus.READY
                projectDao.updateStatus(projectId, targetStatus, updatedAt)
            }
        }
    }

    suspend fun softDeleteProject(
        projectId: String,
        updatedAt: Long = System.currentTimeMillis(),
    ): StorageResult<Unit> = safeStorageCall {
        projectDao.softDelete(projectId, updatedAt)
    }

    /**
     * Deletes a project record inside a transaction while preserving backups (project_id -> NULL),
     * audit history (project_id -> NULL), and secret references.
     */
    suspend fun hardDeleteProjectSafely(projectId: String): StorageResult<Unit> = safeStorageCall {
        database.withTransaction {
            projectDao.hardDeleteById(projectId)
        }
    }

    suspend fun inspectDeletionImpact(projectId: String): ProjectDeletionImpact =
        ProjectDeletionImpact(
            activeProcessCount = processDao.countActiveByProjectId(projectId),
            serverCount = serverDao.countByProjectId(projectId),
        )

    suspend fun saveSyncConflict(conflict: SyncConflictEntity): StorageResult<Unit> =
        safeStorageCall {
            workspaceDao.upsertConflict(conflict)
        }

    suspend fun countOpenConflicts(workspaceId: String): Int =
        workspaceDao.countOpenConflicts(workspaceId)

    suspend fun updateWorkspaceSyncState(
        projectId: String,
        syncState: SyncState,
        lastSyncedAt: Long?,
        conflictSummary: String?,
    ): StorageResult<Unit> = safeStorageCall {
        workspaceDao.updateSyncState(
            projectId = projectId,
            syncState = syncState,
            lastSyncedAt = lastSyncedAt,
            conflictSummary = conflictSummary,
        )
    }
}
