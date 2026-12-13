package com.nyshix.app.core

/** Snapshot of the Rust server state machine, as shown by the UI. */
data class ServerStatus(
    val status: String = "Stopped",
    val startMethod: String = "Wireless Debugging",
    val uid: Int? = null,
    val pid: Int? = null,
    val version: String = ServerController.APP_VERSION,
    val uptimeSecs: Long = 0L,
    val seContext: String? = null,
    val errorMessage: String? = null,
    val isPaired: Boolean = false,
    val authorizedAppsCount: Int = 0,
    val pendingAppsCount: Int = 0,
    val deniedAppsCount: Int = 0,
) {
    val isRunning: Boolean
        get() = status.equals("Running", ignoreCase = true)
}

/** Grant-state totals shown on Home. */
data class PermissionCounts(
    val authorized: Int = 0,
    val pending: Int = 0,
    val denied: Int = 0,
)

/** One installed app, optionally with the Shizuku grant state. */
data class AppEntry(
    val uid: Int,
    val packageName: String,
    val appName: String,
    val version: String,
    val isSystem: Boolean,
    val status: String,
    val isOnetime: Boolean,
    val icon: String?,
)

/** Result of one shell command, matching the starter's reply. */
data class ShellOutput(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val privileged: Boolean = false,
    val blocked: Boolean = false,
)

/** Device information collected from Android APIs. */
data class DeviceSnapshot(
    val manufacturer: String,
    val model: String,
    val brand: String,
    val board: String,
    val androidVersion: String,
    val sdkInt: Int,
    val securityPatch: String,
    val supportedAbis: String,
    val batteryLevel: Int,
    val isCharging: Boolean,
    val totalRamMb: Long,
    val freeRamMb: Long,
    val isRooted: Boolean,
    val selinuxStatus: String,
)
