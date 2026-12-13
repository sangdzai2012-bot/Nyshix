package com.nyshix.app.native_bridge

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.content.edit
import org.bouncycastle.asn1.x500.X500Name
import org.lsposed.hiddenapibypass.HiddenApiBypass
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.cert.X509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.*
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAKeyGenParameterSpec
import java.security.spec.RSAPublicKeySpec
import java.util.*
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509ExtendedTrustManager

private const val TAG = "NyshixAdbKey"
private const val ANDROID_KEYSTORE = "AndroidKeyStore"
private const val ENCRYPTION_KEY_ALIAS = "_nyshix_adbkey_enc_"
private const val IV_SIZE = 12
private const val TAG_SIZE = 16

/**
 * Manages the local ADB RSA identity used for wireless pairing.
 * Mirrors Shizuku's AdbKey — key stored encrypted in SharedPreferences via Android Keystore.
 */
@RequiresApi(Build.VERSION_CODES.R)
class AdbKey(context: Context) {

    init {
        // The TLS exporter (`Conscrypt.exportKeyingMaterial`) is a hidden API and is
        // denied for targetSdk 34. Exempt just the Conscrypt class so ADB pairing can
        // derive the real keying material instead of failing the handshake.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                HiddenApiBypass.addHiddenApiExemptions("Lcom/android/org/conscrypt/Conscrypt;")
            } catch (t: Throwable) {
                Log.w(TAG, "Hidden API exemption failed: ${t.message}")
            }
        }
    }

    private val prefs: SharedPreferences =
        context.getSharedPreferences("nyshix_adb_key", Context.MODE_PRIVATE)

    private val encKey: Key = getOrCreateEncryptionKey()
    val privateKey: RSAPrivateKey = getOrCreatePrivateKey()
    val publicKey: RSAPublicKey = KeyFactory.getInstance("RSA")
        .generatePublic(RSAPublicKeySpec(privateKey.modulus, RSAKeyGenParameterSpec.F4)) as RSAPublicKey

    private val certificate: X509Certificate = run {
        val signer = JcaContentSignerBuilder("SHA256withRSA").build(privateKey)
        val x509 = X509v3CertificateBuilder(
            X500Name("CN=Nyshix"),
            BigInteger.ONE,
            Date(0),
            Date(2461449600L * 1000),
            Locale.ROOT,
            X500Name("CN=Nyshix"),
            SubjectPublicKeyInfo.getInstance(publicKey.encoded)
        ).build(signer)
        CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(x509.encoded)) as X509Certificate
    }

    /** RSA public key in ADB wire format (base64 + " Nyshix\0") — used by pairing PeerInfo. */
    val adbPublicKey: ByteArray by lazy { publicKey.adbEncoded("Nyshix") }

    /**
     * The 524-byte binary RSAPublicKey struct. `AUTH` type 3 on the device protocol
     * carries this raw blob (the base64 text form above is only for PeerInfo/key files).
     */
    val adbPublicKeyBlob: ByteArray by lazy { publicKey.adbBlob() }

    // ── Encryption key (Android Keystore AES-256-GCM) ──────────────────────

    private fun getOrCreateEncryptionKey(): Key {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).also { it.load(null) }
        return ks.getKey(ENCRYPTION_KEY_ALIAS, null) ?: run {
            val spec = KeyGenParameterSpec.Builder(
                ENCRYPTION_KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
                .also { it.init(spec) }.generateKey()
        }
    }

    private fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, encKey)
        cipher.updateAAD("adbkey".toByteArray())
        val ct = cipher.doFinal(plain)
        val out = ByteArray(IV_SIZE + ct.size)
        cipher.iv.copyInto(out)
        ct.copyInto(out, IV_SIZE)
        return out
    }

    private fun decrypt(data: ByteArray): ByteArray {
        val params = GCMParameterSpec(TAG_SIZE * 8, data, 0, IV_SIZE)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, encKey, params)
        cipher.updateAAD("adbkey".toByteArray())
        return cipher.doFinal(data, IV_SIZE, data.size - IV_SIZE)
    }

    // ── RSA private key ────────────────────────────────────────────────────

    private fun getOrCreatePrivateKey(): RSAPrivateKey {
        val stored = prefs.getString("adbkey", null)
        if (stored != null) {
            try {
                val ct = Base64.decode(stored, Base64.NO_WRAP)
                val plain = decrypt(ct)
                return KeyFactory.getInstance("RSA")
                    .generatePrivate(PKCS8EncodedKeySpec(plain)) as RSAPrivateKey
            } catch (e: Exception) {
                Log.w(TAG, "Failed to load stored key: ${e.message}")
            }
        }
        val kp = KeyPairGenerator.getInstance("RSA").also {
            it.initialize(RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F4))
        }.generateKeyPair()
        val pk = kp.private as RSAPrivateKey
        val ct = encrypt(pk.encoded)
        prefs.edit { putString("adbkey", Base64.encodeToString(ct, Base64.NO_WRAP)) }
        Log.i(TAG, "Generated new ADB RSA key")
        return pk
    }

    // ── TLS context ────────────────────────────────────────────────────────

    val sslContext: SSLContext by lazy {
        val km = object : X509ExtendedKeyManager() {
            override fun chooseClientAlias(t: Array<out String>, i: Array<out Principal>?, s: Socket?) =
                if ("RSA" in t) "key" else null
            override fun getCertificateChain(a: String?) = if (a == "key") arrayOf(certificate) else null
            override fun getPrivateKey(a: String?) = if (a == "key") privateKey else null
            override fun getClientAliases(t: String?, i: Array<out Principal>?) = null
            override fun getServerAliases(t: String, i: Array<out Principal>?) = null
            override fun chooseServerAlias(t: String, i: Array<out Principal>?, s: Socket?) = null
        }
        val tm = object : X509ExtendedTrustManager() {
            override fun checkClientTrusted(c: Array<out X509Certificate>?, a: String?, s: Socket?) {}
            override fun checkClientTrusted(c: Array<out X509Certificate>?, a: String?, e: SSLEngine?) {}
            override fun checkClientTrusted(c: Array<out X509Certificate>?, a: String?) {}
            override fun checkServerTrusted(c: Array<out X509Certificate>?, a: String?, s: Socket?) {}
            override fun checkServerTrusted(c: Array<out X509Certificate>?, a: String?, e: SSLEngine?) {}
            override fun checkServerTrusted(c: Array<out X509Certificate>?, a: String?) {}
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        }
        SSLContext.getInstance("TLSv1.3").also { it.init(arrayOf(km), arrayOf(tm), SecureRandom()) }
    }
}

