package com.example.data.local.model

enum class ProjectStorageType {
    INTERNAL,
    EXTERNAL_LINKED,
}

enum class ProjectStatus {
    INITIALIZING,
    READY,
    RUNNING,
    ARCHIVED,
    ERROR,
}

enum class RuntimeType {
    PYTHON,
    NODE,
    WEB,
    SHELL,
}

enum class RuntimeInstallStatus {
    NOT_INSTALLED,
    INSTALLING,
    INSTALLED,
    VERIFIED,
    CORRUPTED,
    FAILED,
}

enum class ProcessLifecycleStatus {
    CREATED,
    STARTING,
    RUNNING,
    STOPPING,
    STOPPED,
    EXITED,
    CRASHED,
    RESTARTING,
    FAILED,
}

enum class RestartPolicy {
    NEVER,
    ON_FAILURE,
    ALWAYS,
}

enum class ServerStatus {
    STOPPED,
    STARTING,
    LISTENING,
    ERROR,
}

enum class NetworkExposure {
    LOOPBACK_ONLY,
    LAN,
    TUNNEL_ONLY,
}

enum class TunnelStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    ERROR,
}

enum class GitAuthType {
    NONE,
    HTTPS_TOKEN_REF,
    SSH_KEY_REF,
}

enum class DependencyInstallStatus {
    DECLARED,
    RESOLVING,
    INSTALLED,
    OUTDATED,
    FAILED,
}

enum class BackupType {
    FULL_ARCHIVE,
    INCREMENTAL,
    CONFIG_ONLY,
}

enum class IntegrityStatus {
    UNVERIFIED,
    VALID,
    CHECKSUM_MISMATCH,
    MISSING_FILE,
}

enum class SyncState {
    IN_SYNC,
    PENDING_CHANGES,
    SYNCING,
    CONFLICT,
    ERROR,
}

enum class SecretType {
    API_TOKEN,
    GIT_CREDENTIAL,
    SSH_PRIVATE_KEY,
    TUNNEL_AUTH,
    ENV_SECRET,
}

enum class PermissionState {
    NOT_REQUESTED,
    GRANTED,
    DENIED,
    REVOKED,
}

enum class AuditOutcome {
    ALLOWED,
    DENIED,
    ERROR,
}

enum class ConflictResolutionState {
    OPEN,
    KEEP_LOCAL,
    KEEP_SOURCE,
    MERGED,
}
