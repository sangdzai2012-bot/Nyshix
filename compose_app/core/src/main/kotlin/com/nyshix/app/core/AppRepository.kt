package com.nyshix.app.core

import android.content.Context
import android.content.pm.ApplicationInfo
import com.nyshix.app.native_bridge.NyshixNative
import com.nyshix.app.services.NyshixShizuku
import com.nyshix.app.services.NyshixStarter
import org.json.JSONArray
import org.json.JSONObject

/** Package scan and the Shizuku client/grant view. */
object AppRepository {

    fun permissionRecords(): JSONArray = try {
        JSONArray(NyshixNative.permissionsJson())
    } catch (_: Throwable) {
        JSONArray()
    }

    fun permissionCounts(): PermissionCounts {
        val records = permissionRecords()
        var authorized = 0
        var pending = 0
        var denied = 0
        for (i in 0 until records.length()) {
            when (records.optJSONObject(i)?.optString("status")) {
                "Granted" -> authorized++
                "Pending" -> pending++
                "Denied", "Revoked" -> denied++
            }
        }
        return PermissionCounts(authorized, pending, denied)
    }

    /**
     * Every installed app, joined with the permission store by UID. Blocking.
     * Icons are not rendered here: rasterising one icon per package made the
     * scan take many seconds, so the UI loads them lazily by package name.
     */
    fun installedApps(context: Context): List<AppEntry> {
        val pm = context.applicationContext.packageManager
        val installed = pm.getInstalledPackages(0)
        val records = permissionRecords()
        val byUid = HashMap<Int, JSONObject>()
        for (i in 0 until records.length()) {
            val record = records.optJSONObject(i) ?: continue
            byUid[record.optInt("uid")] = record
        }

        return installed.mapNotNull { pkg ->
            val info = pkg.applicationInfo ?: return@mapNotNull null
            val record = byUid[info.uid]
            AppEntry(
                uid = info.uid,
                packageName = pkg.packageName,
                appName = runCatching {
                    pm.getApplicationLabel(info).toString()
                }.getOrDefault(pkg.packageName),
                version = pkg.versionName ?: "1.0",
                isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                status = when (record?.optString("status")) {
                    "Granted" -> "authorized"
                    "Denied" -> "denied"
                    "Pending" -> "pending"
                    "Revoked" -> "revoked"
                    else -> "notRequested"
                },
                isOnetime = record?.optBoolean("is_onetime") ?: false,
                icon = null,
            )
        }
    }

    /** Only apps that use the Shizuku API, synced with Shizuku + Rust permission store. Blocking. */
    fun permissionApps(context: Context): List<AppEntry> {
        val app = context.applicationContext
        val records = permissionRecords()
        val byUid = HashMap<Int, JSONObject>()
        for (i in 0 until records.length()) {
            val record = records.optJSONObject(i) ?: continue
            byUid[record.optInt("uid")] = record
        }
        val shizukuUp = NyshixShizuku.isAvailable

        return NyshixShizuku.clientApps(app).map { client ->
            val record = byUid[client.uid]
            val rustStatus = record?.optString("status")
            val status = when {
                client.granted -> {
                    if (rustStatus != "Granted") {
                        NyshixNative.grantPermission(client.uid, client.packageName, client.appName, false)
                    }
                    "authorized"
                }
                client.denied -> {
                    if (rustStatus != "Denied") {
                        NyshixNative.denyPermission(client.uid, client.packageName, client.appName)
                    }
                    "denied"
                }
                shizukuUp && rustStatus == "Granted" -> {
                    // Server revoked this UID (e.g. from another surface); keep Rust counts in sync.
                    NyshixNative.revokePermission(client.uid)
                    "revoked"
                }
                else -> when (rustStatus) {
                    "Denied" -> "denied"
                    "Pending" -> "pending"
                    "Revoked" -> "revoked"
                    else -> "notRequested"
                }
            }
            AppEntry(
                uid = client.uid,
                packageName = client.packageName,
                appName = client.appName,
                version = client.version,
                isSystem = client.isSystem,
                status = status,
                isOnetime = record?.optBoolean("is_onetime") ?: false,
                // Icons are loaded lazily by AppIcon directly from PackageManager into one bounded LRU cache.
                icon = null,
            )
        }
    }

    fun grant(context: Context, uid: Int, packageName: String, appName: String, onetime: Boolean = false): Boolean {
        if (!NyshixShizuku.isAvailable && NyshixStarter.isReady) {
            NyshixShizuku.ensureServer(context)
        }
        val shizukuOk = NyshixShizuku.setAllowed(uid, true)
        val nativeOk = NyshixNative.grantPermission(uid, packageName, appName, onetime)
        return shizukuOk || nativeOk
    }

    fun revoke(uid: Int, packageName: String = "", appName: String = ""): Boolean {
        val shizukuOk = NyshixShizuku.setAllowed(uid, false)
        val nativeOk = NyshixNative.revokePermission(uid)
        if (!nativeOk && packageName.isNotBlank()) {
            NyshixNative.denyPermission(uid, packageName, appName.ifBlank { packageName })
        }
        return shizukuOk || nativeOk
    }
}
