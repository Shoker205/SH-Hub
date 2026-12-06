package com.example.platform.android

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.core.architecture.ComponentLifecycleState
import com.example.core.architecture.EngineResult
import com.example.core.architecture.ModuleId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Read-only Android Platform Layer implementation providing genuine device ABI, SDK,
 * and sandboxed directory paths without relying on Termux or external storage permissions.
 */
class AndroidPlatformProvider(
    context: Context,
) : AndroidPlatformContract {

    private val appContext: Context = context.applicationContext

    override val id: ModuleId = ModuleId.ANDROID_PLATFORM

    private val _lifecycleState = MutableStateFlow(ComponentLifecycleState.READY)
    override val lifecycleState: StateFlow<ComponentLifecycleState> = _lifecycleState.asStateFlow()

    override suspend fun initialize(): EngineResult<Unit> {
        _lifecycleState.value = ComponentLifecycleState.READY
        return EngineResult.Success(Unit)
    }

    override suspend fun shutdown() {
        _lifecycleState.value = ComponentLifecycleState.STOPPED
    }

    override fun getEnvironmentSnapshot(): DeviceEnvironmentSnapshot {
        val abis = Build.SUPPORTED_ABIS.toList()
        val primary = abis.firstOrNull() ?: "unknown"
        return DeviceEnvironmentSnapshot(
            deviceModel = Build.MODEL.orEmpty(),
            manufacturer = Build.MANUFACTURER.orEmpty(),
            sdkInt = Build.VERSION.SDK_INT,
            releaseVersion = Build.VERSION.RELEASE.orEmpty(),
            abiInfo = AbiInfo(
                primaryAbi = primary,
                supportedAbis = abis,
                isArm64Primary = primary == "arm64-v8a",
            ),
            storagePaths = getStoragePaths(),
        )
    }

    override fun getStoragePaths(): AppStoragePaths {
        val workspaceDir = File(appContext.filesDir, "workspaces")
        val runtimeDir = File(appContext.filesDir, "runtimes")
        val backupDir = File(appContext.noBackupFilesDir, "backups")
        return AppStoragePaths(
            workspaceRootPath = workspaceDir.absolutePath,
            runtimeRootPath = runtimeDir.absolutePath,
            cacheRootPath = appContext.cacheDir.absolutePath,
            backupRootPath = backupDir.absolutePath,
        )
    }

    override fun isPermissionGranted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(appContext, permission) ==
            PackageManager.PERMISSION_GRANTED
}
