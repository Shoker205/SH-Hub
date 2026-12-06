package com.example.engine.runtime

import com.example.data.local.model.RuntimeType
import com.example.platform.android.DeviceEnvironmentSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

internal object TermuxAptCatalogFetcher {
    private const val BASE_URL = "https://packages-cf.termux.dev/apt/termux-main"

    fun mapAndroidAbiToTermuxArch(androidAbi: String): String = when (androidAbi) {
        "arm64-v8a" -> "aarch64"
        "armeabi-v7a" -> "arm"
        "x86_64" -> "x86_64"
        "x86" -> "i686"
        else -> "aarch64"
    }

    suspend fun fetchPackageMetadata(
        packageNames: Set<String>,
        androidAbi: String,
    ): Map<String, AptPackageMeta> = withContext(Dispatchers.IO) {
        val arch = mapAndroidAbiToTermuxArch(androidAbi)
        val indexUrl = "$BASE_URL/dists/stable/main/binary-$arch/Packages"
        val connection = (URL(indexUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", "STHub-RuntimeManager/1.0")
        }
        try {
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${connection.responseCode} при чтении индекса Termux")
            }
            connection.inputStream.use { stream ->
                parsePackagesStream(stream, packageNames)
            }
        } finally {
            connection.disconnect()
        }
    }

    fun parsePackagesStream(
        inputStream: InputStream,
        targetPackages: Set<String>,
    ): Map<String, AptPackageMeta> {
        val found = linkedMapOf<String, AptPackageMeta>()
        val reader = BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8))
        val current = linkedMapOf<String, String>()
        var lastKey: String? = null

        fun flushStanza() {
            val pkg = current["Package"]
            if (pkg != null && pkg in targetPackages) {
                val version = current["Version"]?.substringBefore('-') ?: ""
                val filename = current["Filename"] ?: ""
                val size = current["Size"]?.toLongOrNull() ?: 0L
                val sha256 = current["SHA256"].orEmpty().lowercase()
                if (version.isNotBlank() && filename.isNotBlank() && sha256.length == 64) {
                    found[pkg] = AptPackageMeta(
                        packageName = pkg,
                        version = version,
                        architecture = current["Architecture"] ?: "aarch64",
                        downloadUrl = "$BASE_URL/$filename",
                        sizeBytes = size,
                        sha256 = sha256,
                    )
                }
            }
            current.clear()
            lastKey = null
        }

        reader.forEachLine { line ->
            if (line.isBlank()) {
                if (current.isNotEmpty()) flushStanza()
                return@forEachLine
            }
            if (line.startsWith(" ") || line.startsWith("\t")) {
                if (lastKey != null) {
                    current[lastKey!!] = (current[lastKey!!].orEmpty()) + "\n" + line.trim()
                }
            } else {
                val colon = line.indexOf(':')
                if (colon > 0) {
                    val key = line.substring(0, colon).trim()
                    val value = line.substring(colon + 1).trim()
                    current[key] = value
                    lastKey = key
                }
            }
        }
        if (current.isNotEmpty()) flushStanza()
        return found
    }

    data class AptPackageMeta(
        val packageName: String,
        val version: String,
        val architecture: String,
        val downloadUrl: String,
        val sizeBytes: Long,
        val sha256: String,
    )
}

class PythonRuntimeProvider : RuntimeProvider {
    override val runtimeType: RuntimeType = RuntimeType.PYTHON
    override val displayName: String = "Python"

