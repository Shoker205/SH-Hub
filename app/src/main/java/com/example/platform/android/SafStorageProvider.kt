package com.example.platform.android

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import com.example.core.filesystem.FileSystemManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

data class ExternalTreeEntry(
    val relativePath: String,
    val documentId: String,
    val sizeBytes: Long,
    val lastModifiedEpochMs: Long,
)

/**
 * Abstraction over Android Storage Access Framework (ACTION_OPEN_DOCUMENT_TREE)
 * allowing testable synchronization without bypassing Scoped Storage.
 */
interface ExternalTreeBridge {
    fun takePersistablePermissions(treeUri: Uri): Boolean
    fun isTreeAccessible(treeUri: Uri): Boolean
    fun getDisplayName(treeUri: Uri): String
    suspend fun listFilesRecursively(
        treeUri: Uri,
        shouldExcludeDirectory: (String) -> Boolean,
    ): List<ExternalTreeEntry>

    suspend fun openInputStream(treeUri: Uri, relativePath: String): InputStream
    suspend fun computeSha256(treeUri: Uri, relativePath: String): String
    suspend fun writeFile(
        treeUri: Uri,
        relativePath: String,
        inputProvider: () -> InputStream,
    )

    suspend fun deleteFile(treeUri: Uri, relativePath: String): Boolean
}

class SafStorageProvider(
    context: Context,
    private val fileSystem: FileSystemManager,
) : ExternalTreeBridge {

    private val resolver: ContentResolver = context.applicationContext.contentResolver

    override fun takePersistablePermissions(treeUri: Uri): Boolean = runCatching {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        resolver.takePersistableUriPermission(treeUri, flags)
        true
    }.getOrElse {
        runCatching {
            resolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            true
        }.getOrDefault(false)
    }

    override fun isTreeAccessible(treeUri: Uri): Boolean {
        val hasPersistedGrant = resolver.persistedUriPermissions.any { perm ->
            perm.uri == treeUri && perm.isReadPermission
        }
        if (!hasPersistedGrant) return false
        return runCatching {
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            resolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null,
                null,
                null,
            )?.use { cursor -> cursor.moveToFirst() } ?: false
        }.getOrDefault(false)
    }

    override fun getDisplayName(treeUri: Uri): String = runCatching {
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
        resolver.query(
            docUri,
            arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() }
        ?: treeUri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')
        ?: "external_project"

    override suspend fun listFilesRecursively(
        treeUri: Uri,
        shouldExcludeDirectory: (String) -> Boolean,
    ): List<ExternalTreeEntry> = withContext(Dispatchers.IO) {
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val results = mutableListOf<ExternalTreeEntry>()

        suspend fun walk(parentDocId: String, prefix: String) {
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            )
            resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                while (cursor.moveToNext()) {
                    coroutineContext.ensureActive()
                    val childId = cursor.getString(idIdx) ?: continue
                    val name = cursor.getString(nameIdx) ?: continue
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else ""
                    val rel = if (prefix.isEmpty()) name else "$prefix/$name"

                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        if (!shouldExcludeDirectory(name)) {
                            walk(childId, rel)
                        }
                    } else {
                        val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                        val mod = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                        results.add(
                            ExternalTreeEntry(
                                relativePath = rel,
                                documentId = childId,
                                sizeBytes = size,
                                lastModifiedEpochMs = mod,
                            ),
                        )
                    }
                }
            }
        }

        walk(rootDocId, "")
        results
    }

    override suspend fun openInputStream(treeUri: Uri, relativePath: String): InputStream =
        withContext(Dispatchers.IO) {
            val docId = findDocumentId(treeUri, relativePath)
                ?: throw IllegalStateException("External file not found: $relativePath")
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            resolver.openInputStream(docUri)
                ?: throw IllegalStateException("Cannot open external file stream: $relativePath")
        }

    override suspend fun computeSha256(treeUri: Uri, relativePath: String): String =
        withContext(Dispatchers.IO) {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(FileSystemManager.DEFAULT_BUFFER_BYTES)
            openInputStream(treeUri, relativePath).use { input ->
                while (true) {
                    coroutineContext.ensureActive()
                    val read = input.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }

    override suspend fun writeFile(
        treeUri: Uri,
        relativePath: String,
        inputProvider: () -> InputStream,
    ): Unit = withContext(Dispatchers.IO) {
        val segments = relativePath.split('/').filter { it.isNotBlank() }
        require(segments.isNotEmpty()) { "Invalid relative path: $relativePath" }
        var currentParentDocId = DocumentsContract.getTreeDocumentId(treeUri)

        for (i in 0 until segments.lastIndex) {
            val dirName = segments[i]
            currentParentDocId = findChildDocumentId(treeUri, currentParentDocId, dirName, wantDir = true)
                ?: createChildDocument(treeUri, currentParentDocId, DocumentsContract.Document.MIME_TYPE_DIR, dirName)
        }

        val fileName = segments.last()
        val existingDocId = findChildDocumentId(treeUri, currentParentDocId, fileName, wantDir = false)
        val targetDocId = existingDocId ?: createChildDocument(
            treeUri = treeUri,
            parentDocId = currentParentDocId,
            mimeType = guessMimeType(fileName),
            displayName = fileName,
        )
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, targetDocId)
        resolver.openOutputStream(docUri, "wt")?.use { out ->
            inputProvider().use { input ->
                fileSystem.copyStream(input, out)
            }
        } ?: throw IllegalStateException("Unable to open external output stream: $relativePath")
    }

    override suspend fun deleteFile(treeUri: Uri, relativePath: String): Boolean =
        withContext(Dispatchers.IO) {
            val docId = findDocumentId(treeUri, relativePath) ?: return@withContext false
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            runCatching { DocumentsContract.deleteDocument(resolver, docUri) }.getOrDefault(false)
        }

    private fun findDocumentId(treeUri: Uri, relativePath: String): String? {
        val segments = relativePath.split('/').filter { it.isNotBlank() }
        if (segments.isEmpty()) return DocumentsContract.getTreeDocumentId(treeUri)
        var currentDocId = DocumentsContract.getTreeDocumentId(treeUri)
        for (i in segments.indices) {
            val wantDir = i < segments.lastIndex
            currentDocId = findChildDocumentId(treeUri, currentDocId, segments[i], wantDir = wantDir)
                ?: return null
        }
        return currentDocId
    }

    private fun findChildDocumentId(
        treeUri: Uri,
        parentDocId: String,
        targetName: String,
        wantDir: Boolean,
    ): String? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                val name = cursor.getString(nameIdx)
                val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else ""
                val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                if (name == targetName && isDir == wantDir) {
                    return cursor.getString(idIdx)
                }
            }
        }
        return null
    }

    private fun createChildDocument(
        treeUri: Uri,
        parentDocId: String,
        mimeType: String,
        displayName: String,
    ): String {
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
        val createdUri = DocumentsContract.createDocument(resolver, parentUri, mimeType, displayName)
            ?: throw IllegalStateException("Failed to create SAF document: $displayName")
        return DocumentsContract.getDocumentId(createdUri)
    }

    private fun guessMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "json" -> "application/json"
            "html", "htm" -> "text/html"
            "css" -> "text/css"
            "js", "mjs" -> "application/javascript"
            "py", "sh", "txt", "md", "kt", "kts", "xml", "yml", "yaml" -> "text/plain"
            else -> "application/octet-stream"
        }
    }
}
