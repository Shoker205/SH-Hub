package com.example.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.local.converter.StHubTypeConverters
import com.example.data.local.dao.BackupDao
import com.example.data.local.dao.DependencyDao
import com.example.data.local.dao.GitRepositoryDao
import com.example.data.local.dao.GovernanceDao
import com.example.data.local.dao.ProcessDao
import com.example.data.local.dao.ProjectDao
import com.example.data.local.dao.RuntimeDao
import com.example.data.local.dao.ScheduledTaskDao
import com.example.data.local.dao.SecretReferenceDao
import com.example.data.local.dao.ServerDao
import com.example.data.local.dao.TunnelDao
import com.example.data.local.dao.WorkspaceDao
import com.example.data.local.entity.AccessAuditEntity
import com.example.data.local.entity.BackupEntity
import com.example.data.local.entity.DependencyEntity
import com.example.data.local.entity.DeviceCapabilityEntity
import com.example.data.local.entity.GitRepositoryEntity
import com.example.data.local.entity.PortAllocationEntity
import com.example.data.local.entity.ProcessEntity
import com.example.data.local.entity.ProcessLogMetadataEntity
import com.example.data.local.entity.ProjectEntity
import com.example.data.local.entity.ProjectPermissionEntity
import com.example.data.local.entity.ProjectRuntimeCrossRef
import com.example.data.local.entity.RuntimeEntity
import com.example.data.local.entity.RuntimeEnvironmentEntity
import com.example.data.local.entity.ScheduledTaskEntity
import com.example.data.local.entity.SecretReferenceEntity
import com.example.data.local.entity.ServerInstanceEntity
import com.example.data.local.entity.SyncConflictEntity
import com.example.data.local.entity.TunnelEntity
import com.example.data.local.entity.WorkspaceEntity

@Database(
    entities = [
        ProjectEntity::class,
        RuntimeEntity::class,
        ProjectRuntimeCrossRef::class,
        ProcessEntity::class,
        ServerInstanceEntity::class,
        TunnelEntity::class,
        GitRepositoryEntity::class,
        DependencyEntity::class,
        BackupEntity::class,
        ScheduledTaskEntity::class,
        WorkspaceEntity::class,
        SecretReferenceEntity::class,
        ProcessLogMetadataEntity::class,
        DeviceCapabilityEntity::class,
        ProjectPermissionEntity::class,
        AccessAuditEntity::class,
        RuntimeEnvironmentEntity::class,
        PortAllocationEntity::class,
        SyncConflictEntity::class,
    ],
    version = StHubDatabase.DATABASE_VERSION,
    exportSchema = false,
)
@TypeConverters(StHubTypeConverters::class)
abstract class StHubDatabase : RoomDatabase() {

    abstract fun projectDao(): ProjectDao
    abstract fun runtimeDao(): RuntimeDao
    abstract fun processDao(): ProcessDao
    abstract fun serverDao(): ServerDao
    abstract fun tunnelDao(): TunnelDao
    abstract fun gitRepositoryDao(): GitRepositoryDao
    abstract fun dependencyDao(): DependencyDao
    abstract fun backupDao(): BackupDao
    abstract fun scheduledTaskDao(): ScheduledTaskDao
    abstract fun workspaceDao(): WorkspaceDao
    abstract fun secretReferenceDao(): SecretReferenceDao
    abstract fun governanceDao(): GovernanceDao

    fun verifyDatabaseIntegrity(): Boolean {
        val db = openHelper.readableDatabase
        val integrityOk = db.query("PRAGMA integrity_check").use { cursor ->
            cursor.moveToFirst() && cursor.getString(0).equals("ok", ignoreCase = true)
        }
        val fkViolations = db.query("PRAGMA foreign_key_check").use { cursor ->
            cursor.count
        }
        return integrityOk && fkViolations == 0
    }

    companion object {
        const val DATABASE_NAME = "st_hub.db"
        const val DATABASE_VERSION = 2

        fun create(context: Context): StHubDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                StHubDatabase::class.java,
                DATABASE_NAME,
            )
                .addMigrations(*DatabaseMigrations.ALL)
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .addCallback(ForeignKeyCallback)
                .build()

        internal val ForeignKeyCallback = object : Callback() {
            override fun onOpen(db: SupportSQLiteDatabase) {
                super.onOpen(db)
                db.execSQL("PRAGMA foreign_keys = ON")
            }
        }
    }
}
