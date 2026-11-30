package app.tvremote.xiaomi.net

import android.content.Context
import android.hardware.ConsumerIrManager
import android.os.Handler
import android.os.Looper

/**
 * Sends Xiaomi TV IR codes through the phone's IR blaster (Xiaomi, Redmi, POCO and some others).
 * Xiaomi IR protocol, 36 kHz, unit 290 µs, MSB first:
 *   header 1000 µs on / 580 off, then 10 two-bit symbols (580 on, 580/870/1160/1450 off for 00/01/10/11)
 *   carrying device:8, function:8, checksum:4 (xor of the four nibbles), then a 580 µs trailer.
 */
class IrRemote(ctx: Context, private val powerVariant: Int) : Remote {
    override val kind = Kind.IR
    override var listener: RemoteListener? = null
    override var state = ConnState.IDLE; private set
    private val ir = ctx.getSystemService(Context.CONSUMER_IR_SERVICE) as? ConsumerIrManager
    private val main = Handler(Looper.getMainLooper())

    val available: Boolean get() = ir?.hasIrEmitter() == true

    override fun connect() {
        state = if (available) ConnState.CONNECTED else ConnState.FAILED
        val s = state
        main.post { listener?.onState(s, if (s == ConnState.FAILED) "В телефоне нет ИК-передатчика" else null) }
    }

    override fun close() { state = ConnState.IDLE }

    override fun key(k: Key, press: Press): Boolean {
        val f = k.ir ?: return false
        if (press == Press.LONG_END) return true
        val device = if (k == Key.POWER && powerVariant == 1) 0x3C else DEVICE
        return try { ir?.transmit(CARRIER, pattern(device, f)); true } catch (_: Exception) { false }
    }

    companion object {
        const val CARRIER = 36000
        const val DEVICE = 0x86
        private const val U = 290

        fun pattern(device: Int, function: Int): IntArray {
            val check = ((device shr 4) xor device xor (function shr 4) xor function) and 0xF
            val bits = (device shl 12) or (function shl 4) or check // 20 bits
            val p = ArrayList<Int>()
            p += 1000; p += 2 * U
            for (i in 9 downTo 0) {
                val sym = (bits shr (i * 2)) and 3
                p += 2 * U; p += (2 + sym) * U
            }
            p += 2 * U
            return p.toIntArray()
        }
    }
}
