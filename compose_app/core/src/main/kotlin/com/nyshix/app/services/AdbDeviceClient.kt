package com.nyshix.app.services

import android.util.Log
import com.nyshix.app.native_bridge.AdbKey
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.Signature
import javax.net.ssl.SSLSocket

private const val TAG = "NyshixAdbDevice"

class AdbDeviceException(message: String) : Exception(message)

/** Result of a command executed on the shell-UID side. */
data class ShellResult(val exitCode: Int, val stdout: String, val stderr: String)

/**
 * Minimal ADB *device* protocol client (the protocol adbd speaks), as opposed to the
 * host/adb-server protocol on port 5037.
 *
 * Wireless debugging flow (same order as ADB/Shizuku):
 *   1. plain TCP to the `_adb-tls-connect` port, send CNXN(host::)
 *   2. adbd answers A_STLS -> reply A_STLS(version) and upgrade *the same socket*
 *      to TLS 1.3 with our paired ADB RSA identity (adbd checks the cert's key)
 *   3. read CNXN over TLS, then OPEN `shell,v2,raw:<cmd>` and stream
 *      stdin/stdout/stderr/exit
 *
 * Legacy (non-TLS) ports still work through the A_AUTH token path.
 *
 * This is what makes the privileged starter possible without root: the shell stream
 * runs with UID 2000, exactly like Shizuku's adb connection.
 */
class AdbDeviceClient(private val key: AdbKey) : Closeable {

    companion object {
        const val ADB_VERSION = 0x01000000
        private const val MAX_DATA = 256 * 1024
        private const val WRITE_CHUNK = 32 * 1024

        private const val A_CNXN = 0x4e584e43
        private const val A_AUTH = 0x48545541
        private const val A_STLS = 0x534c5453
        private const val A_OPEN = 0x4e45504f
        private const val A_OKAY = 0x59414b4f
        private const val A_WRTE = 0x45545257
        private const val A_CLSE = 0x45534c43
        private const val A_FAIL = 0x4c494146

        private const val AUTH_TOKEN = 1
        private const val AUTH_SIGNATURE = 2
        private const val AUTH_PUBKEY = 3

        private val EMPTY = ByteArray(0)

        const val SHELL_STDOUT = 1
        const val SHELL_STDERR = 2
        const val SHELL_EXIT = 3
        const val SHELL_STDIN = 0
    }

    private var socket: Socket? = null
    private var input: DataInputStream? = null
    private var output: DataOutputStream? = null
    private var maxData = MAX_DATA
    private var nextLocalId = 1

    private class Message(val cmd: Int, val arg0: Int, val arg1: Int, val data: ByteArray)

    /** Connect + CNXN/STLS/AUTH. Throws when the device rejects the key. */
    fun connect(host: String, port: Int, timeoutMs: Int = 15_000) {
        val raw = Socket()
        raw.tcpNoDelay = true
        raw.connect(InetSocketAddress(host, port), timeoutMs)
        raw.soTimeout = timeoutMs
        socket = raw
        input = DataInputStream(raw.getInputStream())
        output = DataOutputStream(raw.getOutputStream())

        send(A_CNXN, ADB_VERSION, MAX_DATA, "host::\u0000".toByteArray(Charsets.UTF_8))

        var tokenCount = 0
        var handshakeSteps = 0
        while (handshakeSteps++ < 20) {
            val message = readMessage()
            when (message.cmd) {
                A_STLS -> {
                    // Wireless debugging: both sides must agree, then TLS starts on
                    // this very socket and the device's CNXN arrives inside it.
                    send(A_STLS, ADB_VERSION, 0, EMPTY)
                    upgradeToTls(host, port, timeoutMs)
                }
                A_CNXN -> {
                    if (message.arg1 in 4096..(4 * 1024 * 1024)) maxData = message.arg1
                    Log.i(TAG, "ADB connected (maxdata=$maxData)")
                    return
                }
                A_AUTH -> {
                    if (message.arg0 != AUTH_TOKEN) {
                        throw AdbDeviceException("unexpected AUTH type ${message.arg0}")
                    }
                    when (tokenCount) {
                        0 -> send(A_AUTH, AUTH_SIGNATURE, 0, signToken(message.data))
                        1 -> send(A_AUTH, AUTH_PUBKEY, 0, key.adbPublicKeyBlob)
                        else -> throw AdbDeviceException(
                            "ADB từ chối khoá. Hãy ghép nối lại Wireless Debugging."
                        )
                    }
                    tokenCount++
                }
                A_FAIL -> throw AdbDeviceException(
                    "ADB FAIL: ${String(message.data, Charsets.UTF_8).trimEnd('\u0000')}"
                )
                else -> Log.d(TAG, "ignoring ${cmdName(message.cmd)} during handshake")
            }
        }
        throw AdbDeviceException("ADB handshake timed out")
    }

