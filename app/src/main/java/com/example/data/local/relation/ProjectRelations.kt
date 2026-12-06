package com.example.data.local.relation

import androidx.room.Embedded
import androidx.room.Junction
import androidx.room.Relation
import com.example.data.local.entity.BackupEntity
import com.example.data.local.entity.DependencyEntity
import com.example.data.local.entity.GitRepositoryEntity
import com.example.data.local.entity.ProcessEntity
import com.example.data.local.entity.ProjectEntity
import com.example.data.local.entity.ProjectRuntimeCrossRef
import com.example.data.local.entity.RuntimeEntity
import com.example.data.local.entity.ScheduledTaskEntity
import com.example.data.local.entity.ServerInstanceEntity
import com.example.data.local.entity.SyncConflictEntity
import com.example.data.local.entity.TunnelEntity
import com.example.data.local.entity.WorkspaceEntity

data class ServerWithTunnels(
    @Embedded
    val server: ServerInstanceEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "server_instance_id",
    )
    val tunnels: List<TunnelEntity>,
)

data class WorkspaceWithConflicts(
    @Embedded
    val workspace: WorkspaceEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "workspace_id",
    )
    val conflicts: List<SyncConflictEntity>,
)

data class ProjectFullBundle(
    @Embedded
    val project: ProjectEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "project_id",
    )
    val processes: List<ProcessEntity>,
    @Relation(
        entity = ServerInstanceEntity::class,
        parentColumn = "id",
        entityColumn = "project_id",
    )
    val serversWithTunnels: List<ServerWithTunnels>,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            value = ProjectRuntimeCrossRef::class,
            parentColumn = "project_id",
            entityColumn = "runtime_id",
        ),
    )
    val runtimes: List<RuntimeEntity>,
    @Relation(
        parentColumn = "id",
        entityColumn = "project_id",
    )
    val dependencies: List<DependencyEntity>,
    @Relation(
        parentColumn = "id",
        entityColumn = "project_id",
    )
    val backups: List<BackupEntity>,
    @Relation(
        parentColumn = "id",
        entityColumn = "project_id",
    )
    val gitRepository: GitRepositoryEntity?,
    @Relation(
        parentColumn = "id",
        entityColumn = "project_id",
    )
    val workspace: WorkspaceEntity?,
    @Relation(
        parentColumn = "id",
        entityColumn = "project_id",
    )
    val scheduledTasks: List<ScheduledTaskEntity>,
)
