package app.tvremote.xiaomi.net

enum class Kind(val title: String) { ATV("Android TV"), PATCHWALL("PatchWall"), IR("ИК") }

enum class ConnState { IDLE, CONNECTING, CONNECTED, LOST, NEED_PAIRING, FAILED }

enum class Press { SHORT, LONG_START, LONG_END }

interface RemoteListener {
    fun onState(state: ConnState, detail: String?) {}
    fun onVolume(level: Int, max: Int, muted: Boolean) {}
    fun onIme(active: Boolean, app: String?) {}
    fun onPower(on: Boolean) {}
}

/** A way to talk to a TV. All methods are safe to call from the main thread. */
interface Remote {
    val kind: Kind
    var listener: RemoteListener?
    val state: ConnState
    fun connect()
    fun close()
    /** @return false when this connection type has no such button. */
    fun key(k: Key, press: Press = Press.SHORT): Boolean
    fun supportsText(): Boolean = false
    fun text(s: String): Boolean = false
    fun supportsApps(): Boolean = false
    fun launch(pkg: String): Boolean = false
}
