package com.example.engine.dependency

import com.example.data.local.entity.ProjectEntity
import java.io.File

/**
 * Automatically detects dependency declarations in project working copies
 * and compares them with installed packages.
 */
class DependencyAnalyzer {
    fun analyze(projectDir: File, projectId: String, installedPackages: List<DependencyItem>): DependencyAnalysisReport {
        val declared = mutableListOf<DependencyDeclaration>()
        val sourceFiles = mutableListOf<String>()

        // 1. Python requirements.txt
        val reqsFile = File(projectDir, "requirements.txt")
        if (reqsFile.exists() && reqsFile.isFile) {
            sourceFiles.add("requirements.txt")
            reqsFile.readLines().forEach { line ->
                val trimmed = line.trim()
                if (trimmed.isNotBlank() && !trimmed.startsWith("#")) {
                    val pkgName = trimmed.split("==", ">=", "<=", "~=", ">", "<", " ").first().trim()
                    declared.add(
                        DependencyDeclaration(
                            packageName = pkgName,
                            versionConstraint = trimmed,
                            sourceFile = "requirements.txt",
                        ),
                    )
                }
            }
        }

        // 2. Node.js package.json
        val pkgJsonFile = File(projectDir, "package.json")
        if (pkgJsonFile.exists() && pkgJsonFile.isFile) {
            sourceFiles.add("package.json")
            runCatching {
                val root = org.json.JSONObject(pkgJsonFile.readText())
                listOf("dependencies", "devDependencies").forEach { section ->
                    val obj = root.optJSONObject(section)
                    if (obj != null) {
                        val keys = obj.keys()
                        while (keys.hasNext()) {
                            val name = keys.next()
                            val ver = obj.optString(name, "*")
                            declared.add(
                                DependencyDeclaration(
                                    packageName = name,
                                    versionConstraint = ver,
                                    sourceFile = "package.json",
                                ),
                            )
                        }
                    }
                }
            }
        }

        val ecosystem = when {
            sourceFiles.any { it == "package.json" } -> DependencyEcosystem.NODE
            sourceFiles.any { it.contains("requirements") || it.contains("pyproject") } -> DependencyEcosystem.PYTHON
            else -> DependencyEcosystem.UNKNOWN
        }

        val installedMap = installedPackages.associateBy { it.packageName.lowercase() }
        val missing = mutableListOf<DependencyDeclaration>()
        val mismatches = mutableListOf<VersionMismatch>()

        for (dec in declared) {
            val installed = installedMap[dec.packageName.lowercase()]
            if (installed == null) {
                missing.add(dec)
            }
        }

        return DependencyAnalysisReport(
            projectId = projectId,
            ecosystem = ecosystem,
            declaredPackages = declared,
            installedPackages = installedPackages,
            missingPackages = missing,
            versionMismatches = mismatches,
            sourceFilesDetected = sourceFiles,
        )
    }
}
