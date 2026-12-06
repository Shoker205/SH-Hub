package com.example.stage4

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.architecture.EngineResult
import com.example.core.filesystem.FileBrowserRepository
import com.example.core.filesystem.FileSortOrder
import com.example.core.filesystem.FileSystemManager
import com.example.core.filesystem.StHubDirectoryLayout
import com.example.core.project.ProjectExportManager
import com.example.core.project.ProjectImportManager
import com.example.core.project.ProjectManager
import com.example.core.project.ProjectTemplateType
import com.example.core.project.SyncConflictResolver
import com.example.core.project.SyncDirection
import com.example.core.project.SyncManager
import com.example.core.project.SyncPhase
import com.example.core.project.WorkingCopyManager
import com.example.data.local.db.StHubDatabase
import com.example.data.local.entity.BackupEntity
import com.example.data.local.entity.ProcessEntity
import com.example.data.local.entity.ServerInstanceEntity
import com.example.data.local.model.BackupType
import com.example.data.local.model.ConflictResolutionState
import com.example.data.local.model.IntegrityStatus
import com.example.data.local.model.ProcessLifecycleStatus
import com.example.data.local.model.ProjectStatus
import com.example.data.local.model.ProjectStorageType
import com.example.data.local.model.RuntimeType
import com.example.data.local.model.ServerStatus
import com.example.data.local.model.SyncState
import com.example.data.repository.StHubDataAccess
import com.example.data.repository.StorageResult
import com.example.engine.backup.ArchiveManager
import com.example.engine.backup.ExportFilterConfig
import com.example.platform.android.ExternalTreeBridge
import com.example.platform.android.ExternalTreeEntry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Stage4ProjectAndFileSystemTest {

    private lateinit var context: Context
    private lateinit var testRoot: File
    private lateinit var externalSafDir: File
    private lateinit var layout: StHubDirectoryLayout
    private lateinit var db: StHubDatabase
    private lateinit var dataAccess: StHubDataAccess
    private lateinit var fileSystem: FileSystemManager
    private lateinit var fileBrowser: FileBrowserRepository
    private lateinit var archiveManager: ArchiveManager
    private lateinit var workingCopyManager: WorkingCopyManager
    private lateinit var fakeSafBridge: DirectoryBackedSafBridge
    private lateinit var syncManager: SyncManager
    private lateinit var syncConflictResolver: SyncConflictResolver
    private lateinit var projectImportManager: ProjectImportManager
    private lateinit var projectExportManager: ProjectExportManager
    private lateinit var projectManager: ProjectManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        testRoot = File(context.cacheDir, "stage4_test_${UUID.randomUUID().toString().take(8)}")
        val stHubRoot = File(testRoot, "STHub")
        externalSafDir = File(testRoot, "ExternalSafOriginal").apply { mkdirs() }

        layout = StHubDirectoryLayout(
            rootDir = stHubRoot,
            projectsDir = File(stHubRoot, "Projects"),
            runtimeDir = File(stHubRoot, "Runtime"),
            cacheDir = File(stHubRoot, "Cache"),
            backupsDir = File(stHubRoot, "Backups"),
            logsDir = File(stHubRoot, "Logs"),
            tempDir = File(stHubRoot, "Temp"),
            downloadsDir = File(stHubRoot, "Downloads"),
        ).also { it.ensureCreated() }

        db = Room.inMemoryDatabaseBuilder(context, StHubDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(StHubDatabase.ForeignKeyCallback)
            .build()
        dataAccess = StHubDataAccess(database = db)

        fileSystem = FileSystemManager(layout)
        fileBrowser = FileBrowserRepository(fileSystem)
        archiveManager = ArchiveManager(fileSystem)
        workingCopyManager = WorkingCopyManager(fileSystem)
        fakeSafBridge = DirectoryBackedSafBridge(
            rootMap = mutableMapOf(SAF_TEST_URI.toString() to externalSafDir),
            fileSystem = fileSystem,
        )
        syncManager = SyncManager(
            fileSystem = fileSystem,
            safBridge = fakeSafBridge,
            workingCopyManager = workingCopyManager,
            projectRepository = dataAccess.projects,
            auditRepository = dataAccess.backupAndSecurity,
        )
        syncConflictResolver = SyncConflictResolver(
            fileSystem = fileSystem,
            safBridge = fakeSafBridge,
            workingCopyManager = workingCopyManager,
            projectRepository = dataAccess.projects,
        )
        projectImportManager = ProjectImportManager(
            context = context,
            fileSystem = fileSystem,
            archiveManager = archiveManager,
            projectRepository = dataAccess.projects,
            auditRepository = dataAccess.backupAndSecurity,
        )
        projectExportManager = ProjectExportManager(
            context = context,
            fileSystem = fileSystem,
            archiveManager = archiveManager,
        )
        projectManager = ProjectManager(
            fileSystem = fileSystem,
            safBridge = fakeSafBridge,
            workingCopyManager = workingCopyManager,
            syncManager = syncManager,
            projectRepository = dataAccess.projects,
            auditRepository = dataAccess.backupAndSecurity,
        )
    }

    @After
    fun tearDown() {
        db.close()
        testRoot.deleteRecursively()
    }

    @Test
    fun `internal storage layout creates all seven STHub subdirectories`() {
        assertTrue(layout.projectsDir.isDirectory)
        assertTrue(layout.runtimeDir.isDirectory)
        assertTrue(layout.cacheDir.isDirectory)
        assertTrue(layout.backupsDir.isDirectory)
        assertTrue(layout.logsDir.isDirectory)
        assertTrue(layout.tempDir.isDirectory)
        assertTrue(layout.downloadsDir.isDirectory)
    }

    @Test
    fun `creating all five project types scaffolds starter files without installing runtimes`() = runTest {
        val py = projectManager.createInternalProject("PyApp", ProjectTemplateType.PYTHON).getOrThrow()
        assertTrue(File(py.workingCopyPath, "main.py").isFile)

        val node = projectManager.createInternalProject("NodeApp", ProjectTemplateType.NODE).getOrThrow()
        assertTrue(File(node.workingCopyPath, "package.json").isFile)
        assertTrue(File(node.workingCopyPath, "index.js").isFile)

        val web = projectManager.createInternalProject("WebApp", ProjectTemplateType.WEB).getOrThrow()
        assertTrue(File(web.workingCopyPath, "index.html").isFile)
        assertTrue(File(web.workingCopyPath, "style.css").isFile)
        assertTrue(File(web.workingCopyPath, "script.js").isFile)

        val sh = projectManager.createInternalProject("ShellApp", ProjectTemplateType.SHELL).getOrThrow()
        assertTrue(File(sh.workingCopyPath, "main.sh").isFile)

        val empty = projectManager.createInternalProject("EmptyApp", ProjectTemplateType.EMPTY).getOrThrow()
        assertEquals(0, File(empty.workingCopyPath).listFiles()?.size ?: -1)

        assertTrue(dataAccess.runtimes.observeAllRuntimes().first().isEmpty())
    }

    @Test
    fun `project rename archive restore and safe deletion preserve backups and detect links`() = runTest {
        val project = projectManager.createInternalProject("OldName", ProjectTemplateType.PYTHON).getOrThrow()
        val now = System.currentTimeMillis()

        dataAccess.execution.upsertProcess(
            ProcessEntity(
                id = "proc_stage4",
                projectId = project.id,
                name = "dev-server",
                command = "python",
                arguments = listOf("main.py"),
                workingDirectory = project.workingCopyPath,
                runtimeId = null,
                runtimeType = RuntimeType.PYTHON,
                status = ProcessLifecycleStatus.RUNNING,
                startedAt = now,
                pid = 1001,
            ),
        )
        dataAccess.execution.createServerInstance(
            ServerInstanceEntity(
                id = "srv_stage4",
                projectId = project.id,
                instanceName = "API",
                localPort = 8088,
                command = "python",
                arguments = listOf("main.py"),
                workingDirectory = project.workingCopyPath,
                runtimeId = null,
                runtimeType = RuntimeType.PYTHON,
                status = ServerStatus.LISTENING,
                createdAt = now,
            ),
        )
        dataAccess.backupAndSecurity.recordBackup(
            BackupEntity(
                id = "bkp_stage4",
                projectId = project.id,
                backupPath = File(layout.backupsDir, "keep.zip").absolutePath,
                backupType = BackupType.FULL_ARCHIVE,
                createdAt = now,
                sizeBytes = 1024L,
                checksumSha256 = "0000",
                integrityStatus = IntegrityStatus.VALID,
            ),
        )

        projectManager.renameProject(project.id, "NewName").getOrThrow()
        assertEquals("NewName", dataAccess.projects.getProjectById(project.id)?.name)

        projectManager.archiveProject(project.id).getOrThrow()
        val archived = dataAccess.projects.getProjectById(project.id)!!
        assertTrue(archived.isArchived)
        assertEquals(ProjectStatus.ARCHIVED, archived.status)

        projectManager.restoreProject(project.id).getOrThrow()
        val restored = dataAccess.projects.getProjectById(project.id)!!
        assertFalse(restored.isArchived)
        assertEquals(ProjectStatus.READY, restored.status)

        val impact = projectManager.inspectDeletionImpact(project.id)
        assertEquals(1, impact.activeProcessCount)
        assertEquals(1, impact.serverCount)

        projectManager.deleteProject(project.id, deleteWorkingCopy = true).getOrThrow()
        assertNull(dataAccess.projects.getProjectById(project.id))
        assertFalse(File(project.workingCopyPath).exists())

        val preservedBackups = dataAccess.backupAndSecurity.observeDetachedBackups().first()
        assertEquals(1, preservedBackups.size)
        assertNull(preservedBackups.first().projectId)
    }

    @Test
    fun `file browser handles CRUD sorting search hidden no-extension Unicode and large files`() = runTest {
        val project = projectManager.createInternalProject("BrowserTest", ProjectTemplateType.EMPTY).getOrThrow()
        val root = File(project.workingCopyPath)

        assertTrue(fileBrowser.createDirectory(root, "", "src") is EngineResult.Success)
        assertTrue(fileBrowser.createFile(root, "", ".env", "KEY=1\n".toByteArray()) is EngineResult.Success)
        assertTrue(fileBrowser.createFile(root, "", "notes.md", "# Notes\n".toByteArray()) is EngineResult.Success)
        assertTrue(fileBrowser.createFile(root, "", "Makefile", "all:\n".toByteArray()) is EngineResult.Success)
        assertTrue(fileBrowser.createFile(root, "", "привет_мир_🚀.txt", "Привет".toByteArray()) is EngineResult.Success)

        // Create >5 MB file via streaming without loading into heap
        val largeFile = File(root, "large.bin")
        largeFile.outputStream().use { out ->
            val chunk = ByteArray(64 * 1024) { 0x42 }
            repeat(90) { out.write(chunk) } // ~5.76 MB
        }
        val readTooBig = fileSystem.readBytes(largeFile.absolutePath)
        assertTrue(readTooBig is EngineResult.Failure)

        val bySize = (fileBrowser.listDirectory(root, "", FileSortOrder.SIZE_DESC) as EngineResult.Success).value
        assertEquals("src", bySize.first().name) // directories always first
        assertEquals("large.bin", bySize[1].name)

        assertTrue(bySize.any { it.name == ".env" && it.isHidden && it.extension == "" })
        assertTrue(bySize.any { it.name == "notes.md" && !it.isHidden && it.extension == "md" })
        assertTrue(bySize.any { it.name == "Makefile" && it.extension == "" })
        assertTrue(bySize.any { it.name == "привет_мир_🚀.txt" })

        val copyRes = fileBrowser.copyEntries(root, listOf(File(root, "Makefile").absolutePath), "src")
        assertTrue(copyRes is EngineResult.Success)
        assertTrue(File(root, "src/Makefile").exists())

        val renameRes = fileBrowser.rename(root, File(root, "src/Makefile").absolutePath, "Buildfile")
        assertTrue(renameRes is EngineResult.Success)
        assertTrue(File(root, "src/Buildfile").exists())

        val moveRes = fileBrowser.moveEntries(root, listOf(File(root, "src/Buildfile").absolutePath), "")
        assertTrue(moveRes is EngineResult.Success)
        assertTrue(File(root, "Buildfile").exists())
        assertFalse(File(root, "src/Buildfile").exists())

        val searchRes = (fileBrowser.search(root, "привет") as EngineResult.Success).value
        assertEquals(1, searchRes.size)
        assertEquals("привет_мир_🚀.txt", searchRes.first().name)

        // Path traversal escape rejected
        val escapeRes = fileBrowser.createFile(root, "../outside", "bad.txt")
        assertTrue(escapeRes is EngineResult.Failure)

        val delRes = fileBrowser.deleteEntries(root, listOf(File(root, "Buildfile").absolutePath))
        assertTrue(delRes is EngineResult.Success)
        assertFalse(File(root, "Buildfile").exists())
    }

    @Test
    fun `zip export excludes heavy caches while preserving git and reimports cleanly`() = runTest {
        val project = projectManager.createInternalProject("Exportable", ProjectTemplateType.NODE).getOrThrow()
        val root = File(project.workingCopyPath)
        File(root, "node_modules/pkg").mkdirs()
        File(root, "node_modules/pkg/dep.js").writeText("ignored")
        File(root, ".venv/bin").mkdirs()
        File(root, ".venv/bin/python").writeText("ignored")
        File(root, "__pycache__").mkdirs()
        File(root, "__pycache__/a.pyc").writeText("ignored")
        File(root, ".git/objects").mkdirs()
        File(root, ".git/HEAD").writeText("ref: refs/heads/main\n")

        val exportRes = projectExportManager.exportToDownloads(
            project = project,
            filterConfig = ExportFilterConfig(excludeDefaults = true),
        ).getOrThrow()
        val zipFile = File(exportRes.archiveFilePath!!)
        assertTrue(zipFile.exists())

        val zipEntries = mutableSetOf<String>()
        ZipInputStream(FileInputStream(zipFile)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                zipEntries.add(entry.name)
                entry = zis.nextEntry
            }
        }
        assertTrue("index.js" in zipEntries)
        assertTrue(".git/HEAD" in zipEntries)
        assertFalse(zipEntries.any { it.startsWith("node_modules/") })
        assertFalse(zipEntries.any { it.startsWith(".venv/") })
        assertFalse(zipEntries.any { it.startsWith("__pycache__/") })

        // Re-import exported archive as a new project
        val imported = projectImportManager.importFromFile(zipFile, "ReimportedApp").getOrThrow()
        assertEquals("ReimportedApp", imported.project.name)
        assertTrue(File(imported.project.workingCopyPath, "index.js").isFile)
        assertTrue(File(imported.project.workingCopyPath, ".git/HEAD").isFile)

        // Manual override includes node_modules
        val fullExport = projectExportManager.exportToDownloads(
            project = project,
            filterConfig = ExportFilterConfig(excludeDefaults = false),
        ).getOrThrow()
        val fullEntries = mutableSetOf<String>()
        ZipInputStream(FileInputStream(File(fullExport.archiveFilePath!!))).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                fullEntries.add(entry.name)
                entry = zis.nextEntry
            }
        }
        assertTrue("node_modules/pkg/dep.js" in fullEntries)
    }

    @Test
    fun `zip import rejects Zip Slip path traversal entries`() = runTest {
        val maliciousZip = File(layout.tempDir, "zip_slip.zip")
        ZipOutputStream(maliciousZip.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("../../evil.txt"))
            zos.write("pwn".toByteArray())
            zos.closeEntry()
        }

        val result = projectImportManager.importFromFile(maliciousZip, "EvilProject")
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is SecurityException)
    }

    @Test
    fun `external SAF connection bidirectional sync and conflict resolution work safely`() = runTest {
        // Seed original SAF folder
        File(externalSafDir, "src").mkdirs()
        File(externalSafDir, "src/app.py").writeText("print('v1')\n")
        File(externalSafDir, "README.md").writeText("# SAF App\n")
        File(externalSafDir, ".git").mkdirs()
        File(externalSafDir, ".git/HEAD").writeText("ref: refs/heads/main\n")

        val safProject = projectManager.connectExternalSafProject(
            treeUri = SAF_TEST_URI,
            customName = "SafDemo",
        ).getOrThrow()

        assertEquals(ProjectStorageType.EXTERNAL_LINKED, safProject.storageType)
        val workingRoot = File(safProject.workingCopyPath)
        assertTrue(File(workingRoot, "src/app.py").isFile)
        assertTrue(File(workingRoot, ".git/HEAD").isFile)

        val wsBefore = dataAccess.projects.observeWorkspaceWithConflicts(safProject.id).first()!!
        assertEquals(SyncState.IN_SYNC, wsBefore.workspace.syncState)

        // Non-conflicting edits: new file in working copy + edited README in external SAF
        File(workingRoot, "local_only.txt").writeText("from sthub")
        File(externalSafDir, "README.md").writeText("# SAF App v2\n")

        val phases = mutableListOf<SyncPhase>()
        val cleanSync = syncManager.synchronize(
            projectId = safProject.id,
            workspaceId = wsBefore.workspace.id,
            workingCopyRoot = workingRoot,
            externalTreeUri = SAF_TEST_URI,
            direction = SyncDirection.BIDIRECTIONAL,
            onPhase = { phases.add(it) },
        ).getOrThrow()

        assertEquals(SyncPhase.entries, phases)
        assertEquals(0, cleanSync.conflictsDetected)
        assertTrue(File(externalSafDir, "local_only.txt").readText() == "from sthub")
        assertTrue(File(workingRoot, "README.md").readText() == "# SAF App v2\n")

        // Simultaneous edit on src/app.py triggers conflict & preserves both versions
        File(workingRoot, "src/app.py").writeText("print('local edit')\n")
        File(externalSafDir, "src/app.py").writeText("print('remote edit')\n")

        val conflictSync = syncManager.synchronize(
            projectId = safProject.id,
            workspaceId = wsBefore.workspace.id,
            workingCopyRoot = workingRoot,
            externalTreeUri = SAF_TEST_URI,
            direction = SyncDirection.BIDIRECTIONAL,
        ).getOrThrow()

        assertEquals(1, conflictSync.conflictsDetected)
        assertEquals(SyncState.CONFLICT, conflictSync.finalState)

        val wsWithConflict = dataAccess.projects.observeWorkspaceWithConflicts(safProject.id).first()!!
        assertEquals(SyncState.CONFLICT, wsWithConflict.workspace.syncState)
        assertEquals(1, wsWithConflict.conflicts.size)
        val conflict = wsWithConflict.conflicts.first()

        val preservedDir = File(layout.cacheDir, "conflicts/${safProject.id}")
        assertTrue(preservedDir.exists())
        assertTrue((preservedDir.listFiles()?.size ?: 0) >= 2)

        // Resolve conflict keeping working copy version
        val resolved = syncConflictResolver.resolveConflict(
            projectId = safProject.id,
            conflict = conflict,
            workingCopyRoot = workingRoot,
            externalTreeUri = SAF_TEST_URI,
            resolution = ConflictResolutionState.KEEP_LOCAL,
        )
        assertTrue(resolved is StorageResult.Success)
        assertEquals("print('local edit')\n", File(externalSafDir, "src/app.py").readText())

        val wsAfterResolve = dataAccess.projects.observeWorkspaceWithConflicts(safProject.id).first()!!
        assertEquals(SyncState.IN_SYNC, wsAfterResolve.workspace.syncState)

        // Safe delete removes ST Hub record & working copy ONLY — external SAF folder stays untouched!
        projectManager.deleteProject(safProject.id, deleteWorkingCopy = true).getOrThrow()
        assertFalse(workingRoot.exists())
        assertTrue(File(externalSafDir, "src/app.py").exists())
    }

    private class DirectoryBackedSafBridge(
        private val rootMap: Map<String, File>,
        private val fileSystem: FileSystemManager,
    ) : ExternalTreeBridge {

        private fun rootFor(treeUri: Uri): File =
            rootMap[treeUri.toString()]
                ?: throw IllegalStateException("Unknown SAF tree URI: $treeUri")

        override fun takePersistablePermissions(treeUri: Uri): Boolean = treeUri.toString() in rootMap

        override fun isTreeAccessible(treeUri: Uri): Boolean =
            rootMap[treeUri.toString()]?.let { it.exists() && it.isDirectory } ?: false

        override fun getDisplayName(treeUri: Uri): String = rootFor(treeUri).name

        override suspend fun listFilesRecursively(
            treeUri: Uri,
            shouldExcludeDirectory: (String) -> Boolean,
        ): List<ExternalTreeEntry> {
            val root = rootFor(treeUri)
            val rootPath = root.canonicalPath
            val entries = mutableListOf<ExternalTreeEntry>()
            fun walk(dir: File) {
                val children = dir.listFiles() ?: return
                for (child in children) {
                    if (child.isDirectory) {
                        if (!shouldExcludeDirectory(child.name)) walk(child)
                    } else {
                        val rel = child.canonicalPath
                            .removePrefix(rootPath)
                            .trimStart(File.separatorChar)
                            .replace(File.separatorChar, '/')
                        entries.add(
                            ExternalTreeEntry(
                                relativePath = rel,
                                documentId = rel,
                                sizeBytes = child.length(),
                                lastModifiedEpochMs = child.lastModified(),
                            ),
                        )
                    }
                }
            }
            walk(root)
            return entries
        }

        override suspend fun openInputStream(treeUri: Uri, relativePath: String): InputStream =
            FileInputStream(fileSystem.resolveInside(rootFor(treeUri), relativePath))

        override suspend fun computeSha256(treeUri: Uri, relativePath: String): String =
            fileSystem.computeSha256(fileSystem.resolveInside(rootFor(treeUri), relativePath))

        override suspend fun writeFile(
            treeUri: Uri,
            relativePath: String,
            inputProvider: () -> InputStream,
        ) {
            val dest = fileSystem.resolveInside(rootFor(treeUri), relativePath)
            inputProvider().use { input ->
                fileSystem.writeStreamAtomically(dest, input)
            }
        }

        override suspend fun deleteFile(treeUri: Uri, relativePath: String): Boolean =
            fileSystem.resolveInside(rootFor(treeUri), relativePath).delete()
    }

    companion object {
        private val SAF_TEST_URI: Uri = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3AExternalSafOriginal")
    }
}
