package com.nyshix.app.provider

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import android.util.Log

class NyshixBinderProvider : ContentProvider() {
    companion object {
        private const val TAG = "NyshixBinderProvider"
        const val METHOD_GET_BINDER = "getBinder"
        const val EXTRA_BINDER = "moe.shizuku.privileged.api.intent.extra.BINDER"
        @Volatile private var sharedBinder: IBinder? = null

        /** Application context, used to raise the permission prompt from Binder calls. */
        @Volatile var appContext: android.content.Context? = null
            private set

        fun setBinder(binder: IBinder) {
            sharedBinder = binder
            Log.i(TAG, "Shared binder registered: $binder")
        }

        /**
         * Publish the live daemon Binder. Returns the registered proxy so the caller can
         * log/verify it before reporting the attach to the Rust core.
         */
        fun registerDaemon(
            version: String,
            statusJson: () -> String,
            exec: (String) -> com.nyshix.app.services.ShellResult?,
        ): IBinder {
            val binder = NyshixDaemonBinder(version, statusJson, exec)
            setBinder(binder)
            return binder
        }

        /** Remove the daemon Binder so `getBinder` no longer hands out a stale proxy. */
        fun unregisterDaemon() {
            sharedBinder = null
            Log.i(TAG, "Shared binder cleared")
        }

        fun hasBinder(): Boolean {
            val binder = sharedBinder
            return binder != null && binder.isBinderAlive
        }
    }

    override fun onCreate(): Boolean {
        appContext = context?.applicationContext
        return true
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method == METHOD_GET_BINDER || method == "sendBinder") {
            Log.i(TAG, "getBinder called from UID=${android.os.Binder.getCallingUid()}")
            val reply = Bundle()
            if (sharedBinder != null) {
                reply.putBinder(EXTRA_BINDER, sharedBinder)
            }
            return reply
        }
        return super.call(method, arg, extras)
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
