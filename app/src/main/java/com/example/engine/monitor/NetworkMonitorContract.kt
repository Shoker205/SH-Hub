package com.example.engine.monitor

import com.example.core.architecture.EngineResult
import com.example.core.architecture.StHubComponent
import kotlinx.coroutines.flow.Flow

enum class TransportKind {
    NONE,
    WIFI,
    CELLULAR,
    ETHERNET,
    VPN,
    OTHER,
}

data class NetworkSnapshot(
    val isConnected: Boolean,
    val transport: TransportKind,
    val localAddresses: List<String>,
)

/**
 * Contract for Network Monitor: connectivity transport state and local interface discovery.
 */
interface NetworkMonitorContract : StHubComponent {
    suspend fun currentSnapshot(): EngineResult<NetworkSnapshot>
    fun observeConnectivity(): Flow<NetworkSnapshot>
}
