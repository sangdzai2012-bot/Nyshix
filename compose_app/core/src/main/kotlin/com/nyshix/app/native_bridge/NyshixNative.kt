package com.nyshix.app.native_bridge

import android.util.Log

object NyshixNative {
    private const val TAG = "NyshixNative"
    @Volatile private var isLoaded = false
    @Volatile private var corePtr: Long = 0L

    init {
        try {
            System.loadLibrary("nyshix_core")
            isLoaded = true
            Log.i(TAG, "libnyshix_core.so loaded successfully")
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to load libnyshix_core.so", t)
        }
    }

    fun init(dataDir: String) {
        if (isLoaded && corePtr == 0L) {
            try {
                corePtr = nativeInitCore(dataDir)
                Log.i(TAG, "Nyshix core initialized with ptr=$corePtr")
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to init Nyshix core", t)
                corePtr = 0L
            }
        }
    }

    fun startServer(method: Int, adbPort: Int = 0): Boolean {
        if (!isLoaded || corePtr == 0L) return false
        return try {
            nativeServerStart(corePtr, method, adbPort) == 0
        } catch (t: Throwable) {
            Log.e(TAG, "nativeServerStart failed", t)
            false
        }
    }

    /**
     * Report that the daemon published a live Binder. This is the only path that promotes
     * the Rust state machine from Starting to Running, and it carries the real UID/PID and
     * SELinux context observed on the daemon side.
     */
    fun serverAttached(uid: Int, pid: Int, seContext: String, version: String): Boolean {
        if (!isLoaded || corePtr == 0L) return false
        return try {
            nativeServerAttached(corePtr, uid, pid, seContext, version) == 0
        } catch (t: Throwable) {
            Log.e(TAG, "nativeServerAttached failed", t)
            false
        }
    }

    fun stopServer(): Boolean {
        if (!isLoaded || corePtr == 0L) return false
        return try {
            nativeServerStop(corePtr) == 0
        } catch (t: Throwable) {
            Log.e(TAG, "nativeServerStop failed", t)
            false
        }
    }

    fun checkPermission(uid: Int): Boolean {
        if (!isLoaded || corePtr == 0L) return false
        return try {
            nativePermissionCheck(corePtr, uid) != 0
        } catch (t: Throwable) {
            Log.e(TAG, "nativePermissionCheck failed", t)
            false
        }
    }

    fun grantPermission(uid: Int, packageName: String, appName: String, onetime: Boolean): Boolean {
        if (!isLoaded || corePtr == 0L) return false
        return try {
            nativePermissionGrant(corePtr, uid, packageName, appName, if (onetime) 1 else 0) == 0
        } catch (t: Throwable) {
            Log.e(TAG, "nativePermissionGrant failed", t)
            false
        }
    }

    fun denyPermission(uid: Int, packageName: String, appName: String): Boolean {
        if (!isLoaded || corePtr == 0L) return false
        return try {
            nativePermissionDeny(corePtr, uid, packageName, appName) == 0
        } catch (t: Throwable) {
            Log.e(TAG, "nativePermissionDeny failed", t)
            false
        }
    }

    fun revokePermission(uid: Int): Boolean {
        if (!isLoaded || corePtr == 0L) return false
        return try {
            nativePermissionRevoke(corePtr, uid) == 0
        } catch (t: Throwable) {
            Log.e(TAG, "nativePermissionRevoke failed", t)
            false
        }
    }

    fun permissionsJson(): String {
        if (!isLoaded || corePtr == 0L) return "[]"
        return try {
            nativePermissionGetAll(corePtr) ?: "[]"
        } catch (t: Throwable) {
            Log.e(TAG, "nativePermissionGetAll failed", t)
            "[]"
        }
    }

    fun serverStatusJson(): String {
        if (!isLoaded || corePtr == 0L) return "{}"
        return try {
            nativeServerGetStatus(corePtr) ?: "{}"
        } catch (t: Throwable) {
            Log.e(TAG, "nativeServerGetStatus failed", t)
            "{}"
        }
    }

