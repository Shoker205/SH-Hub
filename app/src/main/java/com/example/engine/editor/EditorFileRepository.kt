package com.example.engine.editor

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.core.architecture.EngineResult
import com.example.core.filesystem.FileBrowserRepository
import com.example.core.filesystem.FileChangeEvent
import com.example.core.filesystem.FileSystemManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

data class LoadedEditorFile(
    val displayName: String,
    val canonicalPathOrUri: String,
    val isExternalUri: Boolean,
    val content: String,
    val charsetName: String,
    val sizeBytes: Long,
    val isLargeFileWarning: Boolean,
)

/**
 * Safely loads and atomically saves files inside ST Hub managed directories
 * (working copies of internal and SAF-linked projects) and via Android SAF document URIs.
 */
class EditorFileRepository(
    private val context: Context,
    private val fileSystem: FileSystemManager,
    private val fileBrowserRepository: FileBrowserRepository,
) {

    suspend fun readFile(
        pathOrUri: String,
        forceLargeLoad: Boolean = false,
    ): EngineResult<LoadedEditorFile> = withContext(Dispatchers.IO) {
        if (pathOrUri.startsWith("content://", ignoreCase = true)) {
            readExternalUri(Uri.parse(pathOrUri), forceLargeLoad)
        } else {
            readManagedFile(pathOrUri, forceLargeLoad)
        }
    }

    suspend fun saveFile(
        pathOrUri: String,
        content: String,
        charsetName: String = StandardCharsets.UTF_8.name(),
    ): EngineResult<Long> = withContext(Dispatchers.IO) {
        val charset = runCatching { Charset.forName(charsetName) }.getOrDefault(StandardCharsets.UTF_8)
        val encodedBytes = content.toByteArray(charset)
        if (pathOrUri.startsWith("content://", ignoreCase = true)) {
            writeExternalUri(Uri.parse(pathOrUri), encodedBytes)
        } else {
            writeManagedFileAtomically(pathOrUri, encodedBytes)
        }
    }

    suspend fun createFileInProject(
        projectWorkingCopyRoot: String,
        parentRelativeDir: String,
        fileName: String,
        initialContent: String = "",
    ): EngineResult<LoadedEditorFile> = withContext(Dispatchers.IO) {
        val rootDir = File(projectWorkingCopyRoot)
        when (
            val created = fileBrowserRepository.createFile(
                projectRoot = rootDir,
                parentRelativePath = parentRelativeDir,
                fileName = fileName,
                initialContent = initialContent.toByteArray(StandardCharsets.UTF_8),
            )
        ) {
            is EngineResult.Success -> readManagedFile(created.value.path, forceLargeLoad = true)
            is EngineResult.Failure -> created
            is EngineResult.NotImplemented -> created
        }
    }

    private suspend fun readManagedFile(
        rawPath: String,
        forceLargeLoad: Boolean,
    ): EngineResult<LoadedEditorFile> = runCatching {
        val file = fileSystem.resolveAllowedPath(rawPath)
        require(file.exists() && file.isFile) { "Файл не найден: ${file.name}" }
        val size = file.length()
        require(size <= HARD_MAX_FILE_BYTES) {
            "Файл ${file.name} (${formatMb(size)}) превышает безопасный лимит ${formatMb(HARD_MAX_FILE_BYTES)}"
        }
        val warning = size > LARGE_FILE_WARNING_BYTES
        require(!warning || forceLargeLoad) {
            "$LARGE_FILE_CONFIRM_PREFIX:${file.name}:$size"
        }
        val bytes = file.readBytes()
        require(!looksBinary(bytes)) {
            "Файл ${file.name} выглядит как бинарный и не может быть безопасно открыт как текст"
        }
        val decoded = decodeWithCharsetDetection(bytes)
        LoadedEditorFile(
            displayName = file.name,
            canonicalPathOrUri = file.absolutePath,
            isExternalUri = false,
            content = decoded.text,
            charsetName = decoded.charset.name(),
            sizeBytes = size,
            isLargeFileWarning = warning,
        )
    }.fold(
        onSuccess = { EngineResult.Success(it) },
        onFailure = { EngineResult.Failure(it.message ?: "Ошибка чтения файла", it) },
    )

    private fun readExternalUri(
        uri: Uri,
        forceLargeLoad: Boolean,
    ): EngineResult<LoadedEditorFile> = runCatching {
        val resolver = context.contentResolver
        var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "document.txt"
        var declaredSize = -1L

        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        displayName = cursor.getString(nameIdx)
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        declaredSize = cursor.getLong(sizeIdx)
                    }
                }
            }

        if (declaredSize > HARD_MAX_FILE_BYTES) {
            throw IllegalArgumentException(
                "Файл $displayName (${formatMb(declaredSize)}) превышает лимит редактора ${formatMb(HARD_MAX_FILE_BYTES)}",
            )
        }
        if (declaredSize > LARGE_FILE_WARNING_BYTES && !forceLargeLoad) {
            throw IllegalStateException("$LARGE_FILE_CONFIRM_PREFIX:$displayName:$declaredSize")
        }

        val bytes = resolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                if (total > HARD_MAX_FILE_BYTES) {
                    throw IllegalArgumentException(
                        "Файл $displayName превышает лимит ${formatMb(HARD_MAX_FILE_BYTES)}",
                    )
                }
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        } ?: throw IllegalStateException("Не удалось открыть файл через системный проводник")

        val warning = bytes.size > LARGE_FILE_WARNING_BYTES
        if (warning && !forceLargeLoad) {
            throw IllegalStateException("$LARGE_FILE_CONFIRM_PREFIX:$displayName:${bytes.size}")
        }
        require(!looksBinary(bytes)) {
            "Файл $displayName является бинарным и не поддерживается в текстовом редакторе"
        }

        val decoded = decodeWithCharsetDetection(bytes)
        LoadedEditorFile(
            displayName = displayName,
            canonicalPathOrUri = uri.toString(),
            isExternalUri = true,
            content = decoded.text,
            charsetName = decoded.charset.name(),
            sizeBytes = bytes.size.toLong(),
            isLargeFileWarning = warning,
        )
    }.fold(
        onSuccess = { EngineResult.Success(it) },
        onFailure = { EngineResult.Failure(it.message ?: "Ошибка чтения внешнего файла", it) },
    )

    private suspend fun writeManagedFileAtomically(
        rawPath: String,
        bytes: ByteArray,
    ): EngineResult<Long> = runCatching {
        val target = fileSystem.resolveAllowedPath(rawPath)
        val written = fileSystem.writeStreamAtomically(target, bytes.inputStream())
        fileSystem.emitChange(FileChangeEvent.Modified(target.absolutePath))
        written
    }.fold(
        onSuccess = { EngineResult.Success(it) },
        onFailure = { EngineResult.Failure(it.message ?: "Ошибка сохранения файла", it) },
    )

    private fun writeExternalUri(
        uri: Uri,
        bytes: ByteArray,
    ): EngineResult<Long> = runCatching {
        val resolver = context.contentResolver
        val out = resolver.openOutputStream(uri, "wt")
            ?: resolver.openOutputStream(uri, "w")
            ?: throw IllegalStateException("Нет прав на запись во внешний файл")
        out.use { stream ->
            stream.write(bytes)
            stream.flush()
        }
        bytes.size.toLong()
    }.fold(
        onSuccess = { EngineResult.Success(it) },
        onFailure = { EngineResult.Failure(it.message ?: "Ошибка записи внешнего файла", it) },
    )

    private data class DecodedText(val text: String, val charset: Charset)

    private fun decodeWithCharsetDetection(bytes: ByteArray): DecodedText {
        if (bytes.isEmpty()) return DecodedText("", StandardCharsets.UTF_8)

        // Strip UTF-8 BOM if present
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            return DecodedText(
                String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8),
                StandardCharsets.UTF_8,
            )
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return DecodedText(String(bytes, StandardCharsets.UTF_16LE), StandardCharsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return DecodedText(String(bytes, StandardCharsets.UTF_16BE), StandardCharsets.UTF_16BE)
        }

        val strictUtf8 = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            DecodedText(strictUtf8.decode(ByteBuffer.wrap(bytes)).toString(), StandardCharsets.UTF_8)
        } catch (_: CharacterCodingException) {
            val cp1251 = runCatching { Charset.forName("windows-1251") }.getOrDefault(StandardCharsets.ISO_8859_1)
            DecodedText(String(bytes, cp1251), cp1251)
        }
    }

    private fun looksBinary(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return false
        if (bytes.size >= 2 && (
                (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) ||
                    (bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte())
                )
        ) {
            return false
        }
        val sampleSize = minOf(bytes.size, 4096)
        var suspicious = 0
        for (i in 0 until sampleSize) {
            val b = bytes[i].toInt() and 0xFF
            if (b == 0) return true
            if (b < 0x09 || (b in 0x0E..0x1F && b != 0x1B)) {
                suspicious++
            }
        }
        return suspicious > sampleSize * 0.15
    }

    private fun formatMb(bytes: Long): String =
        String.format(java.util.Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))

    companion object {
        const val LARGE_FILE_WARNING_BYTES = 1024 * 1024L // 1 MB warning threshold
        const val HARD_MAX_FILE_BYTES = 4 * 1024 * 1024L // 4 MB OOM guard
        const val LARGE_FILE_CONFIRM_PREFIX = "LARGE_FILE_CONFIRM"
    }
}
