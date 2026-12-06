package com.example.data.repository

import android.content.Context
import com.example.data.local.db.StHubDatabase
import com.example.data.security.AndroidKeystoreVaultInspector
import com.example.data.security.SecretVaultContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Single unified entry point to ST Hub's persistence and Keystore reference layer.
 * UI and ViewModels interact exclusively with repositories here — never with raw DAOs.
 */
class StHubDataAccess(
    val database: StHubDatabase,
    val secretVault: SecretVaultContract = AndroidKeystoreVaultInspector(),
) {
    val projects = ProjectRepository(
        database = database,
        projectDao = database.projectDao(),
        workspaceDao = database.workspaceDao(),
        gitRepositoryDao = database.gitRepositoryDao(),
        processDao = database.processDao(),
        serverDao = database.serverDao(),
    )

    val runtimes = RuntimeRepository(
        database = database,
        runtimeDao = database.runtimeDao(),
        dependencyDao = database.dependencyDao(),
    )

    val execution = ExecutionRepository(
        database = database,
        processDao = database.processDao(),
        serverDao = database.serverDao(),
        tunnelDao = database.tunnelDao(),
    )

    val backupAndSecurity = BackupAndSecurityRepository(
        backupDao = database.backupDao(),
        scheduledTaskDao = database.scheduledTaskDao(),
        secretReferenceDao = database.secretReferenceDao(),
        governanceDao = database.governanceDao(),
    )

    suspend fun verifyIntegrity(): StorageResult<Boolean> = withContext(Dispatchers.IO) {
        safeStorageCall { database.verifyDatabaseIntegrity() }
    }

    companion object {
        fun createDefault(context: Context): StHubDataAccess =
            StHubDataAccess(database = StHubDatabase.create(context))
    }
}