    override fun catalogPackages(deviceSnapshot: DeviceEnvironmentSnapshot): List<RuntimePackage> {
        val abi = deviceSnapshot.abiInfo.primaryAbi
        val arch = TermuxAptCatalogFetcher.mapAndroidAbiToTermuxArch(abi)
        return listOf(
            RuntimePackage(
                id = "python-3.12-$abi",
                runtimeType = RuntimeType.PYTHON,
                displayName = "Python 3.12 (CPython Bionic)",
                version = "3.12.9",
                architecture = abi,
                minAndroidApi = 26,
                downloadUrl = "https://packages-cf.termux.dev/apt/termux-main/pool/main/p/python/python_3.12.9_${arch}.deb",
                downloadSizeBytes = 14_800_000L,
                estimatedInstalledSizeBytes = 58_000_000L,
                checksumSha256 = "",
                executableRelativePath = "bin/python3",
                releaseNotes = "Основная ветка Python 3.12 ($arch). Перед загрузкой синхронизирует официальный SHA-256 из индекса Termux.",
                isDefaultSuggested = true,
                sourceKind = RuntimeSourceKind.TERMUX_APT,
                requiresIndexSyncForChecksum = true,
            ),
            RuntimePackage(
                id = "python-3.11-$abi",
                runtimeType = RuntimeType.PYTHON,
                displayName = "Python 3.11 (CPython Bionic)",
                version = "3.11.11",
                architecture = abi,
                minAndroidApi = 26,
                downloadUrl = "https://packages-cf.termux.dev/apt/termux-main/pool/main/p/python/python_3.11.11_${arch}.deb",
                downloadSizeBytes = 14_200_000L,
                estimatedInstalledSizeBytes = 54_000_000L,
                checksumSha256 = "",
                executableRelativePath = "bin/python3",
                releaseNotes = "Совместимость с проектами, требующими Python 3.11 ($arch). Требуется актуальный SHA-256 из зеркала.",
                isDefaultSuggested = false,
                sourceKind = RuntimeSourceKind.TERMUX_APT,
                requiresIndexSyncForChecksum = true,
            ),
        )
    }

    override suspend fun refreshRemoteCatalog(deviceSnapshot: DeviceEnvironmentSnapshot): List<RuntimePackage> {
        val abi = deviceSnapshot.abiInfo.primaryAbi
        val metaMap = TermuxAptCatalogFetcher.fetchPackageMetadata(setOf("python"), abi)
        val live = metaMap["python"]
        val defaults = catalogPackages(deviceSnapshot)
        if (live == null) return defaults
        return listOf(
            RuntimePackage(
                id = "python-${live.version}-$abi",
                runtimeType = RuntimeType.PYTHON,
                displayName = "Python ${live.version} (CPython Bionic)",
                version = live.version,
                architecture = abi,
                minAndroidApi = 26,
                downloadUrl = live.downloadUrl,
                downloadSizeBytes = live.sizeBytes,
                estimatedInstalledSizeBytes = (live.sizeBytes * 4L).coerceAtLeast(32_000_000L),
                checksumSha256 = live.sha256,
                executableRelativePath = "bin/python3",
                releaseNotes = "Актуальная сборка из официального индекса Termux Bionic (${live.architecture}), SHA-256 проверен по индексу.",
                isDefaultSuggested = true,
                sourceKind = RuntimeSourceKind.TERMUX_APT,
                requiresIndexSyncForChecksum = false,
            ),
        ) + defaults.filterNot { it.version == live.version }
    }

    override fun buildEnvironment(installDir: File, manifest: RuntimeDiskManifest?): Map<String, String> {
        val prefixDir = resolvePrefixDir(installDir)
        val pyVersionMinor = manifest?.version?.split('.')?.take(2)?.joinToString(".") ?: "3.12"
        val sitePackages = File(prefixDir, "lib/python$pyVersionMinor/site-packages")
        val cacheDir = File(installDir, ".pycache")
        return mapOf(
            "PYTHONHOME" to prefixDir.absolutePath,
            "PYTHONPATH" to sitePackages.absolutePath,
            "PYTHONDONTWRITEBYTECODE" to "1",
            "PYTHONUNBUFFERED" to "1",
            "PYTHONPYCACHEPREFIX" to cacheDir.absolutePath,
        )
    }

    override fun buildValidationCommands(executablePath: String?, installDir: File): List<List<String>> {
        val exe = executablePath ?: return emptyList()
        return listOf(
            listOf(exe, "--version"),
            listOf(exe, "-c", "import sys; print('STHUB_PY_OK', '.'.join(map(str, sys.version_info[:3])))"),
        )
    }

    override fun parseDetectedVersion(stdout: String, stderr: String): String? {
        val combined = "$stdout\n$stderr"
        return Regex("""Python\s+(\d+\.\d+\.\d+)""").find(combined)?.groupValues?.getOrNull(1)
            ?: Regex("""STHUB_PY_OK\s+(\d+\.\d+\.\d+)""").find(combined)?.groupValues?.getOrNull(1)
    }

