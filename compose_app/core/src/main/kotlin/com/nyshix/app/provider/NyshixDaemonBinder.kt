package com.nyshix.app.provider

import android.content.Intent
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import android.util.Log
import com.nyshix.app.native_bridge.NyshixNative
import com.nyshix.app.services.ShellResult

/**
 * Binder endpoint that represents the running Nyshix daemon.
 *
 * The binder itself lives in the manager process, but it is only registered once a
 * shell-UID starter is attached ([com.nyshix.app.services.NyshixStarter]); every
 * privileged transaction is forwarded to that starter, so the endpoint never advertises
 * capabilities the daemon does not actually have.
 *
 * Clients are ordinary Shizuku-API apps, so the transaction numbers and parcel layouts
 * follow `moe.shizuku.server.IShizukuService` (API 13): 2 = getVersion, 3 = getUid,
 * 4 = checkPermission, 14 = requestPermission, 15 = checkSelfPermission,
 * 16 = shouldShowRequestPermissionRationale, 17/18 = attachApplication, 100 = exit.
 * The grant state is also pushed through `IShizukuApplication.bindApplication`, which is
 * what makes `Shizuku.checkSelfPermission()` report GRANTED right after the user allows.
 */
class NyshixDaemonBinder(
    private val versionName: String,
    private val statusJson: () -> String,
    private val exec: (String) -> ShellResult?,
) : Binder() {

    companion object {
        private const val TAG = "NyshixDaemonBinder"

        const val DESCRIPTOR = "moe.shizuku.server.IShizukuService"
        private const val APPLICATION_DESCRIPTOR = "moe.shizuku.server.IShizukuApplication"

        /** `ShizukuApiConstants.SERVER_VERSION` / `SERVER_PATCH_VERSION`. */
        private const val SERVER_VERSION = 13
        private const val SERVER_PATCH_VERSION = 6

        private const val TRANSACTION_GET_VERSION = 2
        private const val TRANSACTION_GET_UID = 3
        private const val TRANSACTION_CHECK_PERMISSION = 4
        private const val TRANSACTION_GET_SELINUX_CONTEXT = 8
        private const val TRANSACTION_GET_SYSTEM_PROPERTY = 9
        private const val TRANSACTION_SET_SYSTEM_PROPERTY = 10
        private const val TRANSACTION_REQUEST_PERMISSION = 14
        private const val TRANSACTION_CHECK_SELF_PERMISSION = 15
        private const val TRANSACTION_SHOULD_SHOW_RATIONALE = 16
        private const val TRANSACTION_ATTACH_APPLICATION = 17
        private const val TRANSACTION_ATTACH_APPLICATION_V13 = 18
        private const val TRANSACTION_EXIT = 100
        private const val TRANSACTION_ATTACH_USER_SERVICE = 101
        private const val TRANSACTION_DISPATCH_PACKAGE_CHANGED = 102

        // Nyshix-specific extras, kept out of the Shizuku range.
        const val TRANSACTION_PING = 200
        const val TRANSACTION_GET_SERVER_STATUS = 201
        const val TRANSACTION_EXEC = 202

        private const val EXIT_NOT_ALLOWED = -13
        private const val EXIT_NO_CHANNEL = -14

        private const val KEY_VERSION = "shizuku:attach-reply-version"
        private const val KEY_PATCH_VERSION = "shizuku:attach-reply-patch-version"
        private const val KEY_UID = "shizuku:attach-reply-uid"
        private const val KEY_SECONTEXT = "shizuku:attach-reply-secontext"
        private const val KEY_GRANTED = "shizuku:attach-reply-permission-granted"
        private const val KEY_RATIONALE = "shizuku:attach-reply-should-show-request-permission-rationale"
        private const val KEY_RESULT_ALLOWED = "shizuku:request-permission-reply-allowed"

        private const val TRANSACTION_BIND_APPLICATION = 1
        private const val TRANSACTION_REQUEST_PERMISSION_RESULT = 2

        private val applications = HashMap<Int, IBinder>()

        private fun isAllowed(uid: Int): Boolean =
            uid == Process.myUid() || NyshixNative.checkPermission(uid)

        /**
         * Re-publish the daemon's view of [uid] to its attached Shizuku client, so a grant
         * or revoke made in the Nyshix UI is visible without waiting for a re-attach.
         */
        fun refreshApplicationPermission(uid: Int, granted: Boolean, requestCode: Int? = null) {
            val application = synchronized(applications) { applications[uid] } ?: return
            sendBindApplication(application, granted)
            if (requestCode != null) sendPermissionResult(application, requestCode, granted)
        }

        private fun sendBindApplication(application: IBinder, granted: Boolean) {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                val args = Bundle().apply {
                    putInt(KEY_VERSION, SERVER_VERSION)
                    putInt(KEY_PATCH_VERSION, SERVER_PATCH_VERSION)
                    putInt(KEY_UID, 2000)
                    putString(KEY_SECONTEXT, "u:r:shell:s0")
                    putBoolean(KEY_GRANTED, granted)
                    putBoolean(KEY_RATIONALE, !granted)
                }
                data.writeInterfaceToken(APPLICATION_DESCRIPTOR)
                data.writeInt(1)
                args.writeToParcel(data, 0)
                application.transact(TRANSACTION_BIND_APPLICATION, data, reply, 0)
            } catch (t: Throwable) {
                Log.w(TAG, "bindApplication failed: ${t.message}")
            } finally {
                reply.recycle()
                data.recycle()
            }
        }

        private fun sendPermissionResult(application: IBinder, requestCode: Int, granted: Boolean) {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                val args = Bundle().apply { putBoolean(KEY_RESULT_ALLOWED, granted) }
                data.writeInterfaceToken(APPLICATION_DESCRIPTOR)
                data.writeInt(requestCode)
                data.writeInt(1)
                args.writeToParcel(data, 0)
                application.transact(TRANSACTION_REQUEST_PERMISSION_RESULT, data, reply, 0)
            } catch (t: Throwable) {
                Log.w(TAG, "dispatchRequestPermissionResult failed: ${t.message}")
            } finally {
                reply.recycle()
                data.recycle()
            }
        }
    }

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        when (code) {
            TRANSACTION_PING -> {
                reply?.writeInt(1)
                reply?.writeString(versionName)
                return true
            }
            TRANSACTION_GET_SERVER_STATUS -> {
                reply?.writeString(runCatching { statusJson() }.getOrDefault("{}"))
                return true
            }
            TRANSACTION_EXEC -> {
                val command = data.readString() ?: ""
                val caller = Binder.getCallingUid()
                if (!isAllowed(caller)) {
                    reply?.writeInt(EXIT_NOT_ALLOWED)
                    reply?.writeString("")
                    reply?.writeString("UID $caller chưa được cấp quyền Nyshix.")
                    return true
                }
                val result = exec(command)
                if (result == null) {
                    reply?.writeInt(EXIT_NO_CHANNEL)
                    reply?.writeString("")
                    reply?.writeString("Daemon shell UID 2000 chưa sẵn sàng.")
                } else {
                    reply?.writeInt(result.exitCode)
                    reply?.writeString(result.stdout)
                    reply?.writeString(result.stderr)
                }
                return true
            }
        }

        // Shizuku clients always write the service descriptor first.
        try {
            data.enforceInterface(DESCRIPTOR)
        } catch (_: Throwable) {
            return super.onTransact(code, data, reply, flags)
        }

        val caller = Binder.getCallingUid()
        val allowed = isAllowed(caller)
        val out = reply ?: Parcel.obtain()
        Log.d(TAG, "transact code=$code uid=$caller allowed=$allowed")

        when (code) {
            TRANSACTION_GET_VERSION -> {
                out.writeNoException()
                out.writeInt(SERVER_VERSION)
            }
            TRANSACTION_GET_UID -> {
                out.writeNoException()
                out.writeInt(2000)
            }
            TRANSACTION_CHECK_PERMISSION -> {
                data.readString()
                out.writeNoException()
                out.writeInt(if (allowed) 0 else -1)
            }
            TRANSACTION_GET_SELINUX_CONTEXT -> {
                out.writeNoException()
                out.writeString("u:r:shell:s0")
            }
            TRANSACTION_GET_SYSTEM_PROPERTY -> {
                val name = data.readString() ?: ""
                val fallback = data.readString() ?: ""
                val value = runCatching { exec("getprop $name")?.stdout?.trim() }
                    .getOrNull()
                    ?.takeIf { it.isNotEmpty() } ?: fallback
                out.writeNoException()
                out.writeString(value)
            }
            TRANSACTION_SET_SYSTEM_PROPERTY -> {
                val name = data.readString() ?: ""
                val value = data.readString() ?: ""
                runCatching { exec("setprop $name $value") }
                out.writeNoException()
            }
            TRANSACTION_REQUEST_PERMISSION -> {
                val requestCode = data.readInt()
                startRequestPermission(caller, Binder.getCallingPid(), requestCode)
                out.writeNoException()
            }
            TRANSACTION_CHECK_SELF_PERMISSION -> {
                out.writeNoException()
                out.writeInt(if (allowed) 1 else 0)
            }
            TRANSACTION_SHOULD_SHOW_RATIONALE -> {
                out.writeNoException()
                out.writeInt(if (allowed) 0 else 1)
            }
            TRANSACTION_ATTACH_APPLICATION_V13 -> {
                val application = data.readStrongBinder()
                data.readInt() // Bundle present flag
                val args = runCatching { Bundle.CREATOR.createFromParcel(data) }.getOrNull()
                if (application != null) attach(caller, application, args)
                out.writeNoException()
                out.writeInt(1)
            }
            TRANSACTION_ATTACH_APPLICATION -> {
                val application = data.readStrongBinder()
                if (application != null) attach(caller, application, null)
                out.writeNoException()
                out.writeInt(1)
            }
            TRANSACTION_ATTACH_USER_SERVICE, TRANSACTION_EXIT, TRANSACTION_DISPATCH_PACKAGE_CHANGED -> {
                out.writeNoException()
            }
            else -> return super.onTransact(code, data, reply, flags)
        }
        return true
    }

    private fun attach(uid: Int, application: IBinder, args: Bundle?) {
        synchronized(applications) { applications[uid] = application }
        Log.i(TAG, "attachApplication uid=$uid package=${args?.getString("shizuku:attach-package-name")}")
        // Push the current grant state so Shizuku caches it immediately.
        sendBindApplication(application, isAllowed(uid))
    }

    /**
     * Shizuku asks its own manager app to show the dialog. Nyshix is only a client now, so a
     * request that arrives here is answered with the state Nyshix already holds.
     */
    private fun startRequestPermission(uid: Int, pid: Int, requestCode: Int) {
        Log.i(TAG, "requestPermission uid=$uid pid=$pid code=$requestCode (handled by Shizuku)")
    }
}
