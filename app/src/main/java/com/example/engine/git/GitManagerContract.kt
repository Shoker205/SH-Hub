package com.example.engine.git

import com.example.core.architecture.EngineResult
import com.example.core.architecture.ExtensionPoint
import com.example.core.architecture.StHubComponent

enum class FileGitState {
    UNTRACKED,
    MODIFIED,
    STAGED,
    CONFLICTED,
}

data class GitFileEntry(
    val relativePath: String,
    val state: FileGitState,
)

data class RepoStatusSnapshot(
    val repositoryRoot: String,
    val branchName: String,
    val entries: List<GitFileEntry>,
    val isClean: Boolean,
)

interface GitCredentialExtension : ExtensionPoint {
    val providerId: String
}

/**
 * Contract for Git Manager: repository status, staging, commits, branches, and remote hooks.
 */
interface GitManagerContract : StHubComponent {
    suspend fun inspectStatus(repositoryRoot: String): EngineResult<RepoStatusSnapshot>
    suspend fun stagePaths(repositoryRoot: String, paths: List<String>): EngineResult<Unit>
    suspend fun commit(repositoryRoot: String, message: String): EngineResult<String>
    fun registerCredentialExtension(extension: GitCredentialExtension)
}
