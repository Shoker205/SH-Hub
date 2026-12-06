package com.example.data.local.converter

import androidx.room.TypeConverter
import com.example.data.local.model.AuditOutcome
import com.example.data.local.model.BackupType
import com.example.data.local.model.ConflictResolutionState
import com.example.data.local.model.DependencyInstallStatus
import com.example.data.local.model.GitAuthType
import com.example.data.local.model.IntegrityStatus
import com.example.data.local.model.NetworkExposure
import com.example.data.local.model.PermissionState
import com.example.data.local.model.ProcessLifecycleStatus
import com.example.data.local.model.ProjectStatus
import com.example.data.local.model.ProjectStorageType
import com.example.data.local.model.RestartPolicy
import com.example.data.local.model.RuntimeInstallStatus
import com.example.data.local.model.RuntimeType
import com.example.data.local.model.SecretType
import com.example.data.local.model.ServerStatus
import com.example.data.local.model.SyncState
import com.example.data.local.model.TunnelStatus
import org.json.JSONArray
import org.json.JSONObject

class StHubTypeConverters {

    @TypeConverter
    fun fromStringList(value: List<String>?): String {
        val array = JSONArray()
        value?.forEach { array.put(it) }
        return array.toString()
    }

    @TypeConverter
    fun toStringList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val array = JSONArray(raw)
        return List(array.length()) { index -> array.optString(index) }
    }

    @TypeConverter
    fun fromStringMap(value: Map<String, String>?): String {
        val obj = JSONObject()
        value?.forEach { (k, v) -> obj.put(k, v) }
        return obj.toString()
    }

    @TypeConverter
    fun toStringMap(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        val obj = JSONObject(raw)
        val result = LinkedHashMap<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            result[key] = obj.optString(key)
        }
        return result
    }

    @TypeConverter fun fromProjectStorageType(v: ProjectStorageType): String = v.name
    @TypeConverter fun toProjectStorageType(raw: String): ProjectStorageType = ProjectStorageType.valueOf(raw)

    @TypeConverter fun fromProjectStatus(v: ProjectStatus): String = v.name
    @TypeConverter fun toProjectStatus(raw: String): ProjectStatus = ProjectStatus.valueOf(raw)

    @TypeConverter fun fromRuntimeType(v: RuntimeType): String = v.name
    @TypeConverter fun toRuntimeType(raw: String): RuntimeType = RuntimeType.valueOf(raw)

    @TypeConverter fun fromRuntimeInstallStatus(v: RuntimeInstallStatus): String = v.name
    @TypeConverter fun toRuntimeInstallStatus(raw: String): RuntimeInstallStatus = RuntimeInstallStatus.valueOf(raw)

    @TypeConverter fun fromProcessLifecycleStatus(v: ProcessLifecycleStatus): String = v.name
    @TypeConverter fun toProcessLifecycleStatus(raw: String): ProcessLifecycleStatus = ProcessLifecycleStatus.valueOf(raw)

    @TypeConverter fun fromRestartPolicy(v: RestartPolicy): String = v.name
    @TypeConverter fun toRestartPolicy(raw: String): RestartPolicy = RestartPolicy.valueOf(raw)

    @TypeConverter fun fromServerStatus(v: ServerStatus): String = v.name
    @TypeConverter fun toServerStatus(raw: String): ServerStatus = ServerStatus.valueOf(raw)

    @TypeConverter fun fromNetworkExposure(v: NetworkExposure): String = v.name
    @TypeConverter fun toNetworkExposure(raw: String): NetworkExposure = NetworkExposure.valueOf(raw)

    @TypeConverter fun fromTunnelStatus(v: TunnelStatus): String = v.name
    @TypeConverter fun toTunnelStatus(raw: String): TunnelStatus = TunnelStatus.valueOf(raw)

    @TypeConverter fun fromGitAuthType(v: GitAuthType): String = v.name
    @TypeConverter fun toGitAuthType(raw: String): GitAuthType = GitAuthType.valueOf(raw)

    @TypeConverter fun fromDependencyInstallStatus(v: DependencyInstallStatus): String = v.name
    @TypeConverter fun toDependencyInstallStatus(raw: String): DependencyInstallStatus = DependencyInstallStatus.valueOf(raw)

    @TypeConverter fun fromBackupType(v: BackupType): String = v.name
    @TypeConverter fun toBackupType(raw: String): BackupType = BackupType.valueOf(raw)

    @TypeConverter fun fromIntegrityStatus(v: IntegrityStatus): String = v.name
    @TypeConverter fun toIntegrityStatus(raw: String): IntegrityStatus = IntegrityStatus.valueOf(raw)

    @TypeConverter fun fromSyncState(v: SyncState): String = v.name
    @TypeConverter fun toSyncState(raw: String): SyncState = SyncState.valueOf(raw)

    @TypeConverter fun fromSecretType(v: SecretType): String = v.name
    @TypeConverter fun toSecretType(raw: String): SecretType = SecretType.valueOf(raw)

    @TypeConverter fun fromPermissionState(v: PermissionState): String = v.name
    @TypeConverter fun toPermissionState(raw: String): PermissionState = PermissionState.valueOf(raw)

    @TypeConverter fun fromAuditOutcome(v: AuditOutcome): String = v.name
    @TypeConverter fun toAuditOutcome(raw: String): AuditOutcome = AuditOutcome.valueOf(raw)

    @TypeConverter fun fromConflictResolutionState(v: ConflictResolutionState): String = v.name
    @TypeConverter fun toConflictResolutionState(raw: String): ConflictResolutionState = ConflictResolutionState.valueOf(raw)
}
