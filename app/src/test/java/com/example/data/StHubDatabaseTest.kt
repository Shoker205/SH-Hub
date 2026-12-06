package com.example.data

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.db.DatabaseMigrations
import com.example.data.local.db.StHubDatabase
import com.example.data.local.entity.AccessAuditEntity
import com.example.data.local.entity.BackupEntity
import com.example.data.local.entity.DependencyEntity
import com.example.data.local.entity.GitRepositoryEntity
import com.example.data.local.entity.ProcessEntity
import com.example.data.local.entity.ProcessLogMetadataEntity
import com.example.data.local.entity.ProjectEntity
import com.example.data.local.entity.RuntimeEntity
import com.example.data.local.entity.ScheduledTaskEntity
import com.example.data.local.entity.SecretReferenceEntity
import com.example.data.local.entity.ServerInstanceEntity
import com.example.data.local.entity.TunnelEntity
import com.example.data.local.entity.WorkspaceEntity
import com.example.data.local.model.AuditOutcome
import com.example.data.local.model.BackupType
import com.example.data.local.model.DependencyInstallStatus
import com.example.data.local.model.GitAuthType
import com.example.data.local.model.IntegrityStatus
import com.example.data.local.model.ProcessLifecycleStatus
import com.example.data.local.model.ProjectStatus
import com.example.data.local.model.ProjectStorageType
import com.example.data.local.model.RuntimeInstallStatus
import com.example.data.local.model.RuntimeType
import com.example.data.local.model.SecretType
import com.example.data.local.model.ServerStatus
import com.example.data.local.model.TunnelStatus
import com.example.data.repository.StHubDataAccess
import com.example.data.repository.StorageResult
import com.example.data.security.SecretSanitizer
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
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StHubDatabaseTest {

    private lateinit var context: Context
    private lateinit var db: StHubDatabase
    private lateinit var dataAccess: StHubDataAccess

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, StHubDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(StHubDatabase.ForeignKeyCallback)
            .build()
        dataAccess = StHubDataAccess(database = db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `all 19 tables exist and integrity check passes`() = runTest {
        val integrity = dataAccess.verifyIntegrity()
        assertTrue(integrity is StorageResult.Success && integrity.data)

        val expectedTables = setOf(
            "projects",
            "runtimes",
            "project_runtime_profiles",
            "processes",
            "server_instances",
            "tunnels",
            "git_repositories",
            "dependencies",
            "backups",
            "scheduled_tasks",
            "workspaces",
            "secret_references",
            "process_log_metadata",
            "device_capabilities",
            "project_permissions",
            "access_audit",
            "runtime_environments",
            "port_allocations",
            "sync_conflicts",
        )

        val actualTables = mutableSetOf<String>()
        db.openHelper.readableDatabase
            .query("SELECT name FROM sqlite_master WHERE type='table'")
            .use { cursor ->
                while (cursor.moveToNext()) {
                    actualTables.add(cursor.getString(0))
                }
            }

        assertTrue(actualTables.containsAll(expectedTables))
    }

    @Test
    fun `project relations servers tunnels runtimes and Flow observation work end to end`() = runTest {
        val now = 1_700_000_000_000L

        val secretRef = SecretReferenceEntity(
            id = "sec_1",
            name = "GitHub Token",
            secretType = SecretType.GIT_CREDENTIAL,
            keystoreAliasRef = SecretSanitizer.buildKeystoreAlias("sec_1"),
            createdAt = now,
            updatedAt = now,
        )
        assertTrue(dataAccess.backupAndSecurity.registerSecretReference(secretRef) is StorageResult.Success)

        val runtime = RuntimeEntity(
            id = "rt_py_312",
            runtimeType = RuntimeType.PYTHON,
            version = "3.12.4",
            architecture = "arm64-v8a",
            installPath = "/data/user/0/app/files/runtimes/python-3.12.4",
            installSource = "bundle",
            checksumSha256 = "abc123",
            installStatus = RuntimeInstallStatus.VERIFIED,
            installedAt = now,
        )
        assertTrue(dataAccess.runtimes.upsertRuntime(runtime) is StorageResult.Success)

        val project = ProjectEntity(
            id = "proj_1",
            name = "API Service",
            description = "Backend test",
            projectType = "Python",
            originalFolderPath = null,
            workingCopyPath = "/data/user/0/app/files/workspaces/proj_1",
            storageType = ProjectStorageType.INTERNAL,
            status = ProjectStatus.READY,
            createdAt = now,
            updatedAt = now,
        )
        val workspace = WorkspaceEntity(
            id = "ws_1",
            projectId = "proj_1",
            sourceFolderUri = null,
            workingCopyPath = project.workingCopyPath,
            lastSyncedAt = now,
        )
        val git = GitRepositoryEntity(
            id = "git_1",
            projectId = "proj_1",
            repositoryPath = project.workingCopyPath,
            remoteUrl = "https://github.com/slanttech/sample.git",
            activeBranch = "main",
            authType = GitAuthType.HTTPS_TOKEN_REF,
            credentialSecretRefId = "sec_1",
        )

        assertTrue(dataAccess.projects.createProject(project, workspace, git) is StorageResult.Success)
        assertTrue(dataAccess.runtimes.assignRuntimeToProject("proj_1", "rt_py_312", isPrimary = true) is StorageResult.Success)

        val process = ProcessEntity(
            id = "proc_1",
            projectId = "proj_1",
            name = "uvicorn",
            command = "python",
            arguments = listOf("-m", "uvicorn", "main:app"),
            workingDirectory = project.workingCopyPath,
            runtimeId = "rt_py_312",
            runtimeType = RuntimeType.PYTHON,
            status = ProcessLifecycleStatus.RUNNING,
            startedAt = now,
            pid = 4201,
        )
        val logMeta = ProcessLogMetadataEntity(
            id = "log_1",
            processId = "proc_1",
            logFilePath = "/data/user/0/app/cache/logs/proc_1.log",
            sizeBytes = 512L,
            lineCount = 12L,
            createdAt = now,
            updatedAt = now,
        )
        assertTrue(dataAccess.execution.upsertProcess(process, logMeta) is StorageResult.Success)

        val server = ServerInstanceEntity(
            id = "srv_1",
            projectId = "proj_1",
            instanceName = "HTTP Primary",
            localPort = 8080,
            command = "python",
            arguments = listOf("-m", "http.server", "8080"),
            workingDirectory = project.workingCopyPath,
            runtimeId = "rt_py_312",
            runtimeType = RuntimeType.PYTHON,
            nonSecretEnvVars = mapOf("PORT" to "8080", "API_TOKEN" to "should_be_stripped"),
            secretRefIds = listOf("sec_1"),
            status = ServerStatus.LISTENING,
            createdAt = now,
        )
        assertTrue(dataAccess.execution.createServerInstance(server) is StorageResult.Success)

        val tunnel1 = TunnelEntity(
            id = "tun_1",
            serverInstanceId = "srv_1",
            provider = "cloudflare",
            internalPort = 8080,
            publicAddress = "https://one.example.try",
            status = TunnelStatus.CONNECTED,
            lastConnectedAt = now,
            authSecretRefId = "sec_1",
        )
        val tunnel2 = TunnelEntity(
            id = "tun_2",
            serverInstanceId = "srv_1",
            provider = "ssh-reverse",
            internalPort = 8080,
            status = TunnelStatus.DISCONNECTED,
        )
        assertTrue(dataAccess.execution.upsertTunnel(tunnel1) is StorageResult.Success)
        assertTrue(dataAccess.execution.upsertTunnel(tunnel2) is StorageResult.Success)

        assertTrue(
            dataAccess.runtimes.upsertDependencies(
                listOf(
                    DependencyEntity(
                        id = "dep_1",
                        projectId = "proj_1",
                        packageName = "fastapi",
                        versionSpec = "0.115.0",
                        runtimeType = RuntimeType.PYTHON,
                        source = "pypi",
                        installStatus = DependencyInstallStatus.INSTALLED,
                    ),
                ),
            ) is StorageResult.Success,
        )

        val bundle = dataAccess.projects.observeProjectFullBundle("proj_1").first()
        assertNotNull(bundle)
        assertEquals("API Service", bundle!!.project.name)
        assertEquals(1, bundle.runtimes.size)
        assertEquals(1, bundle.processes.size)
        assertEquals(1, bundle.serversWithTunnels.size)
        assertEquals(2, bundle.serversWithTunnels.first().tunnels.size)
        assertFalse(bundle.serversWithTunnels.first().server.nonSecretEnvVars.containsKey("API_TOKEN"))
        assertEquals("8080", bundle.serversWithTunnels.first().server.nonSecretEnvVars["PORT"])
        assertEquals(1, bundle.dependencies.size)
        assertEquals("main", bundle.gitRepository?.activeBranch)
        assertNotNull(bundle.workspace)
    }

    @Test
    fun `hard deleting project preserves backups audit entries and secret references`() = runTest {
        val now = 1_700_000_000_000L
        val secretRef = SecretReferenceEntity(
            id = "sec_keep",
            name = "Backup Key",
            secretType = SecretType.API_TOKEN,
            keystoreAliasRef = "sthub_secret_sec_keep",
            createdAt = now,
            updatedAt = now,
        )
        dataAccess.backupAndSecurity.registerSecretReference(secretRef)

        val project = ProjectEntity(
            id = "proj_del",
            name = "Temp Project",
            projectType = "Node",
            originalFolderPath = null,
            workingCopyPath = "/tmp/ws",
            storageType = ProjectStorageType.INTERNAL,
            createdAt = now,
            updatedAt = now,
        )
        val workspace = WorkspaceEntity(
            id = "ws_del",
            projectId = "proj_del",
            sourceFolderUri = null,
            workingCopyPath = "/tmp/ws",
            lastSyncedAt = now,
        )
        dataAccess.projects.createProject(project, workspace)

        val backup = BackupEntity(
            id = "bkp_1",
            projectId = "proj_del",
            backupPath = "/data/user/0/app/no_backup/bkp_1.zip",
            backupType = BackupType.FULL_ARCHIVE,
            createdAt = now,
            sizeBytes = 2048L,
            checksumSha256 = "deadbeef",
            integrityStatus = IntegrityStatus.VALID,
        )
        dataAccess.backupAndSecurity.recordBackup(backup)

        dataAccess.backupAndSecurity.recordAudit(
            AccessAuditEntity(
                id = "aud_1",
                projectId = "proj_del",
                actorModule = "PROJECT_CORE",
                action = "CREATE",
                targetResource = "proj_del",
                outcome = AuditOutcome.ALLOWED,
                timestamp = now,
            ),
        )

        dataAccess.backupAndSecurity.upsertScheduledTask(
            ScheduledTaskEntity(
                id = "task_1",
                projectId = "proj_del",
                taskType = "AUTO_BACKUP",
                nextRunAt = now + 60_000L,
                intervalMillis = 86_400_000L,
            ),
        )

        assertTrue(dataAccess.projects.hardDeleteProjectSafely("proj_del") is StorageResult.Success)

        assertNull(db.projectDao().getById("proj_del"))
        assertNull(dataAccess.projects.observeWorkspace("proj_del").first())
        assertTrue(dataAccess.backupAndSecurity.observeActiveScheduledTasks().first().isEmpty())

        val backups = dataAccess.backupAndSecurity.observeDetachedBackups().first()
        assertEquals(1, backups.size)
        assertEquals("bkp_1", backups.first().id)
        assertNull(backups.first().projectId)

        val audits = dataAccess.backupAndSecurity.observeRecentAudit().first()
        assertEquals(1, audits.size)
        assertNull(audits.first().projectId)

        val secrets = dataAccess.backupAndSecurity.observeSecretReferences().first()
        assertEquals(1, secrets.size)
        assertEquals("sec_keep", secrets.first().id)
    }

    @Test
    fun `migration from v1 to v2 preserves existing records and validates schema`() = runTest {
        val dbFile = File(context.cacheDir, "migration_test_v1_v2.db")
        if (dbFile.exists()) dbFile.delete()

        val v1Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbFile.absolutePath)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(1) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createVersion1Tables(db)
                            db.execSQL(
                                """
                                INSERT INTO projects (
                                    id, name, description, project_type, original_folder_path,
                                    working_copy_path, storage_type, status, created_at, updated_at,
                                    settings_json, is_archived, is_deleted
                                ) VALUES (
                                    'migrated_proj', 'Legacy App', 'v1 row', 'Web', NULL,
                                    '/workspaces/legacy', 'INTERNAL', 'READY', 1000, 1000,
                                    '{}', 0, 0
                                )
                                """.trimIndent(),
                            )
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        v1Helper.writableDatabase.close()
        v1Helper.close()

        val migratedDb = Room.databaseBuilder(context, StHubDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries()
            .addMigrations(*DatabaseMigrations.ALL)
            .addCallback(StHubDatabase.ForeignKeyCallback)
            .build()

        try {
            val loaded = migratedDb.projectDao().getById("migrated_proj")
            assertNotNull(loaded)
            assertEquals("Legacy App", loaded!!.name)
            assertTrue(migratedDb.verifyDatabaseIntegrity())
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }

    private fun createVersion1Tables(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE `projects` (
                `id` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `description` TEXT NOT NULL,
                `project_type` TEXT NOT NULL,
                `original_folder_path` TEXT,
                `working_copy_path` TEXT NOT NULL,
                `storage_type` TEXT NOT NULL,
                `status` TEXT NOT NULL,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                `settings_json` TEXT NOT NULL,
                `is_archived` INTEGER NOT NULL,
                `is_deleted` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX `index_projects_name` ON `projects` (`name`)")
        db.execSQL("CREATE INDEX `index_projects_is_deleted_is_archived` ON `projects` (`is_deleted`, `is_archived`)")

        db.execSQL(
            """
            CREATE TABLE `runtimes` (
                `id` TEXT NOT NULL,
                `runtime_type` TEXT NOT NULL,
                `version` TEXT NOT NULL,
                `architecture` TEXT NOT NULL,
                `install_path` TEXT NOT NULL,
                `install_source` TEXT NOT NULL,
                `checksum_sha256` TEXT NOT NULL,
                `install_status` TEXT NOT NULL,
                `installed_at` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE UNIQUE INDEX `index_runtimes_runtime_type_version_architecture` ON `runtimes` (`runtime_type`, `version`, `architecture`)",
        )

        db.execSQL(
            """
            CREATE TABLE `secret_references` (
                `id` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `secret_type` TEXT NOT NULL,
                `keystore_alias_ref` TEXT NOT NULL,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE UNIQUE INDEX `index_secret_references_keystore_alias_ref` ON `secret_references` (`keystore_alias_ref`)",
        )

        db.execSQL(
            """
            CREATE TABLE `project_runtime_profiles` (
                `project_id` TEXT NOT NULL,
                `runtime_id` TEXT NOT NULL,
                `is_primary` INTEGER NOT NULL,
                `assigned_at` INTEGER NOT NULL,
                PRIMARY KEY(`project_id`, `runtime_id`),
                FOREIGN KEY(`project_id`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`runtime_id`) REFERENCES `runtimes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX `index_project_runtime_profiles_project_id` ON `project_runtime_profiles` (`project_id`)")
        db.execSQL("CREATE INDEX `index_project_runtime_profiles_runtime_id` ON `project_runtime_profiles` (`runtime_id`)")

        db.execSQL(
            """
            CREATE TABLE `processes` (
                `id` TEXT NOT NULL,
                `project_id` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `command` TEXT NOT NULL,
                `arguments` TEXT NOT NULL,
                `working_directory` TEXT NOT NULL,
                `runtime_id` TEXT,
                `runtime_type` TEXT NOT NULL,
                `status` TEXT NOT NULL,
                `started_at` INTEGER,
                `finished_at` INTEGER,
                `pid` INTEGER,
                `restart_policy` TEXT NOT NULL,
                `restart_attempts` INTEGER NOT NULL,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`project_id`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`runtime_id`) REFERENCES `runtimes`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX `index_processes_project_id` ON `processes` (`project_id`)")
        db.execSQL("CREATE INDEX `index_processes_runtime_id` ON `processes` (`runtime_id`)")
        db.execSQL("CREATE INDEX `index_processes_status` ON `processes` (`status`)")

        db.execSQL(
            """
            CREATE TABLE `server_instances` (
                `id` TEXT NOT NULL,
                `project_id` TEXT NOT NULL,
                `instance_name` TEXT NOT NULL,
                `local_port` INTEGER NOT NULL,
                `command` TEXT NOT NULL,
                `arguments` TEXT NOT NULL,
                `working_directory` TEXT NOT NULL,
                `runtime_id` TEXT,
                `runtime_type` TEXT NOT NULL,
                `non_secret_env_vars` TEXT NOT NULL,
                `secret_ref_ids` TEXT NOT NULL,
                `status` TEXT NOT NULL,
                `auto_start` INTEGER NOT NULL,
                `network_exposure` TEXT NOT NULL,
                `created_at` INTEGER NOT NULL,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`project_id`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`runtime_id`) REFERENCES `runtimes`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX `index_server_instances_project_id` ON `server_instances` (`project_id`)")
        db.execSQL("CREATE INDEX `index_server_instances_runtime_id` ON `server_instances` (`runtime_id`)")
        db.execSQL("CREATE UNIQUE INDEX `index_server_instances_local_port` ON `server_instances` (`local_port`)")

        db.execSQL(
            """
            CREATE TABLE `tunnels` (
                `id` TEXT NOT NULL,
                `server_instance_id` TEXT NOT NULL,
                `provider` TEXT NOT NULL,
                `internal_port` INTEGER NOT NULL,
                `public_address` TEXT,
                `status` TEXT NOT NULL,
                `auto_reconnect` INTEGER NOT NULL,
                `reconnect_delay_seconds` INTEGER NOT NULL,
                `last_connected_at` INTEGER,
                `auth_secret_ref_id` TEXT,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`server_instance_id`) REFERENCES `server_instances`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`auth_secret_ref_id`) REFERENCES `secret_references`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX `index_tunnels_server_instance_id` ON `tunnels` (`server_instance_id`)")
        db.execSQL("CREATE INDEX `index_tunnels_auth_secret_ref_id` ON `tunnels` (`auth_secret_ref_id`)")

        db.execSQL(
            """
            CREATE TABLE `git_repositories` (
                `id` TEXT NOT NULL,
                `project_id` TEXT NOT NULL,
                `repository_path` TEXT NOT NULL,
                `remote_url` TEXT,
                `active_branch` TEXT NOT NULL,
                `auth_type` TEXT NOT NULL,
                `credential_secret_ref_id` TEXT,
                `last_synced_at` INTEGER,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`project_id`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`credential_secret_ref_id`) REFERENCES `secret_references`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX `index_git_repositories_project_id` ON `git_repositories` (`project_id`)")
        db.execSQL("CREATE INDEX `index_git_repositories_credential_secret_ref_id` ON `git_repositories` (`credential_secret_ref_id`)")

        db.execSQL(
            """
            CREATE TABLE `dependencies` (
                `id` TEXT NOT NULL,
                `project_id` TEXT NOT NULL,
                `package_name` TEXT NOT NULL,
                `version_spec` TEXT NOT NULL,
                `runtime_type` TEXT NOT NULL,
                `source` TEXT NOT NULL,
                `install_status` TEXT NOT NULL,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`project_id`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX `index_dependencies_project_id` ON `dependencies` (`project_id`)")
        db.execSQL(
            "CREATE UNIQUE INDEX `index_dependencies_project_id_package_name_runtime_type` ON `dependencies` (`project_id`, `package_name`, `runtime_type`)",
        )

        db.execSQL(
            """
            CREATE TABLE `backups` (
                `id` TEXT NOT NULL,
                `project_id` TEXT,
                `backup_path` TEXT NOT NULL,
                `backup_type` TEXT NOT NULL,
                `created_at` INTEGER NOT NULL,
                `size_bytes` INTEGER NOT NULL,
                `checksum_sha256` TEXT NOT NULL,
                `integrity_status` TEXT NOT NULL,
                `description` TEXT NOT NULL,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`project_id`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX `index_backups_project_id` ON `backups` (`project_id`)")
        db.execSQL("CREATE INDEX `index_backups_created_at` ON `backups` (`created_at`)")

        db.execSQL(
            """
            CREATE TABLE `scheduled_tasks` (
                `id` TEXT NOT NULL,
                `project_id` TEXT,
                `task_type` TEXT NOT NULL,
                `parameters_json` TEXT NOT NULL,
                `next_run_at` INTEGER NOT NULL,
                `interval_millis` INTEGER,
                `is_active` INTEGER NOT NULL,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`project_id`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX `index_scheduled_tasks_project_id` ON `scheduled_tasks` (`project_id`)")
        db.execSQL("CREATE INDEX `index_scheduled_tasks_is_active_next_run_at` ON `scheduled_tasks` (`is_active`, `next_run_at`)")

        db.execSQL(
            """
            CREATE TABLE `workspaces` (
                `id` TEXT NOT NULL,
                `project_id` TEXT NOT NULL,
                `source_folder_uri` TEXT,
                `working_copy_path` TEXT NOT NULL,
                `last_synced_at` INTEGER,
                `sync_state` TEXT NOT NULL,
                `conflict_summary` TEXT,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`project_id`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX `index_workspaces_project_id` ON `workspaces` (`project_id`)")
    }
}