    private fun upgradeToTls(host: String, port: Int, timeoutMs: Int) {
        val raw = socket ?: throw AdbDeviceException("not connected")
        val ssl = key.sslContext.socketFactory
            .createSocket(raw, host, port, true) as SSLSocket
        ssl.soTimeout = timeoutMs
        ssl.startHandshake()
        socket = ssl
        input = DataInputStream(ssl.inputStream)
        output = DataOutputStream(ssl.outputStream)
        Log.i(TAG, "ADB TLS upgrade done")
    }

    /** True when the transport authenticates; used by the manual "connect" action. */
    fun probe(host: String, port: Int): Boolean = try {
        connect(host, port, 8000)
        true
    } catch (t: Throwable) {
        Log.w(TAG, "probe $host:$port failed: ${t.message}")
        false
    } finally {
        close()
    }

    /**
     * Run [command] on the device as the ADB shell user. [stdin] is streamed to the
     * command (used to push the starter dex without any local file access).
     */
    fun exec(command: String, stdin: ByteArray? = null, timeoutMs: Int = 120_000): ShellResult {
        val stream = input ?: throw AdbDeviceException("not connected")
        socket?.soTimeout = timeoutMs

        val localId = nextLocalId++
        Log.d(TAG, "exec open: cmd_len=${command.length} arg=${command.take(60)}")
        send(A_OPEN, localId, 0, "shell,v2,raw:$command".toByteArray(Charsets.UTF_8) + 0)

        var remoteId = -1
        while (remoteId < 0) {
            val message = readMessage()
            Log.d(TAG, "open wait: ${cmdName(message.cmd)} a0=${message.arg0} a1=${message.arg1} n=${message.data.size}")
            // Only messages for this stream matter; a CLSE from a previously closed
            // stream must not be mistaken for "open failed".
            val ours = message.arg1 == localId
            when (message.cmd) {
                A_OKAY -> if (ours) remoteId = message.arg0
                A_CLSE -> if (ours) return ShellResult(-1, "", "adb: open failed: ${payloadText(message)}")
                A_FAIL -> if (ours) return ShellResult(-1, "", "adb: ${payloadText(message)}")
                A_WRTE -> if (ours) send(A_OKAY, localId, 0, EMPTY)
                else -> Unit
            }
        }

        val acc = ShellV2Accumulator()
        if (stdin != null && stdin.isNotEmpty()) {
            var offset = 0
            while (offset < stdin.size) {
                val count = minOf(WRITE_CHUNK, stdin.size - offset)
                send(A_WRTE, localId, remoteId, shellPacket(SHELL_STDIN, stdin, offset, count))
                if (!pumpUntilOkay(acc, localId, remoteId)) break
                offset += count
            }
        }

        // EOF of stdin is a zero-length STDIN sub-packet; A_CLSE here would make
        // adbd tear the socket down and kill the child before it produces anything.
        send(A_WRTE, localId, remoteId, shellPacket(SHELL_STDIN, EMPTY, 0, 0))

        while (true) {
            val message = readMessage()
            Log.d(TAG, "stream: ${cmdName(message.cmd)} a0=${message.arg0} a1=${message.arg1} n=${message.data.size}")
            if (message.arg1 != localId) continue
            when (message.cmd) {
                A_WRTE -> {
                    acc.feed(message.data)
                    send(A_OKAY, localId, remoteId, EMPTY)
                }
                A_CLSE -> {
                    // Complete the close handshake, otherwise adbd keeps re-sending it.
                    send(A_CLSE, remoteId, localId, EMPTY)
                    return acc.result().also {
                        Log.d(TAG, "shell closed: exit=${it.exitCode} out=${it.stdout.length} err=${it.stderr.length}")
                    }
                }
                A_FAIL -> return ShellResult(-1, acc.stdoutText(), payloadText(message))
                else -> Unit
            }
        }
    }

    override fun close() {
        try {
            socket?.close()
        } catch (_: Throwable) {
        }
        socket = null
        input = null
        output = null
    }

