package app.tvremote.xiaomi.net

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Minimal protobuf encoder / decoder: just what the Android TV Remote protocol needs. */
class ProtoWriter {
    private val out = ByteArrayOutputStream()

    private fun rawVarint(value: Long) {
        var v = value
        while (true) {
            if (v and 0x7FL.inv() == 0L) { out.write(v.toInt()); return }
            out.write(((v and 0x7F) or 0x80).toInt())
            v = v ushr 7
        }
    }

    fun int(field: Int, value: Long): ProtoWriter { rawVarint((field shl 3).toLong()); rawVarint(value); return this }
    fun int(field: Int, value: Int): ProtoWriter = int(field, value.toLong())
    fun bool(field: Int, value: Boolean): ProtoWriter = int(field, if (value) 1L else 0L)

    fun bytes(field: Int, value: ByteArray): ProtoWriter {
        rawVarint(((field shl 3) or 2).toLong()); rawVarint(value.size.toLong()); out.write(value); return this
    }
    fun string(field: Int, value: String): ProtoWriter = bytes(field, value.toByteArray(Charsets.UTF_8))
    fun msg(field: Int, build: ProtoWriter.() -> Unit): ProtoWriter = bytes(field, ProtoWriter().apply(build).toByteArray())

    fun toByteArray(): ByteArray = out.toByteArray()
}

/** Decoded message: field number -> values (Long for varints, ByteArray for length-delimited). */
class ProtoMsg(private val fields: Map<Int, List<Any>>) {
    fun has(f: Int) = fields.containsKey(f)
    fun long(f: Int, def: Long = 0): Long = (fields[f]?.firstOrNull() as? Long) ?: def
    fun int(f: Int, def: Int = 0): Int = long(f, def.toLong()).toInt()
    fun bytes(f: Int): ByteArray? = fields[f]?.firstOrNull() as? ByteArray
    fun string(f: Int): String? = bytes(f)?.toString(Charsets.UTF_8)
    fun msg(f: Int): ProtoMsg? = bytes(f)?.let { parse(it) }
    fun msgs(f: Int): List<ProtoMsg> = fields[f]?.mapNotNull { (it as? ByteArray)?.let(::parse) } ?: emptyList()
    fun fieldNumbers(): Set<Int> = fields.keys

    companion object {
        fun parse(data: ByteArray): ProtoMsg {
            val map = LinkedHashMap<Int, MutableList<Any>>()
            var i = 0
            fun varint(): Long {
                var shift = 0; var result = 0L
                while (true) {
                    if (i >= data.size) throw IOException("truncated varint")
                    val b = data[i++].toInt() and 0xFF
                    result = result or ((b and 0x7F).toLong() shl shift)
                    if (b and 0x80 == 0) return result
                    shift += 7
                    if (shift > 63) throw IOException("bad varint")
                }
            }
            while (i < data.size) {
                val key = varint()
                val field = (key ushr 3).toInt()
                when ((key and 7).toInt()) {
                    0 -> map.getOrPut(field) { ArrayList() }.add(varint())
                    1 -> { i += 8 }
                    2 -> {
                        val len = varint().toInt()
                        if (len < 0 || i + len > data.size) throw IOException("bad length")
                        map.getOrPut(field) { ArrayList() }.add(data.copyOfRange(i, i + len)); i += len
                    }
                    5 -> { i += 4 }
                    else -> throw IOException("unsupported wire type")
                }
            }
            return ProtoMsg(map)
        }
    }
}

/** Length-delimited framing (varint size prefix), as used by writeDelimitedTo / parseDelimitedFrom. */
object Framing {
    fun write(out: OutputStream, payload: ByteArray) {
        val buf = ByteArrayOutputStream()
        var v = payload.size
        while (true) {
            if (v and 0x7F.inv() == 0) { buf.write(v); break }
            buf.write((v and 0x7F) or 0x80); v = v ushr 7
        }
        buf.write(payload)
        synchronized(out) { out.write(buf.toByteArray()); out.flush() }
    }

    fun read(input: InputStream): ByteArray {
        var shift = 0; var len = 0
        while (true) {
            val b = input.read()
            if (b < 0) throw IOException("connection closed")
            len = len or ((b and 0x7F) shl shift)
            if (b and 0x80 == 0) break
            shift += 7
            if (shift > 28) throw IOException("bad frame length")
        }
        val data = ByteArray(len)
        var off = 0
        while (off < len) {
            val n = input.read(data, off, len - off)
            if (n < 0) throw IOException("connection closed")
            off += n
        }
        return data
    }
}
