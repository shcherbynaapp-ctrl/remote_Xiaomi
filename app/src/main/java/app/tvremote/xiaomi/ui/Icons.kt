package app.tvremote.xiaomi.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Line icons on a 24×24 grid, 1.8 stroke, round caps: the same set as the design mock-up. */
object Icons {
    private val SRC = mapOf(
        "power" to """<path d="M12 3v8"/><path d="M6.3 6.8a8 8 0 1 0 11.4 0"/>""",
        "home" to """<path d="M4 10.5 12 4l8 6.5V19a1 1 0 0 1-1 1h-4.5v-5.5h-5V20H5a1 1 0 0 1-1-1z"/>""",
        "back" to """<path d="M9 14 4 9l5-5"/><path d="M4 9h10.5a5.5 5.5 0 0 1 0 11H12"/>""",
        "dots" to """<circle cx="5.5" cy="12" r="1.6" fill="currentColor" stroke="none"/><circle cx="12" cy="12" r="1.6" fill="currentColor" stroke="none"/><circle cx="18.5" cy="12" r="1.6" fill="currentColor" stroke="none"/>""",
        "source" to """<rect x="3" y="4" width="18" height="13" rx="2.5"/><path d="M8.5 21h7"/><path d="M7 10.5h7m-3-3 3 3-3 3"/>""",
        "mute" to """<path d="M4 9.5v5h3.5L12 19V5L7.5 9.5z"/><path d="m16 9.5 5 5m0-5-5 5"/>""",
        "vol" to """<path d="M4 9.5v5h3.5L12 19V5L7.5 9.5z"/><path d="M16 8.5a5 5 0 0 1 0 7"/>""",
        "plus" to """<path d="M12 5v14M5 12h14"/>""",
        "minus" to """<path d="M5 12h14"/>""",
        "up" to """<path d="m6 15 6-6 6 6"/>""",
        "down" to """<path d="m6 9 6 6 6-6"/>""",
        "left" to """<path d="m15 6-6 6 6 6"/>""",
        "right" to """<path d="m9 6 6 6-6 6"/>""",
        "chevD" to """<path d="m7 10 5 5 5-5"/>""",
        "chevR" to """<path d="m10 7 5 5-5 5"/>""",
        "gear" to """<circle cx="12" cy="12" r="3"/><path d="M12 2.8v2.4M12 18.8v2.4M2.8 12h2.4M18.8 12h2.4M5.5 5.5l1.7 1.7M16.8 16.8l1.7 1.7M5.5 18.5l1.7-1.7M16.8 7.2l1.7-1.7"/>""",
        "wifi" to """<path d="M2.5 9a14 14 0 0 1 19 0"/><path d="M5.5 12.5a9.5 9.5 0 0 1 13 0"/><path d="M8.8 16a5 5 0 0 1 6.4 0"/><circle cx="12" cy="19.3" r="1" fill="currentColor"/>""",
        "wifioff" to """<path d="M2.5 9a14 14 0 0 1 19 0"/><path d="M5.5 12.5a9.5 9.5 0 0 1 13 0"/><path d="M8.8 16a5 5 0 0 1 6.4 0"/><path d="M3 3l18 18"/>""",
        "ir" to """<circle cx="5" cy="12" r="2"/><path d="M10 8.5a5 5 0 0 1 0 7"/><path d="M13.5 6a9 9 0 0 1 0 12"/><path d="M17 3.5a13 13 0 0 1 0 17"/>""",
        "tv" to """<rect x="2.5" y="4.5" width="19" height="13" rx="2.5"/><path d="M8 20.5h8"/>""",
        "search" to """<circle cx="11" cy="11" r="6.5"/><path d="m20 20-4.2-4.2"/>""",
        "kbd" to """<rect x="2.5" y="6" width="19" height="12" rx="2.5"/><path d="M6.5 10h.01M10 10h.01M14 10h.01M17.5 10h.01M8 14h8"/>""",
        "apps" to """<rect x="4" y="4" width="7" height="7" rx="2"/><rect x="13" y="4" width="7" height="7" rx="2"/><rect x="4" y="13" width="7" height="7" rx="2"/><rect x="13" y="13" width="7" height="7" rx="2"/>""",
        "touch" to """<rect x="3.5" y="3.5" width="17" height="17" rx="5"/><circle cx="12" cy="12" r="2.6"/><path d="M12 6.5v1M12 16.5v1M6.5 12h1M16.5 12h1"/>""",
        "num" to """<g fill="currentColor" stroke="none"><circle cx="6" cy="6" r="1.6"/><circle cx="12" cy="6" r="1.6"/><circle cx="18" cy="6" r="1.6"/><circle cx="6" cy="12" r="1.6"/><circle cx="12" cy="12" r="1.6"/><circle cx="18" cy="12" r="1.6"/><circle cx="6" cy="18" r="1.6"/><circle cx="12" cy="18" r="1.6"/><circle cx="18" cy="18" r="1.6"/></g>""",
        "remote" to """<rect x="7" y="2.5" width="10" height="19" rx="5"/><circle cx="12" cy="8.5" r="2.3"/><path d="M10 14.5h4M10 17.5h4"/>""",
        "pp" to """<path d="M4 6v12l8-6z" fill="currentColor"/><path d="M15 6v12M19.5 6v12"/>""",
        "ff" to """<path d="M3.5 6.5v11L11 12zm8.5 0v11l7.5-5.5z" fill="currentColor" stroke="none"/>""",
        "rew" to """<path d="M20.5 6.5v11L13 12zm-8.5 0v11L4.5 12z" fill="currentColor" stroke="none"/>""",
        "stop" to """<rect x="6" y="6" width="12" height="12" rx="2.5" fill="currentColor" stroke="none"/>""",
        "prev" to """<path d="M18 6v12l-9-6z" fill="currentColor" stroke="none"/><path d="M6 6v12"/>""",
        "next" to """<path d="M6 6v12l9-6z" fill="currentColor" stroke="none"/><path d="M18 6v12"/>""",
        "check" to """<path d="m5 12.5 4.5 4.5L19 7.5"/>""",
        "x" to """<path d="M6 6l12 12M18 6 6 18"/>""",
        "lock" to """<rect x="5" y="10.5" width="14" height="10" rx="2.5"/><path d="M8 10.5V7a4 4 0 0 1 8 0v3.5"/>""",
        "refresh" to """<path d="M20 11.5a8 8 0 1 1-2.4-5.7"/><path d="M20 4v5h-5"/>""",
        "info" to """<circle cx="12" cy="12" r="9"/><path d="M12 11v5.5M12 7.8h.01"/>""",
        "list" to """<path d="M9 6.5h11M9 12h11M9 17.5h11M4.5 6.5h.01M4.5 12h.01M4.5 17.5h.01"/>""",
        "guide" to """<rect x="3" y="4.5" width="18" height="15" rx="2.5"/><path d="M3 9.5h18M9 9.5v10"/>""",
        "bs" to """<path d="M9 5h10.5a1.5 1.5 0 0 1 1.5 1.5v11a1.5 1.5 0 0 1-1.5 1.5H9l-6-7z"/><path d="m12 9.5 5 5m0-5-5 5"/>""",
        "enter" to """<path d="M19 5v7a3 3 0 0 1-3 3H5"/><path d="m9 11-4 4 4 4"/>""",
        "clip" to """<rect x="8" y="3" width="8" height="4" rx="1"/><path d="M8 5H6.5A2.5 2.5 0 0 0 4 7.5v11A2.5 2.5 0 0 0 6.5 21h11a2.5 2.5 0 0 0 2.5-2.5v-11A2.5 2.5 0 0 0 17.5 5H16"/>""",
        "send" to """<path d="M4 12 20 4l-4 16-4-7z"/><path d="m12 13 8-9"/>""",
        "shield" to """<path d="M12 3 4.5 6v6c0 4.5 3.2 7.7 7.5 9 4.3-1.3 7.5-4.5 7.5-9V6z"/><path d="m9 12 2.2 2.2L15.5 10"/>""",
        "ban" to """<circle cx="12" cy="12" r="8.5"/><path d="m6 6 12 12"/>""",
        "edit" to """<path d="M4 20h4L19 9l-4-4L4 16z"/>""",
        "mic" to """<rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5.5 11a6.5 6.5 0 0 0 13 0M12 17.5V21"/>""",
        "cc" to """<rect x="3" y="5" width="18" height="14" rx="2.5"/><path d="M10.5 10.2a2.3 2.3 0 1 0 0 3.6M17 10.2a2.3 2.3 0 1 0 0 3.6"/>""",
        "trash" to """<path d="M4.5 7h15M9.5 7V4.5h5V7M6.5 7l1 13h9l1-13"/>""",
        "box" to """<rect x="3" y="8" width="18" height="9" rx="2.5"/><path d="M7 12.5h.01M17 12.5h3"/>"""
    )

