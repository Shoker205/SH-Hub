package com.example.core.architecture

/**
 * Canonical identifiers for all 15 independent architectural modules of ST Hub.
 */
enum class ModuleId(val code: String) {
    PROJECT_CORE("CORE-01"),
    FILE_SYSTEM("CORE-02"),
    CODE_EDITOR("ENG-01"),
    GIT_MANAGER("ENG-02"),
    RUNTIME_MANAGER("ENG-03"),
    DEPENDENCY_MANAGER("ENG-04"),
    PROCESS_ENGINE("ENG-05"),
    TERMINAL_ENGINE("ENG-06"),
    HOSTING_ENGINE("ENG-07"),
    TUNNEL_ENGINE("ENG-08"),
    BACKUP_ENGINE("ENG-09"),
    RESOURCE_MONITOR("ENG-10"),
    NETWORK_MONITOR("ENG-11"),
    DEVICE_INTEGRATION("ENG-12"),
    ANDROID_PLATFORM("PLT-01"),
}

enum class ModuleLayer(val displayName: String) {
    CORE("Core"),
    ENGINE("Engine"),
    PLATFORM("Platform"),
}

enum class ModuleStatus {
    PLATFORM_ACTIVE,
    CONTRACT_READY,
}
