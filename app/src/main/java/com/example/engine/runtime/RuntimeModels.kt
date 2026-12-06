package com.example.engine.runtime

import com.example.data.local.entity.RuntimeEntity
import com.example.data.local.model.RuntimeInstallStatus
import com.example.data.local.model.RuntimeType
import com.example.engine.process.ProcessSpec
import org.json.JSONArray
import org.json.JSONObject

enum class RuntimeSourceKind {
    BUILT_IN,
    SYSTEM,
    TERMUX_APT,
    ARCHIVE_URL,
    LOCAL_ARCHIVE,
}

enum class RuntimeInstallPhase {
    CHECKING,
    DOWNLOADING,
    VERIFYING_CHECKSUM,
    EXTRACTING,
    VALIDATING,
    ACTIVATING,
    COMPLETED,
    FAILED,
    CANCELLED,
}

enum class RuntimeAssignmentMode {
    AUTO,
    MANUAL,
}

data class RuntimePackage(
    val id: String,
    val runtimeType: RuntimeType,
    val displayName: String,
    val version: String,
    val architecture: String,
    val minAndroidApi: Int = 26,
    val downloadUrl: String,
    val downloadSizeBytes: Long,
    val estimatedInstalledSizeBytes: Long,
    val checksumSha256: String,
    val executableRelativePath: String,
    val releaseNotes: String = "",
    val isDefaultSuggested: Boolean = false,
    val sourceKind: RuntimeSourceKind = RuntimeSourceKind.ARCHIVE_URL,
    val requiresIndexSyncForChecksum: Boolean = false,
)

data class RuntimeDownloadSettings(
    val blockLargeMobileDownloads: Boolean = true,
    val largeDownloadThresholdBytes: Long = DEFAULT_MOBILE_THRESHOLD_BYTES,
    val wifiAutoInstallIfPermitted: Boolean = false,
    val defaultRuntimeIds: Map<RuntimeType, String> = emptyMap(),
    val lastCatalogSyncEpochMs: Long = 0L,
) {
    companion object {
        const val DEFAULT_MOBILE_THRESHOLD_BYTES = 10L * 1024L * 1024L
    }
}

data class RuntimeInstallProgress(
    val packageId: String,
    val phase: RuntimeInstallPhase,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val progressFraction: Float? = null,
    val message: String = "",
)

data class RuntimeCompatibilityReport(
    val isCompatible: Boolean,
    val deviceAbis: List<String>,
    val androidApi: Int,
    val requiredAbi: String,
    val freeSpaceBytes: Long,
    val requiredSpaceBytes: Long,
    val elfSummary: String? = null,
    val warnings: List<String> = emptyList(),
    val blockingReasons: List<String> = emptyList(),
    val requiresAppDataExecCaveat: Boolean = false,
)

data class RuntimeValidationReport(
    val runtimeId: String,
    val status: RuntimeInstallStatus,
    val executableExists: Boolean,
    val executableReadable: Boolean,
    val executableFlagSet: Boolean,
    val compatibility: RuntimeCompatibilityReport,
    val commandExecuted: List<String> = emptyList(),
    val exitCode: Int? = null,
    val stdoutPreview: String = "",
    val stderrPreview: String = "",
    val detectedVersion: String? = null,
    val availableSystemCommands: List<String> = emptyList(),
    val verifiedAtEpochMs: Long = System.currentTimeMillis(),
    val summary: String = "",
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("runtimeId", runtimeId)
        put("status", status.name)
        put("executableExists", executableExists)
        put("executableReadable", executableReadable)
        put("executableFlagSet", executableFlagSet)
        put("commandExecuted", JSONArray(commandExecuted))
        if (exitCode != null) put("exitCode", exitCode) else put("exitCode", JSONObject.NULL)
        put("stdoutPreview", stdoutPreview)
        put("stderrPreview", stderrPreview)
        if (detectedVersion != null) put("detectedVersion", detectedVersion)
        put("availableSystemCommands", JSONArray(availableSystemCommands))
        put("verifiedAtEpochMs", verifiedAtEpochMs)
        put("summary", summary)
        put("compatIsCompatible", compatibility.isCompatible)
        put("compatAbi", compatibility.requiredAbi)
        put("compatElfSummary", compatibility.elfSummary ?: "")
        put("compatWarnings", JSONArray(compatibility.warnings))
        put("compatBlocking", JSONArray(compatibility.blockingReasons))
    }

    companion object {
        fun fromJson(obj: JSONObject, deviceAbis: List<String>, androidApi: Int): RuntimeValidationReport? {
            val runtimeId = obj.optString("runtimeId").takeIf { it.isNotBlank() } ?: return null
            val status = runCatching {
                RuntimeInstallStatus.valueOf(obj.optString("status", RuntimeInstallStatus.INSTALLED.name))
            }.getOrDefault(RuntimeInstallStatus.INSTALLED)
            val cmds = jsonArrayToList(obj.optJSONArray("commandExecuted"))
            val sysCmds = jsonArrayToList(obj.optJSONArray("availableSystemCommands"))
            val warnings = jsonArrayToList(obj.optJSONArray("compatWarnings"))
            val blocking = jsonArrayToList(obj.optJSONArray("compatBlocking"))
            val exitCode = if (obj.has("exitCode") && !obj.isNull("exitCode")) obj.optInt("exitCode") else null
            return RuntimeValidationReport(
                runtimeId = runtimeId,
                status = status,
                executableExists = obj.optBoolean("executableExists", false),
                executableReadable = obj.optBoolean("executableReadable", false),
                executableFlagSet = obj.optBoolean("executableFlagSet", false),
                compatibility = RuntimeCompatibilityReport(
                    isCompatible = obj.optBoolean("compatIsCompatible", true),
                    deviceAbis = deviceAbis,
                    androidApi = androidApi,
                    requiredAbi = obj.optString("compatAbi", deviceAbis.firstOrNull().orEmpty()),
                    freeSpaceBytes = 0L,
                    requiredSpaceBytes = 0L,
                    elfSummary = obj.optString("compatElfSummary").takeIf { it.isNotBlank() },
                    warnings = warnings,
                    blockingReasons = blocking,
                ),
                commandExecuted = cmds,
                exitCode = exitCode,
                stdoutPreview = obj.optString("stdoutPreview", ""),
                stderrPreview = obj.optString("stderrPreview", ""),
                detectedVersion = obj.optString("detectedVersion").takeIf { it.isNotBlank() },
                availableSystemCommands = sysCmds,
                verifiedAtEpochMs = obj.optLong("verifiedAtEpochMs", 0L),
                summary = obj.optString("summary", ""),
            )
        }
    }
}