// ── RSA public key → ADB wire format ──────────────────────────────────────────

private const val MODULUS_SIZE = 256     // 2048 / 8
private const val MODULUS_WORDS = 64     // 256 / 4

private fun BigInteger.toWords(): IntArray {
    val words = IntArray(MODULUS_WORDS)
    val r32 = BigInteger.ZERO.setBit(32)
    var tmp = this
    for (i in 0 until MODULUS_WORDS) {
        val (q, rem) = tmp.divideAndRemainder(r32)
        tmp = q; words[i] = rem.toInt()
    }
    return words
}

private fun RSAPublicKey.adbBlob(): ByteArray {
    val r32 = BigInteger.ZERO.setBit(32)
    val n0inv = modulus.remainder(r32).modInverse(r32).negate()
    val r = BigInteger.ZERO.setBit(MODULUS_SIZE * 8)
    val rr = r.modPow(BigInteger.TWO, modulus)

    val buf = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN)
    buf.putInt(MODULUS_WORDS)
    buf.putInt(n0inv.toInt())
    modulus.toWords().forEach { buf.putInt(it) }
    rr.toWords().forEach { buf.putInt(it) }
    buf.putInt(publicExponent.toInt())
    return buf.array()
}

private fun RSAPublicKey.adbEncoded(name: String): ByteArray {
    val b64 = Base64.encode(adbBlob(), Base64.NO_WRAP)
    val nameBytes = " $name\u0000".toByteArray()
    return b64 + nameBytes
}
