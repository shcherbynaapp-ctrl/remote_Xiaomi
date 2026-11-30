package app.tvremote.xiaomi.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

data class FoundTv(val host: String, val name: String, val kind: Kind)

/**
 * Finds TVs on the local network in two ways at once:
 * mDNS (_androidtvremote2._tcp) for Android TV / Google TV, and a quick /24 sweep of ports 6466 and 6095.
 */
class Discovery(private val ctx: Context, private val onFound: (FoundTv) -> Unit, private val onDone: () -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val nsd = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val found = ConcurrentHashMap<String, FoundTv>()
    private var listener: NsdManager.DiscoveryListener? = null
    private var lock: WifiManager.MulticastLock? = null
    private val resolveQueue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    @Volatile private var stopped = false
    private var pool = Executors.newFixedThreadPool(48)

    fun start() {
        stopped = false
        runCatching {
            val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            lock = wm.createMulticastLock("tv-discovery").apply { setReferenceCounted(false); acquire() }
        }
        startNsd()
        sweep()
        main.postDelayed({ if (!stopped) { stop(); onDone() } }, 9000)
    }

    fun stop() {
        if (stopped) return
        stopped = true
        listener?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        listener = null
        runCatching { lock?.release() }
        pool.shutdownNow()
    }

    private fun report(tv: FoundTv) {
        val prev = found[tv.host]
        // A real name from mDNS beats a guessed one from the port sweep.
        if (prev != null && (prev.kind == tv.kind && !prev.name.startsWith("Xiaomi TV"))) return
        if (prev != null && prev.kind == Kind.ATV && tv.kind == Kind.PATCHWALL) return
        found[tv.host] = tv
        main.post { if (!stopped) onFound(tv) }
    }

    private fun startNsd() {
        val l = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) {}
            override fun onDiscoveryStarted(serviceType: String?) {}
            override fun onDiscoveryStopped(serviceType: String?) {}
            override fun onServiceLost(serviceInfo: NsdServiceInfo?) {}
            override fun onServiceFound(info: NsdServiceInfo) { main.post { resolveQueue.addLast(info); nextResolve() } }
        }
        listener = l
        runCatching { nsd.discoverServices("_androidtvremote2._tcp", NsdManager.PROTOCOL_DNS_SD, l) }
    }

    @Suppress("DEPRECATION")
    private fun nextResolve() {
        if (resolving || stopped) return
        val info = resolveQueue.removeFirstOrNull() ?: return
        resolving = true
        nsd.resolveService(info, object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) { main.post { resolving = false; nextResolve() } }
            override fun onServiceResolved(si: NsdServiceInfo) {
                val host = si.host?.hostAddress
                if (host != null && si.host is Inet4Address) report(FoundTv(host, si.serviceName ?: "Android TV", Kind.ATV))
                main.post { resolving = false; nextResolve() }
            }
        })
    }

    private fun sweep() {
        val base = localIpv4() ?: return
        val prefix = base.substring(0, base.lastIndexOf('.') + 1)
        val p = pool
        for (i in 1..254) {
            val host = prefix + i
            if (host == base) continue
            p.execute {
                if (stopped) return@execute
                when {
                    open(host, AtvRemote.PORT_REMOTE) -> report(FoundTv(host, "Xiaomi TV · $host", Kind.ATV))
                    open(host, PatchWallRemote.PORT) && PatchWallRemote.isAlive(host, 1200) ->
                        report(FoundTv(host, "Xiaomi TV · $host", Kind.PATCHWALL))
                }
            }
        }
        p.shutdown()
        Thread { runCatching { p.awaitTermination(8, TimeUnit.SECONDS) } }.start()
    }

    private fun open(host: String, port: Int): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(host, port), 350); true }
    } catch (_: Exception) { false }

    private fun localIpv4(): String? {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val lp = cm.getLinkProperties(cm.activeNetwork) ?: return null
        return lp.linkAddresses.map { it.address }.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }?.hostAddress
    }

    companion object {
        /** Works out what is listening at a manually typed address. Blocking. */
        fun probe(host: String): Kind? {
            fun open(port: Int) = try { Socket().use { it.connect(InetSocketAddress(host, port), 1500); true } } catch (_: Exception) { false }
            return when {
                open(AtvRemote.PORT_REMOTE) -> Kind.ATV
                open(PatchWallRemote.PORT) -> Kind.PATCHWALL
                else -> null
            }
        }
    }
}