data class RuntimeDiskManifest(
    val runtimeId: String,
    val runtimeType: RuntimeType,
    val displayName: String,
    val version: String,
    val architecture: String,
    val executableRelativePath: String,
    val downloadSizeBytes: Long = 0L,
    val installedSizeBytes: Long = 0L,
    val sourceKind: RuntimeSourceKind = RuntimeSourceKind.ARCHIVE_URL,
    val lastValidation: RuntimeValidationReport? = null,
) {
    fun toJsonString(): String = JSONObject().apply {
        put("runtimeId", runtimeId)
        put("runtimeType", runtimeType.name)
        put("displayName", displayName)
        put("version", version)
        put("architecture", architecture)
        put("executableRelativePath", executableRelativePath)
        put("downloadSizeBytes", downloadSizeBytes)
        put("installedSizeBytes", installedSizeBytes)
        put("sourceKind", sourceKind.name)
        if (lastValidation != null) {
            put("lastValidation", lastValidation.toJson())
        }
    }.toString(2)

    companion object {
        fun fromJsonString(raw: String, deviceAbis: List<String>, androidApi: Int): RuntimeDiskManifest? = runCatching {
            val obj = JSONObject(raw)
            val runtimeId = obj.getString("runtimeId")
            val type = RuntimeType.valueOf(obj.getString("runtimeType"))
            val sourceKind = runCatching {
                RuntimeSourceKind.valueOf(obj.optString("sourceKind", RuntimeSourceKind.ARCHIVE_URL.name))
            }.getOrDefault(RuntimeSourceKind.ARCHIVE_URL)
            val validationObj = obj.optJSONObject("lastValidation")
            RuntimeDiskManifest(
                runtimeId = runtimeId,
                runtimeType = type,
                displayName = obj.optString("displayName", "${type.name} ${obj.optString("version")}"),
                version = obj.getString("version"),
                architecture = obj.getString("architecture"),
                executableRelativePath = obj.optString("executableRelativePath", ""),
                downloadSizeBytes = obj.optLong("downloadSizeBytes", 0L),
                installedSizeBytes = obj.optLong("installedSizeBytes", 0L),
                sourceKind = sourceKind,
                lastValidation = validationObj?.let { RuntimeValidationReport.fromJson(it, deviceAbis, androidApi) },
            )
        }.getOrNull()
    }
}

data class RuntimeLaunchSpec(
    val runtimeId: String?,
    val runtimeType: RuntimeType,
    val command: List<String>,
    val workingDirectory: String,
    val environment: Map<String, String>,
    val secretRefIds: List<String> = emptyList(),
) {
    fun toProcessSpec(requireForegroundService: Boolean = false): ProcessSpec = ProcessSpec(
        command = command,
        workingDirectory = workingDirectory,
        environment = environment,
        requireForegroundService = requireForegroundService,
    )
}

