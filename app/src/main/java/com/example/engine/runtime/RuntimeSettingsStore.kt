package com.example.engine.runtime

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.local.model.RuntimeType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.json.JSONObject

private val Context.runtimeSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "sthub_runtime_settings",
)

/**
 * Persists Runtime Manager download policies, optional Wi-Fi-only auto-install opt-in,
 * and default runtime selections per RuntimeType using Jetpack DataStore.
 */
class RuntimeSettingsStore(context: Context) {

    private val dataStore = context.applicationContext.runtimeSettingsDataStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _settings = MutableStateFlow(RuntimeDownloadSettings())
    val settings: StateFlow<RuntimeDownloadSettings> = _settings.asStateFlow()

    init {
        scope.launch {
            dataStore.data
                .map { prefs -> decode(prefs) }
                .collect { loaded ->
                    _settings.value = loaded
                }
        }
    }

    suspend fun setBlockLargeMobileDownloads(enabled: Boolean) {
        update { it.copy(blockLargeMobileDownloads = enabled) }
    }

    suspend fun setWifiAutoInstallIfPermitted(enabled: Boolean) {
        update { it.copy(wifiAutoInstallIfPermitted = enabled) }
    }

    suspend fun setDefaultRuntimeForType(type: RuntimeType, runtimeId: String?) {
        update { current ->
            val updatedMap = current.defaultRuntimeIds.toMutableMap()
            if (runtimeId == null) {
                updatedMap.remove(type)
            } else {
                updatedMap[type] = runtimeId
            }
            current.copy(defaultRuntimeIds = updatedMap)
        }
    }

    suspend fun recordCatalogSyncTimestamp(epochMs: Long = System.currentTimeMillis()) {
        update { it.copy(lastCatalogSyncEpochMs = epochMs) }
    }

    private suspend fun update(transform: (RuntimeDownloadSettings) -> RuntimeDownloadSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        dataStore.edit { prefs ->
            prefs[KEY_BLOCK_MOBILE_LARGE] = next.blockLargeMobileDownloads
            prefs[KEY_MOBILE_THRESHOLD_BYTES] = next.largeDownloadThresholdBytes
            prefs[KEY_WIFI_AUTO_INSTALL] = next.wifiAutoInstallIfPermitted
            prefs[KEY_DEFAULT_MAP_JSON] = encodeDefaults(next.defaultRuntimeIds)
            prefs[KEY_LAST_SYNC_MS] = next.lastCatalogSyncEpochMs
        }
    }

    private fun decode(prefs: Preferences): RuntimeDownloadSettings = RuntimeDownloadSettings(
        blockLargeMobileDownloads = prefs[KEY_BLOCK_MOBILE_LARGE] ?: true,
        largeDownloadThresholdBytes = prefs[KEY_MOBILE_THRESHOLD_BYTES]
            ?: RuntimeDownloadSettings.DEFAULT_MOBILE_THRESHOLD_BYTES,
        wifiAutoInstallIfPermitted = prefs[KEY_WIFI_AUTO_INSTALL] ?: false,
        defaultRuntimeIds = decodeDefaults(prefs[KEY_DEFAULT_MAP_JSON]),
        lastCatalogSyncEpochMs = prefs[KEY_LAST_SYNC_MS] ?: 0L,
    )

    private fun encodeDefaults(map: Map<RuntimeType, String>): String = JSONObject().apply {
        map.forEach { (type, id) -> put(type.name, id) }
    }.toString()

    private fun decodeDefaults(raw: String?): Map<RuntimeType, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val result = linkedMapOf<RuntimeType, String>()
            RuntimeType.entries.forEach { type ->
                val value = obj.optString(type.name)
                if (value.isNotBlank()) result[type] = value
            }
            result
        }.getOrDefault(emptyMap())
    }

    private companion object {
        val KEY_BLOCK_MOBILE_LARGE = booleanPreferencesKey("block_mobile_large")
        val KEY_MOBILE_THRESHOLD_BYTES = longPreferencesKey("mobile_threshold_bytes")
        val KEY_WIFI_AUTO_INSTALL = booleanPreferencesKey("wifi_auto_install")
        val KEY_DEFAULT_MAP_JSON = stringPreferencesKey("default_runtime_map_json")
        val KEY_LAST_SYNC_MS = longPreferencesKey("last_catalog_sync_ms")
    }
}
