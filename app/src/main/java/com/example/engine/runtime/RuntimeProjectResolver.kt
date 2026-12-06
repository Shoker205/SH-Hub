package com.example.engine.runtime

import com.example.data.local.entity.ProjectEntity
import com.example.data.local.model.RuntimeType
import java.io.File

/**
 * Resolves per-project Runtime requirements from config files (.python-version, pyproject.toml,
 * Pipfile, .nvmrc, .node-version, package.json, index.html, *.sh), applies strict 4-step
 * assignment priority, and surfaces version conflicts explicitly.
 */
class RuntimeProjectResolver(
    private val providersProvider: () -> Collection<RuntimeProvider>,
) {
    fun detectProjectRequirement(project: ProjectEntity): ProjectRuntimeRequirement {
        val projectDir = File(project.workingCopyPath)
        if (!projectDir.exists() || !projectDir.isDirectory) {
            return ProjectRuntimeRequirement(detectedType = inferTypeFromProjectTypeField(project.projectType))
        }

        val providers = providersProvider()
        val orderedTypes = listOf(RuntimeType.PYTHON, RuntimeType.NODE, RuntimeType.WEB, RuntimeType.SHELL)
        for (type in orderedTypes) {
            val provider = providers.firstOrNull { it.runtimeType == type } ?: continue
            val detected = provider.detectProjectRequirement(projectDir)
            if (detected != null) return detected
        }

        return ProjectRuntimeRequirement(detectedType = inferTypeFromProjectTypeField(project.projectType))
    }

    fun resolveForProject(
        project: ProjectEntity,
        assignedRecords: List<InstalledRuntimeRecord>,
        primaryAssignedId: String?,
        allInstalled: List<InstalledRuntimeRecord>,
        catalogPackages: List<RuntimePackage>,
        defaultIds: Map<RuntimeType, String>,
    ): ProjectRuntimeResolution {
        val config = ProjectRuntimeConfig.fromProjectSettingsJson(project.settingsJson)
        val requirement = detectProjectRequirement(project)

        val effectivePrimaryId = config.primaryRuntimeId
            ?: primaryAssignedId
            ?: assignedRecords.firstOrNull()?.id
        val explicitAssigned = effectivePrimaryId?.let { targetId ->
            assignedRecords.firstOrNull { it.id == targetId }
                ?: allInstalled.firstOrNull { it.id == targetId }
        }

        val targetType = requirement.detectedType
            ?: explicitAssigned?.entity?.runtimeType
            ?: inferTypeFromProjectTypeField(project.projectType)

        val matchingInstalled = if (targetType != null) {
            findBestMatchingInstalled(
                type = targetType,
                constraint = requirement.versionConstraint,
                allInstalled = allInstalled,
                defaultId = defaultIds[targetType],
            )
        } else {
            null
        }

        val suggestedCatalog = if (targetType != null) {
            findMatchingCatalogPackage(
                type = targetType,
                constraint = requirement.versionConstraint,
                catalog = catalogPackages,
            )
        } else {
            null
        }

        var conflict: VersionConflictReport? = null
        val chosenRuntime: InstalledRuntimeRecord?

        if (config.mode == RuntimeAssignmentMode.MANUAL && explicitAssigned != null) {
            // Priority 1: Explicit manual assignment by user
            chosenRuntime = explicitAssigned
            val reqType = requirement.detectedType
            val reqConstraint = requirement.versionConstraint
            if (reqType != null && explicitAssigned.entity.runtimeType != reqType) {
                conflict = VersionConflictReport(
                    hasConflict = true,
                    message = "Вручную выбран ${explicitAssigned.displayName}, но проект (${requirement.sourceFile}) требует ${reqType.name}",
                    requiredSpec = reqConstraint ?: reqType.name,
                    assignedVersion = explicitAssigned.entity.version,
                    matchingInstalledRuntimeId = matchingInstalled?.id,
                    suggestedCatalogPackageId = if (matchingInstalled == null) suggestedCatalog?.id else null,
                )
            } else if (!reqConstraint.isNullOrBlank() &&
                !matchesVersionConstraint(explicitAssigned.entity.version, reqConstraint)
            ) {
                conflict = VersionConflictReport(
                    hasConflict = true,
                    message = "Конфликт версий: назначен ${explicitAssigned.displayName}, а ${requirement.sourceFile} требует «$reqConstraint»",
                    requiredSpec = reqConstraint,
                    assignedVersion = explicitAssigned.entity.version,
                    matchingInstalledRuntimeId = matchingInstalled?.id,
                    suggestedCatalogPackageId = if (matchingInstalled == null) suggestedCatalog?.id else null,
                )
            }
        } else {
            // AUTO mode: explicit assigned > auto-detected requirement match > default of type
            val assignedMatchesReq = explicitAssigned != null &&
                (requirement.detectedType == null || explicitAssigned.entity.runtimeType == requirement.detectedType) &&
                (requirement.versionConstraint.isNullOrBlank() ||
                    matchesVersionConstraint(explicitAssigned.entity.version, requirement.versionConstraint))

            if (assignedMatchesReq) {
                chosenRuntime = explicitAssigned
            } else if (matchingInstalled != null) {
                chosenRuntime = matchingInstalled
                if (explicitAssigned != null && !requirement.versionConstraint.isNullOrBlank()) {
                    conflict = VersionConflictReport(
                        hasConflict = true,
                        message = "Ранее выбранный ${explicitAssigned.displayName} не подходит под «${requirement.versionConstraint}»; подходит ${matchingInstalled.displayName}",
                        requiredSpec = requirement.versionConstraint,
                        assignedVersion = explicitAssigned.entity.version,
                        matchingInstalledRuntimeId = matchingInstalled.id,
                    )
                }
            } else {
                chosenRuntime = explicitAssigned
                if (targetType != null) {
                    val reqDesc = requirement.versionConstraint ?: targetType.name
                    val existingAnyVersion = allInstalled.filter { it.entity.runtimeType == targetType }
                    val msg = if (existingAnyVersion.isEmpty()) {
                        "Для проекта не установлен Runtime $targetType${requirement.versionConstraint?.let { " ($it)" }.orEmpty()}"
                    } else {
                        "Установленные версии (${existingAnyVersion.joinToString { it.entity.version }}) не удовлетворяют требованию «$reqDesc» (${requirement.sourceFile ?: "конфигурация"})"
                    }
                    conflict = VersionConflictReport(
                        hasConflict = true,
                        message = msg,
                        requiredSpec = reqDesc,
                        assignedVersion = explicitAssigned?.entity?.version ?: existingAnyVersion.firstOrNull()?.entity?.version,
                        matchingInstalledRuntimeId = null,
                        suggestedCatalogPackageId = suggestedCatalog?.id,
                    )
                }
            }
        }

        return ProjectRuntimeResolution(
            projectId = project.id,
            config = config,
            requirement = requirement,
            effectiveRuntime = chosenRuntime,
            assignedProfiles = assignedRecords,
            primaryRuntimeId = effectivePrimaryId,
            conflict = conflict,
            recommendedInstallPackage = if (matchingInstalled == null) suggestedCatalog else null,
        )
    }

    private fun findBestMatchingInstalled(
        type: RuntimeType,
        constraint: String?,
        allInstalled: List<InstalledRuntimeRecord>,
        defaultId: String?,
    ): InstalledRuntimeRecord? {
        val candidates = allInstalled.filter { it.entity.runtimeType == type }
        if (candidates.isEmpty()) return null
        val filtered = if (constraint.isNullOrBlank()) {
            candidates
        } else {
            candidates.filter { matchesVersionConstraint(it.entity.version, constraint) }
        }
        if (filtered.isEmpty()) return null
        return filtered.firstOrNull { it.id == defaultId }
            ?: filtered.maxWithOrNull { a, b -> compareVersions(a.entity.version, b.entity.version) }
    }

    private fun findMatchingCatalogPackage(
        type: RuntimeType,
        constraint: String?,
        catalog: List<RuntimePackage>,
    ): RuntimePackage? {
        val byType = catalog.filter { it.runtimeType == type }
        if (byType.isEmpty()) return null
        if (constraint.isNullOrBlank()) {
            return byType.firstOrNull { it.isDefaultSuggested } ?: byType.first()
        }
        return byType.firstOrNull { matchesVersionConstraint(it.version, constraint) }
            ?: byType.firstOrNull { it.isDefaultSuggested }
            ?: byType.first()
    }

    private fun inferTypeFromProjectTypeField(projectType: String): RuntimeType? {
        val lower = projectType.lowercase()
        return when {
            lower.contains("python") -> RuntimeType.PYTHON
            lower.contains("node") -> RuntimeType.NODE
            lower.contains("web") -> RuntimeType.WEB
            lower.contains("shell") -> RuntimeType.SHELL
            else -> null
        }
    }

    companion object {
        fun matchesVersionConstraint(installedVersion: String, rawConstraint: String): Boolean {
            val installedNorm = installedVersion.trim().removePrefix("v")
            val constraint = rawConstraint.trim()
            if (constraint.isBlank() || constraint == "*") return true
            if (constraint.equals("bash", ignoreCase = true)) {
                return installedNorm.contains("5.") || installedNorm.contains("bash", ignoreCase = true)
            }

            // Support comma or space-separated range clauses like ">=3.10,<3.13" or ">=20 <=22"
            val clauses = constraint.split(',', ' ')
                .map { it.trim() }
                .filter { it.isNotEmpty() && it != "&&" }
            if (clauses.size > 1 && !constraint.contains("||")) {
                return clauses.all { matchesSingleClause(installedNorm, it) }
            }
            if (constraint.contains("||")) {
                return constraint.split("||").any { branch -> matchesVersionConstraint(installedNorm, branch) }
            }
            return matchesSingleClause(installedNorm, constraint)
        }

        private fun matchesSingleClause(installed: String, clause: String): Boolean {
            val c = clause.trim().removePrefix("v")
            return when {
                c.startsWith(">=") -> compareVersions(installed, c.removePrefix(">=").trim()) >= 0
                c.startsWith("<=") -> compareVersions(installed, c.removePrefix("<=").trim()) <= 0
                c.startsWith(">") -> compareVersions(installed, c.removePrefix(">").trim()) > 0
                c.startsWith("<") -> compareVersions(installed, c.removePrefix("<").trim()) < 0
                c.startsWith("==") -> matchesPrefixOrExact(installed, c.removePrefix("==").trim())
                c.startsWith("~=") || c.startsWith("~") -> {
                    val base = c.removePrefix("~=").removePrefix("~").trim()
                    val majorMinor = base.split('.').take(2).joinToString(".")
                    compareVersions(installed, base) >= 0 && installed.startsWith(majorMinor)
                }
                c.startsWith("^") -> {
                    val base = c.removePrefix("^").trim()
                    val major = base.substringBefore('.').toIntOrNull() ?: return true
                    compareVersions(installed, base) >= 0 &&
                        (installed.substringBefore('.').toIntOrNull() == major)
                }
                else -> matchesPrefixOrExact(installed, c)
            }
        }

        private fun matchesPrefixOrExact(installed: String, pattern: String): Boolean {
            val cleanPattern = pattern.removeSuffix(".x").removeSuffix(".*").trim()
            if (cleanPattern.isEmpty()) return true
            val instParts = installed.split('.').mapNotNull { it.takeWhile(Char::isDigit).toIntOrNull() }
            val patParts = cleanPattern.split('.').mapNotNull { it.takeWhile(Char::isDigit).toIntOrNull() }
            if (patParts.isEmpty()) return installed.equals(cleanPattern, ignoreCase = true)
            if (instParts.size < patParts.size) return false
            for (i in patParts.indices) {
                if (instParts[i] != patParts[i]) return false
            }
            return true
        }
    }
}
