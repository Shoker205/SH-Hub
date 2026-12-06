package com.example.stage7

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.filesystem.FileSystemManager
import com.example.core.filesystem.StHubDirectoryLayout
import com.example.core.project.ProjectManager
import com.example.core.project.ProjectTemplateType
import com.example.core.project.SyncManager
import com.example.core.project.WorkingCopyManager
import com.example.data.local.db.StHubDatabase
import com.example.data.repository.StHubDataAccess
import com.example.engine.backup.ArchiveManager
import com.example.engine.dependency.DependencyManager
import com.example.engine.runtime.RuntimeManager
import com.example.platform.android.AndroidPlatformProvider
import com.example.platform.android.SafStorageProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Stage7DependencyManagerTest {

    private lateinit var context: Context
    private lateinit var testRoot: File
    private lateinit var layout: StHubDirectoryLayout
    private lateinit var db: StHubDatabase
    private lateinit var dataAccess: StHubDataAccess
    private lateinit var fileSystem: FileSystemManager
    private lateinit var archiveManager: ArchiveManager
    private lateinit var projectManager: ProjectManager
    private lateinit var runtimeManager: RuntimeManager
    private lateinit var dependencyManager: DependencyManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        testRoot = File(context.cacheDir, "stage7_test_${UUID.randomUUID().toString().take(8)}")
        val stHubRoot = File(testRoot, "STHub")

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

        val platformLayer = AndroidPlatformProvider(context)
        fileSystem = FileSystemManager(layout)
        archiveManager = ArchiveManager(fileSystem)
        val safBridge = SafStorageProvider(context, fileSystem)
        val workingCopyManager = WorkingCopyManager(fileSystem)
        val syncManager = SyncManager(
            fileSystem = fileSystem,
            safBridge = safBridge,
            workingCopyManager = workingCopyManager,
            projectRepository = dataAccess.projects,
            auditRepository = dataAccess.backupAndSecurity,
        )
        projectManager = ProjectManager(
            fileSystem = fileSystem,
            safBridge = safBridge,
            workingCopyManager = workingCopyManager,
            syncManager = syncManager,
            projectRepository = dataAccess.projects,
            auditRepository = dataAccess.backupAndSecurity,
        )
        runtimeManager = RuntimeManager(
            context = context,
            platformLayer = platformLayer,
            fileSystem = fileSystem,
            archiveManager = archiveManager,
            runtimeRepository = dataAccess.runtimes,
            projectRepository = dataAccess.projects,
            executionRepository = dataAccess.execution,
        )
        dependencyManager = DependencyManager(
            fileSystem = fileSystem,
            runtimeManager = runtimeManager,
        )
    }

    @After
    fun tearDown() {
        runtimeManager.webPreviewServer.stop()
        db.close()
        testRoot.deleteRecursively()
    }

    @Test
    fun `dependency analyzer detects requirements and package json declarations`() = runTest {
        val pyProj = projectManager.createInternalProject("PyApp7", ProjectTemplateType.PYTHON).getOrThrow()
        File(pyProj.workingCopyPath, "requirements.txt").writeText("requests>=2.31.0\nflask==3.0.0\n")

        val nodeProj = projectManager.createInternalProject("NodeApp7", ProjectTemplateType.NODE).getOrThrow()
        File(nodeProj.workingCopyPath, "package.json").writeText("{\"dependencies\":{\"express\":\"^4.19.2\"}}")

        val pyAnalysis = dependencyManager.analyzeProject(pyProj)
        assertEquals(2, pyAnalysis.declaredPackages.size)
        assertTrue(pyAnalysis.declaredPackages.any { it.packageName == "requests" })
        assertTrue(pyAnalysis.missingPackages.size == 2)

        val nodeAnalysis = dependencyManager.analyzeProject(nodeProj)
        assertEquals(1, nodeAnalysis.declaredPackages.size)
        assertEquals("express", nodeAnalysis.declaredPackages.first().packageName)
    }

    @Test
    fun `cache manager tracks shared dependencies footprint and clears cache`() = runTest {
        val statsBefore = dependencyManager.cacheManager.getCacheStats()
        assertNotNull(statsBefore)
        assertEquals(0, statsBefore.fileCount)

        val testArchive = File(dependencyManager.cacheManager.cacheDir, "test_wheel.whl")
        testArchive.writeBytes("fake wheel archive data".toByteArray())

        val statsAfter = dependencyManager.cacheManager.getCacheStats()
        assertEquals(1, statsAfter.fileCount)
        assertTrue(statsAfter.totalSizeBytes > 0L)

        val cleared = dependencyManager.cacheManager.clearCache()
        assertTrue(cleared > 0L)
        assertEquals(0, dependencyManager.cacheManager.getCacheStats().fileCount)
    }
}
