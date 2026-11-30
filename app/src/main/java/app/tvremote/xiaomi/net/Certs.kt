package app.tvremote.xiaomi.net

import android.content.Context
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509TrustManager

/**
 * The Android TV Remote protocol authenticates the phone with a self-signed client certificate.
 * We generate one RSA-2048 key pair on first use and keep it in private app storage.
 */
class ClientIdentity private constructor(val key: PrivateKey, val cert: X509Certificate) {

    val publicKey: RSAPublicKey get() = cert.publicKey as RSAPublicKey

    fun socketFactory(): SSLSocketFactory {
        val km = object : X509ExtendedKeyManager() {
            override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(ALIAS)
            override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = ALIAS
            override fun chooseEngineClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?) = ALIAS
            override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null
            override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?): String? = null
            override fun getCertificateChain(alias: String?) = arrayOf(cert)
            override fun getPrivateKey(alias: String?) = key
        }
        // The TV presents its own self-signed certificate; there is no CA to check it against.
        val tm = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(arrayOf(km), arrayOf(tm), SecureRandom())
        return ctx.socketFactory
    }

    companion object {
        private const val ALIAS = "client"
        private const val PREFS = "identity"
        @Volatile private var cached: ClientIdentity? = null

        fun get(ctx: Context): ClientIdentity {
            cached?.let { return it }
            synchronized(this) {
                cached?.let { return it }
                val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                val k = p.getString("key", null)
                val c = p.getString("cert", null)
                if (k != null && c != null) {
                    try {
                        val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(Base64.decode(k, Base64.NO_WRAP)))
                        val cert = CertificateFactory.getInstance("X.509")
                            .generateCertificate(Base64.decode(c, Base64.NO_WRAP).inputStream()) as X509Certificate
                        return ClientIdentity(key, cert).also { cached = it }
                    } catch (_: Exception) { /* regenerate below */ }
                }
                val id = generate()
                p.edit()
                    .putString("key", Base64.encodeToString(id.key.encoded, Base64.NO_WRAP))
                    .putString("cert", Base64.encodeToString(id.cert.encoded, Base64.NO_WRAP))
                    .apply()
                cached = id
                return id
            }
        }

        private fun generate(): ClientIdentity {
            val kpg = KeyPairGenerator.getInstance("RSA")
            kpg.initialize(2048, SecureRandom())
            val kp = kpg.generateKeyPair()
            val name = seq(set(seq(oid("2.5.4.3"), der(0x0C, "atvremote".toByteArray()))),
                set(seq(oid("2.5.4.10"), der(0x0C, "TV Remote".toByteArray()))))
            val now = System.currentTimeMillis()
            val sigAlg = seq(oid("1.2.840.113549.1.1.11"), byteArrayOf(0x05, 0x00))
            val serial = BigInteger(63, SecureRandom()).add(BigInteger.ONE)
            val tbs = seq(
                der(0xA0, der(0x02, byteArrayOf(2))),          // version v3
                der(0x02, serial.toByteArray()),
                sigAlg,
                name,
                seq(utcTime(Date(now - 86_400_000L)), utcTime(Date(now + 20L * 365 * 86_400_000L))),
                name,
                kp.public.encoded                                // SubjectPublicKeyInfo
            )
            val signer = Signature.getInstance("SHA256withRSA")
            signer.initSign(kp.private)
            signer.update(tbs)
            val sig = signer.sign()
            val certDer = seq(tbs, sigAlg, der(0x03, byteArrayOf(0) + sig))
            val cert = CertificateFactory.getInstance("X.509").generateCertificate(certDer.inputStream()) as X509Certificate
            return ClientIdentity(kp.private, cert)
        }

        // --- tiny DER encoder ---
        private fun der(tag: Int, content: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(tag)
            val n = content.size
            when {
                n < 0x80 -> out.write(n)
                n < 0x100 -> { out.write(0x81); out.write(n) }
                n < 0x10000 -> { out.write(0x82); out.write(n shr 8); out.write(n and 0xFF) }
                else -> { out.write(0x83); out.write(n shr 16); out.write((n shr 8) and 0xFF); out.write(n and 0xFF) }
            }
            out.write(content)
            return out.toByteArray()
        }
        private fun cat(parts: Array<out ByteArray>): ByteArray { val o = ByteArrayOutputStream(); parts.forEach { o.write(it) }; return o.toByteArray() }
        private fun seq(vararg parts: ByteArray) = der(0x30, cat(parts))
        private fun set(vararg parts: ByteArray) = der(0x31, cat(parts))
        private fun utcTime(d: Date): ByteArray {
            val f = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            return der(0x17, f.format(d).toByteArray())
        }
        private fun oid(s: String): ByteArray {
            val p = s.split('.').map { it.toLong() }
            val out = ByteArrayOutputStream()
            out.write((p[0] * 40 + p[1]).toInt())
            for (v in p.drop(2)) {
                val tmp = ArrayList<Int>()
                var x = v
                tmp.add((x and 0x7F).toInt()); x = x shr 7
                while (x > 0) { tmp.add(((x and 0x7F) or 0x80).toInt()); x = x shr 7 }
                tmp.reversed().forEach { out.write(it) }
            }
            return der(0x06, out.toByteArray())
        }
    }
}

/** Unsigned big-endian bytes, without the sign byte BigInteger adds. */
fun BigInteger.unsignedBytes(): ByteArray {
    val b = toByteArray()
    return if (b.size > 1 && b[0] == 0.toByte()) b.copyOfRange(1, b.size) else b
}

fun sha256(vararg parts: ByteArray): ByteArray {
    val md = MessageDigest.getInstance("SHA-256")
    parts.forEach { md.update(it) }
    return md.digest()
}

fun SSLSocket.peerRsaKey(): RSAPublicKey? = (session.peerCertificates.firstOrNull() as? X509Certificate)?.publicKey as? RSAPublicKey