    override fun buildProjectLaunchCommand(
        executablePath: String?,
        entryCommand: String?,
        args: List<String>,
        projectDir: File,
    ): List<String> {
        val exe = executablePath ?: "python3"
        val trimmed = entryCommand?.trim().orEmpty()
        if (trimmed.isNotBlank()) {
            val tokens = splitShellTokens(trimmed)
            val resolvedTokens = if (tokens.firstOrNull() in setOf("python", "python3")) {
                listOf(exe) + tokens.drop(1)
            } else {
                listOf(exe) + tokens
            }
            return resolvedTokens + args
        }
        val entryFile = when {
            File(projectDir, "main.py").exists() -> "main.py"
            File(projectDir, "app.py").exists() -> "app.py"
            else -> projectDir.listFiles()?.firstOrNull { it.isFile && it.name.endsWith(".py") }?.name ?: "main.py"
        }
        return listOf(exe, entryFile) + args
    }

    override fun detectProjectRequirement(projectDir: File): ProjectRuntimeRequirement? {
        val pyVersionFile = File(projectDir, ".python-version")
        if (pyVersionFile.exists() && pyVersionFile.isFile) {
            val raw = pyVersionFile.readText().trim().lineSequence().firstOrNull()?.trim().orEmpty()
            if (raw.isNotBlank()) {
                return ProjectRuntimeRequirement(
                    detectedType = RuntimeType.PYTHON,
                    versionConstraint = raw.removePrefix("v"),
                    sourceFile = ".python-version",
                    rawDeclaration = raw,
                    suggestedEntrypoint = findPythonEntrypoint(projectDir),
                )
            }
        }

        val pyproject = File(projectDir, "pyproject.toml")
        if (pyproject.exists() && pyproject.isFile) {
            val content = pyproject.readText()
            val match = Regex("""requires-python\s*=\s*["']([^"']+)["']""").find(content)
            if (match != null) {
                return ProjectRuntimeRequirement(
                    detectedType = RuntimeType.PYTHON,
                    versionConstraint = match.groupValues[1].trim(),
                    sourceFile = "pyproject.toml",
                    rawDeclaration = match.value,
                    suggestedEntrypoint = findPythonEntrypoint(projectDir),
                )
            }
        }

        val pipfile = File(projectDir, "Pipfile")
        if (pipfile.exists() && pipfile.isFile) {
            val content = pipfile.readText()
            val match = Regex("""python_(?:full_)?version\s*=\s*["']([^"']+)["']""").find(content)
            if (match != null) {
                return ProjectRuntimeRequirement(
                    detectedType = RuntimeType.PYTHON,
                    versionConstraint = match.groupValues[1].trim(),
                    sourceFile = "Pipfile",
                    rawDeclaration = match.value,
                    suggestedEntrypoint = findPythonEntrypoint(projectDir),
                )
            }
        }

        val entry = findPythonEntrypoint(projectDir)
        val hasReqs = File(projectDir, "requirements.txt").exists() || pyproject.exists() || pipfile.exists()
        return if (hasReqs || entry != null) {
            ProjectRuntimeRequirement(
                detectedType = RuntimeType.PYTHON,
                versionConstraint = null,
                sourceFile = if (hasReqs) "requirements.txt" else entry,
                suggestedEntrypoint = entry,
            )
        } else {
            null
        }
    }

    private fun findPythonEntrypoint(dir: File): String? = when {
        File(dir, "main.py").exists() -> "main.py"
        File(dir, "app.py").exists() -> "app.py"
        else -> dir.listFiles()?.firstOrNull { it.isFile && it.name.endsWith(".py") }?.name
    }

    private fun resolvePrefixDir(installDir: File): File {
        val usr = File(installDir, "usr")
        return if (usr.exists() && usr.isDirectory) usr else installDir
    }
}

class NodeJsRuntimeProvider : RuntimeProvider {
    override val runtimeType: RuntimeType = RuntimeType.NODE
    override val displayName: String = "Node.js"

