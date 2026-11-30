package app.tvremote.xiaomi.net

import android.os.Handler
import android.os.Looper
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/**
 * Older Xiaomi Mi TV models (MIUI TV / PatchWall, mostly 2014–2019 China-market sets) run a local
 * HTTP service on port 6095 that accepts key events without pairing.
 */
class PatchWallRemote(val host: String) : Remote {
    override val kind = Kind.PATCHWALL
    override var listener: RemoteListener? = null
    @Volatile override var state = ConnState.IDLE; private set
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var failures = 0

    private fun setState(s: ConnState, d: String? = null) { state = s; main.post { listener?.onState(s, d) } }

    override fun connect() {
        setState(ConnState.CONNECTING)
        io.execute { setState(if (isAlive(host)) ConnState.CONNECTED else ConnState.FAILED, "Нет ответа на порту $PORT") }
    }

    override fun close() { state = ConnState.IDLE }

    private fun call(path: String) {
        io.execute {
            val ok = get("http://$host:$PORT$path") != null
            if (ok) { failures = 0; if (state != ConnState.CONNECTED) setState(ConnState.CONNECTED) }
            else if (++failures >= 2) setState(ConnState.LOST, "Нет ответа на порту $PORT")
        }
    }

    override fun key(k: Key, press: Press): Boolean {
        val name = k.patchwall ?: return false
        if (press == Press.LONG_END) return true
        call("/controller?action=keyevent&keycode=$name")
        return true
    }

    override fun supportsApps() = true
    override fun launch(pkg: String): Boolean {
        if (pkg.contains("://")) return false
        call("/controller?action=startapp&type=packagename&packagename=" + URLEncoder.encode(pkg, "UTF-8"))
        return true
    }

    companion object {
        const val PORT = 6095

        fun get(url: String, timeout: Int = 1500): String? = try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = timeout; c.readTimeout = timeout
            try { if (c.responseCode in 200..299) c.inputStream.bufferedReader().readText() else null } finally { c.disconnect() }
        } catch (_: Exception) { null }

        fun isAlive(host: String, timeout: Int = 1500): Boolean =
            get("http://$host:$PORT/request?action=isalive", timeout) != null ||
                get("http://$host:$PORT/controller?action=getinfo", timeout) != null
    }
}
