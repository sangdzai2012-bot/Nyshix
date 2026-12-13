package com.nyshix.app.core

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings

/** Device diagnostics plus the elevated power/DPI actions. */
object DeviceInfoRepository {

    fun read(context: Context): DeviceSnapshot {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val level = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1

        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)

        return DeviceSnapshot(
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            brand = Build.BRAND,
            board = Build.BOARD,
            androidVersion = Build.VERSION.RELEASE,
            sdkInt = Build.VERSION.SDK_INT,
            securityPatch = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Build.VERSION.SECURITY_PATCH
            } else {
                "N/A"
            },
            supportedAbis = Build.SUPPORTED_ABIS.joinToString(", "),
            batteryLevel = if (level in 0..100) level else -1,
            isCharging = bm?.isCharging ?: false,
            totalRamMb = memInfo.totalMem / (1024 * 1024),
            freeRamMb = memInfo.availMem / (1024 * 1024),
            isRooted = ServerController.suBinaryPresent(),
            selinuxStatus = ServerController.readSeLinux(),
        )
    }

    fun reboot(context: Context, mode: String): Boolean {
        val command = when (mode) {
            "recovery" -> "reboot recovery"
            "bootloader" -> "reboot bootloader"
            else -> "reboot"
        }
        return ServerController.runPrivileged(context, command)
    }

    fun setDensity(context: Context, density: Int): Boolean {
        if (density !in 120..800) return false
        return ServerController.runPrivileged(context, "wm density $density")
    }

    fun resetDensity(context: Context): Boolean =
        ServerController.runPrivileged(context, "wm density reset")

    fun openDeveloperSettings(context: Context): Boolean = try {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            },
        )
        true
    } catch (_: Throwable) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_SETTINGS).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                },
            )
            true
        } catch (_: Throwable) {
            false
        }
    }
}
