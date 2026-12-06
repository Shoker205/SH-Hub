package com.example.core.architecture

/**
 * Central registry holding architectural boundaries and runtime component bindings.
 * Stage 1 registers platform capabilities and exposes typed extension points for Stage 2+.
 */
class ModuleRegistry(
    val descriptors: List<ModuleDescriptor> = StHubArchitectureBlueprint.descriptors,
) {
    private val components = LinkedHashMap<ModuleId, StHubComponent>()

    fun registerComponent(component: StHubComponent) {
        components[component.id] = component
    }

    inline fun <reified T : StHubComponent> resolveComponent(id: ModuleId): T? =
        getRawComponent(id) as? T

    fun getRawComponent(id: ModuleId): StHubComponent? = components[id]

    fun registeredModuleIds(): Set<ModuleId> = components.keys.toSet()
}

object StHubArchitectureBlueprint {
    val descriptors: List<ModuleDescriptor> = listOf(
        ModuleDescriptor(
            id = ModuleId.PROJECT_CORE,
            title = "Project Core",
            layer = ModuleLayer.CORE,
            packageName = "com.example.core.project",
            responsibility = "Manages project registry, workspace metadata, active project context, and lifecycle hooks.",
            interactsWith = listOf(
                ModuleId.FILE_SYSTEM,
                ModuleId.GIT_MANAGER,
                ModuleId.RUNTIME_MANAGER,
                ModuleId.DEPENDENCY_MANAGER,
                ModuleId.BACKUP_ENGINE,
            ),
            providedContracts = listOf("ProjectCoreContract", "ProjectDescriptor", "WorkspaceProfile"),
            requiredDependencies = listOf("Coroutines", "Room + KSP (Stage 2)"),
            status = ModuleStatus.CONTRACT_READY,
        ),
        ModuleDescriptor(
            id = ModuleId.FILE_SYSTEM,
            title = "File System",
            layer = ModuleLayer.CORE,
            packageName = "com.example.core.filesystem",
            responsibility = "Provides sandboxed workspace I/O, tree traversal, file watching, and SAF document bridging without Termux.",
            interactsWith = listOf(
                ModuleId.ANDROID_PLATFORM,
                ModuleId.PROJECT_CORE,
                ModuleId.CODE_EDITOR,
                ModuleId.GIT_MANAGER,
                ModuleId.BACKUP_ENGINE,
            ),
            providedContracts = listOf("FileSystemContract", "WorkspaceNode", "FileChangeEvent"),
            requiredDependencies = listOf("java.nio.file (API 26+)", "Coroutines Flow"),
            status = ModuleStatus.PLATFORM_ACTIVE,
        ),
        ModuleDescriptor(
            id = ModuleId.CODE_EDITOR,
            title = "Code Editor",
            layer = ModuleLayer.ENGINE,
            packageName = "com.example.engine.editor",
            responsibility = "Manages text buffers, undo/redo history, diagnostics slots, and syntax token hooks.",
            interactsWith = listOf(
                ModuleId.FILE_SYSTEM,
                ModuleId.PROJECT_CORE,
                ModuleId.GIT_MANAGER,
                ModuleId.RUNTIME_MANAGER,
            ),
            providedContracts = listOf("CodeEditorContract", "EditorBufferSession", "SyntaxTokenizerExtension"),
            requiredDependencies = listOf("Sora Editor 0.24.4", "Coroutines"),
            status = ModuleStatus.PLATFORM_ACTIVE,
        ),
        ModuleDescriptor(
            id = ModuleId.GIT_MANAGER,
            title = "Git Manager",
            layer = ModuleLayer.ENGINE,
            packageName = "com.example.engine.git",
            responsibility = "Defines local repository status, staging, commit, branch, diff, and remote transport contracts.",
            interactsWith = listOf(
                ModuleId.FILE_SYSTEM,
                ModuleId.PROJECT_CORE,
                ModuleId.NETWORK_MONITOR,
                ModuleId.DEVICE_INTEGRATION,
            ),
            providedContracts = listOf("GitManagerContract", "RepoStatusSnapshot", "GitCredentialExtension"),
            requiredDependencies = listOf("Coroutines", "Git Engine (Stage 3+, e.g. JGit/libgit2)"),
            status = ModuleStatus.CONTRACT_READY,
        ),
        ModuleDescriptor(
            id = ModuleId.RUNTIME_MANAGER,
            title = "Runtime Manager",
            layer = ModuleLayer.ENGINE,
            packageName = "com.example.engine.runtime",
            responsibility = "Tracks installed runtimes, ABI compatibility (ARM64-first), environment variables, and toolchain verification.",
            interactsWith = listOf(
                ModuleId.FILE_SYSTEM,
                ModuleId.ANDROID_PLATFORM,
                ModuleId.DEPENDENCY_MANAGER,
                ModuleId.PROCESS_ENGINE,
            ),
            providedContracts = listOf("RuntimeManagerContract", "RuntimeDescriptor", "RuntimeProviderExtension"),
            requiredDependencies = listOf("Coroutines", "Android ABI & Private Binaries"),
            status = ModuleStatus.PLATFORM_ACTIVE,
        ),
        ModuleDescriptor(
            id = ModuleId.DEPENDENCY_MANAGER,
            title = "Dependency Manager",
            layer = ModuleLayer.ENGINE,
            packageName = "com.example.engine.dependency",
            responsibility = "Resolves manifest declarations, lockfiles, and package install plans per project ecosystem.",
            interactsWith = listOf(
                ModuleId.PROJECT_CORE,
                ModuleId.FILE_SYSTEM,
                ModuleId.RUNTIME_MANAGER,
                ModuleId.PROCESS_ENGINE,
                ModuleId.NETWORK_MONITOR,
            ),
            providedContracts = listOf("DependencyManagerContract", "DependencyManifest", "PackageAdapterExtension"),
            requiredDependencies = listOf("Coroutines", "OkHttp/Retrofit (Future Stage)"),
            status = ModuleStatus.CONTRACT_READY,
        ),
        ModuleDescriptor(
            id = ModuleId.PROCESS_ENGINE,
            title = "Process Engine",
            layer = ModuleLayer.ENGINE,
            packageName = "com.example.engine.process",
            responsibility = "Supervises native child processes, stdin/stdout/stderr streams, signals, and foreground execution binding.",
            interactsWith = listOf(
                ModuleId.RUNTIME_MANAGER,
                ModuleId.TERMINAL_ENGINE,
                ModuleId.HOSTING_ENGINE,
                ModuleId.TUNNEL_ENGINE,
                ModuleId.RESOURCE_MONITOR,
                ModuleId.ANDROID_PLATFORM,
            ),
            providedContracts = listOf("ProcessEngineContract", "ProcessSpec", "ProcessHandle"),
            requiredDependencies = listOf("Coroutines Flow", "Foreground Service API"),
            status = ModuleStatus.CONTRACT_READY,
        ),
        ModuleDescriptor(
            id = ModuleId.TERMINAL_ENGINE,
            title = "Terminal Engine",
            layer = ModuleLayer.ENGINE,
            packageName = "com.example.engine.terminal",
            responsibility = "Abstracts interactive terminal sessions, PTY/stream routing, ANSI buffer state, and working-dir binding.",
            interactsWith = listOf(
                ModuleId.PROCESS_ENGINE,
                ModuleId.PROJECT_CORE,
                ModuleId.FILE_SYSTEM,
                ModuleId.RUNTIME_MANAGER,
            ),
            providedContracts = listOf("TerminalEngineContract", "TerminalSession", "PtyBackendExtension"),
            requiredDependencies = listOf("Coroutines Flow", "JNI/PTY Bridge (Future Stage)"),
            status = ModuleStatus.CONTRACT_READY,
        ),
        ModuleDescriptor(
            id = ModuleId.HOSTING_ENGINE,
            title = "Hosting Engine",
            layer = ModuleLayer.ENGINE,
            packageName = "com.example.engine.hosting",
            responsibility = "Orchestrates local/LAN servers, port binding, lifecycle health checks, and background service attachment.",
            interactsWith = listOf(
                ModuleId.PROCESS_ENGINE,
                ModuleId.FILE_SYSTEM,
                ModuleId.NETWORK_MONITOR,
                ModuleId.TUNNEL_ENGINE,
                ModuleId.ANDROID_PLATFORM,
            ),
            providedContracts = listOf("HostingEngineContract", "ServerEndpointSpec", "ServerRuntimeExtension"),
            requiredDependencies = listOf("Coroutines Flow", "Foreground Service API"),
            status = ModuleStatus.CONTRACT_READY,
        ),
        ModuleDescriptor(
            id = ModuleId.TUNNEL_ENGINE,
            title = "Tunnel Engine",
            layer = ModuleLayer.ENGINE,
            packageName = "com.example.engine.tunnel",
            responsibility = "Controls port forwarding, reverse tunnels, endpoint state, and secure transport adapters.",
            interactsWith = listOf(
                ModuleId.HOSTING_ENGINE,
                ModuleId.PROCESS_ENGINE,
                ModuleId.NETWORK_MONITOR,
                ModuleId.ANDROID_PLATFORM,
            ),
            providedContracts = listOf("TunnelEngineContract", "TunnelSpec", "TunnelProviderExtension"),
            requiredDependencies = listOf("Coroutines Flow", "Foreground / VPN Service APIs"),
            status = ModuleStatus.CONTRACT_READY,
        ),
        ModuleDescriptor(
            id = ModuleId.BACKUP_ENGINE,
            title = "Backup Engine",
            layer = ModuleLayer.ENGINE,
            packageName = "com.example.engine.backup",
            responsibility = "Handles workspace archive snapshots, integrity verification, and portable export/restore workflows.",
            interactsWith = listOf(
                ModuleId.PROJECT_CORE,
                ModuleId.FILE_SYSTEM,
                ModuleId.ANDROID_PLATFORM,
            ),
            providedContracts = listOf("BackupEngineContract", "BackupSnapshot", "ArchiveCodecExtension"),
            requiredDependencies = listOf("java.util.zip", "SAF / Coroutines"),
            status = ModuleStatus.CONTRACT_READY,
        ),
        ModuleDescriptor(
            id = ModuleId.RESOURCE_MONITOR,
            title = "Resource Monitor",
            layer = ModuleLayer.ENGINE,
            packageName = "com.example.engine.monitor",
            responsibility = "Streams CPU, RAM, thermal, battery, storage, and managed process resource telemetry.",
            interactsWith = listOf(
                ModuleId.ANDROID_PLATFORM,
                ModuleId.PROCESS_ENGINE,
                ModuleId.PROJECT_CORE,
            ),
            providedContracts = listOf("ResourceMonitorContract", "SystemResourceSample"),
            requiredDependencies = listOf("Coroutines Flow", "ActivityManager / BatteryManager"),
            status = ModuleStatus.CONTRACT_READY,
        ),
        ModuleDescriptor(
            id = ModuleId.NETWORK_MONITOR,
            title = "Network Monitor",
            layer = ModuleLayer.ENGINE,
            packageName = "com.example.engine.monitor",
            responsibility = "Observes network transport state, local interfaces/IPs, and active socket/port availability.",
            interactsWith = listOf(
                ModuleId.ANDROID_PLATFORM,
                ModuleId.HOSTING_ENGINE,
                ModuleId.TUNNEL_ENGINE,
                ModuleId.GIT_MANAGER,
                ModuleId.DEPENDENCY_MANAGER,
            ),
            providedContracts = listOf("NetworkMonitorContract", "NetworkSnapshot"),
            requiredDependencies = listOf("Coroutines Flow", "ConnectivityManager"),
            status = ModuleStatus.CONTRACT_READY,
        ),
        ModuleDescriptor(
            id = ModuleId.DEVICE_INTEGRATION,
            title = "Device Integration Engine",
            layer = ModuleLayer.ENGINE,
            packageName = "com.example.engine.device",
            responsibility = "Connects Android hardware & OS capabilities (keystore, notifications, clipboard, wake locks, OEM bridges).",
            interactsWith = listOf(
                ModuleId.ANDROID_PLATFORM,
                ModuleId.PROCESS_ENGINE,
                ModuleId.HOSTING_ENGINE,
                ModuleId.TUNNEL_ENGINE,
            ),
            providedContracts = listOf("DeviceIntegrationContract", "DeviceCapability", "HardwareBridgeExtension"),
            requiredDependencies = listOf("Android SDK", "Coroutines"),
            status = ModuleStatus.CONTRACT_READY,
        ),
        ModuleDescriptor(
            id = ModuleId.ANDROID_PLATFORM,
            title = "Android Platform Layer",
            layer = ModuleLayer.PLATFORM,
            packageName = "com.example.platform.android",
            responsibility = "Isolates Android Context, ABI inspection, app-private directories, permissions, and Foreground Service contracts.",
            interactsWith = listOf(
                ModuleId.FILE_SYSTEM,
                ModuleId.RUNTIME_MANAGER,
                ModuleId.PROCESS_ENGINE,
                ModuleId.HOSTING_ENGINE,
                ModuleId.TUNNEL_ENGINE,
                ModuleId.RESOURCE_MONITOR,
                ModuleId.NETWORK_MONITOR,
                ModuleId.DEVICE_INTEGRATION,
            ),
            providedContracts = listOf("AndroidPlatformContract", "DeviceEnvironmentSnapshot", "StHubServiceContract"),
            requiredDependencies = listOf("androidx.core:core-ktx", "Android SDK 26+"),
            status = ModuleStatus.PLATFORM_ACTIVE,
        ),
    )
}
