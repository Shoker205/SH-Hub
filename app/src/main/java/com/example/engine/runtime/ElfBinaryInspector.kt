package com.example.engine.runtime

import java.io.File
import java.io.RandomAccessFile

enum class ElfAbi(val androidAbiName: String) {
    ARM64("arm64-v8a"),
    ARM32("armeabi-v7a"),
    X86_64("x86_64"),
    X86("x86"),
    UNKNOWN("unknown"),
}

data class ElfInspectionResult(
    val isValidElf: Boolean,
    val is64Bit: Boolean = false,
    val abi: ElfAbi = ElfAbi.UNKNOWN,
    val elfType: Int = 0,
    val interpreter: String? = null,
    val isGlibcBinary: Boolean = false,
    val isBionicCompatible: Boolean = true,
    val diagnosticMessage: String = "",
)

/**
 * Parses ELF32 / ELF64 headers and PT_INTERP program headers to verify ABI alignment
 * and detect glibc vs Android Bionic linker compatibility without external tools.
 */
object ElfBinaryInspector {

    private const val EI_CLASS = 4
    private const val EI_DATA = 5
    private const val ELFCLASS32 = 1
    private const val ELFCLASS64 = 2
    private const val ELFDATA2LSB = 1

    private const val EM_386 = 3
    private const val EM_ARM = 40
    private const val EM_X86_64 = 62
    private const val EM_AARCH64 = 183

    private const val PT_INTERP = 3L

    fun inspect(file: File): ElfInspectionResult {
        if (!file.exists() || !file.isFile || file.length() < 52L) {
            return ElfInspectionResult(
                isValidElf = false,
                isBionicCompatible = false,
                diagnosticMessage = "Файл отсутствует или слишком мал для ELF-заголовка",
            )
        }
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val header = ByteArray(64)
                val read = raf.read(header)
                if (read < 52) {
                    return@use ElfInspectionResult(
                        isValidElf = false,
                        isBionicCompatible = false,
                        diagnosticMessage = "Неполный ELF-заголовок",
                    )
                }
                if (header[0] != 0x7F.toByte() ||
                    header[1] != 'E'.code.toByte() ||
                    header[2] != 'L'.code.toByte() ||
                    header[3] != 'F'.code.toByte()
                ) {
                    return@use ElfInspectionResult(
                        isValidElf = false,
                        isBionicCompatible = false,
                        diagnosticMessage = "Не ELF-бинарник",
                    )
                }

                val eiClass = header[EI_CLASS].toInt() and 0xFF
                val eiData = header[EI_DATA].toInt() and 0xFF
                if (eiData != ELFDATA2LSB) {
                    return@use ElfInspectionResult(
                        isValidElf = true,
                        isBionicCompatible = false,
                        diagnosticMessage = "Неподдерживаемый порядок байт (ожидается Little-Endian)",
                    )
                }

                val is64 = when (eiClass) {
                    ELFCLASS64 -> true
                    ELFCLASS32 -> false
                    else -> return@use ElfInspectionResult(
                        isValidElf = true,
                        isBionicCompatible = false,
                        diagnosticMessage = "Неизвестный класс ELF ($eiClass)",
                    )
                }

                val eType = u16(header, 16)
                val eMachine = u16(header, 18)
                val abi = when (eMachine) {
                    EM_AARCH64 -> ElfAbi.ARM64
                    EM_ARM -> ElfAbi.ARM32
                    EM_X86_64 -> ElfAbi.X86_64
                    EM_386 -> ElfAbi.X86
                    else -> ElfAbi.UNKNOWN
                }

                val phOff = if (is64) u64(header, 32) else u32(header, 28)
                val phEntSize = if (is64) u16(header, 54) else u16(header, 42)
                val phNum = if (is64) u16(header, 56) else u16(header, 44)

                var interpreter: String? = null
                if (phOff > 0 && phEntSize > 0 && phNum in 1..128) {
                    val fileLen = raf.length()
                    for (i in 0 until phNum) {
                        val entryOffset = phOff + i.toLong() * phEntSize.toLong()
                        if (entryOffset + phEntSize > fileLen) break
                        raf.seek(entryOffset)
                        val ph = ByteArray(phEntSize)
                        raf.readFully(ph)
                        val pType = u32(ph, 0)
                        if (pType == PT_INTERP) {
                            val interpOff = if (is64) u64(ph, 8) else u32(ph, 4)
                            val interpSize = if (is64) u64(ph, 32) else u32(ph, 16)
                            if (interpOff > 0 && interpSize in 1L..512L && interpOff + interpSize <= fileLen) {
                                raf.seek(interpOff)
                                val buf = ByteArray(interpSize.toInt())
                                raf.readFully(buf)
                                interpreter = buf.takeWhile { it != 0.toByte() }
                                    .toByteArray()
                                    .toString(Charsets.UTF_8)
                            }
                            break
                        }
                    }
                }

                val isGlibc = interpreter?.let {
                    it.contains("ld-linux") || it.contains("glibc") || it.startsWith("/lib/") || it.startsWith("/lib64/")
                } ?: false
                val bionicOk = when {
                    interpreter == null -> true // statically linked or ET_DYN shared object
                    interpreter.startsWith("/system/bin/linker") -> true
                    else -> false
                }
                val summary = buildString {
                    append(if (is64) "ELF64" else "ELF32")
                    append(" · ")
                    append(abi.androidAbiName)
                    if (interpreter != null) {
                        append(" · interp=")
                        append(interpreter)
                    } else {
                        append(" · static/no-interp")
                    }
                }

                ElfInspectionResult(
                    isValidElf = true,
                    is64Bit = is64,
                    abi = abi,
                    elfType = eType,
                    interpreter = interpreter,
                    isGlibcBinary = isGlibc,
                    isBionicCompatible = bionicOk && !isGlibc,
                    diagnosticMessage = summary,
                )
            }
        }.getOrElse { error ->
            ElfInspectionResult(
                isValidElf = false,
                isBionicCompatible = false,
                diagnosticMessage = "Ошибка чтения ELF: ${error.message}",
            )
        }
    }

    fun isShebangScript(file: File): Boolean = runCatching {
        if (!file.exists() || !file.isFile || file.length() < 2L) return@runCatching false
        RandomAccessFile(file, "r").use { raf ->
            raf.read() == '#'.code && raf.read() == '!'.code
        }
    }.getOrDefault(false)

    private fun u16(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    private fun u32(b: ByteArray, off: Int): Long =
        (b[off].toLong() and 0xFFL) or
            ((b[off + 1].toLong() and 0xFFL) shl 8) or
            ((b[off + 2].toLong() and 0xFFL) shl 16) or
            ((b[off + 3].toLong() and 0xFFL) shl 24)

    private fun u64(b: ByteArray, off: Int): Long {
        var result = 0L
        for (i in 0 until 8) {
            result = result or ((b[off + i].toLong() and 0xFFL) shl (8 * i))
        }
        return result
    }
}
