package com.example.engine.runtime

import com.example.core.architecture.EngineResult
import com.example.core.architecture.ExtensionPoint
import com.example.core.architecture.StHubComponent
import kotlinx.coroutines.flow.StateFlow

enum class RuntimeInstallState {
    NOT_INSTALLED,
    VERIFIED,
    CORRUPTED,
}

data class RuntimeDescriptor(
    val id: String,
    val name: String,
    val version: String,
    val targetAbi: String,
    val executablePath: String?,
    val state: RuntimeInstallState,
)

interface RuntimeProviderExtension : ExtensionPoint {
    val runtimeFamily: String
}

/**
 * Contract for Runtime Manager: ABI-aware toolchain discovery, environment specs, and verification.
 */
interface RuntimeManagerContract : StHubComponent {
    val availableRuntimes: StateFlow<List<RuntimeDescriptor>>

    suspend fun verifyRuntime(runtimeId: String): EngineResult<RuntimeDescriptor>
    suspend fun buildEnvironment(runtimeId: String): EngineResult<Map<String, String>>
    fun registerRuntimeProvider(extension: RuntimeProviderExtension)
}
