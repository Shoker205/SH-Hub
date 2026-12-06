package com.example.platform.android

import com.example.core.architecture.StHubComponent

data class AbiInfo(
    val primaryAbi: String,
    val supportedAbis: List<String>,
    val isArm64Primary: Boolean,
)

data class AppStoragePaths(
    val workspaceRootPath: String,
    val runtimeRootPath: String,
    val cacheRootPath: String,
    val backupRootPath: String,
)

data class DeviceEnvironmentSnapshot(
    val deviceModel: String,
    val manufacturer: String,
    val sdkInt: Int,
    val releaseVersion: String,
    val abiInfo: AbiInfo,
    val storagePaths: AppStoragePaths,
)

/**
 * Isolates Android OS Context, ABI inspection, app-private directories, and service bridges.
 */
interface AndroidPlatformContract : StHubComponent {
    fun getEnvironmentSnapshot(): DeviceEnvironmentSnapshot
    fun getStoragePaths(): AppStoragePaths
    fun isPermissionGranted(permission: String): Boolean
}
