package com.example.engine.process

import com.example.data.local.model.ProcessLifecycleStatus
import com.example.data.local.model.RestartPolicy
import com.example.data.local.model.RuntimeType

data class ProcessDetailInfo(
    val id: String,
    val projectId: String,
    val projectName: String?,
    val name: String,
    val command: List<String>,
    val workingDirectory: String,
    val runtimeId: String?,
    val runtimeType: RuntimeType,
    val status: ProcessLifecycleStatus,
    val startedAt: Long?,
    val finishedAt: Long?,
    val pid: Int?,
    val restartPolicy: RestartPolicy,
    val restartAttempts: Int,
    val exitCode: Int?,
    val logFilePath: String?,
    val logSizeBytes: Long,
    val logLineCount: Long,
)

data class ProcessLaunchRequest(
    val id: String = java.util.UUID.randomUUID().toString(),
    val projectId: String,
    val name: String,
    val command: List<String>,
    val workingDirectory: String,
    val runtimeId: String? = null,
    val runtimeType: RuntimeType,
    val environment: Map<String, String> = emptyMap(),
    val restartPolicy: RestartPolicy = RestartPolicy.NEVER,
    val requireForegroundService: Boolean = false,
)