    private class Shape(val path: Path, val fill: Boolean, val stroke: Boolean)
    private val cache = HashMap<String, List<Shape>>()

    private fun attr(tag: String, name: String): String? =
        Regex("""\s$name="([^"]*)"""").find(tag)?.groupValues?.get(1)

    private fun shapes(name: String): List<Shape> = cache.getOrPut(name) {
        val src = SRC[name] ?: SRC.getValue("info")
        val groupFill = src.startsWith("<g fill=")
        Regex("""<(path|circle|rect)([^>]*)/>""").findAll(src).map { m ->
            val tag = m.groupValues[2]
            val p = Path()
            when (m.groupValues[1]) {
                "path" -> SvgPath.parse(attr(tag, "d") ?: "", p)
                "circle" -> p.addCircle(attr(tag, "cx")!!.toFloat(), attr(tag, "cy")!!.toFloat(), attr(tag, "r")!!.toFloat(), Path.Direction.CW)
                "rect" -> {
                    val x = attr(tag, "x")!!.toFloat(); val y = attr(tag, "y")!!.toFloat()
                    val w = attr(tag, "width")!!.toFloat(); val h = attr(tag, "height")!!.toFloat()
                    val rx = attr(tag, "rx")?.toFloat() ?: 0f
                    p.addRoundRect(RectF(x, y, x + w, y + h), rx, rx, Path.Direction.CW)
                }
            }
            val fill = groupFill || attr(tag, "fill") == "currentColor"
            val stroke = !groupFill && attr(tag, "stroke") != "none"
            Shape(p, fill, stroke)
        }.toList()
    }

    /** A drawable of icon [name] tinted with [color]; size it with setBounds or by the view. */
    fun get(name: String, color: Int, strokeWidth: Float = 1.8f): Drawable = IconDrawable(shapes(name), color, strokeWidth)

    private class IconDrawable(val shapes: List<Shape>, var color: Int, val sw: Float) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        override fun draw(canvas: Canvas) {
            val b = bounds
            val s = minOf(b.width(), b.height()) / 24f
            canvas.save()
            canvas.translate(b.left + (b.width() - 24 * s) / 2, b.top + (b.height() - 24 * s) / 2)
            canvas.scale(s, s)
            paint.color = color
            for (sh in shapes) {
                if (sh.fill) { paint.style = Paint.Style.FILL; canvas.drawPath(sh.path, paint) }
                if (sh.stroke) { paint.style = Paint.Style.STROKE; paint.strokeWidth = sw; canvas.drawPath(sh.path, paint) }
            }
            canvas.restore()
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
        override fun getIntrinsicWidth() = -1
        override fun getIntrinsicHeight() = -1
    }
}

/** SVG path-data parser (M L H V C S Q T A Z, absolute and relative). */
object SvgPath {
    fun parse(d: String, p: Path) {
        val tokens = Regex("""[MmLlHhVvCcSsQqTtAaZz]|-?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?""").findAll(d).map { it.value }.toList()
        var i = 0
        var cmd = 'M'
        var x = 0f; var y = 0f; var sx = 0f; var sy = 0f
        var lcx = 0f; var lcy = 0f // last control point for S/T
        var prev = ' '
        fun num(): Float = tokens[i++].toFloat()
        fun isNum() = i < tokens.size && !tokens[i][0].isLetter()
        // Arc flags may be written without separators ("0 1 0"); our tokenizer keeps them as separate numbers already,
        // except compact forms like "01" which this icon set does not use.
        while (i < tokens.size) {
            if (!isNum()) { cmd = tokens[i++][0] }
            val rel = cmd.isLowerCase()
            val ox = if (rel) x else 0f; val oy = if (rel) y else 0f
            when (cmd.uppercaseChar()) {
                'M' -> { x = ox + num(); y = oy + num(); p.moveTo(x, y); sx = x; sy = y; cmd = if (rel) 'l' else 'L' }
                'L' -> { x = ox + num(); y = oy + num(); p.lineTo(x, y) }
                'H' -> { x = (if (rel) x else 0f) + num(); p.lineTo(x, y) }
                'V' -> { y = (if (rel) y else 0f) + num(); p.lineTo(x, y) }
                'C' -> {
                    val x1 = ox + num(); val y1 = oy + num(); val x2 = ox + num(); val y2 = oy + num()
                    x = ox + num(); y = oy + num(); p.cubicTo(x1, y1, x2, y2, x, y); lcx = x2; lcy = y2
                }
                'S' -> {
                    val x1 = if (prev.uppercaseChar() in "CS") 2 * x - lcx else x
                    val y1 = if (prev.uppercaseChar() in "CS") 2 * y - lcy else y
                    val x2 = ox + num(); val y2 = oy + num()
                    x = ox + num(); y = oy + num(); p.cubicTo(x1, y1, x2, y2, x, y); lcx = x2; lcy = y2
                }
                'Q' -> {
                    val x1 = ox + num(); val y1 = oy + num()
                    x = ox + num(); y = oy + num(); p.quadTo(x1, y1, x, y); lcx = x1; lcy = y1
                }
                'T' -> {
                    val x1 = if (prev.uppercaseChar() in "QT") 2 * x - lcx else x
                    val y1 = if (prev.uppercaseChar() in "QT") 2 * y - lcy else y
                    x = ox + num(); y = oy + num(); p.quadTo(x1, y1, x, y); lcx = x1; lcy = y1
                }
                'A' -> {
                    val rx = num(); val ry = num(); val rot = num(); val large = num() != 0f; val sweep = num() != 0f
                    val nx = ox + num(); val ny = oy + num()
                    arc(p, x, y, nx, ny, rx, ry, rot, large, sweep)
                    x = nx; y = ny
                }
                'Z' -> { p.close(); x = sx; y = sy }
            }
            prev = cmd
        }
    }

