package com.example.engine.tunnel

import com.example.core.architecture.EngineResult
import com.example.core.architecture.ExtensionPoint
import com.example.core.architecture.StHubComponent
import kotlinx.coroutines.flow.StateFlow

data class TunnelId(val value: String)

enum class TunnelState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR,
}

data class TunnelSpec(
    val id: TunnelId,
    val providerId: String,
    val localPort: Int,
    val remoteEndpoint: String?,
    val state: TunnelState,
)

interface TunnelProviderExtension : ExtensionPoint {
    val providerId: String
}

/**
 * Contract for Tunnel Engine: secure port-forwarding and remote tunnel lifecycle.
 */
interface TunnelEngineContract : StHubComponent {
    val activeTunnels: StateFlow<List<TunnelSpec>>

    suspend fun openTunnel(spec: TunnelSpec): EngineResult<TunnelSpec>
    suspend fun closeTunnel(tunnelId: TunnelId): EngineResult<Unit>
    fun registerTunnelProvider(extension: TunnelProviderExtension)
}
