package com.nyshix.app.services

import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import com.nyshix.app.native_bridge.AdbKey
import com.nyshix.app.native_bridge.PairingContext
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.net.ssl.SSLSocket
/**
 * ADB wireless pairing client.
 *
 * Architecture (identical to Shizuku):
 *   1. Open TCP socket → wrap in TLSv1.3 SSLSocket (self-signed ADB key cert)
 *   2. Export 64 bytes of TLS keying material (label "adb-label\0")
 *   3. Build SPAKE2 password = pairCode.toByteArray() + keyingMaterial
 *   4. PairingContext (Rust) handles SPAKE2 + AES-128-GCM
 *   5. Exchange SPAKE2_MSG, then encrypted PEER_INFO (our RSA public key)
 */
private const val TAG = "NyshixPairClient"

private const val KEY_HEADER_VERSION: Byte = 1
private const val MAX_PEER_INFO_SIZE = 8192
private const val MAX_PAYLOAD_SIZE = MAX_PEER_INFO_SIZE * 2
private const val HEADER_SIZE = 6

private const val TYPE_SPAKE2_MSG: Byte = 0
private const val TYPE_PEER_INFO: Byte = 1
private const val PEER_INFO_TYPE_ADB_RSA_PUB_KEY: Byte = 0

private const val EXPORTED_KEY_LABEL = "adb-label\u0000"
private const val EXPORTED_KEY_SIZE = 64

class AdbInvalidPairingCodeException : Exception("Invalid pairing code")