    // ── Shizuku server policy (answered for the shell-UID Binder endpoint) ───

    fun shizukuIsAllowed(uid: Int): Boolean {
        if (!isLoaded || corePtr == 0L) return false
        return try {
            nativeShizukuIsAllowed(corePtr, uid) != 0
        } catch (t: Throwable) {
            Log.e(TAG, "nativeShizukuIsAllowed failed", t)
            false
        }
    }

    fun shizukuAttach(uid: Int, pid: Int, packageName: String, apiVersion: Int): Boolean {
        if (!isLoaded || corePtr == 0L) return false
        return try {
            nativeShizukuAttach(corePtr, uid, pid, packageName, apiVersion) != 0
        } catch (t: Throwable) {
            Log.e(TAG, "nativeShizukuAttach failed", t)
            false
        }
    }

    fun shizukuRequestPermission(uid: Int, pid: Int, packageName: String, requestCode: Int): Boolean {
        if (!isLoaded || corePtr == 0L) return false
        return try {
            nativeShizukuRequestPermission(corePtr, uid, pid, packageName, requestCode) == 0
        } catch (t: Throwable) {
            Log.e(TAG, "nativeShizukuRequestPermission failed", t)
            false
        }
    }

    fun shizukuResolvePermission(uid: Int, requestCode: Int, granted: Boolean): String {
        if (!isLoaded || corePtr == 0L) return "[]"
        return try {
            nativeShizukuResolvePermission(corePtr, uid, requestCode, if (granted) 1 else 0) ?: "[]"
        } catch (t: Throwable) {
            Log.e(TAG, "nativeShizukuResolvePermission failed", t)
            "[]"
        }
    }

    fun shizukuSetAllowed(uid: Int, granted: Boolean): String {
        if (!isLoaded || corePtr == 0L) return "[]"
        return try {
            nativeShizukuSetAllowed(corePtr, uid, if (granted) 1 else 0) ?: "[]"
        } catch (t: Throwable) {
            Log.e(TAG, "nativeShizukuSetAllowed failed", t)
            "[]"
        }
    }

    fun shizukuClientsJson(): String {
        if (!isLoaded || corePtr == 0L) return "[]"
        return try {
            nativeShizukuClients(corePtr) ?: "[]"
        } catch (t: Throwable) {
            Log.e(TAG, "nativeShizukuClients failed", t)
            "[]"
        }
    }

    // ── Native methods ──────────────────────────────────────────────────
    private external fun nativeInitCore(dataDir: String): Long
    private external fun nativeFreeCore(ptr: Long)
    private external fun nativeServerStart(ptr: Long, method: Int, adbPort: Int): Int
    private external fun nativeServerAttached(ptr: Long, uid: Int, pid: Int, seContext: String, version: String): Int
    private external fun nativeServerStop(ptr: Long): Int
    private external fun nativePermissionCheck(ptr: Long, uid: Int): Int
    private external fun nativePermissionGrant(ptr: Long, uid: Int, packageName: String, appName: String, onetime: Int): Int
    private external fun nativePermissionDeny(ptr: Long, uid: Int, packageName: String, appName: String): Int
    private external fun nativePermissionRevoke(ptr: Long, uid: Int): Int
    private external fun nativePermissionGetAll(ptr: Long): String?
    private external fun nativeServerGetStatus(ptr: Long): String?
    private external fun nativeShizukuIsAllowed(ptr: Long, uid: Int): Int
    private external fun nativeShizukuAttach(ptr: Long, uid: Int, pid: Int, packageName: String, apiVersion: Int): Int
    private external fun nativeShizukuRequestPermission(ptr: Long, uid: Int, pid: Int, packageName: String, requestCode: Int): Int
    private external fun nativeShizukuResolvePermission(ptr: Long, uid: Int, requestCode: Int, granted: Int): String?
    private external fun nativeShizukuSetAllowed(ptr: Long, uid: Int, granted: Int): String?
    private external fun nativeShizukuClients(ptr: Long): String?
}
