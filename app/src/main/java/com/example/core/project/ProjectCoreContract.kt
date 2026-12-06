package com.example.core.project

import com.example.core.architecture.EngineResult
import com.example.core.architecture.ExtensionPoint
import com.example.core.architecture.StHubComponent
import kotlinx.coroutines.flow.StateFlow

data class ProjectId(val value: String)

data class ProjectDescriptor(
    val id: ProjectId,
    val name: String,
    val rootPath: String,
    val runtimeIds: List<String>,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)

data class WorkspaceProfile(
    val activeProjectId: ProjectId?,
    val workspaceBasePath: String,
)

interface ProjectTemplateExtension : ExtensionPoint {
    val templateId: String
    val displayName: String
}

/**
 * Contract for Project Core: project lifecycle, workspace registry, and metadata boundaries.
 */
interface ProjectCoreContract : StHubComponent {
    val projects: StateFlow<List<ProjectDescriptor>>
    val activeWorkspace: StateFlow<WorkspaceProfile?>

    suspend fun openProject(id: ProjectId): EngineResult<ProjectDescriptor>
    suspend fun closeActiveProject(): EngineResult<Unit>
    fun registerTemplateExtension(extension: ProjectTemplateExtension)
}
