package com.example.engine.runtime

import com.example.data.local.model.RuntimeInstallStatus
import com.example.data.local.model.RuntimeType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Validates runtimes using genuine filesystem checks, ELF/ABI/Bionic inspection,
 * and real isolated process / local HTTP execution without fake success states.
 */
class RuntimeValidator(
    private val compatibilityChecker: RuntimeCompatibilityChecker,
    private val environmentManager: RuntimeEnvironmentManager,
    private val providerLookup: (RuntimeType) -> RuntimeProvider?,
) {
    suspend fun validate(
        runtimeId: String,
        runtimeType: RuntimeType,
        architecture: String,
        sourceKind: RuntimeSourceKind,
        installDir: File,
        executableRelativePath: String,
        manifest: RuntimeDiskManifest? = null,
    ): RuntimeValidationReport = withContext(Dispatchers.IO) {
        if (runtimeType == RuntimeType.WEB) {
            return@withContext validateWebRuntime(runtimeId, architecture)
        }

        val exeFile = resolveExecutableFile(installDir, executableRelativePath)
        val exists = exeFile != null && exeFile.exists() && exeFile.isFile
        val readable = exeFile != null && exeFile.canRead()
        if (exeFile != null && exists && !exeFile.canExecute() && sourceKind != RuntimeSourceKind.SYSTEM) {
            runCatching { exeFile.setExecutable(true, true) }
        }
        val executableBit = exeFile != null && exeFile.canExecute()

        val compat = compatibilityChecker.inspectInstalledExecutable(
            runtimeType = runtimeType,
            architecture = architecture,
            sourceKind = sourceKind,
            executableFile = exeFile,
            installDir = installDir,
        )

        if (!exists || !readable) {
            return@withContext RuntimeValidationReport(
                runtimeId = runtimeId,
                status = RuntimeInstallStatus.CORRUPTED,
                executableExists = exists,
                executableReadable = readable,
                executableFlagSet = executableBit,
                compatibility = compat,
                summary = "Исполняемый файл отсутствует или недоступен для чтения ($executableRelativePath)",
            )
        }

        if (!compat.isCompatible) {
            return@withContext RuntimeValidationReport(
                runtimeId = runtimeId,
                status = RuntimeInstallStatus.FAILED,
                executableExists = true,
                executableReadable = readable,
                executableFlagSet = executableBit,
                compatibility = compat,
                summary = compat.blockingReasons.joinToString("; "),
            )
        }

        val provider = providerLookup(runtimeType)
        val commands = provider?.buildValidationCommands(exeFile.absolutePath, installDir).orEmpty()
        if (commands.isEmpty()) {
            return@withContext RuntimeValidationReport(
                runtimeId = runtimeId,
                status = RuntimeInstallStatus.INSTALLED,
                executableExists = true,
                executableReadable = readable,
                executableFlagSet = executableBit,
                compatibility = compat,
                summary = "Проверка запуска не определена провайдером",
            )
        }

        val envMap = environmentManager.buildEnvironmentMap(
            runtimeId = runtimeId,
            runtimeType = runtimeType,
            installDir = installDir,
            manifest = manifest,
        )
        val probedCommands = if (runtimeType == RuntimeType.SHELL) {
            probeSystemCommands(exeFile.absolutePath, envMap)
        } else {
            emptyList()
        }

        val commandToRun = commands.last()
        val execOutcome = executeCommandWithTimeout(
            command = commandToRun,
            workingDir = if (installDir.exists()) installDir else File("/"),
            environment = envMap,
            timeoutMs = VALIDATION_TIMEOUT_MS,
        )

        val detectedVersion = provider?.parseDetectedVersion(execOutcome.stdout, execOutcome.stderr)
        val expectedMarker = when (runtimeType) {
            RuntimeType.PYTHON -> "STHUB_PY_OK"
            RuntimeType.NODE -> "STHUB_NODE_OK"
            RuntimeType.SHELL -> "STHUB_SHELL_OK"
            RuntimeType.WEB -> ""
        }

        val markerOk = expectedMarker.isEmpty() || execOutcome.stdout.contains(expectedMarker)
        val isSuccess = execOutcome.error == null && execOutcome.exitCode == 0 && markerOk

        val status = when {
            isSuccess -> RuntimeInstallStatus.VERIFIED
            execOutcome.isNoExecError -> RuntimeInstallStatus.FAILED
            else -> RuntimeInstallStatus.FAILED
        }

        val summary = when {
            isSuccess && runtimeType == RuntimeType.SHELL ->
                "Shell /system/bin/sh проверен (ограниченная среда Android/Toybox, доступно базовых команд: ${probedCommands.size})"
            isSuccess ->
                "Проверка выполнена успешно${detectedVersion?.let { ": v$it" }.orEmpty()}"
            execOutcome.isNoExecError ->
                "Запуск заблокирован ОС Android (SELinux app_data_file noexec / EACCES). ELF: ${compat.elfSummary ?: "OK"}. ${execOutcome.error}"
            else ->
                execOutcome.error ?: "Команда завершилась с кодом ${execOutcome.exitCode}: ${execOutcome.stderr.take(240)}"
        }

        RuntimeValidationReport(
            runtimeId = runtimeId,
            status = status,
            executableExists = true,
            executableReadable = readable,
            executableFlagSet = executableBit,
            compatibility = compat,
            commandExecuted = commandToRun,
            exitCode = execOutcome.exitCode,
            stdoutPreview = execOutcome.stdout.take(1500),
            stderrPreview = execOutcome.stderr.take(1500),
            detectedVersion = detectedVersion,
            availableSystemCommands = probedCommands,
            summary = summary,
        )
    }

    private suspend fun validateWebRuntime(
        runtimeId: String,
        architecture: String,
    ): RuntimeValidationReport {
        val compat = compatibilityChecker.inspectInstalledExecutable(
            runtimeType = RuntimeType.WEB,
            architecture = architecture,
            sourceKind = RuntimeSourceKind.BUILT_IN,
            executableFile = null,
            installDir = File("."),
        )
        val probeDir = File.createTempFile("sthub_web_probe", "").apply {
            delete()
            mkdirs()
        }
        val probeServer = WebStaticPreviewServer()
        return try {
            File(probeDir, "index.html").writeText("<!doctype html><html><body>STHUB_WEB_OK</body></html>")
            val started = probeServer.start(probeDir, preferredPort = 0).getOrThrow()
            val url = "${started.baseUrl}index.html"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 3_000
                readTimeout = 3_000
            }
            val code = conn.responseCode
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            val ok = code == 200 && body.contains("STHUB_WEB_OK")
            RuntimeValidationReport(
                runtimeId = runtimeId,
                status = if (ok) RuntimeInstallStatus.VERIFIED else RuntimeInstallStatus.FAILED,
                executableExists = true,
                executableReadable = true,
                executableFlagSet = true,
                compatibility = compat,
                commandExecuted = listOf("GET", url),
                exitCode = code,
                stdoutPreview = body.take(300),
                detectedVersion = WebRuntimeProvider.BUILTIN_WEB_VERSION,
                summary = if (ok) {
                    "Локальный HTTP-сервер (127.0.0.1:${started.port}) и WebView-предпросмотр готовы"
                } else {
                    "HTTP-проверка вернула код $code"
                },
            )
        } catch (t: Throwable) {
            RuntimeValidationReport(
                runtimeId = runtimeId,
                status = RuntimeInstallStatus.FAILED,
                executableExists = true,
                executableReadable = true,
                executableFlagSet = true,
                compatibility = compat,
                stderrPreview = t.message ?: "Web probe failed",
                summary = "Ошибка проверки встроенного HTTP-сервера: ${t.message}",
            )
        } finally {
            probeServer.stop()
            probeDir.deleteRecursively()
        }
    }

    private fun resolveExecutableFile(installDir: File, executableRelativePath: String): File? {
        if (executableRelativePath.isBlank()) return null
        val direct = File(executableRelativePath)
        if (direct.isAbsolute) return direct
        val inRoot = File(installDir, executableRelativePath)
        if (inRoot.exists()) return inRoot
        val inUsr = File(installDir, "usr/$executableRelativePath")
        if (inUsr.exists()) return inUsr
        return inRoot
    }

    private suspend fun probeSystemCommands(
        shellExe: String,
        envMap: Map<String, String>,
    ): List<String> {
        val available = mutableListOf<String>()
        val pathDirs = envMap["PATH"]?.split(':')?.map(::File).orEmpty()
        for (cmd in ShellRuntimeProvider.PROBED_SYSTEM_COMMANDS) {
            val onPath = pathDirs.any { dir ->
                val f = File(dir, cmd)
                f.exists() && f.canExecute()
            }
            if (onPath) {
                available += cmd
            }
        }
        if (available.isEmpty()) {
            val probe = executeCommandWithTimeout(
                command = listOf(shellExe, "-c", "for c in sh ls cat echo pwd mkdir rm cp mv grep sed find; do command -v \"\$c\" >/dev/null 2>&1 && echo \"\$c\"; done"),
                workingDir = File("/"),
                environment = envMap,
                timeoutMs = 3_000L,
            )
            if (probe.exitCode == 0) {
                available += probe.stdout.lines().map { it.trim() }.filter { it.isNotEmpty() }
            }
        }
        return available.distinct()
    }

    private suspend fun executeCommandWithTimeout(
        command: List<String>,
        workingDir: File,
        environment: Map<String, String>,
        timeoutMs: Long,
    ): ExecOutcome {
        return withTimeoutOrNull(timeoutMs) {
            runCatching {
                val pb = ProcessBuilder(command)
                if (workingDir.exists() && workingDir.isDirectory) {
                    pb.directory(workingDir)
                }
                val procEnv = pb.environment()
                procEnv.clear()
                procEnv.putAll(environment)

                val process = pb.start()
                val stdout = process.inputStream.bufferedReader().use { it.readText() }
                val stderr = process.errorStream.bufferedReader().use { it.readText() }
                val code = process.waitFor()
                ExecOutcome(exitCode = code, stdout = stdout, stderr = stderr)
            }.getOrElse { t ->
                val msg = t.message.orEmpty()
                val noExec = msg.contains("Permission denied", ignoreCase = true) ||
                    msg.contains("error=13", ignoreCase = true) ||
                    msg.contains("EACCES", ignoreCase = true)
                ExecOutcome(
                    exitCode = null,
                    stdout = "",
                    stderr = msg,
                    error = msg,
                    isNoExecError = noExec,
                )
            }
        } ?: ExecOutcome(
            exitCode = null,
            stdout = "",
            stderr = "Превышен таймаут выполнения (${timeoutMs} мс)",
            error = "Таймаут проверки запуска",
        )
    }

    private data class ExecOutcome(
        val exitCode: Int?,
        val stdout: String,
        val stderr: String,
        val error: String? = null,
        val isNoExecError: Boolean = false,
    )

    companion object {
        private const val VALIDATION_TIMEOUT_MS = 8_000L
    }
}
