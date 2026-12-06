package com.example.platform.android

/**
 * Architectural contract for future Foreground Services (Process, Hosting, Tunnel).
 * Stage 1 defines channel identifiers and execution modes without starting background services.
 */
object StHubServiceContract {
    const val CHANNEL_PROCESS_SUPERVISOR = "sthub_process_supervisor"
    const val CHANNEL_HOSTING_SERVER = "sthub_hosting_server"
    const val CHANNEL_TUNNEL_LINK = "sthub_tunnel_link"

    const val NOTIFICATION_ID_PROCESS = 1001
    const val NOTIFICATION_ID_HOSTING = 1002
    const val NOTIFICATION_ID_TUNNEL = 1003
}
