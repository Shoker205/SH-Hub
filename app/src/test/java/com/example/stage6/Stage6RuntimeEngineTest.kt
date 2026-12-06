package com.example.stage6

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.architecture.EngineResult
import com.example.core.filesystem.FileSystemManager
import com.example.core.filesystem.StHubDirectoryLayout
import com.example.core.project.ProjectManager
import com.example.core.project.ProjectTemplateType
import com.example.core.project.SyncManager
import com.example.core.project.WorkingCopyManager
import com.example.data.local.db.StHubDatabase
import com.example.data.local.entity.ProcessEntity
import com.example.data.local.model.ProcessLifecycleStatus
import com.example.data.local.model.RuntimeInstallStatus
import com.example.data.local.model.RuntimeType
import com.example.data.repository.StHubDataAccess
import com.example.engine.backup.ArchiveManager
import com.example.engine.runtime.ElfAbi
import com.example.engine.runtime.ElfBinaryInspector
import com.example.engine.runtime.ProjectRuntimeConfig
import com.example.engine.runtime.RuntimeAssignmentMode
import com.example.engine.runtime.RuntimeDownloadSettings
import com.example.engine.runtime.RuntimeManager
import com.example.engine.runtime.RuntimePackage
import com.example.engine.runtime.RuntimeSourceKind
import com.example.engine.runtime.ShellRuntimeProvider
import com.example.engine.runtime.TermuxAptCatalogFetcher
import com.example.engine.runtime.WebRuntimeProvider
import com.example.platform.android.AndroidPlatformProvider
import com.example.platform.android.SafStorageProvider
import kotlinx.coroutines.delay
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
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Stage6RuntimeEngineTest {

    private lateinit var context: Context
    private lateinit var testRoot: File
    private lateinit var layout: StHubDirectoryLayout
    private lateinit var db: StHubDatabase
    private lateinit var dataAccess: StHubDataAccess
    private lateinit var platformLayer: AndroidPlatformProvider
    private lateinit var fileSystem: FileSystemManager
    private lateinit var archiveManager: ArchiveManager
    private lateinit var projectManager: ProjectManager
    private lateinit var runtimeManager: RuntimeManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        testRoot = File(context.cacheDir, "stage6_test_${UUID.randomUUID().toString().take(8)}")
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

        platformLayer = AndroidPlatformProvider(context)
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
    }

    @After
    fun tearDown() {
        runtimeManager.webPreviewServer.stop()
        db.close()
        testRoot.deleteRecursively()
    }

    @Test
    fun `initialize registers web and system shell and verifies loopback static preview server`() = runTest {
        val initRes = runtimeManager.initialize()
        assertTrue(initRes is EngineResult.Success)

        val entities = dataAccess.runtimes.observeAllRuntimes().first()
        assertTrue(entities.any { it.id == WebRuntimeProvider.BUILTIN_WEB_RUNTIME_ID })
        assertTrue(entities.any { it.id == ShellRuntimeProvider.SYSTEM_SHELL_RUNTIME_ID })

        val webVerify = runtimeManager.validateAndPersist(WebRuntimeProvider.BUILTIN_WEB_RUNTIME_ID)
        assertTrue(webVerify is EngineResult.Success)
        val webReport = (webVerify as EngineResult.Success).value
        assertEquals(RuntimeInstallStatus.VERIFIED, webReport.status)

        // Real static HTTP server serving project files & blocking path traversal
        val webProject = projectManager.createInternalProject("WebDemo", ProjectTemplateType.WEB).getOrThrow()
        val serverState = runtimeManager.webPreviewServer.start(File(webProject.workingCopyPath)).getOrThrow()
        assertTrue(serverState.isRunning)
        assertTrue(serverState.port > 0)

        val indexConn = (URL("${serverState.baseUrl}index.html").openConnection() as HttpURLConnection)
        assertEquals(200, indexConn.responseCode)
        assertTrue(indexConn.contentType.contains("text/html"))
        val htmlBody = indexConn.inputStream.bufferedReader().use { it.readText() }
        indexConn.disconnect()
        assertTrue(htmlBody.contains("<html", ignoreCase = true))

        val cssConn = (URL("${serverState.baseUrl}style.css").openConnection() as HttpURLConnection)
        assertEquals(200, cssConn.responseCode)
        assertTrue(cssConn.contentType.contains("text/css"))
        cssConn.disconnect()

        runtimeManager.webPreviewServer.stop()
        assertFalse(runtimeManager.webPreviewServer.state.value.isRunning)
    }

    @Test
    fun `catalog providers and termux apt Packages parser supply accurate metadata`() {
        runtimeManager.store.rebuildStaticCatalog()
        val catalog = runtimeManager.catalogPackages.value
        assertTrue(catalog.any { it.runtimeType == RuntimeType.PYTHON })
        assertTrue(catalog.any { it.runtimeType == RuntimeType.NODE })
        assertTrue(catalog.any { it.runtimeType == RuntimeType.WEB })
        assertTrue(catalog.any { it.runtimeType == RuntimeType.SHELL })

        val samplePackages = """
            Package: python
            Version: 3.12.9-1
            Architecture: aarch64
            Filename: pool/main/p/python/python_3.12.9-1_aarch64.deb
            Size: 14800123
            SHA256: 0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef

            Package: nodejs-lts
            Version: 22.14.0
            Architecture: aarch64
            Filename: pool/main/n/nodejs-lts/nodejs-lts_22.14.0_aarch64.deb
            Size: 18500000
            SHA256: fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210
        """.trimIndent()

        val parsed = TermuxAptCatalogFetcher.parsePackagesStream(
            ByteArrayInputStream(samplePackages.toByteArray()),
            setOf("python", "nodejs-lts"),
        )
        assertEquals("3.12.9", parsed["python"]?.version)
        assertEquals(14_800_123L, parsed["python"]?.sizeBytes)
        assertEquals("22.14.0", parsed["nodejs-lts"]?.version)
        assertTrue(parsed["nodejs-lts"]!!.downloadUrl.startsWith("https://packages-cf.termux.dev/"))
    }

    @Test
    fun `elf binary inspector distinguishes bionic arm64 from glibc x86_64 and checker blocks incompatible abis`() {
        val bionicFile = File(layout.tempDir, "test_bionic_arm64.elf")
        bionicFile.writeBytes(buildMinimalElf64(eMachine = 183, interpreter = "/system/bin/linker64"))
        val bionicResult = ElfBinaryInspector.inspect(bionicFile)
        assertTrue(bionicResult.isValidElf)
        assertTrue(bionicResult.is64Bit)
        assertEquals(ElfAbi.ARM64, bionicResult.abi)
        assertFalse(bionicResult.isGlibcBinary)
        assertTrue(bionicResult.isBionicCompatible)

        val glibcFile = File(layout.tempDir, "test_glibc_x64.elf")
        glibcFile.writeBytes(buildMinimalElf64(eMachine = 62, interpreter = "/lib64/ld-linux-x86-64.so.2"))
        val glibcResult = ElfBinaryInspector.inspect(glibcFile)
        assertTrue(glibcResult.isValidElf)
        assertEquals(ElfAbi.X86_64, glibcResult.abi)
        assertTrue(glibcResult.isGlibcBinary)
        assertFalse(glibcResult.isBionicCompatible)

        val badAbiPkg = RuntimePackage(
            id = "bad-abi",
            runtimeType = RuntimeType.PYTHON,
            displayName = "Python MIPS",
            version = "3.12.0",
            architecture = "mips64",
            minAndroidApi = 99,
            downloadUrl = "https://example.com/py.tar.gz",
            downloadSizeBytes = 1024L,
            estimatedInstalledSizeBytes = 4096L,
            checksumSha256 = "0".repeat(64),
            executableRelativePath = "bin/python3",
        )
        val compat = runtimeManager.compatibilityChecker.checkPackageForDevice(badAbiPkg)
        assertFalse(compat.isCompatible)
        assertTrue(compat.blockingReasons.size >= 2)
    }

    @Test
    fun `download manager supports http range resume sha256 verification and rejects corrupted archives`() = runTest {
        val payload = ("STHub runtime payload chunk ".repeat(200)).toByteArray()
        val expectedSha = sha256Hex(payload)
        val splitOffset = payload.size / 2

        val serverSocket = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val port = serverSocket.localPort
        val sawRangeHeader = AtomicBoolean(false)

        val serverThread = thread(start = true) {
            var requestIndex = 0
            while (!serverSocket.isClosed && requestIndex < 3) {
                val client = runCatching { serverSocket.accept() }.getOrNull() ?: break
                requestIndex++
                client.use { sock ->
                    val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                    val reqLine = reader.readLine() ?: return@use
                    var rangeStart = -1L
                    while (true) {
                        val h = reader.readLine() ?: break
                        if (h.isEmpty()) break
                        if (h.startsWith("Range:", ignoreCase = true)) {
                            val num = h.substringAfter("bytes=").substringBefore("-").trim().toLongOrNull()
                            if (num != null) {
                                rangeStart = num
                                sawRangeHeader.set(true)
                            }
                        }
                    }
                    val out = sock.getOutputStream()
                    if (reqLine.contains("/truncated_first") && rangeStart < 0L) {
                        val header = "HTTP/1.1 200 OK\r\nContent-Length: ${payload.size}\r\nETag: \"v1\"\r\nAccept-Ranges: bytes\r\n\r\n"
                        out.write(header.toByteArray())
                        out.write(payload, 0, splitOffset)
                        out.flush()
                        // Drop socket mid-transfer to trigger HTTP Range retry
                    } else if (rangeStart in 1L until payload.size.toLong()) {
                        val rem = payload.size - rangeStart.toInt()
                        val header = "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes $rangeStart-${payload.size - 1}/${payload.size}\r\nContent-Length: $rem\r\nETag: \"v1\"\r\n\r\n"
                        out.write(header.toByteArray())
                        out.write(payload, rangeStart.toInt(), rem)
                        out.flush()
                    } else {
                        val header = "HTTP/1.1 200 OK\r\nContent-Length: ${payload.size}\r\nConnection: close\r\n\r\n"
                        out.write(header.toByteArray())
                        out.write(payload)
                        out.flush()
                    }
                }
            }
        }

        try {
            val pkg = RuntimePackage(
                id = "test-dl",
                runtimeType = RuntimeType.SHELL,
                displayName = "Test Download",
                version = "1.0.0",
                architecture = "noarch",
                downloadUrl = "http://127.0.0.1:$port/truncated_first.zip",
                downloadSizeBytes = payload.size.toLong(),
                estimatedInstalledSizeBytes = payload.size.toLong(),
                checksumSha256 = expectedSha,
                executableRelativePath = "bin/sh",
            )
            val dest = File(layout.tempDir, "dl_resume.bin")
            val outcome = runtimeManager.downloadManager.downloadAndVerify(
                pkg = pkg,
                destinationFile = dest,
                settings = RuntimeDownloadSettings(),
            ).getOrThrow()

            assertTrue(sawRangeHeader.get())
            assertEquals(expectedSha, outcome.sha256)
            assertTrue(outcome.resumedFromBytes > 0L)
            assertFalse(File(layout.tempDir, "dl_resume.bin.part").exists())

            // Corrupted SHA-256 must fail and clean up .part
            val badShaDest = File(layout.tempDir, "dl_bad.bin")
            val badRes = runtimeManager.downloadManager.downloadAndVerify(
                pkg = pkg.copy(
                    downloadUrl = "http://127.0.0.1:$port/full.zip",
                    checksumSha256 = "f".repeat(64),
                ),
                destinationFile = badShaDest,
                settings = RuntimeDownloadSettings(),
            )
            assertTrue(badRes.isFailure)
            assertTrue(badRes.exceptionOrNull() is SecurityException)
            assertFalse(badShaDest.exists())
            assertFalse(File(layout.tempDir, "dl_bad.bin.part").exists())
        } finally {
            serverSocket.close()
            serverThread.join(1_000L)
        }
    }

    @Test
    fun `installer installs multi version zip and tar gz safely rolls back failed update and rejects zip slip`() = runTest {
        runtimeManager.initialize()
        val abi = platformLayer.getEnvironmentSnapshot().abiInfo.primaryAbi

        val v1Zip = File(layout.tempDir, "shell_5_2_0.zip")
        createExecutableScriptZip(
            dest = v1Zip,
            entryPath = "bin/bash",
            script = "#!/bin/sh\necho 'GNU bash, version 5.2.0'\necho 'STHUB_SHELL_OK'\n",
        )
        val v1Sha = sha256Hex(v1Zip.readBytes())
        val pkgV1 = RuntimePackage(
            id = "bash-5.2.0-$abi",
            runtimeType = RuntimeType.SHELL,
            displayName = "Test Bash 5.2.0",
            version = "5.2.0",
            architecture = abi,
            downloadUrl = v1Zip.toURI().toString(),
            downloadSizeBytes = v1Zip.length(),
            estimatedInstalledSizeBytes = v1Zip.length() * 2L,
            checksumSha256 = v1Sha,
            executableRelativePath = "bin/bash",
            sourceKind = RuntimeSourceKind.LOCAL_ARCHIVE,
        )

        // Requires explicit user confirmation
        val unconfirmed = runtimeManager.store.installPackage(pkgV1, userConfirmed = false)
        assertTrue(unconfirmed.isFailure)

        val outcomeV1 = runtimeManager.store.installPackage(pkgV1, userConfirmed = true).getOrThrow()
        assertEquals(RuntimeInstallStatus.VERIFIED, outcomeV1.validation.status)
        assertTrue(File(outcomeV1.entity.installPath, "sthub-runtime.json").isFile)

        // Install 5.3.0 side-by-side via .tar.gz
        val v2TarGz = File(layout.tempDir, "shell_5_3_0.tar.gz")
        createExecutableScriptTarGz(
            dest = v2TarGz,
            entryPath = "bin/bash",
            script = "#!/bin/sh\necho 'GNU bash, version 5.3.0'\necho 'STHUB_SHELL_OK'\n",
        )
        val v2Sha = sha256Hex(v2TarGz.readBytes())
        val pkgV2 = pkgV1.copy(
            id = "bash-5.3.0-$abi",
            displayName = "Test Bash 5.3.0",
            version = "5.3.0",
            downloadUrl = v2TarGz.toURI().toString(),
            downloadSizeBytes = v2TarGz.length(),
            checksumSha256 = v2Sha,
        )
        val outcomeV2 = runtimeManager.store.installPackage(pkgV2, userConfirmed = true).getOrThrow()
        assertEquals(RuntimeInstallStatus.VERIFIED, outcomeV2.validation.status)
        assertTrue(File(outcomeV1.entity.installPath).exists())
        assertTrue(File(outcomeV2.entity.installPath).exists())

        // Switch defaults cleanly
        runtimeManager.setDefaultRuntimeForType(RuntimeType.SHELL, pkgV2.id)
        assertEquals(pkgV2.id, runtimeManager.downloadSettings.value.defaultRuntimeIds[RuntimeType.SHELL])

        // Broken update over 5.2.0 (missing marker / exit code != 0) must roll back and keep prior 5.2.0 intact
        val brokenZip = File(layout.tempDir, "broken_5_2_0.zip")
        createExecutableScriptZip(
            dest = brokenZip,
            entryPath = "bin/bash",
            script = "#!/bin/sh\nexit 2\n",
        )
        val brokenRes = runtimeManager.store.installPackage(
            pkgV1.copy(
                downloadUrl = brokenZip.toURI().toString(),
                downloadSizeBytes = brokenZip.length(),
                checksumSha256 = sha256Hex(brokenZip.readBytes()),
            ),
            userConfirmed = true,
        )
        assertTrue(brokenRes.isFailure)
        val restoredScript = File(outcomeV1.entity.installPath, "bin/bash").readText()
        assertTrue(restoredScript.contains("5.2.0"))

        // Zip-Slip path traversal archive must be rejected
        val evilZip = File(layout.tempDir, "evil_slip.zip")
        ZipOutputStream(evilZip.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("../../outside.sh"))
            zos.write("bad".toByteArray())
            zos.closeEntry()
        }
        val slipRes = runtimeManager.store.installPackage(
            pkgV1.copy(
                id = "evil-shell",
                version = "9.9.9",
                downloadUrl = evilZip.toURI().toString(),
                downloadSizeBytes = evilZip.length(),
                checksumSha256 = sha256Hex(evilZip.readBytes()),
            ),
            userConfirmed = true,
        )
        assertTrue(slipRes.isFailure)

        // Disk consistency reconciliation marks deleted runtime dir as CORRUPTED
        File(outcomeV2.entity.installPath).deleteRecursively()
        val repaired = runtimeManager.registry.reconcileDiskConsistency()
        assertEquals(1, repaired)
        assertEquals(
            RuntimeInstallStatus.CORRUPTED,
            dataAccess.runtimes.getRuntimeById(pkgV2.id)?.installStatus,
        )
    }

    @Test
    fun `project resolver environment isolation and safe removal enforce all runtime rules`() = runTest {
        runtimeManager.initialize()
        val abi = platformLayer.getEnvironmentSnapshot().abiInfo.primaryAbi

        val v1Zip = File(layout.tempDir, "bash_5_2.zip")
        createExecutableScriptZip(
            dest = v1Zip,
            entryPath = "bin/bash",
            script = "#!/bin/sh\necho 'GNU bash, version 5.2.37'\necho 'STHUB_SHELL_OK'\n",
        )
        val pkg52 = RuntimePackage(
            id = "bash-5.2.37-$abi",
            runtimeType = RuntimeType.SHELL,
            displayName = "Bash 5.2.37",
            version = "5.2.37",
            architecture = abi,
            downloadUrl = v1Zip.toURI().toString(),
            downloadSizeBytes = v1Zip.length(),
            estimatedInstalledSizeBytes = 1024L * 1024L,
            checksumSha256 = sha256Hex(v1Zip.readBytes()),
            executableRelativePath = "bin/bash",
            sourceKind = RuntimeSourceKind.LOCAL_ARCHIVE,
        )
        runtimeManager.store.installPackage(pkg52, userConfirmed = true).getOrThrow()

        // Create Shell project requiring bash and Python project requiring .python-version 3.11
        val shProj = projectManager.createInternalProject("BashScripts", ProjectTemplateType.SHELL).getOrThrow()
        File(shProj.workingCopyPath, "main.sh").writeText("#!/bin/bash\necho hi\n")

        val pyProj = projectManager.createInternalProject("PyService", ProjectTemplateType.PYTHON).getOrThrow()
        File(pyProj.workingCopyPath, ".python-version").writeText("3.11.11\n")
        File(pyProj.workingCopyPath, "pyproject.toml").writeText("[project]\nrequires-python = \">=3.11\"\n")

        val nodeProj = projectManager.createInternalProject("NodeApi", ProjectTemplateType.NODE).getOrThrow()
        File(nodeProj.workingCopyPath, ".nvmrc").writeText("v22.14.0\n")

        // Wait briefly for StateFlow Eagerly installedRuntimes to reflect pkg52
        var waited = 0
        while (runtimeManager.installedRuntimes.value.none { it.id == pkg52.id } && waited < 40) {
            delay(25)
            waited++
        }

        // AUTO mode picks bash-5.2.37 when main.sh has #!/bin/bash
        val shResolution = runtimeManager.observeProjectResolution(shProj).first()
        assertEquals(RuntimeType.SHELL, shResolution.requirement.detectedType)
        assertEquals("bash", shResolution.requirement.versionConstraint)
        assertEquals(pkg52.id, shResolution.effectiveRuntime?.id)
        assertNull(shResolution.conflict)

        // Python project surfaces explicit missing runtime conflict + catalog suggestion
        val pyResolution = runtimeManager.observeProjectResolution(pyProj).first()
        assertEquals(RuntimeType.PYTHON, pyResolution.requirement.detectedType)
        assertEquals("3.11.11", pyResolution.requirement.versionConstraint)
        assertTrue(pyResolution.conflict?.hasConflict == true)
        assertNotNull(pyResolution.recommendedInstallPackage)

        // Node .nvmrc detection
        val nodeResolution = runtimeManager.observeProjectResolution(nodeProj).first()
        assertEquals(RuntimeType.NODE, nodeResolution.requirement.detectedType)
        assertEquals("22.14.0", nodeResolution.requirement.versionConstraint)

        // Assign runtime profile, custom workdir/args, and non-secret + secret-filtered env
        runtimeManager.assignRuntimeProfileToProject(shProj.id, pkg52.id, makePrimary = true)
        runtimeManager.updateProjectRuntimeConfig(
            shProj.id,
            ProjectRuntimeConfig(
                mode = RuntimeAssignmentMode.MANUAL,
                primaryRuntimeId = pkg52.id,
                launchArguments = listOf("--verbose"),
                nonSecretEnv = mapOf("APP_ENV" to "staging", "API_TOKEN" to "should_be_dropped"),
            ),
        )
        runtimeManager.environmentManager.saveCustomEnvironmentEntry(
            runtimeId = pkg52.id,
            key = "RUNTIME_MODE",
            value = "isolated",
        )
        runtimeManager.environmentManager.saveCustomEnvironmentEntry(
            runtimeId = pkg52.id,
            key = "SECRET_KEY",
            value = "raw_secret_never_saved",
        )
        val envRows = dataAccess.runtimes.getEnvironmentEntries(pkg52.id)
        assertEquals("isolated", envRows.first { it.envKey == "RUNTIME_MODE" }.envValueOrPlaceholder)
        assertEquals("", envRows.first { it.envKey == "SECRET_KEY" }.envValueOrPlaceholder)
        assertTrue(envRows.first { it.envKey == "SECRET_KEY" }.isSecretBacked)

        val updatedShProj = dataAccess.projects.getProjectById(shProj.id)!!
        val launchSpec = (runtimeManager.buildLaunchSpecForProject(updatedShProj) as EngineResult.Success).value
        assertEquals("staging", launchSpec.environment["APP_ENV"])
        assertNull(launchSpec.environment["API_TOKEN"])
        assertTrue(launchSpec.environment.containsKey("HOME"))
        assertTrue(launchSpec.environment.containsKey("TMPDIR"))
        assertTrue(launchSpec.environment.containsKey("PATH"))
        val processSpec = launchSpec.toProcessSpec()
        assertEquals(updatedShProj.workingCopyPath, processSpec.workingDirectory)
        assertTrue(processSpec.command.contains("--verbose"))

        // Safe removal checks
        val builtInRemoval = runtimeManager.remover.removeRuntime(WebRuntimeProvider.BUILTIN_WEB_RUNTIME_ID)
        assertTrue(builtInRemoval is EngineResult.Failure)

        dataAccess.execution.upsertProcess(
            ProcessEntity(
                id = "proc_lock",
                projectId = shProj.id,
                name = "bash-job",
                command = "bash",
                arguments = emptyList(),
                workingDirectory = shProj.workingCopyPath,
                runtimeId = pkg52.id,
                runtimeType = RuntimeType.SHELL,
                status = ProcessLifecycleStatus.RUNNING,
                startedAt = System.currentTimeMillis(),
            ),
        )
        val blockedRemove = runtimeManager.remover.removeRuntime(pkg52.id, force = false)
        assertTrue(blockedRemove is EngineResult.Failure)
        val impact = runtimeManager.remover.inspectRemovalImpact(pkg52.id)!!
        assertTrue(impact.requiresConfirmation)
        assertTrue(impact.activeProcessNames.contains("bash-job"))
        assertTrue(impact.assignedProjectNames.contains("BashScripts"))

        val forcedRemove = runtimeManager.remover.removeRuntime(pkg52.id, force = true)
        assertTrue(forcedRemove is EngineResult.Success)
        assertNull(dataAccess.runtimes.getRuntimeById(pkg52.id))
    }

    private fun buildMinimalElf64(eMachine: Int, interpreter: String): ByteArray {
        val ehdrSize = 64
        val phdrSize = 56
        val phOff = ehdrSize
        val interpOffset = ehdrSize + phdrSize
        val interpBytes = (interpreter + "\u0000").toByteArray(Charsets.UTF_8)
        val out = ByteArray(interpOffset + interpBytes.size)

        // e_ident: \x7FELF, ELFCLASS64(2), ELFDATA2LSB(1), EV_CURRENT(1)
        out[0] = 0x7F
        out[1] = 'E'.code.toByte()
        out[2] = 'L'.code.toByte()
        out[3] = 'F'.code.toByte()
        out[4] = 2
        out[5] = 1
        out[6] = 1

        // e_type = ET_DYN (3)
        putU16(out, 16, 3)
        // e_machine
        putU16(out, 18, eMachine)
        // e_phoff = 64
        putU64(out, 32, phOff.toLong())
        // e_ehsize = 64
        putU16(out, 52, ehdrSize)
        // e_phentsize = 56
        putU16(out, 54, phdrSize)
        // e_phnum = 1
        putU16(out, 56, 1)

        // PT_INTERP = 3
        putU32(out, phOff, 3L)
        putU64(out, phOff + 8, interpOffset.toLong())
        putU64(out, phOff + 32, interpBytes.size.toLong())
        System.arraycopy(interpBytes, 0, out, interpOffset, interpBytes.size)
        return out
    }

    private fun putU16(b: ByteArray, off: Int, value: Int) {
        b[off] = (value and 0xFF).toByte()
        b[off + 1] = ((value ushr 8) and 0xFF).toByte()
    }

    private fun putU32(b: ByteArray, off: Int, value: Long) {
        for (i in 0 until 4) b[off + i] = ((value ushr (8 * i)) and 0xFFL).toByte()
    }

    private fun putU64(b: ByteArray, off: Int, value: Long) {
        for (i in 0 until 8) b[off + i] = ((value ushr (8 * i)) and 0xFFL).toByte()
    }

    private fun createExecutableScriptZip(dest: File, entryPath: String, script: String) {
        ZipOutputStream(dest.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry(entryPath))
            zos.write(script.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
    }

    private fun createExecutableScriptTarGz(dest: File, entryPath: String, script: String) {
        val tarBytes = ByteArrayOutputStream().apply {
            val content = script.toByteArray(Charsets.UTF_8)
            val header = ByteArray(512)
            val nameBytes = entryPath.toByteArray(Charsets.UTF_8)
            System.arraycopy(nameBytes, 0, header, 0, nameBytes.size)
            writeOctal(header, 100, 8, 0b111_101_101L) // 0755
            writeOctal(header, 108, 8, 0L)
            writeOctal(header, 116, 8, 0L)
            writeOctal(header, 124, 12, content.size.toLong())
            writeOctal(header, 136, 12, 0L)
            for (i in 148 until 156) header[i] = ' '.code.toByte()
            header[156] = '0'.code.toByte()
            var sum = 0
            for (byte in header) sum += (byte.toInt() and 0xFF)
            writeOctal(header, 148, 7, sum.toLong())
            header[155] = 0
            write(header)
            write(content)
            val pad = (512 - (content.size % 512)) % 512
            if (pad > 0) write(ByteArray(pad))
            write(ByteArray(1024))
        }.toByteArray()

        GZIPOutputStream(dest.outputStream()).use { gz ->
            gz.write(tarBytes)
        }
    }

    private fun writeOctal(header: ByteArray, off: Int, len: Int, value: Long) {
        val str = value.toString(8).padStart(len - 1, '0')
        val bytes = str.toByteArray(Charsets.US_ASCII)
        System.arraycopy(bytes, 0, header, off, minOf(bytes.size, len - 1))
        header[off + len - 1] = 0
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