    override fun catalogPackages(deviceSnapshot: DeviceEnvironmentSnapshot): List<RuntimePackage> {
        val abi = deviceSnapshot.abiInfo.primaryAbi
        val arch = TermuxAptCatalogFetcher.mapAndroidAbiToTermuxArch(abi)
        return listOf(
            RuntimePackage(
                id = "nodejs-22-$abi",
                runtimeType = RuntimeType.NODE,
                displayName = "Node.js 22 LTS (Bionic)",
                version = "22.14.0",
                architecture = abi,
                minAndroidApi = 26,
                downloadUrl = "https://packages-cf.termux.dev/apt/termux-main/pool/main/n/nodejs-lts/nodejs-lts_22.14.0_${arch}.deb",
                downloadSizeBytes = 18_500_000L,
                estimatedInstalledSizeBytes = 68_000_000L,
                checksumSha256 = "",
                executableRelativePath = "bin/node",
                releaseNotes = "Рекомендуемая LTS-ветка Node.js 22 ($arch). Перед загрузкой синхронизирует SHA-256 из индекса Termux.",
                isDefaultSuggested = true,
                sourceKind = RuntimeSourceKind.TERMUX_APT,
                requiresIndexSyncForChecksum = true,
            ),
            RuntimePackage(
                id = "nodejs-20-$abi",
                runtimeType = RuntimeType.NODE,
                displayName = "Node.js 20 LTS (Bionic)",
                version = "20.18.3",
                architecture = abi,
                minAndroidApi = 26,
                downloadUrl = "https://packages-cf.termux.dev/apt/termux-main/pool/main/n/nodejs/nodejs_20.18.3_${arch}.deb",
                downloadSizeBytes = 17_100_000L,
                estimatedInstalledSizeBytes = 62_000_000L,
                checksumSha256 = "",
                executableRelativePath = "bin/node",
                releaseNotes = "Поддержка проектов Node 20 ($arch). Требуется актуальный SHA-256 из зеркала.",
                isDefaultSuggested = false,
                sourceKind = RuntimeSourceKind.TERMUX_APT,
                requiresIndexSyncForChecksum = true,
            ),
        )
    }

    override suspend fun refreshRemoteCatalog(deviceSnapshot: DeviceEnvironmentSnapshot): List<RuntimePackage> {
        val abi = deviceSnapshot.abiInfo.primaryAbi
        val metaMap = TermuxAptCatalogFetcher.fetchPackageMetadata(setOf("nodejs", "nodejs-lts"), abi)
        if (metaMap.isEmpty()) return catalogPackages(deviceSnapshot)

        val livePackages = metaMap.values.mapIndexed { idx, meta ->
            RuntimePackage(
                id = "${meta.packageName}-${meta.version}-$abi",
                runtimeType = RuntimeType.NODE,
                displayName = if (meta.packageName == "nodejs-lts") {
                    "Node.js ${meta.version} LTS (Bionic)"
                } else {
                    "Node.js ${meta.version} Current (Bionic)"
                },
                version = meta.version,
                architecture = abi,
                minAndroidApi = 26,
                downloadUrl = meta.downloadUrl,
                downloadSizeBytes = meta.sizeBytes,
                estimatedInstalledSizeBytes = (meta.sizeBytes * 4L).coerceAtLeast(40_000_000L),
                checksumSha256 = meta.sha256,
                executableRelativePath = "bin/node",
                releaseNotes = "Официальный пакет Termux ${meta.packageName} (${meta.architecture}) с SHA-256 из индекса.",
                isDefaultSuggested = meta.packageName == "nodejs-lts" || idx == 0,
                sourceKind = RuntimeSourceKind.TERMUX_APT,
                requiresIndexSyncForChecksum = false,
            )
        }
        return livePackages
    }

    override fun buildEnvironment(installDir: File, manifest: RuntimeDiskManifest?): Map<String, String> {
        val prefixDir = File(installDir, "usr").takeIf { it.exists() } ?: installDir
        val nodeModules = File(prefixDir, "lib/node_modules")
        val npmCache = File(installDir, ".npm-cache")
        return mapOf(
            "NODE_PATH" to nodeModules.absolutePath,
            "npm_config_cache" to npmCache.absolutePath,
            "npm_config_prefix" to prefixDir.absolutePath,
        )
    }

