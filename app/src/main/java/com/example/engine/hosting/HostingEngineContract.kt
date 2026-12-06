package com.example.engine.hosting

import com.example.core.architecture.EngineResult
import com.example.core.architecture.ExtensionPoint
import com.example.core.architecture.StHubComponent
import kotlinx.coroutines.flow.StateFlow

data class ServerId(val value: String)

enum class ServerStatus {
    STOPPED,
    STARTING,
    LISTENING,
    ERROR,
}

data class ServerEndpointSpec(
    val id: ServerId,
    val name: String,
    val bindHost: String,
    val port: Int,
    val rootDirectory: String,
    val status: ServerStatus,
)

interface ServerRuntimeExtension : ExtensionPoint {
    val runtimeType: String
}

/**
 * Contract for Hosting Engine: local/LAN servers, port lifecycle, and health status.
 */
interface HostingEngineContract : StHubComponent {
    val servers: StateFlow<List<ServerEndpointSpec>>

    suspend fun startServer(spec: ServerEndpointSpec): EngineResult<ServerEndpointSpec>
    suspend fun stopServer(serverId: ServerId): EngineResult<Unit>
    fun registerServerRuntime(extension: ServerRuntimeExtension)
}
