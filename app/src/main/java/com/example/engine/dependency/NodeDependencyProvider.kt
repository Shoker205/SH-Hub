package com.example.engine.dependency

import com.example.core.filesystem.FileSystemManager
import com.example.data.local.model.DependencyInstallStatus
import com.example.engine.runtime.InstalledRuntimeRecord
import com.example.engine.runtime.RuntimeEnvironmentManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * Provides isolated Node.js package management per project via npm and node_modules.
 */
class NodeDependencyProvider(
    private val fileSystem: FileSystemManager,
    private val environmentManager: RuntimeEnvironmentManager,
) {
    fun getNodeModulesDir(projectDir: File): File = File(projectDir, "node_modules")

    fun getNpmExecutable(runtime: InstalledRuntimeRecord): String {
        val installDir = File(runtime.entity.installPath)
        val npmBin = File(installDir, "bin/npm")
        if (npmBin.exists()) return npmBin.absolutePath
        val usrNpm = File(installDir, "usr/bin/npm")
        if (usrNpm.exists()) return usrNpm.absolutePath
        return "npm"
    }

    suspend fun listInstalledPackages(
        projectDir: File,
        projectId: String,
        runtime: InstalledRuntimeRecord,
    ): List<DependencyItem> = withContext(Dispatchers.IO) {
        val pkgJsonFile = File(projectDir, "package.json")
        if (!pkgJsonFile.exists()) return@withContext emptyList()

        val parsed = runCatching { JSONObject(pkgJsonFile.readText()) }.getOrNull() ?: return@withContext emptyList()
        val deps = parsed.optJSONObject("dependencies")
        val devDeps = parsed.optJSONObject("devDependencies")

        val items = mutableListOf<DependencyItem>()
        fun collectFromObj(obj: JSONObject?, isDev: Boolean) {
            if (obj == null) return
            val keys = obj.keys()
            while (keys.hasNext()) {
                val name = keys.next()
                val spec = obj.optString(name, "latest")
                val installedVer = resolveInstalledNodeVersion(projectDir, name) ?: spec
                items.add(
                    DependencyItem(
                        id = "node_${projectId}_${name.lowercase(Locale.US)}",
                        projectId = projectId,
                        packageName = name,
                        installedVersion = installedVer,
                        latestVersion = spec,
                        ecosystem = DependencyEcosystem.NODE,
                        status = DependencyInstallStatus.INSTALLED,
                        sourceFile = "package.json",
                    ),
                )
            }
        }
        collectFromObj(deps, false)
        collectFromObj(devDeps, true)
        items
    }

    suspend fun installAll(
        projectDir: File,
        runtime: InstalledRuntimeRecord,
    ): DependencyOperationResult = withContext(Dispatchers.IO) {
        val npmExe = getNpmExecutable(runtime)
        val cmd = listOf(npmExe, "install")
        executeProcess(cmd, projectDir, runtime, timeoutMs = 90_000L)
    }

    suspend fun installPackage(
        projectDir: File,
        packageName: String,
        runtime: InstalledRuntimeRecord,
    ): DependencyOperationResult = withContext(Dispatchers.IO) {
        val npmExe = getNpmExecutable(runtime)
        val cmd = listOf(npmExe, "install", packageName)
        executeProcess(cmd, projectDir, runtime, timeoutMs = 60_000L)
    }

    suspend fun uninstallPackage(
        projectDir: File,
        packageName: String,
        runtime: InstalledRuntimeRecord,
    ): DependencyOperationResult = withContext(Dispatchers.IO) {
        val npmExe = getNpmExecutable(runtime)
        val cmd = listOf(npmExe, "uninstall", packageName)
        executeProcess(cmd, projectDir, runtime)
    }

    suspend fun cleanCache(
        projectDir: File,
        runtime: InstalledRuntimeRecord,
    ): DependencyOperationResult = withContext(Dispatchers.IO) {
        val npmExe = getNpmExecutable(runtime)
        val cmd = listOf(npmExe, "cache", "clean", "--force")
        executeProcess(cmd, projectDir, runtime)
    }

    suspend fun deleteNodeModules(projectDir: File): Boolean = withContext(Dispatchers.IO) {
        val modulesDir = getNodeModulesDir(projectDir)
        if (modulesDir.exists()) modulesDir.deleteRecursively() else true
    }

    private fun resolveInstalledNodeVersion(projectDir: File, packageName: String): String? {
        val pkgJson = File(File(projectDir, "node_modules/$packageName"), "package.json")
        if (!pkgJson.exists()) return null
        return runCatching {
            JSONObject(pkgJson.readText()).optString("version").takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private suspend fun executeProcess(
        command: List<String>,
        workingDir: File,
        runtime: InstalledRuntimeRecord,
        timeoutMs: Long = 45_000L,
    ): DependencyOperationResult = withContext(Dispatchers.IO) {
        val env = environmentManager.buildEnvironmentMap(
            runtimeId = runtime.id,
            runtimeType = runtime.entity.runtimeType,
            installDir = File(runtime.entity.installPath),
            manifest = runtime.manifest,
        )
        withTimeoutOrNull(timeoutMs) {
            runCatching {
                val pb = ProcessBuilder(command).directory(workingDir)
                pb.environment().clear()
                pb.environment().putAll(env)
                val proc = pb.start()
                val stdout = proc.inputStream.bufferedReader().use { it.readText() }
                val stderr = proc.errorStream.bufferedReader().use { it.readText() }
                val code = proc.waitFor()
                DependencyOperationResult(
                    success = code == 0,
                    message = if (code == 0) "Успешно" else "npm завершился с кодом $code",
                    stdout = stdout,
                    stderr = stderr,
                    exitCode = code,
                )
            }.getOrElse { t ->
                DependencyOperationResult(
                    success = false,
                    message = t.message ?: "Ошибка выполнения npm",
                    stderr = t.toString(),
                )
            }
        } ?: DependencyOperationResult(
            success = false,
            message = "Превышен таймаут выполнения (${timeoutMs} ms)",
        )
    }
}
