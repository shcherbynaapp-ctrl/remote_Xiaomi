package app.tvremote.xiaomi.net

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import javax.net.ssl.SSLSocket

/**
 * Android TV Remote protocol v2, the one used by Google's own "Google TV" remote.
 * Works with Xiaomi Mi TV / Xiaomi TV / Redmi TV on Android TV or Google TV and with Mi Box / Mi TV Stick.
 * Pairing happens on port 6467 (TLS + 6-character code shown on the TV), commands go over port 6466.
 */
class AtvRemote(private val ctx: Context, val host: String) : Remote {
    override val kind = Kind.ATV
    override var listener: RemoteListener? = null
    @Volatile override var state = ConnState.IDLE; private set

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    @Volatile private var socket: SSLSocket? = null
    @Volatile private var closed = false
    private var attempts = 0
    private var imeCounter = 0
    private var fieldCounter = 0

    private fun setState(s: ConnState, detail: String? = null) {
        state = s
        main.post { listener?.onState(s, detail) }
    }

    override fun connect() {
        closed = false
        setState(ConnState.CONNECTING)
        Thread({ runLoop() }, "atv-remote").start()
    }

    private fun runLoop() {
        while (!closed) {
            try {
                val id = ClientIdentity.get(ctx)
                val s = id.socketFactory().createSocket() as SSLSocket
                s.connect(InetSocketAddress(host, PORT_REMOTE), 4000)
                s.soTimeout = 0
                s.startHandshake()
                socket = s
                attempts = 0
                val input = s.inputStream
                while (!closed) handle(ProtoMsg.parse(Framing.read(input)))
            } catch (e: Exception) {
                socket?.let { runCatching { it.close() } }
                socket = null
                if (closed) return
                // A TLS rejection right after the handshake means the TV does not know our certificate.
                val msg = (e.message ?: e.javaClass.simpleName)
                val handshakeRejected = e is javax.net.ssl.SSLException ||
                    msg.contains("certificate", true) || msg.contains("handshake", true)
                if (state == ConnState.CONNECTING && handshakeRejected) {
                    setState(ConnState.NEED_PAIRING, msg); return
                }
                attempts++
                if (attempts > 6) { setState(ConnState.FAILED, msg); return }
                setState(if (state == ConnState.CONNECTING) ConnState.CONNECTING else ConnState.LOST, msg)
                Thread.sleep(minOf(1000L * attempts, 5000L))
            }
        }
    }

    private fun send(build: ProtoWriter.() -> Unit) {
        val data = ProtoWriter().apply(build).toByteArray()
        io.execute {
            val s = socket ?: return@execute
            try { Framing.write(s.outputStream, data) } catch (_: IOException) { runCatching { s.close() } }
        }
    }

    private fun handle(m: ProtoMsg) {
        when {
            m.has(1) -> { // remote_configure
                send {
                    msg(1) {
                        int(1, FEATURES)
                        msg(2) {
                            string(1, Build.MODEL ?: "Phone"); string(2, Build.MANUFACTURER ?: "Android")
                            int(3, 1); string(4, "1"); string(5, "atvremote"); string(6, "1.0.0")
                        }
                    }
                }
            }
            m.has(2) -> { // remote_set_active
                send { msg(2) { int(1, FEATURES) } }
                setState(ConnState.CONNECTED)
            }
            m.has(8) -> { // ping
                val v = m.msg(8)?.int(1) ?: 0
                send { msg(9) { int(1, v) } }
                if (state != ConnState.CONNECTED) setState(ConnState.CONNECTED)
            }
            m.has(20) -> { // ime key inject: a text field is focused on the TV
                val app = m.msg(20)?.msg(1)?.string(12)
                main.post { listener?.onIme(true, app) }
            }
            m.has(21) -> { // ime batch edit
                m.msg(21)?.let { imeCounter = it.int(1); fieldCounter = it.int(2) }
            }
            m.has(22) -> main.post { listener?.onIme(true, null) }
            m.has(40) -> { val on = m.msg(40)?.long(1) == 1L; main.post { listener?.onPower(on) } }
            m.has(50) -> m.msg(50)?.let { v ->
                val max = v.int(6); val lvl = v.int(7); val muted = v.long(8) == 1L
                main.post { listener?.onVolume(lvl, max, muted) }
            }
        }
    }

