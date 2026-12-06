package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.data.local.entity.PortAllocationEntity
import com.example.data.local.entity.ProcessEntity
import com.example.data.local.entity.ProcessLogMetadataEntity
import com.example.data.local.entity.ServerInstanceEntity
import com.example.data.local.entity.TunnelEntity
import com.example.data.local.model.ProcessLifecycleStatus
import com.example.data.local.model.ServerStatus
import com.example.data.local.model.TunnelStatus
import com.example.data.local.relation.ServerWithTunnels
import kotlinx.coroutines.flow.Flow

@Dao
interface ProcessDao {

    @Query("SELECT * FROM processes ORDER BY started_at DESC")
    fun observeAll(): Flow<List<ProcessEntity>>

    @Query("SELECT * FROM processes WHERE status IN ('CREATED', 'STARTING', 'RUNNING') ORDER BY started_at DESC")
    fun observeActiveProcesses(): Flow<List<ProcessEntity>>

    @Query("SELECT * FROM processes WHERE project_id = :projectId ORDER BY started_at DESC")
    fun observeByProjectId(projectId: String): Flow<List<ProcessEntity>>

    @Query("SELECT * FROM processes WHERE id = :processId LIMIT 1")
    suspend fun getById(processId: String): ProcessEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(process: ProcessEntity)

    @Query(
        """
        UPDATE processes
        SET status = :status, pid = :pid, finished_at = :finishedAt
        WHERE id = :processId
        """,
    )
    suspend fun updateLifecycle(
        processId: String,
        status: ProcessLifecycleStatus,
        pid: Int?,
        finishedAt: Long?,
    )

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLogMetadata(metadata: ProcessLogMetadataEntity)

    @Query("SELECT * FROM process_log_metadata WHERE process_id = :processId LIMIT 1")
    fun observeLogMetadata(processId: String): Flow<ProcessLogMetadataEntity?>

    @Query("SELECT COUNT(*) FROM processes WHERE project_id = :projectId AND status IN ('CREATED', 'STARTING', 'RUNNING')")
    suspend fun countActiveByProjectId(projectId: String): Int

    @Query("SELECT name FROM processes WHERE runtime_id = :runtimeId AND status IN ('CREATED', 'STARTING', 'RUNNING')")
    suspend fun getActiveNamesByRuntimeId(runtimeId: String): List<String>

    @Query("DELETE FROM processes WHERE id = :processId")
    suspend fun deleteById(processId: String)
}

@Dao
interface ServerDao {

    @Query("SELECT * FROM server_instances ORDER BY created_at DESC")
    fun observeAllServers(): Flow<List<ServerInstanceEntity>>

    @Query("SELECT * FROM server_instances WHERE status IN ('STARTING', 'LISTENING') ORDER BY created_at DESC")
    fun observeRunningServers(): Flow<List<ServerInstanceEntity>>

    @Query("SELECT * FROM server_instances WHERE project_id = :projectId ORDER BY local_port ASC")
    fun observeByProjectId(projectId: String): Flow<List<ServerInstanceEntity>>

    @Query("SELECT COUNT(*) FROM server_instances WHERE project_id = :projectId")
    suspend fun countByProjectId(projectId: String): Int

    @Transaction
    @Query("SELECT * FROM server_instances WHERE project_id = :projectId ORDER BY local_port ASC")
    fun observeServersWithTunnelsForProject(projectId: String): Flow<List<ServerWithTunnels>>

    @Transaction
    @Query("SELECT * FROM server_instances WHERE id = :serverId LIMIT 1")
    fun observeServerWithTunnels(serverId: String): Flow<ServerWithTunnels?>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(server: ServerInstanceEntity)

    @Update
    suspend fun update(server: ServerInstanceEntity)

    @Query("UPDATE server_instances SET status = :status WHERE id = :serverId")
    suspend fun updateStatus(serverId: String, status: ServerStatus)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPortAllocation(allocation: PortAllocationEntity)

    @Query("SELECT * FROM port_allocations ORDER BY port ASC")
    fun observePortAllocations(): Flow<List<PortAllocationEntity>>

    @Query("DELETE FROM server_instances WHERE id = :serverId")
    suspend fun deleteById(serverId: String)
}

@Dao
interface TunnelDao {

    @Query("SELECT * FROM tunnels ORDER BY last_connected_at DESC")
    fun observeAllTunnels(): Flow<List<TunnelEntity>>

    @Query("SELECT * FROM tunnels WHERE status IN ('CONNECTING', 'CONNECTED', 'RECONNECTING')")
    fun observeActiveTunnels(): Flow<List<TunnelEntity>>

    @Query("SELECT * FROM tunnels WHERE server_instance_id = :serverInstanceId")
    fun observeByServerId(serverInstanceId: String): Flow<List<TunnelEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(tunnel: TunnelEntity)

    @Query(
        """
        UPDATE tunnels
        SET status = :status, public_address = :publicAddress, last_connected_at = :connectedAt
        WHERE id = :tunnelId
        """,
    )
    suspend fun updateConnectionState(
        tunnelId: String,
        status: TunnelStatus,
        publicAddress: String?,
        connectedAt: Long?,
    )

    @Query("DELETE FROM tunnels WHERE id = :tunnelId")
    suspend fun deleteById(tunnelId: String)
}
