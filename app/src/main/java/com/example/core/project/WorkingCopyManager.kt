package com.example.core.project

import com.example.core.filesystem.FileSystemManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.InputStream

data class SyncBaselineEntry(
    val relativePath: String,
    val sizeBytes: Long,
    val lastModifiedEpochMs: Long,
    val sha256: String,
)

data class ConflictSnapshotPaths(
    val workingCopyBackupPath: String,
    val sourceBackupPath: String,
)

/**
 * Manages internal working copies, per-project sync manifests (stored in STHub Cache),
 * and conflict backup copies so no user edits are ever lost silently.
 */
class WorkingCopyManager(
    private val fileSystem: FileSystemManager,
) {
    private val manifestsDir: File
        get() = File(fileSystem.layout.cacheDir, "manifests").apply { mkdirs() }

    private val conflictsDir: File
        get() = File(fileSystem.layout.cacheDir, "conflicts").apply { mkdirs() }

    fun ensureWorkingCopyDirectory(preferredName: String): File =
        fileSystem.allocateProjectDirectory(preferredName)

    suspend fun loadManifest(projectId: String): Map<String, SyncBaselineEntry> =
        withContext(Dispatchers.IO) {
            val file = File(manifestsDir, "$projectId.json")
            if (!file.exists()) return@withContext emptyMap()
            runCatching {
                val root = JSONObject(file.readText())
                val entriesObj = root.optJSONObject("entries") ?: return@runCatching emptyMap()
                val map = LinkedHashMap<String, SyncBaselineEntry>()
                val keys = entriesObj.keys()
                while (keys.hasNext()) {
                    val rel = keys.next()
                    val obj = entriesObj.getJSONObject(rel)
                    map[rel] = SyncBaselineEntry(
                        relativePath = rel,
                        sizeBytes = obj.optLong("size", 0L),
                        lastModifiedEpochMs = obj.optLong("modified", 0L),
                        sha256 = obj.optString("sha256", ""),
                    )
                }
                map
            }.getOrDefault(emptyMap())
        }

    suspend fun saveManifest(
        projectId: String,
        entries: Map<String, SyncBaselineEntry>,
    ) = withContext(Dispatchers.IO) {
        val file = File(manifestsDir, "$projectId.json")
        val entriesObj = JSONObject()
        entries.values.sortedBy { it.relativePath }.forEach { entry ->
            entriesObj.put(
                entry.relativePath,
                JSONObject().apply {
                    put("size", entry.sizeBytes)
                    put("modified", entry.lastModifiedEpochMs)
                    put("sha256", entry.sha256)
                },
            )
        }
        val root = JSONObject().apply {
            put("projectId", projectId)
            put("updatedAt", System.currentTimeMillis())
            put("entries", entriesObj)
        }
        fileSystem.writeStreamAtomically(file, root.toString().byteInputStream())
    }

    suspend fun preserveConflictVersions(
        projectId: String,
        relativePath: String,
        workingCopyFile: File?,
        sourceInputProvider: (suspend () -> InputStream)?,
        timestamp: Long = System.currentTimeMillis(),
    ): ConflictSnapshotPaths = withContext(Dispatchers.IO) {
        val projectConflictDir = File(conflictsDir, projectId).apply { mkdirs() }
        val safeName = relativePath.replace('/', '_').replace('\\', '_')
        val localCopy = File(projectConflictDir, "${timestamp}_local_$safeName")
        val sourceCopy = File(projectConflictDir, "${timestamp}_source_$safeName")

        if (workingCopyFile != null && workingCopyFile.exists()) {
            workingCopyFile.inputStream().use { input ->
                fileSystem.writeStreamAtomically(localCopy, input)
            }
        }
        if (sourceInputProvider != null) {
            sourceInputProvider().use { input ->
                fileSystem.writeStreamAtomically(sourceCopy, input)
            }
        }
        ConflictSnapshotPaths(
            workingCopyBackupPath = localCopy.absolutePath,
            sourceBackupPath = sourceCopy.absolutePath,
        )
    }

    suspend fun deleteManifestAndConflicts(projectId: String) = withContext(Dispatchers.IO) {
        File(manifestsDir, "$projectId.json").delete()
        File(conflictsDir, projectId).deleteRecursively()
    }
}
