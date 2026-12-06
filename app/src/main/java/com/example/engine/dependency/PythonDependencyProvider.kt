package com.example.engine.dependency

import com.example.core.filesystem.FileSystemManager
import com.example.data.local.model.DependencyInstallStatus
import com.example.engine.runtime.InstalledRuntimeRecord
import com.example.engine.runtime.RuntimeEnvironmentManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale

/**
 * Provides isolated Python virtual environment management and pip operations
 * per project via Runtime Manager and Process Engine.
 */
class PythonDependencyProvider(
    private val fileSystem: FileSystemManager,
    private val environmentManager: RuntimeEnvironmentManager,
) {
    fun getVenvDir(projectDir: File): File = File(projectDir, ".venv")

    fun getPythonExecutable(projectDir: File, runtime: InstalledRuntimeRecord): File {
        val venvPython = File(getVenvDir(projectDir), "bin/python")
        if (venvPython.exists() && venvPython.canExecute()) return venvPython
        val windowsVenvPython = File(getVenvDir(projectDir), "Scripts/python.exe")
        if (windowsVenvPython.exists()) return windowsVenvPython
        return File(runtime.executableFullPath ?: "python3")
    }

    fun getPipExecutable(projectDir: File): File {
        val venvPip = File(getVenvDir(projectDir), "bin/pip")
        if (venvPip.exists()) return venvPip
        val windowsPip = File(getVenvDir(projectDir), "Scripts/pip.exe")
        if (windowsPip.exists()) return windowsPip
        return File(getVenvDir(projectDir), "bin/pip3")
    }

    suspend fun ensureVirtualEnv(
        projectDir: File,
        runtime: InstalledRuntimeRecord,
    ): DependencyOperationResult = withContext(Dispatchers.IO) {
        val venvDir = getVenvDir(projectDir)
        val pythonExe = runtime.executableFullPath ?: "python3"
        if (File(venvDir, "bin/python").exists() || File(venvDir, "Scripts/python.exe").exists()) {
            return@withContext DependencyOperationResult(true, "Виртуальное окружение уже существует")
        }
        val cmd = listOf(pythonExe, "-m", "venv", ".venv")
        executeProcess(cmd, projectDir, runtime)
    }

    suspend fun listInstalledPackages(
        projectDir: File,
        projectId: String,
        runtime: InstalledRuntimeRecord,
    ): List<DependencyItem> = withContext(Dispatchers.IO) {
        val pipExe = getPipExecutable(projectDir)
        val pythonExe = getPythonExecutable(projectDir, runtime)
        val cmd = if (pipExe.exists()) {
            listOf(pipExe.absolutePath, "list", "--format=freeze")
        } else {
            listOf(pythonExe.absolutePath, "-m", "pip", "list", "--format=freeze")
        }
        val outcome = executeProcess(cmd, projectDir, runtime)
        if (!outcome.success) return@withContext emptyList()

        val items = mutableListOf<DependencyItem>()
        outcome.stdout.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isNotBlank() && !trimmed.startsWith("#")) {
                val parts = trimmed.split("==", "===", "@")
                val pkgName = parts.firstOrNull()?.trim().orEmpty()
                val pkgVersion = parts.getOrNull(1)?.trim() ?: "unknown"
                if (pkgName.isNotBlank() && pkgName != "pip" && pkgName != "setuptools") {
                    items.add(
                        DependencyItem(
                            id = "py_${projectId}_${pkgName.lowercase(Locale.US)}",
                            projectId = projectId,
                            packageName = pkgName,
                            installedVersion = pkgVersion,
                            ecosystem = DependencyEcosystem.PYTHON,
                            status = DependencyInstallStatus.INSTALLED,
                        ),
                    )
                }
            }
        }
        items
    }

    suspend fun installPackage(
        projectDir: File,
        packageName: String,
        runtime: InstalledRuntimeRecord,
    ): DependencyOperationResult = withContext(Dispatchers.IO) {
        ensureVirtualEnv(projectDir, runtime)
        val pipExe = getPipExecutable(projectDir)
        val pythonExe = getPythonExecutable(projectDir, runtime)
        val cmd = if (pipExe.exists()) {
            listOf(pipExe.absolutePath, "install", packageName)
        } else {
            listOf(pythonExe.absolutePath, "-m", "pip", "install", packageName)
        }
        executeProcess(cmd, projectDir, runtime, timeoutMs = 60_000L)
    }

    suspend fun installFromRequirements(
        projectDir: File,
        reqFile: File,
        runtime: InstalledRuntimeRecord,
    ): DependencyOperationResult = withContext(Dispatchers.IO) {
        ensureVirtualEnv(projectDir, runtime)
        val pipExe = getPipExecutable(projectDir)
        val pythonExe = getPythonExecutable(projectDir, runtime)
        val cmd = if (pipExe.exists()) {
            listOf(pipExe.absolutePath, "install", "-r", reqFile.name)
        } else {
            listOf(pythonExe.absolutePath, "-m", "pip", "install", "-r", reqFile.name)
        }
        executeProcess(cmd, projectDir, runtime, timeoutMs = 90_000L)
    }

    suspend fun uninstallPackage(
        projectDir: File,
        packageName: String,
        runtime: InstalledRuntimeRecord,
    ): DependencyOperationResult = withContext(Dispatchers.IO) {
        val pipExe = getPipExecutable(projectDir)
        val pythonExe = getPythonExecutable(projectDir, runtime)
        val cmd = if (pipExe.exists()) {
            listOf(pipExe.absolutePath, "uninstall", "-y", packageName)
        } else {
            listOf(pythonExe.absolutePath, "-m", "pip", "uninstall", "-y", packageName)
        }
        executeProcess(cmd, projectDir, runtime)
    }

    suspend fun deleteVirtualEnv(projectDir: File): Boolean = withContext(Dispatchers.IO) {
        val venvDir = getVenvDir(projectDir)
        if (venvDir.exists()) venvDir.deleteRecursively() else true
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
                    message = if (code == 0) "Успешно" else "Процесс завершился с кодом $code",
                    stdout = stdout,
                    stderr = stderr,
                    exitCode = code,
                )
            }.getOrElse { t ->
                DependencyOperationResult(
                    success = false,
                    message = t.message ?: "Ошибка выполнения команды",
                    stderr = t.toString(),
                )
            }
        } ?: DependencyOperationResult(
            success = false,
            message = "Превышен таймаут выполнения (${timeoutMs} мс)",
        )
    }
}
