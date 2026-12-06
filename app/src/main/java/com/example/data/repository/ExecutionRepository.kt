package com.example.data.repository

import androidx.room.withTransaction
import com.example.data.local.dao.ProcessDao
import com.example.data.local.dao.ServerDao
import com.example.data.local.dao.TunnelDao
import com.example.data.local.db.StHubDatabase
import com.example.data.local.entity.PortAllocationEntity
import com.example.data.local.entity.ProcessEntity
import com.example.data.local.entity.ProcessLogMetadataEntity
import com.example.data.local.entity.ServerInstanceEntity
import com.example.data.local.entity.TunnelEntity
import com.example.data.local.model.ProcessLifecycleStatus
import com.example.data.local.model.ServerStatus
import com.example.data.local.model.TunnelStatus
import com.example.data.local.relation.ServerWithTunnels
import com.example.data.security.SecretSanitizer
import kotlinx.coroutines.flow.Flow

class ExecutionRepository(
    private val database: StHubDatabase,
    private val processDao: ProcessDao,
    private val serverDao: ServerDao,
    private val tunnelDao: TunnelDao,
) {
    fun observeAllProcesses(): Flow<List<ProcessEntity>> =
        processDao.observeAll()

    fun observeActiveProcesses(): Flow<List<ProcessEntity>> =
        processDao.observeActiveProcesses()

    fun observeProcessesForProject(projectId: String): Flow<List<ProcessEntity>> =
        processDao.observeByProjectId(projectId)

    suspend fun getActiveProcessNamesByRuntimeId(runtimeId: String): List<String> =
        processDao.getActiveNamesByRuntimeId(runtimeId)

    fun observeProcessLogMetadata(processId: String): Flow<ProcessLogMetadataEntity?> =
        processDao.observeLogMetadata(processId)

    fun observeAllServers(): Flow<List<ServerInstanceEntity>> =
        serverDao.observeAllServers()

    fun observeRunningServers(): Flow<List<ServerInstanceEntity>> =
        serverDao.observeRunningServers()

    fun observeServersForProject(projectId: String): Flow<List<ServerInstanceEntity>> =
        serverDao.observeByProjectId(projectId)

    fun observeServersWithTunnelsForProject(projectId: String): Flow<List<ServerWithTunnels>> =
        serverDao.observeServersWithTunnelsForProject(projectId)

    fun observeServerWithTunnels(serverId: String): Flow<ServerWithTunnels?> =
        serverDao.observeServerWithTunnels(serverId)

    fun observeAllTunnels(): Flow<List<TunnelEntity>> =
        tunnelDao.observeAllTunnels()

    fun observeActiveTunnels(): Flow<List<TunnelEntity>> =
        tunnelDao.observeActiveTunnels()

    fun observeTunnelsForServer(serverInstanceId: String): Flow<List<TunnelEntity>> =
        tunnelDao.observeByServerId(serverInstanceId)

    suspend fun upsertProcess(
        process: ProcessEntity,
        logMetadata: ProcessLogMetadataEntity? = null,
    ): StorageResult<Unit> = safeStorageCall {
        database.withTransaction {
            processDao.upsert(process)
            if (logMetadata != null) {
                processDao.upsertLogMetadata(logMetadata)
            }
        }
    }

    suspend fun updateProcessLifecycle(
        processId: String,
        status: ProcessLifecycleStatus,
        pid: Int?,
        finishedAt: Long?,
    ): StorageResult<Unit> = safeStorageCall {
        processDao.updateLifecycle(processId, status, pid, finishedAt)
    }

    suspend fun createServerInstance(server: ServerInstanceEntity): StorageResult<Unit> =
        safeStorageCall {
            val sanitizedServer = server.copy(
                nonSecretEnvVars = SecretSanitizer.filterNonSecretEnvVars(server.nonSecretEnvVars),
            )
            database.withTransaction {
                serverDao.insert(sanitizedServer)
                serverDao.upsertPortAllocation(
                    PortAllocationEntity(
                        port = sanitizedServer.localPort,
                        serverInstanceId = sanitizedServer.id,
                        allocatedAt = sanitizedServer.createdAt,
                    ),
                )
            }
        }

    suspend fun updateServerStatus(serverId: String, status: ServerStatus): StorageResult<Unit> =
        safeStorageCall {
            serverDao.updateStatus(serverId, status)
        }

    suspend fun upsertTunnel(tunnel: TunnelEntity): StorageResult<Unit> = safeStorageCall {
        tunnelDao.upsert(tunnel)
    }

    suspend fun updateTunnelConnectionState(
        tunnelId: String,
        status: TunnelStatus,
        publicAddress: String?,
        connectedAt: Long?,
    ): StorageResult<Unit> = safeStorageCall {
        tunnelDao.updateConnectionState(tunnelId, status, publicAddress, connectedAt)
    }
}