    // ── internals ───────────────────────────────────────────────────────────

    private fun pumpUntilOkay(acc: ShellV2Accumulator, localId: Int, remoteId: Int): Boolean {
        while (true) {
            val message = readMessage()
            if (message.arg1 != localId) continue
            when (message.cmd) {
                A_OKAY -> return true
                A_WRTE -> {
                    acc.feed(message.data)
                    send(A_OKAY, localId, remoteId, EMPTY)
                }
                A_CLSE -> {
                    send(A_CLSE, remoteId, localId, EMPTY)
                    return false
                }
                A_FAIL -> return false
                else -> Unit
            }
        }
    }

    private fun send(cmd: Int, arg0: Int, arg1: Int, data: ByteArray) {
        val out = output ?: throw AdbDeviceException("not connected")
        val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        header.putInt(cmd)
        header.putInt(arg0)
        header.putInt(arg1)
        header.putInt(data.size)
        header.putInt(checksum(data))
        header.putInt(cmd.inv())
        out.write(header.array())
        if (data.isNotEmpty()) out.write(data)
        out.flush()
    }

    private fun readMessage(): Message {
        val stream = input ?: throw AdbDeviceException("not connected")
        val header = ByteArray(24)
        stream.readFully(header)
        val buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val cmd = buffer.int
        val arg0 = buffer.int
        val arg1 = buffer.int
        val length = buffer.int
        buffer.int // checksum
        val magic = buffer.int
        if (magic != cmd.inv()) throw AdbDeviceException("bad ADB message magic")
        if (length < 0 || length > 8 * 1024 * 1024) {
            throw AdbDeviceException("bad ADB payload length $length")
        }
        val data = ByteArray(length)
        if (length > 0) stream.readFully(data)
        return Message(cmd, arg0, arg1, data)
    }

    private fun signToken(token: ByteArray): ByteArray =
        Signature.getInstance("SHA1withRSA").run {
            initSign(key.privateKey)
            update(token)
            sign()
        }

    private fun shellPacket(id: Int, source: ByteArray, offset: Int, length: Int): ByteArray {
        val packet = ByteArray(5 + length)
        packet[0] = id.toByte()
        packet[1] = (length and 0xff).toByte()
        packet[2] = ((length shr 8) and 0xff).toByte()
        packet[3] = ((length shr 16) and 0xff).toByte()
        packet[4] = ((length shr 24) and 0xff).toByte()
        System.arraycopy(source, offset, packet, 5, length)
        return packet
    }

    private fun checksum(data: ByteArray): Int {
        var sum = 0
        for (byte in data) sum += byte.toInt() and 0xff
        return sum
    }

    private fun payloadText(message: Message): String =
        String(message.data, Charsets.UTF_8).trimEnd('\u0000')

    private fun cmdName(cmd: Int): String =
        String(byteArrayOf(
            (cmd and 0xff).toByte(),
            ((cmd shr 8) and 0xff).toByte(),
            ((cmd shr 16) and 0xff).toByte(),
            ((cmd shr 24) and 0xff).toByte(),
        ), Charsets.US_ASCII)

    /** Parses the shell v2 sub-packet stream (id + length + payload). */
    private class ShellV2Accumulator {
        private val pending = ByteArrayOutputStream()
        private val stdout = ByteArrayOutputStream()
        private val stderr = ByteArrayOutputStream()
        private var exit = -1

        fun feed(chunk: ByteArray) {
            pending.write(chunk)
            val data = pending.toByteArray()
            var position = 0
            while (data.size - position >= 5) {
                val id = data[position].toInt() and 0xff
                val length = (data[position + 1].toInt() and 0xff) or
                    ((data[position + 2].toInt() and 0xff) shl 8) or
                    ((data[position + 3].toInt() and 0xff) shl 16) or
                    ((data[position + 4].toInt() and 0xff) shl 24)
                if (data.size - position - 5 < length) break
                when (id) {
                    SHELL_STDOUT -> stdout.write(data, position + 5, length)
                    SHELL_STDERR -> stderr.write(data, position + 5, length)
                    SHELL_EXIT -> if (length >= 1) exit = data[position + 5].toInt() and 0xff
                }
                position += 5 + length
            }
            pending.reset()
            if (position < data.size) pending.write(data, position, data.size - position)
        }

        fun result() = ShellResult(exit, stdoutText(), stderr.toString("UTF-8"))

        fun stdoutText(): String = stdout.toString("UTF-8")
    }
}
