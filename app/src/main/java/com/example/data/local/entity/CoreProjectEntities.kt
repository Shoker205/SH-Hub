package com.example.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.data.local.model.DependencyInstallStatus
import com.example.data.local.model.GitAuthType
import com.example.data.local.model.ProjectStatus
import com.example.data.local.model.ProjectStorageType
import com.example.data.local.model.RuntimeInstallStatus
import com.example.data.local.model.RuntimeType
import com.example.data.local.model.SyncState

@Entity(
    tableName = "projects",
    indices = [
        Index(value = ["name"]),
        Index(value = ["is_deleted", "is_archived"]),
    ],
)
data class ProjectEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    val description: String = "",
    @ColumnInfo(name = "project_type")
    val projectType: String,
    @ColumnInfo(name = "original_folder_path")
    val originalFolderPath: String?,
    @ColumnInfo(name = "working_copy_path")
    val workingCopyPath: String,
    @ColumnInfo(name = "storage_type")
    val storageType: ProjectStorageType,
    val status: ProjectStatus = ProjectStatus.READY,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "settings_json")
    val settingsJson: String = "{}",
    @ColumnInfo(name = "is_archived")
    val isArchived: Boolean = false,
    @ColumnInfo(name = "is_deleted")
    val isDeleted: Boolean = false,
)

@Entity(
    tableName = "runtimes",
    indices = [
        Index(value = ["runtime_type", "version", "architecture"], unique = true),
    ],
)
data class RuntimeEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "runtime_type")
    val runtimeType: RuntimeType,
    val version: String,
    val architecture: String,
    @ColumnInfo(name = "install_path")
    val installPath: String,
    @ColumnInfo(name = "install_source")
    val installSource: String,
    @ColumnInfo(name = "checksum_sha256")
    val checksumSha256: String,
    @ColumnInfo(name = "install_status")
    val installStatus: RuntimeInstallStatus,
    @ColumnInfo(name = "installed_at")
    val installedAt: Long,
)

@Entity(
    tableName = "project_runtime_profiles",
    primaryKeys = ["project_id", "runtime_id"],
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["project_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = RuntimeEntity::class,
            parentColumns = ["id"],
            childColumns = ["runtime_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["project_id"]),
        Index(value = ["runtime_id"]),
    ],
)
data class ProjectRuntimeCrossRef(
    @ColumnInfo(name = "project_id")
    val projectId: String,
    @ColumnInfo(name = "runtime_id")
    val runtimeId: String,
    @ColumnInfo(name = "is_primary")
    val isPrimary: Boolean = false,
    @ColumnInfo(name = "assigned_at")
    val assignedAt: Long,
)

@Entity(
    tableName = "workspaces",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["project_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["project_id"], unique = true),
    ],
)
data class WorkspaceEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "project_id")
    val projectId: String,
    @ColumnInfo(name = "source_folder_uri")
    val sourceFolderUri: String?,
    @ColumnInfo(name = "working_copy_path")
    val workingCopyPath: String,
    @ColumnInfo(name = "last_synced_at")
    val lastSyncedAt: Long?,
    @ColumnInfo(name = "sync_state")
    val syncState: SyncState = SyncState.IN_SYNC,
    @ColumnInfo(name = "conflict_summary")
    val conflictSummary: String? = null,
)

@Entity(
    tableName = "git_repositories",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["project_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = SecretReferenceEntity::class,
            parentColumns = ["id"],
            childColumns = ["credential_secret_ref_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["project_id"], unique = true),
        Index(value = ["credential_secret_ref_id"]),
    ],
)
data class GitRepositoryEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "project_id")
    val projectId: String,
    @ColumnInfo(name = "repository_path")
    val repositoryPath: String,
    @ColumnInfo(name = "remote_url")
    val remoteUrl: String?,
    @ColumnInfo(name = "active_branch")
    val activeBranch: String,
    @ColumnInfo(name = "auth_type")
    val authType: GitAuthType = GitAuthType.NONE,
    @ColumnInfo(name = "credential_secret_ref_id")
    val credentialSecretRefId: String? = null,
    @ColumnInfo(name = "last_synced_at")
    val lastSyncedAt: Long? = null,
)

@Entity(
    tableName = "dependencies",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["project_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["project_id"]),
        Index(value = ["project_id", "package_name", "runtime_type"], unique = true),
    ],
)
data class DependencyEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "project_id")
    val projectId: String,
    @ColumnInfo(name = "package_name")
    val packageName: String,
    @ColumnInfo(name = "version_spec")
    val versionSpec: String,
    @ColumnInfo(name = "runtime_type")
    val runtimeType: RuntimeType,
    val source: String,
    @ColumnInfo(name = "install_status")
    val installStatus: DependencyInstallStatus = DependencyInstallStatus.DECLARED,
)
