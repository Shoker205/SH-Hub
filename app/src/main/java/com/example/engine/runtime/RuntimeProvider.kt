package com.example.engine.runtime

import com.example.data.local.model.RuntimeType
import com.example.platform.android.DeviceEnvironmentSnapshot
import java.io.File

/**
 * Extensible provider contract for a Runtime family (Python, Node.js, Web, Shell, or future toolchains).
 * New runtime providers can be registered without rewriting RuntimeManager.
 */
interface RuntimeProvider : RuntimeProviderExtension {
    val runtimeType: RuntimeType
    val displayName: String

    override val runtimeFamily: String
        get() = runtimeType.name

    fun catalogPackages(deviceSnapshot: DeviceEnvironmentSnapshot): List<RuntimePackage>

    suspend fun refreshRemoteCatalog(deviceSnapshot: DeviceEnvironmentSnapshot): List<RuntimePackage> =
        catalogPackages(deviceSnapshot)

    fun buildEnvironment(installDir: File, manifest: RuntimeDiskManifest?): Map<String, String> = emptyMap()

    fun buildValidationCommands(executablePath: String?, installDir: File): List<List<String>> = emptyList()

    fun parseDetectedVersion(stdout: String, stderr: String): String? = null

    fun buildProjectLaunchCommand(
        executablePath: String?,
        entryCommand: String?,
        args: List<String>,
        projectDir: File,
    ): List<String>

    fun detectProjectRequirement(projectDir: File): ProjectRuntimeRequirement? = null
}
