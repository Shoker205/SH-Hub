package com.example.core.architecture

/**
 * Declarative architectural specification for an independent ST Hub component.
 */
data class ModuleDescriptor(
    val id: ModuleId,
    val title: String,
    val layer: ModuleLayer,
    val packageName: String,
    val responsibility: String,
    val interactsWith: List<ModuleId>,
    val providedContracts: List<String>,
    val requiredDependencies: List<String>,
    val status: ModuleStatus,
)
