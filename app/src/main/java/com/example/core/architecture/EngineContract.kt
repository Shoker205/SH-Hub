package com.example.core.architecture

import kotlinx.coroutines.flow.StateFlow

enum class ComponentLifecycleState {
    REGISTERED,
    INITIALIZING,
    READY,
    STOPPED,
    ERROR,
}

sealed interface EngineResult<out T> {
    data class Success<T>(val value: T) : EngineResult<T>
    data class Failure(val reason: String, val cause: Throwable? = null) : EngineResult<Nothing>
    data class NotImplemented(val moduleId: ModuleId, val detail: String) : EngineResult<Nothing>
}

/**
 * Marker interface for typed extension slots exposed by ST Hub modules.
 */
interface ExtensionPoint

/**
 * Common lifecycle boundary implemented by future functional cores and engines.
 */
interface StHubComponent {
    val id: ModuleId
    val lifecycleState: StateFlow<ComponentLifecycleState>

    suspend fun initialize(): EngineResult<Unit>
    suspend fun shutdown()
}