    private fun arc(p: Path, x0: Float, y0: Float, x1: Float, y1: Float, rxIn: Float, ryIn: Float, angle: Float, large: Boolean, sweep: Boolean) {
        if (x0 == x1 && y0 == y1) return
        var rx = abs(rxIn.toDouble()); var ry = abs(ryIn.toDouble())
        if (rx == 0.0 || ry == 0.0) { p.lineTo(x1, y1); return }
        val phi = Math.toRadians(angle.toDouble())
        val cp = cos(phi); val sp = sin(phi)
        val dx = (x0 - x1) / 2.0; val dy = (y0 - y1) / 2.0
        val x1p = cp * dx + sp * dy; val y1p = -sp * dx + cp * dy
        val lambda = (x1p * x1p) / (rx * rx) + (y1p * y1p) / (ry * ry)
        if (lambda > 1) { rx *= sqrt(lambda); ry *= sqrt(lambda) }
        val num = rx * rx * ry * ry - rx * rx * y1p * y1p - ry * ry * x1p * x1p
        val den = rx * rx * y1p * y1p + ry * ry * x1p * x1p
        var coef = sqrt(maxOf(0.0, num / den))
        if (large == sweep) coef = -coef
        val cxp = coef * (rx * y1p / ry); val cyp = coef * (-ry * x1p / rx)
        val cx = cp * cxp - sp * cyp + (x0 + x1) / 2.0
        val cy = sp * cxp + cp * cyp + (y0 + y1) / 2.0
        fun ang(ux: Double, uy: Double, vx: Double, vy: Double): Double {
            val a = atan2(ux * vy - uy * vx, ux * vx + uy * vy); return a
        }
        val th1 = ang(1.0, 0.0, (x1p - cxp) / rx, (y1p - cyp) / ry)
        var dth = ang((x1p - cxp) / rx, (y1p - cyp) / ry, (-x1p - cxp) / rx, (-y1p - cyp) / ry)
        if (!sweep && dth > 0) dth -= 2 * PI else if (sweep && dth < 0) dth += 2 * PI
        val segs = ceil(abs(dth) / (PI / 2)).toInt().coerceAtLeast(1)
        val delta = dth / segs
        val t = 4.0 / 3.0 * tan(delta / 4)
        var th = th1
        for (s in 0 until segs) {
            val c1 = cos(th); val s1 = sin(th); val c2 = cos(th + delta); val s2 = sin(th + delta)
            fun px(c: Double, s: Double) = (cx + rx * c * cp - ry * s * sp).toFloat()
            fun py(c: Double, s: Double) = (cy + rx * c * sp + ry * s * cp).toFloat()
            val e1x = c1 - t * s1; val e1y = s1 + t * c1
            val e2x = c2 + t * s2; val e2y = s2 - t * c2
            p.cubicTo(px(e1x, e1y), py(e1x, e1y), px(e2x, e2y), py(e2x, e2y), px(c2, s2), py(c2, s2))
            th += delta
        }
    }
}
