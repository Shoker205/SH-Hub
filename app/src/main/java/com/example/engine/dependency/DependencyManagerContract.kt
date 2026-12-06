package com.example.engine.dependency

import com.example.core.architecture.ComponentLifecycleState
import com.example.core.architecture.ModuleId
import com.example.core.architecture.StHubComponent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

interface DependencyManagerContract : StHubComponent {
    override val id: ModuleId get() = ModuleId.DEPENDENCY_MANAGER
    override val lifecycleState: StateFlow<ComponentLifecycleState>
}
