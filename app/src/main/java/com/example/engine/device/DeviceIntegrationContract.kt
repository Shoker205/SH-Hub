package com.example.engine.device

import com.example.core.architecture.EngineResult
import com.example.core.architecture.ExtensionPoint
import com.example.core.architecture.StHubComponent

data class DeviceCapability(
    val id: String,
    val displayName: String,
    val isAvailable: Boolean,
)

interface HardwareBridgeExtension : ExtensionPoint {
    val bridgeId: String
}

/**
 * Contract for Device Integration Engine: OS capability bridges and vendor hardware hooks.
 */
interface DeviceIntegrationContract : StHubComponent {
    suspend fun queryCapabilities(): EngineResult<List<DeviceCapability>>
    fun registerHardwareBridge(extension: HardwareBridgeExtension)
}
