package com.nyshix.app.core

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.util.Base64
import com.nyshix.app.native_bridge.NyshixNative
import com.nyshix.app.services.NyshixShizuku
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap

/** Package scan, launcher icons and the Shizuku client/grant view. */
object AppRepository {
    /** Launcher icons are expensive to rasterise; render each package once. */
    private val iconCache = ConcurrentHashMap<String, String>()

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
        val pm = app.packageManager
        val records = permissionRecords()
        val byUid = HashMap<Int, JSONObject>()
        for (i in 0 until records.length()) {
            val record = records.optJSONObject(i) ?: continue
            byUid[record.optInt("uid")] = record
        }

        return NyshixShizuku.clientApps(app).map { client ->
            val info = runCatching {
                pm.getApplicationInfo(client.packageName, 0)
            }.getOrNull()
            val record = byUid[client.uid]
            val rustStatus = record?.optString("status")
            val status = if (client.granted) {
                if (rustStatus != "Granted") {
                    NyshixNative.grantPermission(client.uid, client.packageName, client.appName, false)
                }
                "authorized"
            } else {
                when (rustStatus) {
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
                icon = info?.let { iconFor(pm, client.packageName, it) },
            )
        }
    }

    fun grant(context: Context, uid: Int, packageName: String, appName: String, onetime: Boolean = false): Boolean {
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

    // ── icons ───────────────────────────────────────────────────────────────

    private fun appIconBase64(pm: PackageManager, info: ApplicationInfo): String? = try {
        val drawable = pm.getApplicationIcon(info)
        val raw = (drawable as? BitmapDrawable)?.bitmap
        val bitmap = when {
            raw == null -> Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).also { bmp ->
                val canvas = Canvas(bmp)
                drawable.setBounds(0, 0, canvas.width, canvas.height)
                drawable.draw(canvas)
            }
            raw.width > 64 || raw.height > 64 ->
                Bitmap.createScaledBitmap(raw, 64, 64, true)
            else -> raw
        }
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 90, out)
        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    } catch (_: Throwable) {
        null
    }

    private fun iconFor(pm: PackageManager, packageName: String, info: ApplicationInfo): String? {
        val cached = iconCache[packageName]
        if (cached != null) return cached.ifEmpty { null }
        val encoded = appIconBase64(pm, info) ?: ""
        iconCache[packageName] = encoded
        return encoded.ifEmpty { null }
    }
}