@RequiresApi(Build.VERSION_CODES.R)
class AdbPairingClient(
    private val host: String,
    private val port: Int,
    private val pairCode: String,
    private val key: AdbKey
) : Closeable {

    private lateinit var socket: Socket
    private lateinit var input: DataInputStream
    private lateinit var output: DataOutputStream
    private lateinit var pairingContext: PairingContext
    private var peerInfo: ByteArray = buildPeerInfo(key.adbPublicKey)

    fun start(): Boolean {
        setupTls()
        if (!exchangeSpake2Msgs()) return false
        if (!exchangePeerInfo()) return false
        return true
    }

    // ── TLS setup ──────────────────────────────────────────────────────────

    private fun setupTls() {
        socket = Socket(host, port)
        socket.tcpNoDelay = true

        val sslSocket = key.sslContext
            .socketFactory
            .createSocket(socket, host, port, true) as SSLSocket
        sslSocket.startHandshake()
        Log.d(TAG, "TLS handshake OK")

        input  = DataInputStream(sslSocket.inputStream)
        output = DataOutputStream(sslSocket.outputStream)

        // Export keying material — dùng Conscrypt reflection (hoạt động Android 11+)
        val keyingMaterial: ByteArray = exportKeyingMaterial(sslSocket)

        // password = code_bytes ++ keyingMaterial  (Shizuku order)
        val codeBytes = pairCode.toByteArray(Charsets.UTF_8)
        val password = ByteArray(codeBytes.size + keyingMaterial.size)
        codeBytes.copyInto(password)
        keyingMaterial.copyInto(password, codeBytes.size)

        Log.d(
            TAG,
            "keyingMaterial=${keyingMaterial.size}B sha=${sha256Short(keyingMaterial)} " +
                "password sha=${sha256Short(password)}",
        )

        val ctx = PairingContext.create(password)
            ?: error("Failed to create PairingContext (Rust)")
        pairingContext = ctx
        Log.d(TAG, "PairingContext ready, msg.size=${ctx.msg.size}")
    }

    // ── Packet I/O ─────────────────────────────────────────────────────────

    private fun writePacket(type: Byte, payload: ByteArray) {
        val header = ByteBuffer.allocate(HEADER_SIZE).order(ByteOrder.BIG_ENDIAN)
        header.put(KEY_HEADER_VERSION)
        header.put(type)
        header.putInt(payload.size)
        output.write(header.array())
        output.write(payload)
        output.flush()
        Log.d(TAG, "wrote type=${type} payload_size=${payload.size}")
    }

    private fun readPacketHeader(): Triple<Byte, Byte, Int>? {
        val buf = ByteArray(HEADER_SIZE)
        try { input.readFully(buf) } catch (e: Exception) {
            Log.e(TAG, "readPacketHeader: ${e.message}")
            return null
        }
        val bb = ByteBuffer.wrap(buf).order(ByteOrder.BIG_ENDIAN)
        val version = bb.get()
        val type    = bb.get()
        val size    = bb.int
        if (version != KEY_HEADER_VERSION) {
            Log.e(TAG, "version mismatch: $version")
            return null
        }
        if (type != TYPE_SPAKE2_MSG && type != TYPE_PEER_INFO) {
            Log.e(TAG, "unknown type: $type")
            return null
        }
        if (size <= 0 || size > MAX_PAYLOAD_SIZE) {
            Log.e(TAG, "bad payload size: $size")
            return null
        }
        return Triple(version, type, size)
    }

    // ── SPAKE2 exchange ────────────────────────────────────────────────────

    private fun exchangeSpake2Msgs(): Boolean {
        writePacket(TYPE_SPAKE2_MSG, pairingContext.msg)

        val header = readPacketHeader() ?: return false
        if (header.second != TYPE_SPAKE2_MSG) {
            Log.e(TAG, "expected SPAKE2_MSG, got ${header.second}")
            return false
        }
        val theirMsg = ByteArray(header.third)
        input.readFully(theirMsg)
        Log.d(TAG, "received SPAKE2 msg size=${theirMsg.size}")

        val ok = pairingContext.initCipher(theirMsg)
        Log.d(TAG, "spake2 ours=${hex(pairingContext.msg)} peer=${hex(theirMsg)} initCipher=$ok")
        return ok
    }

    // ── PeerInfo exchange ──────────────────────────────────────────────────

    private fun exchangePeerInfo(): Boolean {
        val encrypted = pairingContext.encrypt(peerInfo) ?: run {
            Log.e(TAG, "encrypt PeerInfo failed")
            return false
        }
        writePacket(TYPE_PEER_INFO, encrypted)

        val header = readPacketHeader() ?: return false
        if (header.second != TYPE_PEER_INFO) {
            Log.e(TAG, "expected PEER_INFO, got ${header.second}")
            return false
        }
        val theirEncrypted = ByteArray(header.third)
        input.readFully(theirEncrypted)

        val decrypted = pairingContext.decrypt(theirEncrypted)
            ?: throw AdbInvalidPairingCodeException()

        Log.d(TAG, "decrypted PeerInfo size=${decrypted.size} ✓ PAIRED")
        return true
    }

    override fun close() {
        try { input.close() } catch (_: Exception) {}
        try { output.close() } catch (_: Exception) {}
        try { socket.close() } catch (_: Exception) {}
        if (::pairingContext.isInitialized) pairingContext.destroy()
    }

    // ── Helpers ────────────────────────────────────────────────────────────

    companion object {
        private fun hex(data: ByteArray): String =
            data.joinToString("") { "%02x".format(it) }

        /** Short digest for logs: enough to tell a real exporter output from zeros. */
        private fun sha256Short(data: ByteArray): String =
            java.security.MessageDigest.getInstance("SHA-256")
                .digest(data)
                .take(8)
                .joinToString("") { "%02x".format(it) }

        /** Build an 8192-byte PeerInfo buffer with our RSA public key. */
        private fun buildPeerInfo(adbPublicKey: ByteArray): ByteArray {
            val buf = ByteArray(MAX_PEER_INFO_SIZE)
            buf[0] = PEER_INFO_TYPE_ADB_RSA_PUB_KEY
            adbPublicKey.copyInto(buf, 1, 0, adbPublicKey.size.coerceAtMost(MAX_PEER_INFO_SIZE - 1))
            return buf
        }

        /**
         * Export keying material via Conscrypt reflection — works on Android 11+.
         * com.android.org.conscrypt.Conscrypt.exportKeyingMaterial(socket, label, context, length)
         */
        private fun exportKeyingMaterial(sslSocket: SSLSocket): ByteArray {
            return try {
                val conscryptClass = Class.forName("com.android.org.conscrypt.Conscrypt")
                val method = conscryptClass.getMethod(
                    "exportKeyingMaterial",
                    SSLSocket::class.java,
                    String::class.java,
                    ByteArray::class.java,
                    Int::class.javaPrimitiveType
                )
                method.invoke(null, sslSocket, EXPORTED_KEY_LABEL, null, EXPORTED_KEY_SIZE) as ByteArray
            } catch (e: Exception) {
                Log.e(TAG, "exportKeyingMaterial failed", e)
                // Never continue with zeros: both sides must use the same exporter
                // output or the SPAKE2 key differs and only the decrypt step fails.
                throw IllegalStateException("Không lấy được TLS keying material cho pairing", e)
            }
        }
    }
}
