package com.example.engine.monitor

import com.example.core.architecture.EngineResult
import com.example.core.architecture.StHubComponent
import kotlinx.coroutines.flow.Flow

data class SystemResourceSample(
    val totalMemoryBytes: Long,
    val availableMemoryBytes: Long,
    val storageFreeBytes: Long,
    val batteryPercent: Int?,
    val timestampEpochMs: Long,
)

/**
 * Contract for Resource Monitor: real-time device CPU, RAM, storage, and thermal telemetry.
 */
interface ResourceMonitorContract : StHubComponent {
    suspend fun captureSample(): EngineResult<SystemResourceSample>
    fun observeSamples(intervalMs: Long): Flow<SystemResourceSample>
}