    override fun close() {
        closed = true
        socket?.let { s -> io.execute { runCatching { s.close() } } }
        socket = null
        state = ConnState.IDLE
    }

    override fun key(k: Key, press: Press): Boolean {
        val dir = when (press) { Press.SHORT -> 3; Press.LONG_START -> 1; Press.LONG_END -> 2 }
        send { msg(10) { int(1, k.code); int(2, dir) } }
        return true
    }

    override fun supportsText() = true
    override fun text(s: String): Boolean {
        send {
            msg(21) {
                int(1, imeCounter); int(2, fieldCounter)
                msg(3) {
                    int(1, 1)
                    msg(2) { int(1, s.length - 1); int(2, s.length - 1); string(3, s) }
                }
            }
        }
        return true
    }

    override fun supportsApps() = true
    override fun launch(pkg: String): Boolean {
        val link = if (pkg.contains("://")) pkg else "market://launch?id=$pkg"
        send { msg(90) { string(1, link) } }
        return true
    }

    companion object {
        const val PORT_REMOTE = 6466
        const val PORT_PAIRING = 6467
        // ping | key | ime | voice | power | volume | app link
        private const val FEATURES = 622
    }
}

/** One pairing session on port 6467. Blocking calls: run off the main thread. */
class AtvPairing(private val ctx: Context, private val host: String) {
    private var socket: SSLSocket? = null

    class BadCode : IOException("wrong code")

    private fun outer(build: ProtoWriter.() -> Unit): ByteArray =
        ProtoWriter().int(1, 2).int(2, 200).apply(build).toByteArray()

    private fun exchange(s: SSLSocket, payload: ByteArray): ProtoMsg {
        Framing.write(s.outputStream, payload)
        val r = ProtoMsg.parse(Framing.read(s.inputStream))
        val status = r.int(2, 200)
        if (status == 402) throw BadCode()
        if (status != 200) throw IOException("TV answered $status")
        return r
    }

    /** Opens the session; on success the TV shows a 6-character code. */
    fun start(clientName: String) {
        val id = ClientIdentity.get(ctx)
        val s = id.socketFactory().createSocket() as SSLSocket
        s.connect(InetSocketAddress(host, AtvRemote.PORT_PAIRING), 5000)
        s.soTimeout = 60_000
        s.startHandshake()
        socket = s
        exchange(s, outer { msg(10) { string(1, "atvremote"); string(2, clientName) } })
        exchange(s, outer { msg(20) { msg(1) { int(1, 3); int(2, 6) }; int(3, 1) } })
        exchange(s, outer { msg(30) { msg(1) { int(1, 3); int(2, 6) }; int(2, 1) } })
    }

    /** Sends the code the TV shows. Throws [BadCode] when it does not match. */
    fun finish(code: String) {
        val s = socket ?: throw IOException("not started")
        val c = code.trim().uppercase()
        require(c.length == 6 && c.all { it in "0123456789ABCDEF" })
        val client = ClientIdentity.get(ctx).publicKey
        val server = s.peerRsaKey() ?: throw IOException("TV has no RSA key")
        val codeBytes = c.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val hash = sha256(
            client.modulus.unsignedBytes(), client.publicExponent.unsignedBytes(),
            server.modulus.unsignedBytes(), server.publicExponent.unsignedBytes(),
            codeBytes.copyOfRange(1, codeBytes.size)
        )
        if (hash[0] != codeBytes[0]) throw BadCode()
        exchange(s, outer { msg(40) { bytes(1, hash) } })
        close()
    }

    fun close() { runCatching { socket?.close() }; socket = null }
}
