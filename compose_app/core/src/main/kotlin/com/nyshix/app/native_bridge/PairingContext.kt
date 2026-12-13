package com.nyshix.app.native_bridge

/**
 * JNI wrapper around the Rust SPAKE2 + AES-128-GCM PairingContext.
 *
 * Mirrors Shizuku's moe.shizuku.manager.adb.PairingContext / adb_pairing.cpp.
 * The heavy crypto (SPAKE2 key agreement, HKDF, AES-GCM) lives in libnyshix_core.so.
 *
 * Lifecycle:
 *   val ctx = PairingContext.create(password)  // password = code_bytes + tls_keying_material
 *   val msg = ctx.msg                           // 32-byte SPAKE2 message to send peer
 *   val ok  = ctx.initCipher(theirMsg)          // process peer SPAKE2 msg, derive key
 *   val enc = ctx.encrypt(plaintext)            // encrypt PeerInfo
 *   val dec = ctx.decrypt(ciphertext)           // decrypt peer PeerInfo (null = wrong code)
 *   ctx.destroy()
 */
class PairingContext private constructor(private val nativePtr: Long) {

    val msg: ByteArray = nativeMsg(nativePtr)

    fun initCipher(theirMsg: ByteArray): Boolean = nativeInitCipher(nativePtr, theirMsg)

    fun encrypt(`in`: ByteArray): ByteArray? {
        // JNI returns null when the Rust side fails; a null-null assertion here would
        // crash instead of reporting a bad pairing code.
        val out: ByteArray? = nativeEncrypt(nativePtr, `in`)
        return if (out == null || out.isEmpty()) null else out
    }

    fun decrypt(`in`: ByteArray): ByteArray? {
        val out: ByteArray? = nativeDecrypt(nativePtr, `in`)
        return if (out == null || out.isEmpty()) null else out
    }

    fun destroy() = nativeDestroy(nativePtr)

    private external fun nativeMsg(nativePtr: Long): ByteArray
    private external fun nativeInitCipher(nativePtr: Long, theirMsg: ByteArray): Boolean
    private external fun nativeEncrypt(nativePtr: Long, inbuf: ByteArray): ByteArray
    private external fun nativeDecrypt(nativePtr: Long, inbuf: ByteArray): ByteArray
    private external fun nativeDestroy(nativePtr: Long)

    companion object {
        fun create(password: ByteArray): PairingContext? {
            val ptr = nativeConstructor(true, password)
            return if (ptr != 0L) PairingContext(ptr) else null
        }

        @JvmStatic
        private external fun nativeConstructor(isClient: Boolean, password: ByteArray): Long
    }
}
