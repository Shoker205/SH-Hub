package com.example.engine.dependency

import com.example.data.local.model.DependencyInstallStatus
import com.example.data.local.model.RuntimeType
import org.json.JSONArray
import org.json.JSONObject

enum class DependencyEcosystem {
    PYTHON,
    NODE,
    UNKNOWN,
}

data class DependencyItem(
    val id: String,
    val projectId: String,
    val packageName: String,
    val installedVersion: String,
    val latestVersion: String? = null,
    val ecosystem: DependencyEcosystem,
    val status: DependencyInstallStatus = DependencyInstallStatus.INSTALLED,
    val sizeBytes: Long = 0L,
    val isDeclared: Boolean = true,
    val sourceFile: String? = null,
)

data class DependencyAnalysisReport(
    val projectId: String,
    val ecosystem: DependencyEcosystem,
    val declaredPackages: List<DependencyDeclaration>,
    val installedPackages: List<DependencyItem>,
    val missingPackages: List<DependencyDeclaration>,
    val versionMismatches: List<VersionMismatch>,
    val sourceFilesDetected: List<String>,
)

data class DependencyDeclaration(
    val packageName: String,
    val versionConstraint: String,
    val sourceFile: String,
)

data class VersionMismatch(
    val packageName: String,
    val requiredSpec: String,
    val installedVersion: String,
    val sourceFile: String,
)

data class DependencyCacheStats(
    val cacheDirectory: String,
    val totalSizeBytes: Long,
    val fileCount: Int,
    val cachedArchives: List<CachedArchiveInfo>,
)

data class CachedArchiveInfo(
    val fileName: String,
    val sizeBytes: Long,
    val lastModifiedEpochMs: Long,
    val sha256: String,
)

data class DependencyOperationResult(
    val success: Boolean,
    val message: String,
    val stdout: String = "",
    val stderr: String = "",
    val exitCode: Int? = null,
)