    override fun buildValidationCommands(executablePath: String?, installDir: File): List<List<String>> {
        val exe = executablePath ?: return emptyList()
        return listOf(
            listOf(exe, "--version"),
            listOf(exe, "-e", "console.log('STHUB_NODE_OK ' + process.version)"),
        )
    }

    override fun parseDetectedVersion(stdout: String, stderr: String): String? {
        val combined = "$stdout\n$stderr"
        return Regex("""v?(\d+\.\d+\.\d+)""").find(combined)?.groupValues?.getOrNull(1)
    }

    override fun buildProjectLaunchCommand(
        executablePath: String?,
        entryCommand: String?,
        args: List<String>,
        projectDir: File,
    ): List<String> {
        val exe = executablePath ?: "node"
        val trimmed = entryCommand?.trim().orEmpty()
        if (trimmed.isNotBlank()) {
            val tokens = splitShellTokens(trimmed)
            val resolvedTokens = if (tokens.firstOrNull() == "node") {
                listOf(exe) + tokens.drop(1)
            } else {
                listOf(exe) + tokens
            }
            return resolvedTokens + args
        }
        val entryFile = detectNodeEntrypoint(projectDir) ?: "index.js"
        return listOf(exe, entryFile) + args
    }

    override fun detectProjectRequirement(projectDir: File): ProjectRuntimeRequirement? {
        for (dotFile in listOf(".nvmrc", ".node-version")) {
            val file = File(projectDir, dotFile)
            if (file.exists() && file.isFile) {
                val raw = file.readText().trim().lineSequence().firstOrNull()?.trim().orEmpty()
                if (raw.isNotBlank()) {
                    return ProjectRuntimeRequirement(
                        detectedType = RuntimeType.NODE,
                        versionConstraint = raw.removePrefix("v"),
                        sourceFile = dotFile,
                        rawDeclaration = raw,
                        suggestedEntrypoint = detectNodeEntrypoint(projectDir),
                    )
                }
            }
        }

        val pkgFile = File(projectDir, "package.json")
        if (pkgFile.exists() && pkgFile.isFile) {
            val parsed = runCatching { JSONObject(pkgFile.readText()) }.getOrNull()
            val enginesNode = parsed?.optJSONObject("engines")?.optString("node")?.takeIf { it.isNotBlank() }
            val mainFile = parsed?.optString("main")?.takeIf { it.isNotBlank() } ?: detectNodeEntrypoint(projectDir)
            return ProjectRuntimeRequirement(
                detectedType = RuntimeType.NODE,
                versionConstraint = enginesNode,
                sourceFile = "package.json",
                rawDeclaration = enginesNode?.let { "\"engines\": { \"node\": \"$it\" }" } ?: "package.json",
                suggestedEntrypoint = mainFile,
            )
        }
        return null
    }

    private fun detectNodeEntrypoint(dir: File): String? = when {
        File(dir, "index.js").exists() -> "index.js"
        File(dir, "server.js").exists() -> "server.js"
        File(dir, "app.js").exists() -> "app.js"
        else -> dir.listFiles()?.firstOrNull { it.isFile && it.name.endsWith(".js") }?.name
    }
}

class WebRuntimeProvider : RuntimeProvider {
    override val runtimeType: RuntimeType = RuntimeType.WEB
    override val displayName: String = "Web (Static + Preview)"

    override fun catalogPackages(deviceSnapshot: DeviceEnvironmentSnapshot): List<RuntimePackage> =
        listOf(
            RuntimePackage(
                id = BUILTIN_WEB_RUNTIME_ID,
                runtimeType = RuntimeType.WEB,
                displayName = "ST Hub Web Static Engine",
                version = BUILTIN_WEB_VERSION,
                architecture = "noarch",
                minAndroidApi = 26,
                downloadUrl = "builtin://sthub/web-static",
                downloadSizeBytes = 0L,
                estimatedInstalledSizeBytes = 0L,
                checksumSha256 = "builtin-web-static",
                executableRelativePath = "",
                releaseNotes = "Встроенный статический HTTP-сервер (127.0.0.1) и WebView-предпросмотр HTML/CSS/JS проектов.",
                isDefaultSuggested = true,
                sourceKind = RuntimeSourceKind.BUILT_IN,
            ),
        )

