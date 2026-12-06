package com.example.core.filesystem

import android.content.Context
import android.os.StatFs
import com.example.core.architecture.ComponentLifecycleState
import com.example.core.architecture.EngineResult
import com.example.core.architecture.ModuleId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.coroutineContext

data class StHubDirectoryLayout(
    val rootDir: File,
    val projectsDir: File,
    val runtimeDir: File,
    val cacheDir: File,
    val backupsDir: File,
    val logsDir: File,
    val tempDir: File,
    val downloadsDir: File,
) {
    fun ensureCreated() {
        listOf(
            rootDir,
            projectsDir,
            runtimeDir,
            cacheDir,
            backupsDir,
            logsDir,
            tempDir,
            downloadsDir,
        ).forEach { dir ->
            if (!dir.exists()) {
                dir.mkdirs()
            }
        }
    }
}

data class FileEntryDetails(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val extension: String,
    val isHidden: Boolean,
    val sizeBytes: Long,
    val lastModifiedEpochMs: Long,
    val canRead: Boolean,
    val canWrite: Boolean,
)

/**
 * Manages ST Hub's internal directory hierarchy, boundary-safe path resolution,
 * streaming I/O, checksums, and free-space verification without relying on Termux.
 */
class FileSystemManager(
    val layout: StHubDirectoryLayout,
) : FileSystemContract {

    override val id: ModuleId = ModuleId.FILE_SYSTEM

    private val _lifecycleState = MutableStateFlow(ComponentLifecycleState.READY)
    override val lifecycleState: StateFlow<ComponentLifecycleState> = _lifecycleState.asStateFlow()

    private val changeEvents = MutableSharedFlow<FileChangeEvent>(extraBufferCapacity = 64)
    private val storageBridges = CopyOnWriteArrayList<StorageBridgeExtension>()

    init {
        layout.ensureCreated()
    }

    override suspend fun initialize(): EngineResult<Unit> = withContext(Dispatchers.IO) {
        layout.ensureCreated()
        _lifecycleState.value = ComponentLifecycleState.READY
        EngineResult.Success(Unit)
    }

    override suspend fun shutdown() {
        _lifecycleState.value = ComponentLifecycleState.STOPPED
    }

    override suspend fun listChildren(directoryPath: String): EngineResult<List<WorkspaceNode>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = resolveAllowedPath(directoryPath)
                require(dir.exists() && dir.isDirectory) { "Directory does not exist: $directoryPath" }
                val children = dir.listFiles() ?: throw SecurityException("Directory is unreadable: $directoryPath")
                children.map { child ->
                    WorkspaceNode(
                        path = child.absolutePath,
                        name = child.name,
                        type = when {
                            isSymlink(child) -> NodeType.SYMLINK
                            child.isDirectory -> NodeType.DIRECTORY
                            else -> NodeType.FILE
                        },
                        sizeBytes = if (child.isDirectory) 0L else child.length(),
                        lastModifiedEpochMs = child.lastModified(),
                    )
                }
            }.fold(
                onSuccess = { EngineResult.Success(it) },
                onFailure = { EngineResult.Failure(it.message ?: "Failed to list directory", it) },
            )
        }

    override suspend fun readBytes(filePath: String): EngineResult<ByteArray> =
        withContext(Dispatchers.IO) {
            runCatching {
                val file = resolveAllowedPath(filePath)
                require(file.exists() && file.isFile) { "File not found: $filePath" }
                require(file.length() <= MAX_IN_MEMORY_READ_BYTES) {
                    "File exceeds safe in-memory read limit (${MAX_IN_MEMORY_READ_BYTES} bytes); use streaming"
                }
                file.readBytes()
            }.fold(
                onSuccess = { EngineResult.Success(it) },
                onFailure = { EngineResult.Failure(it.message ?: "Failed to read file", it) },
            )
        }

    override suspend fun writeBytes(filePath: String, content: ByteArray): EngineResult<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val target = resolveAllowedPath(filePath)
                writeStreamAtomically(target, content.inputStream())
                changeEvents.tryEmit(FileChangeEvent.Modified(target.absolutePath))
            }.fold(
                onSuccess = { EngineResult.Success(Unit) },
                onFailure = { EngineResult.Failure(it.message ?: "Failed to write file", it) },
            )
        }

    override fun observeChanges(directoryPath: String): Flow<FileChangeEvent> {
        val normalizedPrefix = File(directoryPath).canonicalPath
        return changeEvents.filter { event ->
            runCatching {
                File(event.path).canonicalPath.startsWith(normalizedPrefix)
            }.getOrDefault(false)
        }
    }

    override fun registerStorageBridge(extension: StorageBridgeExtension) {
        storageBridges.add(extension)
    }

    fun emitChange(event: FileChangeEvent) {
        changeEvents.tryEmit(event)
    }

    fun allocateProjectDirectory(preferredFolderName: String): File {
        layout.ensureCreated()
        val sanitized = sanitizeFileName(preferredFolderName).ifBlank { "project" }
        var candidate = File(layout.projectsDir, sanitized)
        if (!candidate.exists()) {
            candidate.mkdirs()
            return candidate
        }
        val uniqueSuffix = UUID.randomUUID().toString().take(6)
        candidate = File(layout.projectsDir, "${sanitized}_$uniqueSuffix")
        candidate.mkdirs()
        return candidate
    }

    fun createTempSubdir(prefix: String): File {
        layout.ensureCreated()
        val dir = File(layout.tempDir, "${prefix}_${UUID.randomUUID().toString().take(8)}")
        dir.mkdirs()
        return dir
    }

    fun deleteTempEntry(entry: File) {
        if (!entry.exists()) return
        val tempCanonical = layout.tempDir.canonicalPath
        val targetCanonical = entry.canonicalPath
        if (targetCanonical.startsWith(tempCanonical + File.separator)) {
            entry.deleteRecursively()
        }
    }

    fun availableSpaceBytes(targetDir: File = layout.projectsDir): Long = runCatching {
        val dir = if (targetDir.exists()) targetDir else layout.rootDir
        StatFs(dir.absolutePath).availableBytes
    }.getOrDefault(0L)

    /**
     * Ensures [candidate] resolves strictly inside [boundaryRoot] (preventing path traversal).
     */
    fun resolveInside(boundaryRoot: File, relativePath: String): File {
        val cleaned = relativePath.trimStart('/', '\\')
        require(!cleaned.contains('\u0000')) { "Null byte in path" }
        val rootCanonical = boundaryRoot.canonicalFile
        val resolved = if (cleaned.isEmpty()) rootCanonical else File(rootCanonical, cleaned).canonicalFile
        val rootPrefix = rootCanonical.path + File.separator
        require(resolved.path == rootCanonical.path || resolved.path.startsWith(rootPrefix)) {
            "Path escapes allowed boundary: $relativePath"
        }
        return resolved
    }

    /**
     * Ensures [rawPath] lies inside ST Hub managed roots (Projects, Cache, Temp, Backups, Logs, Downloads, Runtime).
     */
    fun resolveAllowedPath(rawPath: String): File {
        val target = File(rawPath).canonicalFile
        val allowedRoots = listOf(
            layout.rootDir.canonicalFile,
            layout.cacheDir.canonicalFile,
            layout.tempDir.canonicalFile,
            layout.backupsDir.canonicalFile,
        )
        val isInside = allowedRoots.any { root ->
            target.path == root.path || target.path.startsWith(root.path + File.separator)
        }
        require(isInside) { "Access denied outside ST Hub storage boundaries: $rawPath" }
        return target
    }

    fun isInsideProjectsRoot(directory: File): Boolean {
        val projectsCanonical = layout.projectsDir.canonicalFile
        val targetCanonical = directory.canonicalFile
        return targetCanonical.path.startsWith(projectsCanonical.path + File.separator)
    }

    suspend fun copyStream(
        input: InputStream,
        output: OutputStream,
        bufferSize: Int = DEFAULT_BUFFER_BYTES,
    ): Long {
        val buffer = ByteArray(bufferSize)
        var total = 0L
        while (true) {
            coroutineContext.ensureActive()
            val read = input.read(buffer)
            if (read <= 0) break
            output.write(buffer, 0, read)
            total += read
        }
        output.flush()
        return total
    }

    /**
     * Writes content via a sibling staging file and renames atomically when possible.
     */
    suspend fun writeStreamAtomically(targetFile: File, input: InputStream): Long {
        targetFile.parentFile?.let { parent ->
            if (!parent.exists()) parent.mkdirs()
        }
        val tempFile = File(targetFile.parentFile, ".${targetFile.name}.${UUID.randomUUID().toString().take(6)}.tmp")
        return try {
            val written = FileOutputStream(tempFile).use { out ->
                copyStream(input, out)
            }
            if (targetFile.exists() && !targetFile.delete()) {
                throw IllegalStateException("Cannot replace existing file: ${targetFile.name}")
            }
            if (!tempFile.renameTo(targetFile)) {
                FileInputStream(tempFile).use { src ->
                    FileOutputStream(targetFile).use { dst ->
                        copyStream(src, dst)
                    }
                }
                tempFile.delete()
            }
            written
        } catch (ce: CancellationException) {
            tempFile.delete()
            throw ce
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        }
    }

    suspend fun computeSha256(file: File): String = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(DEFAULT_BUFFER_BYTES)
        FileInputStream(file).use { input ->
            while (true) {
                coroutineContext.ensureActive()
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun inspectDetails(file: File): FileEntryDetails {
        val name = file.name
        val ext = if (file.isDirectory) {
            ""
        } else {
            val dot = name.lastIndexOf('.')
            if (dot > 0 && dot < name.length - 1) name.substring(dot + 1) else ""
        }
        return FileEntryDetails(
            path = file.absolutePath,
            name = name,
            isDirectory = file.isDirectory,
            extension = ext,
            isHidden = name.startsWith('.'),
            sizeBytes = if (file.isDirectory) 0L else file.length(),
            lastModifiedEpochMs = file.lastModified(),
            canRead = file.canRead(),
            canWrite = file.canWrite(),
        )
    }

    fun sanitizeFileName(raw: String): String =
        raw.trim()
            .replace(Regex("[\\\\/:*?\"<>|\\u0000]"), "_")
            .trim('.')

    private fun isSymlink(file: File): Boolean = runCatching {
        java.nio.file.Files.isSymbolicLink(file.toPath())
    }.getOrDefault(false)

    companion object {
        const val DEFAULT_BUFFER_BYTES = 16 * 1024
        const val MAX_IN_MEMORY_READ_BYTES = 4 * 1024 * 1024L

        fun defaultLayout(context: Context): StHubDirectoryLayout {
            val appContext = context.applicationContext
            val stHubRoot = File(appContext.filesDir, "STHub")
            val cacheRoot = File(appContext.cacheDir, "STHub")
            val backupRoot = File(appContext.noBackupFilesDir, "STHub/Backups")
            return StHubDirectoryLayout(
                rootDir = stHubRoot,
                projectsDir = File(stHubRoot, "Projects"),
                runtimeDir = File(stHubRoot, "Runtime"),
                cacheDir = File(cacheRoot, "Cache"),
                backupsDir = backupRoot,
                logsDir = File(stHubRoot, "Logs"),
                tempDir = File(cacheRoot, "Temp"),
                downloadsDir = File(stHubRoot, "Downloads"),
            )
        }
    }
}
