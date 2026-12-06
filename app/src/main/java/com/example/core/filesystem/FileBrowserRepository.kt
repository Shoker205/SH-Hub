package com.example.core.filesystem

import com.example.core.architecture.EngineResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import kotlin.coroutines.coroutineContext

enum class FileSortOrder {
    NAME_ASC,
    NAME_DESC,
    SIZE_DESC,
    MODIFIED_DESC,
}

/**
 * High-level repository for project-scoped file manager operations:
 * listing, sorting, searching, creating, renaming, copying, moving, and deleting.
 */
class FileBrowserRepository(
    private val fileSystem: FileSystemManager,
) {
    suspend fun listDirectory(
        projectRoot: File,
        relativeDir: String = "",
        sortOrder: FileSortOrder = FileSortOrder.NAME_ASC,
        includeHidden: Boolean = true,
    ): EngineResult<List<FileEntryDetails>> = withContext(Dispatchers.IO) {
        runCatching {
            val targetDir = fileSystem.resolveInside(projectRoot, relativeDir)
            require(targetDir.exists() && targetDir.isDirectory) {
                "Not a readable directory: $relativeDir"
            }
            val raw = targetDir.listFiles()
                ?: throw SecurityException("Cannot read directory entries: ${targetDir.name}")
            raw.asSequence()
                .map { fileSystem.inspectDetails(it) }
                .filter { includeHidden || !it.isHidden }
                .sortedWith(comparatorFor(sortOrder))
                .toList()
        }.fold(
            onSuccess = { EngineResult.Success(it) },
            onFailure = { EngineResult.Failure(it.message ?: "Unable to list directory", it) },
        )
    }

    suspend fun search(
        projectRoot: File,
        query: String,
        includeHidden: Boolean = true,
    ): EngineResult<List<FileEntryDetails>> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return@runCatching emptyList()
            val root = fileSystem.resolveInside(projectRoot, "")
            val matches = mutableListOf<FileEntryDetails>()
            val stack = ArrayDeque<File>()
            stack.addLast(root)
            while (stack.isNotEmpty()) {
                coroutineContext.ensureActive()
                val dir = stack.removeFirst()
                val entries = dir.listFiles() ?: continue
                for (entry in entries) {
                    if (!includeHidden && entry.name.startsWith('.')) continue
                    if (entry.name.contains(trimmed, ignoreCase = true)) {
                        matches.add(fileSystem.inspectDetails(entry))
                    }
                    if (entry.isDirectory) {
                        stack.addLast(entry)
                    }
                }
            }
            matches.sortedWith(comparatorFor(FileSortOrder.NAME_ASC))
        }.fold(
            onSuccess = { EngineResult.Success(it) },
            onFailure = { EngineResult.Failure(it.message ?: "Search failed", it) },
        )
    }

    suspend fun createFile(
        projectRoot: File,
        parentRelativePath: String,
        fileName: String,
        initialContent: ByteArray = ByteArray(0),
    ): EngineResult<FileEntryDetails> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanName = validateSingleName(fileName)
            val parent = fileSystem.resolveInside(projectRoot, parentRelativePath)
            require(parent.exists() && parent.isDirectory) { "Parent folder does not exist" }
            val target = fileSystem.resolveInside(parent, cleanName)
            require(!target.exists()) { "Item already exists: $cleanName" }
            fileSystem.writeStreamAtomically(target, initialContent.inputStream())
            fileSystem.emitChange(FileChangeEvent.Created(target.absolutePath))
            fileSystem.inspectDetails(target)
        }.fold(
            onSuccess = { EngineResult.Success(it) },
            onFailure = { EngineResult.Failure(it.message ?: "Failed to create file", it) },
        )
    }

    suspend fun createDirectory(
        projectRoot: File,
        parentRelativePath: String,
        folderName: String,
    ): EngineResult<FileEntryDetails> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanName = validateSingleName(folderName)
            val parent = fileSystem.resolveInside(projectRoot, parentRelativePath)
            require(parent.exists() && parent.isDirectory) { "Parent folder does not exist" }
            val target = fileSystem.resolveInside(parent, cleanName)
            require(!target.exists()) { "Folder already exists: $cleanName" }
            check(target.mkdirs()) { "Unable to create directory: $cleanName" }
            fileSystem.emitChange(FileChangeEvent.Created(target.absolutePath))
            fileSystem.inspectDetails(target)
        }.fold(
            onSuccess = { EngineResult.Success(it) },
            onFailure = { EngineResult.Failure(it.message ?: "Failed to create directory", it) },
        )
    }

    suspend fun rename(
        projectRoot: File,
        targetPath: String,
        newName: String,
    ): EngineResult<FileEntryDetails> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanName = validateSingleName(newName)
            val source = ensureInsideProject(projectRoot, targetPath)
            val parent = source.parentFile ?: throw IllegalArgumentException("Cannot rename root")
            val dest = fileSystem.resolveInside(parent, cleanName)
            require(!dest.exists()) { "Destination already exists: $cleanName" }
            check(source.renameTo(dest)) { "Rename failed" }
            fileSystem.emitChange(FileChangeEvent.Deleted(source.absolutePath))
            fileSystem.emitChange(FileChangeEvent.Created(dest.absolutePath))
            fileSystem.inspectDetails(dest)
        }.fold(
            onSuccess = { EngineResult.Success(it) },
            onFailure = { EngineResult.Failure(it.message ?: "Rename failed", it) },
        )
    }

    suspend fun copyEntries(
        projectRoot: File,
        sourcePaths: List<String>,
        destinationRelativeDir: String,
    ): EngineResult<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val destDir = fileSystem.resolveInside(projectRoot, destinationRelativeDir)
            require(destDir.exists() && destDir.isDirectory) { "Destination directory missing" }
            var copied = 0
            for (rawPath in sourcePaths) {
                coroutineContext.ensureActive()
                val source = ensureInsideProject(projectRoot, rawPath)
                require(source.exists()) { "Missing source: ${source.name}" }
                val target = resolveUniqueCopyTarget(destDir, source.name)
                require(!isSameOrAncestor(source, target)) {
                    "Cannot copy folder into itself: ${source.name}"
                }
                copyRecursivelyStreaming(source, target)
                fileSystem.emitChange(FileChangeEvent.Created(target.absolutePath))
                copied++
            }
            copied
        }.fold(
            onSuccess = { EngineResult.Success(it) },
            onFailure = { EngineResult.Failure(it.message ?: "Copy failed", it) },
        )
    }

    suspend fun moveEntries(
        projectRoot: File,
        sourcePaths: List<String>,
        destinationRelativeDir: String,
    ): EngineResult<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val destDir = fileSystem.resolveInside(projectRoot, destinationRelativeDir)
            require(destDir.exists() && destDir.isDirectory) { "Destination directory missing" }
            var moved = 0
            for (rawPath in sourcePaths) {
                coroutineContext.ensureActive()
                val source = ensureInsideProject(projectRoot, rawPath)
                require(source.exists()) { "Missing source: ${source.name}" }
                val target = fileSystem.resolveInside(destDir, source.name)
                require(!target.exists()) { "Item already exists at destination: ${source.name}" }
                require(!isSameOrAncestor(source, target)) {
                    "Cannot move folder into itself: ${source.name}"
                }
                if (!source.renameTo(target)) {
                    copyRecursivelyStreaming(source, target)
                    check(source.deleteRecursively()) { "Failed to remove source after copy" }
                }
                fileSystem.emitChange(FileChangeEvent.Deleted(source.absolutePath))
                fileSystem.emitChange(FileChangeEvent.Created(target.absolutePath))
                moved++
            }
            moved
        }.fold(
            onSuccess = { EngineResult.Success(it) },
            onFailure = { EngineResult.Failure(it.message ?: "Move failed", it) },
        )
    }

    suspend fun deleteEntries(
        projectRoot: File,
        targetPaths: List<String>,
    ): EngineResult<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val rootCanonical = projectRoot.canonicalFile
            var deleted = 0
            for (rawPath in targetPaths) {
                coroutineContext.ensureActive()
                val target = ensureInsideProject(projectRoot, rawPath)
                require(target.canonicalFile != rootCanonical) { "Cannot delete project root from file browser" }
                if (target.exists()) {
                    check(target.deleteRecursively()) { "Failed to delete ${target.name}" }
                    fileSystem.emitChange(FileChangeEvent.Deleted(target.absolutePath))
                    deleted++
                }
            }
            deleted
        }.fold(
            onSuccess = { EngineResult.Success(it) },
            onFailure = { EngineResult.Failure(it.message ?: "Delete failed", it) },
        )
    }

    private suspend fun copyRecursivelyStreaming(source: File, target: File) {
        if (source.isDirectory) {
            if (!target.exists()) target.mkdirs()
            val children = source.listFiles() ?: return
            for (child in children) {
                coroutineContext.ensureActive()
                copyRecursivelyStreaming(child, File(target, child.name))
            }
        } else {
            FileInputStream(source).use { input ->
                fileSystem.writeStreamAtomically(target, input)
            }
        }
    }

    private fun resolveUniqueCopyTarget(destDir: File, originalName: String): File {
        var candidate = fileSystem.resolveInside(destDir, originalName)
        if (!candidate.exists()) return candidate
        val dot = originalName.lastIndexOf('.')
        val base = if (dot > 0) originalName.substring(0, dot) else originalName
        val ext = if (dot > 0) originalName.substring(dot) else ""
        var index = 1
        while (candidate.exists()) {
            val nextName = if (index == 1) "${base}_copy$ext" else "${base}_copy_$index$ext"
            candidate = fileSystem.resolveInside(destDir, nextName)
            index++
        }
        return candidate
    }

    private fun ensureInsideProject(projectRoot: File, rawPath: String): File {
        val rootCanonical = projectRoot.canonicalFile
        val target = File(rawPath).canonicalFile
        require(target.path == rootCanonical.path || target.path.startsWith(rootCanonical.path + File.separator)) {
            "Target escapes project directory: $rawPath"
        }
        return target
    }

    private fun isSameOrAncestor(potentialAncestor: File, target: File): Boolean {
        val ancestorPath = potentialAncestor.canonicalPath
        val targetPath = target.canonicalPath
        return targetPath == ancestorPath || targetPath.startsWith(ancestorPath + File.separator)
    }

    private fun validateSingleName(name: String): String {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty()) { "Name cannot be empty" }
        require(trimmed != "." && trimmed != "..") { "Invalid name: $trimmed" }
        require(!trimmed.contains('/') && !trimmed.contains('\\') && !trimmed.contains('\u0000')) {
            "Name cannot contain path separators"
        }
        return trimmed
    }

    private fun comparatorFor(order: FileSortOrder): Comparator<FileEntryDetails> =
        Comparator { a, b ->
            if (a.isDirectory != b.isDirectory) {
                return@Comparator if (a.isDirectory) -1 else 1
            }
            when (order) {
                FileSortOrder.NAME_ASC -> a.name.compareTo(b.name, ignoreCase = true)
                FileSortOrder.NAME_DESC -> b.name.compareTo(a.name, ignoreCase = true)
                FileSortOrder.SIZE_DESC -> b.sizeBytes.compareTo(a.sizeBytes)
                FileSortOrder.MODIFIED_DESC -> b.lastModifiedEpochMs.compareTo(a.lastModifiedEpochMs)
            }
        }
}