    override fun buildEnvironment(installDir: File, manifest: RuntimeDiskManifest?): Map<String, String> =
        mapOf(
            "STHUB_WEB_BIND_HOST" to "127.0.0.1",
            "STHUB_WEB_DEFAULT_PORT" to "8080",
            "STHUB_WEB_MODE" to "static-http",
        )

    override fun buildProjectLaunchCommand(
        executablePath: String?,
        entryCommand: String?,
        args: List<String>,
        projectDir: File,
    ): List<String> = listOf("sthub-static-http", "--root", projectDir.absolutePath, "--host", "127.0.0.1") + args

    override fun detectProjectRequirement(projectDir: File): ProjectRuntimeRequirement? {
        val index = File(projectDir, "index.html")
        if (index.exists() && index.isFile) {
            return ProjectRuntimeRequirement(
                detectedType = RuntimeType.WEB,
                versionConstraint = BUILTIN_WEB_VERSION,
                sourceFile = "index.html",
                rawDeclaration = "HTML/CSS/JS Static Web",
                suggestedEntrypoint = "index.html",
            )
        }
        return null
    }

    companion object {
        const val BUILTIN_WEB_RUNTIME_ID = "runtime_web_builtin"
        const val BUILTIN_WEB_VERSION = "1.0.0"
    }
}

class ShellRuntimeProvider : RuntimeProvider {
    override val runtimeType: RuntimeType = RuntimeType.SHELL
    override val displayName: String = "Shell"

    override fun catalogPackages(deviceSnapshot: DeviceEnvironmentSnapshot): List<RuntimePackage> {
        val abi = deviceSnapshot.abiInfo.primaryAbi
        val arch = TermuxAptCatalogFetcher.mapAndroidAbiToTermuxArch(abi)
        return listOf(
            RuntimePackage(
                id = SYSTEM_SHELL_RUNTIME_ID,
                runtimeType = RuntimeType.SHELL,
                displayName = "Android System Shell (/system/bin/sh)",
                version = "android-mksh",
                architecture = abi,
                minAndroidApi = 26,
                downloadUrl = "system:///system/bin/sh",
                downloadSizeBytes = 0L,
                estimatedInstalledSizeBytes = 0L,
                checksumSha256 = "system-sh",
                executableRelativePath = SYSTEM_SH_PATH,
                releaseNotes = "Встроенная оболочка Android (/system/bin/sh + Toybox). Это не полноценный Linux-дистрибутив.",
                isDefaultSuggested = true,
                sourceKind = RuntimeSourceKind.SYSTEM,
            ),
            RuntimePackage(
                id = "bash-5.2-$abi",
                runtimeType = RuntimeType.SHELL,
                displayName = "GNU Bash (Bionic, отдельно от /system/bin/sh)",
                version = "5.2.37",
                architecture = abi,
                minAndroidApi = 26,
                downloadUrl = "https://packages-cf.termux.dev/apt/termux-main/pool/main/b/bash/bash_5.2.37_${arch}.deb",
                downloadSizeBytes = 1_100_000L,
                estimatedInstalledSizeBytes = 3_800_000L,
                checksumSha256 = "",
                executableRelativePath = "bin/bash",
                releaseNotes = "Опциональная оболочка Bash ($arch). Android Shell по-прежнему не равен полноценному Linux.",
                isDefaultSuggested = false,
                sourceKind = RuntimeSourceKind.TERMUX_APT,
                requiresIndexSyncForChecksum = true,
            ),
        )
    }

