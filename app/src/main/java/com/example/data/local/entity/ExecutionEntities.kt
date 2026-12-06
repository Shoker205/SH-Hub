package com.example.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.data.local.model.NetworkExposure
import com.example.data.local.model.ProcessLifecycleStatus
import com.example.data.local.model.RestartPolicy
import com.example.data.local.model.RuntimeType
import com.example.data.local.model.ServerStatus
import com.example.data.local.model.TunnelStatus

@Entity(
    tableName = "processes",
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
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["project_id"]),
        Index(value = ["runtime_id"]),
        Index(value = ["status"]),
    ],
)
data class ProcessEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "project_id")
    val projectId: String,
    val name: String,
    val command: String,
    val arguments: List<String> = emptyList(),
    @ColumnInfo(name = "working_directory")
    val workingDirectory: String,
    @ColumnInfo(name = "runtime_id")
    val runtimeId: String? = null,
    @ColumnInfo(name = "runtime_type")
    val runtimeType: RuntimeType,
    val status: ProcessLifecycleStatus = ProcessLifecycleStatus.CREATED,
    @ColumnInfo(name = "started_at")
    val startedAt: Long? = null,
    @ColumnInfo(name = "finished_at")
    val finishedAt: Long? = null,
    val pid: Int? = null,
    @ColumnInfo(name = "restart_policy")
    val restartPolicy: RestartPolicy = RestartPolicy.NEVER,
    @ColumnInfo(name = "restart_attempts")
    val restartAttempts: Int = 0,
)

@Entity(
    tableName = "server_instances",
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
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["project_id"]),
        Index(value = ["runtime_id"]),
        Index(value = ["local_port"], unique = true),
    ],
)
data class ServerInstanceEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "project_id")
    val projectId: String,
    @ColumnInfo(name = "instance_name")
    val instanceName: String,
    @ColumnInfo(name = "local_port")
    val localPort: Int,
    val command: String,
    val arguments: List<String> = emptyList(),
    @ColumnInfo(name = "working_directory")
    val workingDirectory: String,
    @ColumnInfo(name = "runtime_id")
    val runtimeId: String? = null,
    @ColumnInfo(name = "runtime_type")
    val runtimeType: RuntimeType,
    @ColumnInfo(name = "non_secret_env_vars")
    val nonSecretEnvVars: Map<String, String> = emptyMap(),
    @ColumnInfo(name = "secret_ref_ids")
    val secretRefIds: List<String> = emptyList(),
    val status: ServerStatus = ServerStatus.STOPPED,
    @ColumnInfo(name = "auto_start")
    val autoStart: Boolean = false,
    @ColumnInfo(name = "network_exposure")
    val networkExposure: NetworkExposure = NetworkExposure.LOOPBACK_ONLY,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
)

@Entity(
    tableName = "tunnels",
    foreignKeys = [
        ForeignKey(
            entity = ServerInstanceEntity::class,
            parentColumns = ["id"],
            childColumns = ["server_instance_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = SecretReferenceEntity::class,
            parentColumns = ["id"],
            childColumns = ["auth_secret_ref_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["server_instance_id"]),
        Index(value = ["auth_secret_ref_id"]),
    ],
)
data class TunnelEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "server_instance_id")
    val serverInstanceId: String,
    val provider: String,
    @ColumnInfo(name = "internal_port")
    val internalPort: Int,
    @ColumnInfo(name = "public_address")
    val publicAddress: String? = null,
    val status: TunnelStatus = TunnelStatus.DISCONNECTED,
    @ColumnInfo(name = "auto_reconnect")
    val autoReconnect: Boolean = true,
    @ColumnInfo(name = "reconnect_delay_seconds")
    val reconnectDelaySeconds: Int = 5,
    @ColumnInfo(name = "last_connected_at")
    val lastConnectedAt: Long? = null,
    @ColumnInfo(name = "auth_secret_ref_id")
    val authSecretRefId: String? = null,
)

/**
 * Stores only metadata and filesystem path for process logs — never raw large log payloads.
 */
@Entity(
    tableName = "process_log_metadata",
    foreignKeys = [
        ForeignKey(
            entity = ProcessEntity::class,
            parentColumns = ["id"],
            childColumns = ["process_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["process_id"], unique = true),
    ],
)
data class ProcessLogMetadataEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "process_id")
    val processId: String,
    @ColumnInfo(name = "log_file_path")
    val logFilePath: String,
    @ColumnInfo(name = "size_bytes")
    val sizeBytes: Long = 0L,
    @ColumnInfo(name = "line_count")
    val lineCount: Long = 0L,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)

@Entity(
    tableName = "port_allocations",
    foreignKeys = [
        ForeignKey(
            entity = ServerInstanceEntity::class,
            parentColumns = ["id"],
            childColumns = ["server_instance_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["server_instance_id"]),
    ],
)
data class PortAllocationEntity(
    @PrimaryKey
    val port: Int,
    @ColumnInfo(name = "server_instance_id")
    val serverInstanceId: String?,
    val protocol: String = "TCP",
    @ColumnInfo(name = "is_reserved")
    val isReserved: Boolean = true,
    @ColumnInfo(name = "allocated_at")
    val allocatedAt: Long,
)
