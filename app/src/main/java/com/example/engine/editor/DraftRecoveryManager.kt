package com.example.engine.editor

import com.example.core.filesystem.FileSystemManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

data class EditorDraftSnapshot(
    val filePath: String,
    val fileName: String,
    val projectId: String?,
    val languageId: String?,
    val charsetName: String,
    val content: String,
    val cursorLine: Int,
    val cursorColumn: Int,
    val scrollX: Int,
    val scrollY: Int,
    val updatedAtEpochMs: Long,
)

/**
 * Manages crash-safe atomic drafts inside STHub/Cache/editor_drafts/.
 * Guarantees one deterministic slot per filePath and deletes drafts after successful save/discard.
 */
class DraftRecoveryManager(
    private val fileSystem: FileSystemManager,
) {
    private val draftsDir: File
        get() = File(fileSystem.layout.cacheDir, DRAFTS_FOLDER).apply {
            if (!exists()) mkdirs()
        }

    suspend fun writeDraft(snapshot: EditorDraftSnapshot) = withContext(Dispatchers.IO) {
        val target = draftFileFor(snapshot.filePath)
        val json = JSONObject().apply {
            put("filePath", snapshot.filePath)
            put("fileName", snapshot.fileName)
            put("projectId", snapshot.projectId ?: JSONObject.NULL)
            put("languageId", snapshot.languageId ?: JSONObject.NULL)
            put("charsetName", snapshot.charsetName)
            put("content", snapshot.content)
            put("cursorLine", snapshot.cursorLine)
            put("cursorColumn", snapshot.cursorColumn)
            put("scrollX", snapshot.scrollX)
            put("scrollY", snapshot.scrollY)
            put("updatedAtEpochMs", snapshot.updatedAtEpochMs)
        }
        val bytes = json.toString().toByteArray(StandardCharsets.UTF_8)
        fileSystem.writeStreamAtomically(target, bytes.inputStream())
    }

    suspend fun findDraft(filePath: String): EditorDraftSnapshot? = withContext(Dispatchers.IO) {
        val file = draftFileFor(filePath)
        if (!file.exists() || !file.isFile) return@withContext null
        parseDraft(file)
    }

    suspend fun listAllDrafts(): List<EditorDraftSnapshot> = withContext(Dispatchers.IO) {
        val files = draftsDir.listFiles { f -> f.isFile && f.name.endsWith(".draft.json") }
            ?: return@withContext emptyList()
        files.mapNotNull { parseDraft(it) }
            .sortedByDescending { it.updatedAtEpochMs }
    }

    suspend fun deleteDraft(filePath: String) = withContext(Dispatchers.IO) {
        val file = draftFileFor(filePath)
        if (file.exists()) {
            file.delete()
        }
    }

    suspend fun clearAllDrafts() = withContext(Dispatchers.IO) {
        draftsDir.listFiles()?.forEach { it.delete() }
    }

    private fun parseDraft(file: File): EditorDraftSnapshot? = runCatching {
        val raw = file.readText(StandardCharsets.UTF_8)
        val obj = JSONObject(raw)
        EditorDraftSnapshot(
            filePath = obj.getString("filePath"),
            fileName = obj.optString("fileName", "untitled"),
            projectId = obj.optString("projectId").takeIf { it.isNotBlank() && it != "null" },
            languageId = obj.optString("languageId").takeIf { it.isNotBlank() && it != "null" },
            charsetName = obj.optString("charsetName", StandardCharsets.UTF_8.name()),
            content = obj.getString("content"),
            cursorLine = obj.optInt("cursorLine", 0),
            cursorColumn = obj.optInt("cursorColumn", 0),
            scrollX = obj.optInt("scrollX", 0),
            scrollY = obj.optInt("scrollY", 0),
            updatedAtEpochMs = obj.optLong("updatedAtEpochMs", file.lastModified()),
        )
    }.getOrNull()

    private fun draftFileFor(filePath: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(filePath.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(32)
        return File(draftsDir, "draft_$digest.draft.json")
    }

    companion object {
        const val DRAFTS_FOLDER = "editor_drafts"
    }
}