    override suspend fun refreshRemoteCatalog(deviceSnapshot: DeviceEnvironmentSnapshot): List<RuntimePackage> {
        val abi = deviceSnapshot.abiInfo.primaryAbi
        val systemEntry = catalogPackages(deviceSnapshot).first()
        val metaMap = TermuxAptCatalogFetcher.fetchPackageMetadata(setOf("bash"), abi)
        val bash = metaMap["bash"] ?: return catalogPackages(deviceSnapshot)
        val bashEntry = RuntimePackage(
            id = "bash-${bash.version}-$abi",
            runtimeType = RuntimeType.SHELL,
            displayName = "GNU Bash ${bash.version} (Bionic)",
            version = bash.version,
            architecture = abi,
            minAndroidApi = 26,
            downloadUrl = bash.downloadUrl,
            downloadSizeBytes = bash.sizeBytes,
            estimatedInstalledSizeBytes = (bash.sizeBytes * 4L).coerceAtLeast(3_000_000L),
            checksumSha256 = bash.sha256,
            executableRelativePath = "bin/bash",
            releaseNotes = "Опциональная оболочка Bash (${bash.architecture}) с SHA-256 из индекса Termux.",
            isDefaultSuggested = false,
            sourceKind = RuntimeSourceKind.TERMUX_APT,
            requiresIndexSyncForChecksum = false,
        )
        return listOf(systemEntry, bashEntry)
    }

    override fun buildValidationCommands(executablePath: String?, installDir: File): List<List<String>> {
        val exe = executablePath ?: SYSTEM_SH_PATH
        return listOf(
            listOf(exe, "-c", "echo STHUB_SHELL_OK; uname -sm; which ls cat grep sed find 2>/dev/null || true"),
        )
    }

    override fun parseDetectedVersion(stdout: String, stderr: String): String? {
        val line = stdout.lineSequence().firstOrNull { it.contains("GNU bash", ignoreCase = true) }
        if (line != null) {
            return Regex("""(\d+\.\d+\.\d+)""").find(line)?.groupValues?.getOrNull(1)
        }
        return if (stdout.contains("STHUB_SHELL_OK")) "Android /system/bin/sh" else null
    }

    override fun buildProjectLaunchCommand(
        executablePath: String?,
        entryCommand: String?,
        args: List<String>,
        projectDir: File,
    ): List<String> {
        val exe = executablePath ?: SYSTEM_SH_PATH
        val trimmed = entryCommand?.trim().orEmpty()
        if (trimmed.isNotBlank()) {
            return listOf(exe, "-c", trimmed) + args
        }
        val script = File(projectDir, "main.sh").takeIf { it.exists() }?.name
            ?: projectDir.listFiles()?.firstOrNull { it.isFile && it.name.endsWith(".sh") }?.name
            ?: "main.sh"
        return listOf(exe, script) + args
    }

    override fun detectProjectRequirement(projectDir: File): ProjectRuntimeRequirement? {
        val shFile = File(projectDir, "main.sh").takeIf { it.exists() }
            ?: projectDir.listFiles()?.firstOrNull { it.isFile && it.name.endsWith(".sh") }
        return shFile?.let {
            val shebang = runCatching { it.bufferedReader().use { r -> r.readLine() } }.getOrNull().orEmpty()
            val needsBash = shebang.contains("bash", ignoreCase = true)
            ProjectRuntimeRequirement(
                detectedType = RuntimeType.SHELL,
                versionConstraint = if (needsBash) "bash" else null,
                sourceFile = it.name,
                rawDeclaration = shebang.ifBlank { it.name },
                suggestedEntrypoint = it.name,
            )
        }
    }

    companion object {
        const val SYSTEM_SHELL_RUNTIME_ID = "runtime_shell_system"
        const val SYSTEM_SH_PATH = "/system/bin/sh"
        val PROBED_SYSTEM_COMMANDS = listOf(
            "sh", "ls", "cat", "echo", "pwd", "mkdir", "rm", "cp", "mv",
            "grep", "sed", "find", "chmod", "id", "uname", "env", "ps",
        )
    }
}

private fun splitShellTokens(raw: String): List<String> {
    val result = mutableListOf<String>()
    val current = StringBuilder()
    var quote: Char? = null
    for (ch in raw.trim()) {
        when {
            quote != null -> {
                if (ch == quote) {
                    quote = null
                } else {
                    current.append(ch)
                }
            }
            ch == '\'' || ch == '"' -> quote = ch
            ch.isWhitespace() -> {
                if (current.isNotEmpty()) {
                    result += current.toString()
                    current.clear()
                }
            }
            else -> current.append(ch)
        }
    }
    if (current.isNotEmpty()) result += current.toString()
    return result
}
