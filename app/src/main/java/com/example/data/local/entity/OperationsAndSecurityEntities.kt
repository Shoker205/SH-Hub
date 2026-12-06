package com.example.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.data.local.model.AuditOutcome
import com.example.data.local.model.BackupType
import com.example.data.local.model.ConflictResolutionState
import com.example.data.local.model.IntegrityStatus
import com.example.data.local.model.PermissionState
import com.example.data.local.model.SecretType

/**
 * Preserved even if the parent project is deleted (onDelete = SET_NULL).
 */
@Entity(
    tableName = "backups",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["project_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["project_id"]),
        Index(value = ["created_at"]),
    ],
)
data class BackupEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "project_id")
    val projectId: String?,
    @ColumnInfo(name = "backup_path")
    val backupPath: String,
    @ColumnInfo(name = "backup_type")
    val backupType: BackupType,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "size_bytes")
    val sizeBytes: Long,
    @ColumnInfo(name = "checksum_sha256")
    val checksumSha256: String,
    @ColumnInfo(name = "integrity_status")
    val integrityStatus: IntegrityStatus = IntegrityStatus.UNVERIFIED,
    val description: String = "",
)

@Entity(
    tableName = "scheduled_tasks",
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
        Index(value = ["is_active", "next_run_at"]),
    ],
)
data class ScheduledTaskEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "project_id")
    val projectId: String? = null,
    @ColumnInfo(name = "task_type")
    val taskType: String,
    @ColumnInfo(name = "parameters_json")
    val parametersJson: String = "{}",
    @ColumnInfo(name = "next_run_at")
    val nextRunAt: Long,
    @ColumnInfo(name = "interval_millis")
    val intervalMillis: Long?,
    @ColumnInfo(name = "is_active")
    val isActive: Boolean = true,
)

/**
 * Stores ONLY metadata and Android Keystore / encrypted vault reference aliases.
 * Raw tokens, passwords, or private keys must NEVER be stored in SQLite.
 */
@Entity(
    tableName = "secret_references",
    indices = [
        Index(value = ["keystore_alias_ref"], unique = true),
    ],
)
data class SecretReferenceEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    @ColumnInfo(name = "secret_type")
    val secretType: SecretType,
    @ColumnInfo(name = "keystore_alias_ref")
    val keystoreAliasRef: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)

@Entity(
    tableName = "device_capabilities",
    indices = [
        Index(value = ["capability_key"], unique = true),
    ],
)
data class DeviceCapabilityEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "capability_key")
    val capabilityKey: String,
    @ColumnInfo(name = "display_name")
    val displayName: String,
    @ColumnInfo(name = "is_supported")
    val isSupported: Boolean,
    @ColumnInfo(name = "details_json")
    val detailsJson: String = "{}",
    @ColumnInfo(name = "checked_at")
    val checkedAt: Long,
)

@Entity(
    tableName = "project_permissions",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["project_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["project_id", "permission_key"], unique = true),
    ],
)
data class ProjectPermissionEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "project_id")
    val projectId: String,
    @ColumnInfo(name = "permission_key")
    val permissionKey: String,
    val state: PermissionState,
    @ColumnInfo(name = "granted_at")
    val grantedAt: Long?,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)

@Entity(
    tableName = "access_audit",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["project_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["project_id"]),
        Index(value = ["timestamp"]),
    ],
)
data class AccessAuditEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "project_id")
    val projectId: String?,
    @ColumnInfo(name = "actor_module")
    val actorModule: String,
    val action: String,
    @ColumnInfo(name = "target_resource")
    val targetResource: String,
    val outcome: AuditOutcome,
    val timestamp: Long,
)

@Entity(
    tableName = "runtime_environments",
    foreignKeys = [
        ForeignKey(
            entity = RuntimeEntity::class,
            parentColumns = ["id"],
            childColumns = ["runtime_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = SecretReferenceEntity::class,
            parentColumns = ["id"],
            childColumns = ["secret_ref_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["runtime_id", "env_key"], unique = true),
        Index(value = ["secret_ref_id"]),
    ],
)
data class RuntimeEnvironmentEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "runtime_id")
    val runtimeId: String,
    @ColumnInfo(name = "env_key")
    val envKey: String,
    @ColumnInfo(name = "env_value_or_placeholder")
    val envValueOrPlaceholder: String,
    @ColumnInfo(name = "secret_ref_id")
    val secretRefId: String? = null,
    @ColumnInfo(name = "is_secret_backed")
    val isSecretBacked: Boolean = false,
)

@Entity(
    tableName = "sync_conflicts",
    foreignKeys = [
        ForeignKey(
            entity = WorkspaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["workspace_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["workspace_id"]),
    ],
)
data class SyncConflictEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "workspace_id")
    val workspaceId: String,
    @ColumnInfo(name = "relative_path")
    val relativePath: String,
    @ColumnInfo(name = "conflict_reason")
    val conflictReason: String,
    @ColumnInfo(name = "resolution_state")
    val resolutionState: ConflictResolutionState = ConflictResolutionState.OPEN,
    @ColumnInfo(name = "detected_at")
    val detectedAt: Long,
    @ColumnInfo(name = "resolved_at")
    val resolvedAt: Long? = null,
)