data class ProjectRuntimeConfig(
    val mode: RuntimeAssignmentMode = RuntimeAssignmentMode.AUTO,
    val primaryRuntimeId: String? = null,
    val workingDirectoryOverride: String? = null,
    val launchCommand: String? = null,
    val launchArguments: List<String> = emptyList(),
    val nonSecretEnv: Map<String, String> = emptyMap(),
) {
    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("mode", mode.name)
        if (primaryRuntimeId != null) put("primaryRuntimeId", primaryRuntimeId)
        if (!workingDirectoryOverride.isNullOrBlank()) put("workingDirectoryOverride", workingDirectoryOverride)
        if (!launchCommand.isNullOrBlank()) put("launchCommand", launchCommand)
        put("launchArguments", JSONArray(launchArguments))
        val envObj = JSONObject()
        nonSecretEnv.forEach { (k, v) -> envObj.put(k, v) }
        put("nonSecretEnv", envObj)
    }

    companion object {
        private const val KEY_RUNTIME_CONFIG = "runtimeConfig"

        fun fromProjectSettingsJson(settingsJson: String): ProjectRuntimeConfig = runCatching {
            val root = if (settingsJson.isBlank()) JSONObject() else JSONObject(settingsJson)
            val obj = root.optJSONObject(KEY_RUNTIME_CONFIG) ?: return ProjectRuntimeConfig()
            val mode = runCatching {
                RuntimeAssignmentMode.valueOf(obj.optString("mode", RuntimeAssignmentMode.AUTO.name))
            }.getOrDefault(RuntimeAssignmentMode.AUTO)
            val envMap = linkedMapOf<String, String>()
            val envObj = obj.optJSONObject("nonSecretEnv")
            if (envObj != null) {
                val keys = envObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    envMap[k] = envObj.optString(k, "")
                }
            }
            ProjectRuntimeConfig(
                mode = mode,
                primaryRuntimeId = obj.optString("primaryRuntimeId").takeIf { it.isNotBlank() },
                workingDirectoryOverride = obj.optString("workingDirectoryOverride").takeIf { it.isNotBlank() },
                launchCommand = obj.optString("launchCommand").takeIf { it.isNotBlank() },
                launchArguments = jsonArrayToList(obj.optJSONArray("launchArguments")),
                nonSecretEnv = envMap,
            )
        }.getOrDefault(ProjectRuntimeConfig())

        fun mergeIntoProjectSettingsJson(existingSettingsJson: String, config: ProjectRuntimeConfig): String {
            val root = runCatching {
                if (existingSettingsJson.isBlank()) JSONObject() else JSONObject(existingSettingsJson)
            }.getOrElse { JSONObject() }
            root.put(KEY_RUNTIME_CONFIG, config.toJsonObject())
            return root.toString()
        }
    }
}

data class ProjectRuntimeRequirement(
    val detectedType: RuntimeType?,
    val versionConstraint: String? = null,
    val sourceFile: String? = null,
    val rawDeclaration: String? = null,
    val suggestedEntrypoint: String? = null,
)

data class VersionConflictReport(
    val hasConflict: Boolean,
    val message: String,
    val requiredSpec: String,
    val assignedVersion: String? = null,
    val matchingInstalledRuntimeId: String? = null,
    val suggestedCatalogPackageId: String? = null,
)

data class ProjectRuntimeResolution(
    val projectId: String,
    val config: ProjectRuntimeConfig,
    val requirement: ProjectRuntimeRequirement,
    val effectiveRuntime: InstalledRuntimeRecord?,
    val assignedProfiles: List<InstalledRuntimeRecord>,
    val primaryRuntimeId: String?,
    val conflict: VersionConflictReport?,
    val recommendedInstallPackage: RuntimePackage?,
)

data class RuntimeRemovalImpact(
    val runtimeId: String,
    val displayName: String,
    val assignedProjectIds: List<String>,
    val assignedProjectNames: List<String>,
    val activeProcessNames: List<String>,
    val isProtectedBuiltIn: Boolean = false,
) {
    val requiresConfirmation: Boolean
        get() = assignedProjectIds.isNotEmpty() || activeProcessNames.isNotEmpty()
}

data class InstalledRuntimeRecord(
    val entity: RuntimeEntity,
    val manifest: RuntimeDiskManifest?,
    val diskSizeBytes: Long,
    val isDefaultForType: Boolean,
    val executableFullPath: String?,
    val updateCandidate: RuntimePackage? = null,
) {
    val id: String get() = entity.id
    val displayName: String
        get() = manifest?.displayName ?: when (entity.runtimeType) {
            RuntimeType.PYTHON -> "Python ${entity.version}"
            RuntimeType.NODE -> "Node.js ${entity.version}"
            RuntimeType.WEB -> "Web Static Runtime"
            RuntimeType.SHELL -> "Shell ${entity.version}"
        }
    val isBuiltInOrSystem: Boolean
        get() = manifest?.sourceKind == RuntimeSourceKind.BUILT_IN ||
            manifest?.sourceKind == RuntimeSourceKind.SYSTEM ||
            entity.installSource == "built-in" ||
            entity.installSource == "system"
}

private fun jsonArrayToList(array: JSONArray?): List<String> {
    if (array == null) return emptyList()
    return buildList(array.length()) {
        for (i in 0 until array.length()) {
            add(array.optString(i))
        }
    }
}
