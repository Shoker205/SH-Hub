package com.example.engine.runtime

import android.os.Build
import com.example.core.filesystem.FileSystemManager
import com.example.data.local.model.RuntimeType
import com.example.platform.android.AndroidPlatformContract
import java.io.File

/**
 * Checks device ABI, Android API level, free disk space, ELF Bionic compatibility,
 * shared library availability, and Android app_data_file W^X constraints.
 */
class RuntimeCompatibilityChecker(
    private val platformLayer: AndroidPlatformContract,
    private val fileSystem: FileSystemManager,
) {
    fun checkPackageForDevice(pkg: RuntimePackage): RuntimeCompatibilityReport {
        val snapshot = platformLayer.getEnvironmentSnapshot()
        val deviceAbis = snapshot.abiInfo.supportedAbis.ifEmpty {
            listOf(snapshot.abiInfo.primaryAbi)
        }
        val androidApi = snapshot.sdkInt
        val freeBytes = fileSystem.availableSpaceBytes(fileSystem.layout.runtimeDir)
        val requiredBytes = maxOf(
            pkg.estimatedInstalledSizeBytes + EXTRA_SAFETY_MARGIN_BYTES,
            pkg.downloadSizeBytes * 2L,
        )

        val blocking = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        if (pkg.architecture != "noarch" && pkg.architecture != "all" && pkg.architecture !in deviceAbis) {
            blocking += "Архитектура ${pkg.architecture} не поддерживается устройством (${deviceAbis.joinToString()})"
        }
        if (androidApi < pkg.minAndroidApi) {
            blocking += "Требуется Android API ${pkg.minAndroidApi}+ (текущий API $androidApi)"
        }
        if (freeBytes in 1 until requiredBytes) {
            val needMb = requiredBytes / (1024L * 1024L)
            val freeMb = freeBytes / (1024L * 1024L)
            blocking += "Недостаточно свободного места: нужно ~${needMb} МБ, доступно ${freeMb} МБ"
        }

        val appDataExecCaveat = isAppDataExecRestricted(pkg.runtimeType, pkg.sourceKind)
        if (appDataExecCaveat) {
            warnings += "На Android 10+ (targetSdk ${Build.VERSION_CODES.Q}+ / API 36) система блокирует прямую exec() бинарников внутри filesDir (SELinux app_data_file noexec)"
        }

        return RuntimeCompatibilityReport(
            isCompatible = blocking.isEmpty(),
            deviceAbis = deviceAbis,
            androidApi = androidApi,
            requiredAbi = pkg.architecture,
            freeSpaceBytes = freeBytes,
            requiredSpaceBytes = requiredBytes,
            warnings = warnings,
            blockingReasons = blocking,
            requiresAppDataExecCaveat = appDataExecCaveat,
        )
    }

    fun inspectInstalledExecutable(
        runtimeType: RuntimeType,
        architecture: String,
        sourceKind: RuntimeSourceKind,
        executableFile: File?,
        installDir: File,
    ): RuntimeCompatibilityReport {
        val snapshot = platformLayer.getEnvironmentSnapshot()
        val deviceAbis = snapshot.abiInfo.supportedAbis.ifEmpty {
            listOf(snapshot.abiInfo.primaryAbi)
        }
        val androidApi = snapshot.sdkInt
        val freeBytes = fileSystem.availableSpaceBytes(fileSystem.layout.runtimeDir)

        val blocking = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        var elfSummary: String? = null

        if (runtimeType == RuntimeType.WEB) {
            return RuntimeCompatibilityReport(
                isCompatible = true,
                deviceAbis = deviceAbis,
                androidApi = androidApi,
                requiredAbi = architecture,
                freeSpaceBytes = freeBytes,
                requiredSpaceBytes = 0L,
                elfSummary = "Встроенный JVM/Android HTTP + WebView",
            )
        }

        if (executableFile == null || !executableFile.exists()) {
            blocking += "Исполняемый файл не найден"
            return RuntimeCompatibilityReport(
                isCompatible = false,
                deviceAbis = deviceAbis,
                androidApi = androidApi,
                requiredAbi = architecture,
                freeSpaceBytes = freeBytes,
                requiredSpaceBytes = 0L,
                blockingReasons = blocking,
            )
        }

        if (architecture != "noarch" && architecture != "all" && architecture !in deviceAbis) {
            blocking += "Несовместимый ABI: $architecture не поддерживается устройством"
        }

        if (ElfBinaryInspector.isShebangScript(executableFile)) {
            elfSummary = "Shebang-скрипт"
        } else {
            val elf = ElfBinaryInspector.inspect(executableFile)
            elfSummary = elf.diagnosticMessage
            if (!elf.isValidElf) {
                blocking += elf.diagnosticMessage
            } else {
                if (elf.abi != ElfAbi.UNKNOWN && elf.abi.androidAbiName !in deviceAbis) {
                    blocking += "ELF ABI (${elf.abi.androidAbiName}) несовместим с устройством (${deviceAbis.joinToString()})"
                }
                if (elf.isGlibcBinary) {
                    blocking += "Бинарник собран под glibc (${elf.interpreter}) и не запустится на Android Bionic"
                } else if (!elf.isBionicCompatible) {
                    blocking += "Несовместимый динамический загрузчик ELF: ${elf.interpreter}"
                }
            }
        }

        val libDir = File(installDir, "lib")
        if (sourceKind != RuntimeSourceKind.SYSTEM && (!libDir.exists() || libDir.listFiles().isNullOrEmpty())) {
            val usrLib = File(installDir, "usr/lib")
            if (!usrLib.exists()) {
                warnings += "Каталог lib/ отсутствует; проверьте наличие разделяемых библиотек (.so)"
            }
        }

        val appDataExecCaveat = isAppDataExecRestricted(runtimeType, sourceKind) &&
            isInsideAppDataDir(executableFile)
        if (appDataExecCaveat) {
            warnings += "SELinux app_data_file noexec на Android 10+ (targetSdk 36) может запретить exec() из каталога приложения"
        }

        return RuntimeCompatibilityReport(
            isCompatible = blocking.isEmpty(),
            deviceAbis = deviceAbis,
            androidApi = androidApi,
            requiredAbi = architecture,
            freeSpaceBytes = freeBytes,
            requiredSpaceBytes = 0L,
            elfSummary = elfSummary,
            warnings = warnings,
            blockingReasons = blocking,
            requiresAppDataExecCaveat = appDataExecCaveat,
        )
    }

    private fun isAppDataExecRestricted(type: RuntimeType, sourceKind: RuntimeSourceKind): Boolean =
        sourceKind != RuntimeSourceKind.SYSTEM &&
            sourceKind != RuntimeSourceKind.BUILT_IN &&
            type != RuntimeType.WEB &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    private fun isInsideAppDataDir(file: File): Boolean = runCatching {
        val runtimeCanonical = fileSystem.layout.runtimeDir.canonicalPath
        file.canonicalPath.startsWith(runtimeCanonical)
    }.getOrDefault(false)

    companion object {
        private const val EXTRA_SAFETY_MARGIN_BYTES = 16L * 1024L * 1024L
    }
}
