package app.tvremote.xiaomi.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

/** Colour tokens. Xiaomi orange is the single accent: only things that send a command use it. */
class Pal(val dark: Boolean) {
    val bg = if (dark) 0xFF0D0E12.toInt() else 0xFFF2F3F7.toInt()
    val s1 = if (dark) 0xFF16181E.toInt() else 0xFFFFFFFF.toInt()
    val s2 = if (dark) 0xFF1E2129.toInt() else 0xFFFFFFFF.toInt()
    val s3 = if (dark) 0xFF2B2F3A.toInt() else 0xFFE3E6EE.toInt()
    val ln = if (dark) 0x14FFFFFF else 0x170C101E
    val ink = if (dark) 0xFFF3F4F8.toInt() else 0xFF0D1018.toInt()
    val mut = if (dark) 0xFF8D93A4.toInt() else 0xFF5C6375.toInt()
    val acc = if (dark) 0xFFFF7A21.toInt() else 0xFFFF6900.toInt()
    val accC = if (dark) 0x2EFF7A21 else 0x1FFF6900
    val ok = if (dark) 0xFF34D69C.toInt() else 0xFF0C9F6C.toInt()
    val err = if (dark) 0xFFFF5D6C.toInt() else 0xFFE3364A.toInt()
    val warn = if (dark) 0xFFFFB547.toInt() else 0xFFB86E00.toInt()
    val kb = if (dark) 0xFF1A1C22.toInt() else 0xFFD9DCE4.toInt()
    val border = if (dark) 0 else 0x120A0E1E

    fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(s: Int) = (((a shr s) and 0xFF) * (1 - t) + ((b shr s) and 0xFF) * t).toInt() shl s
        return ch(24) or ch(16) or ch(8) or ch(0)
    }
    fun alpha(c: Int, a: Float) = (c and 0xFFFFFF) or ((a * 255).toInt() shl 24)
}

enum class Haptic { TAP, OK, REPEAT, POWER, DOUBLE, ERROR }

/** Builder helpers bound to the current palette, scale and haptics setting. */
class Ui(val ctx: Context, val p: Pal, val big: Boolean, val hapticLevel: Int) {
    val k = if (big) 1.15f else 1f
    fun dp(v: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics).toInt()
    fun dp(v: Int) = dp(v.toFloat())
    fun kdp(v: Int) = dp(v * k)

    fun round(color: Int, radiusDp: Float, stroke: Int = p.border): GradientDrawable = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radiusDp).toFloat()
        if (stroke != 0) setStroke(dp(1f).coerceAtLeast(1), stroke)
    }
    fun oval(color: Int) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }

    fun haptic(v: View, h: Haptic) {
        if (hapticLevel == 0) return
        val strong = hapticLevel == 2
        val c = when (h) {
            Haptic.TAP -> if (strong) HapticFeedbackConstants.VIRTUAL_KEY else HapticFeedbackConstants.KEYBOARD_TAP
            Haptic.OK -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
            Haptic.REPEAT -> HapticFeedbackConstants.CLOCK_TICK
            Haptic.POWER -> HapticFeedbackConstants.LONG_PRESS
            Haptic.DOUBLE -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS
            Haptic.ERROR -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
        }
        v.performHapticFeedback(c)
        if (h == Haptic.DOUBLE) v.postDelayed({ v.performHapticFeedback(c) }, 90)
    }

    fun text(s: CharSequence, sizeSp: Float = 15f, color: Int = p.ink, bold: Boolean = false): TextView = TextView(ctx).apply {
        text = s; setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp); setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        includeFontPadding = false
        setLineSpacing(0f, 1.15f)
    }
    fun title(s: String) = text(s, 27f, p.ink, true).apply { letterSpacing = -0.02f; setPadding(0, dp(6), 0, dp(8)) }
    fun sub(s: CharSequence) = text(s, 15f, p.mut).apply { setPadding(0, 0, 0, dp(14)) }
    fun cap(s: String) = text(s, 13f, p.mut, true).apply { setPadding(dp(4), dp(18), dp(4), dp(8)) }

    fun icon(name: String, sizeDp: Int = 22, color: Int = p.ink): ImageView = ImageView(ctx).apply {
        setImageDrawable(Icons.get(name, color)); layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    fun col(padH: Int = 0) = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(padH), 0, dp(padH), 0) }
    fun row(gapDp: Int = 0) = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; if (gapDp > 0) dividerPadding = 0; tag = gapDp }

    fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT, weight: Float = 0f,
           top: Int = 0, bottom: Int = 0, left: Int = 0, right: Int = 0) =
        LinearLayout.LayoutParams(w, h, weight).apply { setMargins(dp(left), dp(top), dp(right), dp(bottom)) }

    /** Grid of equal-width cells with [gapDp] spacing. */
    fun grid(cols: Int, gapDp: Int, cells: List<View>, cellHeight: Int = ViewGroup.LayoutParams.WRAP_CONTENT): LinearLayout {
        val g = col()
        cells.chunked(cols).forEachIndexed { r, items ->
            val rw = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            for (c in 0 until cols) {
                val v = items.getOrNull(c) ?: View(ctx)
                rw.addView(v, LinearLayout.LayoutParams(0, cellHeight, 1f).apply { if (c > 0) leftMargin = dp(gapDp) })
            }
            g.addView(rw, lp(top = if (r > 0) gapDp else 0))
        }
        return g
    }

    fun spacer(weight: Float = 1f, minDp: Int = 8) = View(ctx).apply { layoutParams = LinearLayout.LayoutParams(1, dp(minDp), weight) }

    /** Primary / secondary full-width buttons. */
    fun button(label: String, primary: Boolean, iconName: String? = null, onClick: (View) -> Unit): View {
        val b = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            background = round(if (primary) p.acc else p.s2, 18f, if (primary) 0 else p.border)
            minimumHeight = dp(54); setPadding(dp(20), 0, dp(20), 0)
            isClickable = true; isFocusable = true
            setOnClickListener { haptic(it, Haptic.TAP); onClick(it) }
            contentDescription = label
        }
        val col = if (primary) Color.WHITE else p.ink
        if (iconName != null) b.addView(icon(iconName, 20, col), lp(dp(20), dp(20), right = 8))
        b.addView(text(label, 16f, col, true))
        pressScale(b)
        return b
    }

    fun textButton(label: String, onClick: () -> Unit) = text(label, 15f, p.acc, true).apply {
        gravity = Gravity.CENTER; minHeight = dp(44); setPadding(dp(8), 0, dp(8), 0)
        setOnClickListener { onClick() }
    }

    fun iconButton(name: String, desc: String, onClick: (View) -> Unit) = ImageView(ctx).apply {
        setImageDrawable(Icons.get(name, p.ink)); scaleType = ImageView.ScaleType.CENTER_INSIDE
        setPadding(dp(11), dp(11), dp(11), dp(11)); contentDescription = desc
        background = null
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        setOnClickListener { onClick(it) }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun pressScale(v: View) {
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.97f).scaleY(0.97f).setDuration(80).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
            }
            false
        }
    }

    /** Card-like group container. */
    fun group() = col().apply { background = round(p.s1, 20f) ; clipToOutline = true }

    fun dot(color: Int, sizeDp: Int = 8) = View(ctx).apply { background = oval(color); layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)) }
}

/**
 * A remote key: rounded tile with an icon and optional caption.
 * Fires on touch-down (feels instant), optionally repeats every 120 ms while held.
 */
@SuppressLint("ViewConstructor")
class KeyView(private val ui: Ui, iconName: String?, caption: String?, label: String?,
              private val repeat: Boolean = false, private val haptic: Haptic = Haptic.TAP,
              textSizeSp: Float = 24f, private val bgColor: Int = ui.p.s2, private val fg: Int = ui.p.ink,
              radiusDp: Float = 20f, private val onRelease: (() -> Unit)? = null,
              private val onPress: (KeyView) -> Unit) : LinearLayout(ui.ctx) {

    private val handler = Handler(Looper.getMainLooper())
    private var repeating: Runnable? = null
    private val normalBg = ui.round(bgColor, radiusDp)
    private val pressedBg = ui.round(ui.p.s3, radiusDp)
    var iconView: ImageView? = null

    init {
        orientation = VERTICAL; gravity = Gravity.CENTER
        background = normalBg
        minimumHeight = ui.kdp(if (caption != null) 62 else 52)
        isClickable = true; isFocusable = true
        contentDescription = caption ?: label
        if (iconName != null) addView(ui.icon(iconName, 22, fg).also { iconView = it })
        if (label != null) addView(ui.text(label, textSizeSp, fg, true).apply { gravity = Gravity.CENTER })
        if (caption != null) addView(ui.text(caption, 12f, ui.p.mut).apply { gravity = Gravity.CENTER; setPadding(0, ui.dp(4), 0, 0); maxLines = 1 })
    }

    fun setIconColor(c: Int, name: String) { iconView?.setImageDrawable(Icons.get(name, c)) }

    private fun stop() {
        repeating?.let { handler.removeCallbacks(it) }; repeating = null
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                background = pressedBg
                animate().scaleX(0.93f).scaleY(0.93f).setDuration(80).start()
                ui.haptic(this, haptic)
                onPress(this)
                if (repeat) {
                    val r = object : Runnable {
                        override fun run() { ui.haptic(this@KeyView, Haptic.REPEAT); onPress(this@KeyView); handler.postDelayed(this, 120) }
                    }
                    repeating = r
                    handler.postDelayed(r, 420)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                stop(); background = normalBg
                animate().scaleX(1f).scaleY(1f).setDuration(160).start()
                onRelease?.invoke()
            }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); onPress(this); return true }
    override fun onDetachedFromWindow() { stop(); super.onDetachedFromWindow() }
}

/** Round D-pad: four sectors and OK in the middle; the pressed sector lights up in the accent colour. */
class DPadView(private val ui: Ui, private val onKey: (Int) -> Unit) : View(ui.ctx) {
    companion object { const val UP = 0; const val RIGHT = 1; const val DOWN = 2; const val LEFT = 3; const val OK = 4 }
    private val p = ui.p
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var pressed = -1
    private val handler = Handler(Looper.getMainLooper())
    private var rep: Runnable? = null
    private val icons = listOf("up", "right", "down", "left").map { Icons.get(it, p.mut) }
    private val iconsOn = listOf("up", "right", "down", "left").map { Icons.get(it, p.acc) }
    private val size = ui.kdp(248)

    init { isClickable = true; contentDescription = "Крестовина" }

    override fun onMeasure(w: Int, h: Int) { setMeasuredDimension(size, size) }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f; val r = min(cx, cy)
        val okR = ui.kdp(49).toFloat()
        val rect = RectF(cx - r, cy - r, cx + r, cy + r)
        paint.style = Paint.Style.FILL
        for (i in 0..3) {
            paint.color = if (pressed == i) p.mix(p.s2, p.acc, 0.24f) else p.s2
            c.drawArc(rect, -135f + i * 90f, 90f, true, paint)
        }
        // gaps between sectors
        paint.color = p.bg; paint.style = Paint.Style.STROKE; paint.strokeWidth = ui.dp(3f).toFloat()
        val d = r * 0.7072f
        c.drawLine(cx - d, cy - d, cx + d, cy + d, paint); c.drawLine(cx - d, cy + d, cx + d, cy - d, paint)
        // outline
        paint.color = p.ln; paint.strokeWidth = ui.dp(1f).toFloat(); c.drawCircle(cx, cy, r - paint.strokeWidth / 2, paint)
        // arrows
        val ir = ui.kdp(14); val off = r * 0.72f
        val pos = listOf(cx to cy - off, cx + off to cy, cx to cy + off, cx - off to cy)
        for (i in 0..3) {
            val dr = if (pressed == i) iconsOn[i] else icons[i]
            val (x, y) = pos[i]
            dr.setBounds((x - ir).toInt(), (y - ir).toInt(), (x + ir).toInt(), (y + ir).toInt()); dr.draw(c)
        }
        // OK button
        paint.style = Paint.Style.FILL; paint.color = p.bg; c.drawCircle(cx, cy, okR + ui.dp(5), paint)
        paint.color = if (pressed == OK) p.acc else p.s1; c.drawCircle(cx, cy, okR, paint)
        if (pressed != OK) {
            paint.style = Paint.Style.STROKE; paint.strokeWidth = ui.dp(1.5f).toFloat(); paint.color = p.alpha(p.acc, 0.45f)
            c.drawCircle(cx, cy, okR - paint.strokeWidth / 2, paint)
        }
        paint.style = Paint.Style.FILL; paint.color = if (pressed == OK) Color.WHITE else p.acc
        paint.textSize = ui.dp(20f).toFloat(); paint.typeface = Typeface.DEFAULT_BOLD; paint.textAlign = Paint.Align.CENTER
        c.drawText("OK", cx, cy - (paint.descent() + paint.ascent()) / 2, paint)
    }

    private fun hit(x: Float, y: Float): Int {
        val dx = x - width / 2f; val dy = y - height / 2f
        if (hypot(dx, dy) < ui.kdp(54)) return OK
        val a = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble()))
        return when {
            a >= -135 && a < -45 -> UP
            a >= -45 && a < 45 -> RIGHT
            a >= 45 && a < 135 -> DOWN
            else -> LEFT
        }
    }

    private fun stopRep() { rep?.let { handler.removeCallbacks(it) }; rep = null }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val dx = e.x - width / 2f; val dy = e.y - height / 2f
                if (hypot(dx, dy) > width / 2f) return false
                val h = hit(e.x, e.y); pressed = h; invalidate()
                ui.haptic(this, if (h == OK) Haptic.OK else Haptic.TAP)
                onKey(h)
                if (h != OK) {
                    val r = object : Runnable { override fun run() { ui.haptic(this@DPadView, Haptic.REPEAT); onKey(h); handler.postDelayed(this, 120) } }
                    rep = r; handler.postDelayed(r, 420)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { stopRep(); pressed = -1; invalidate() }
        }
        return true
    }

    override fun onDetachedFromWindow() { stopRep(); super.onDetachedFromWindow() }
}

/** Gesture pad: swipe = arrows (one step per ~56 dp of travel), tap = OK, hold = menu. */
class TouchPadView(private val ui: Ui, private val onGesture: (String) -> Unit) : View(ui.ctx) {
    private val p = ui.p
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private data class Dot(val x: Float, val y: Float, val t: Long)
    private val trail = ArrayList<Dot>()
    private var sx = 0f; private var sy = 0f; private var ax = 0f; private var ay = 0f
    private var steps = 0
    private var longFired = false
    private var flashIcon: Drawable? = null
    private var flashT = 0L
    private val step = ui.dp(56).toFloat()
    private val handler = Handler(Looper.getMainLooper())
    private val longPress = Runnable { longFired = true; ui.haptic(this, Haptic.POWER); fire("menu") }
    var hint: String = "Свайп — стрелки · тап — OK\nудержание — меню"

    init { isClickable = true; contentDescription = "Тачпад" }

    private fun fire(g: String) {
        onGesture(g)
        flashIcon = Icons.get(when (g) { "ok" -> "check"; "menu" -> "dots"; else -> g }, p.acc)
        flashT = SystemClock.uptimeMillis(); invalidate()
    }

    override fun onDraw(c: Canvas) {
        val r = ui.dp(28f).toFloat()
        paint.style = Paint.Style.FILL; paint.color = p.s1
        c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, paint)
        paint.color = p.ln
        val g = ui.dp(22f).toFloat()
        var y = g / 2
        while (y < height) { var x = g / 2; while (x < width) { c.drawCircle(x, y, ui.dp(1.2f).toFloat(), paint); x += g }; y += g }
        val now = SystemClock.uptimeMillis()
        trail.removeAll { now - it.t > 500 }
        for (d in trail) {
            val a = 1f - (now - d.t) / 500f
            paint.color = p.alpha(p.acc, a); c.drawCircle(d.x, d.y, ui.dp(9f) * (0.3f + 0.7f * a), paint)
        }
        val ft = now - flashT
        flashIcon?.let { ic ->
            if (ft < 500) {
                val a = 1f - ft / 500f; val s = ui.dp(44) * (0.8f + 0.45f * ft / 500f)
                paint.color = p.alpha(p.acc, 0.18f * a); c.drawCircle(width / 2f, height * 0.44f, s, paint)
                val isz = ui.dp(20); ic.alpha = (255 * a).toInt()
                ic.setBounds((width / 2 - isz), (height * 0.44f - isz).toInt(), (width / 2 + isz), (height * 0.44f + isz).toInt()); ic.draw(c)
            }
        }
        paint.color = p.mut; paint.textSize = ui.dp(14f).toFloat(); paint.textAlign = Paint.Align.CENTER
        hint.split("\n").forEachIndexed { i, line -> c.drawText(line, width / 2f, height - ui.dp(40f) + i * ui.dp(19f).toFloat(), paint) }
        if (trail.isNotEmpty() || ft < 500) postInvalidateOnAnimation()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val now = SystemClock.uptimeMillis()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                sx = e.x; sy = e.y; ax = e.x; ay = e.y; steps = 0; longFired = false
                trail.add(Dot(e.x, e.y, now)); invalidate()
                handler.postDelayed(longPress, 600)
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                trail.add(Dot(e.x, e.y, now)); invalidate()
                if (hypot(e.x - sx, e.y - sy) > ui.dp(10)) handler.removeCallbacks(longPress)
                if (longFired) return true
                val dx = e.x - ax; val dy = e.y - ay
                if (abs(dx) > step || abs(dy) > step) {
                    val g = if (abs(dx) > abs(dy)) (if (dx > 0) "right" else "left") else (if (dy > 0) "down" else "up")
                    ui.haptic(this, Haptic.REPEAT); fire(g); steps++
                    ax = e.x; ay = e.y
                }
            }
            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(longPress)
                if (longFired || steps > 0) return true
                val dx = e.x - sx; val dy = e.y - sy
                if (hypot(dx, dy) < ui.dp(12)) { ui.haptic(this, Haptic.OK); fire("ok") }
                else { ui.haptic(this, Haptic.TAP); fire(if (abs(dx) > abs(dy)) (if (dx > 0) "right" else "left") else (if (dy > 0) "down" else "up")) }
            }
            MotionEvent.ACTION_CANCEL -> handler.removeCallbacks(longPress)
        }
        return true
    }
}

/** Animated pill toast at the top of the screen, showing what was just sent. */
class TopToast(private val ui: Ui) : LinearLayout(ui.ctx) {
    private val main = ui.text("", 14f, ui.p.bg, true)
    private val code = ui.text("", 12f, ui.p.alpha(ui.p.bg, 0.65f)).apply { typeface = Typeface.MONOSPACE }
    private val hide = Runnable { animate().translationY(-ui.dp(120f).toFloat()).setDuration(220).start() }

    init {
        orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = ui.round(ui.p.ink, 999f, 0)
        setPadding(ui.dp(16), ui.dp(8), ui.dp(14), ui.dp(8))
        addView(main); addView(code, ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, left = 10))
        translationY = -ui.dp(120f).toFloat()
        elevation = ui.dp(6f).toFloat()
    }

    fun show(text: String, detail: String? = null, ms: Long = 1100) {
        main.text = text; code.text = detail ?: ""; code.visibility = if (detail.isNullOrEmpty()) GONE else VISIBLE
        removeCallbacks(hide)
        animate().translationY(0f).setDuration(220).start()
        postDelayed(hide, ms)
    }

    companion object {
        fun params(ui: Ui) = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = ui.dp(8) }
    }
}

/** iOS/Material-like switch drawn to match the mock-up. */
class SwitchView(private val ui: Ui, var on: Boolean) : View(ui.ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(ui.dp(50), ui.dp(30))
    override fun onDraw(c: Canvas) {
        paint.color = if (on) ui.p.acc else ui.p.s3
        val r = height / 2f
        c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, paint)
        paint.color = Color.WHITE
        val kr = ui.dp(12f).toFloat()
        c.drawCircle(if (on) width - ui.dp(3) - kr else ui.dp(3) + kr, r, kr, paint)
    }
}

/** Segmented control. */
fun Ui.segmented(options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit): View {
    val wrap = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; background = round(p.s3, 14f, 0); setPadding(dp(3), dp(3), dp(3), dp(3))
    }
    options.forEachIndexed { i, (v, label) ->
        val on = v == selected
        val t = text(label, 13.5f, if (on) p.ink else p.mut, on).apply {
            gravity = Gravity.CENTER; minHeight = dp(38)
            background = if (on) round(p.s1, 11f, 0) else null
            setOnClickListener { haptic(it, Haptic.TAP); onPick(v) }
        }
        wrap.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) leftMargin = dp(3) })
    }
    return wrap
}

/** A settings / list row: optional leading icon tile, title, subtitle and trailing view. */
fun Ui.item(title: String, subtitle: String? = null, leadIcon: String? = null, leadColor: Int = p.ink, leadBg: Int = p.s3,
            trailing: View? = null, titleColor: Int = p.ink, onClick: ((View) -> Unit)? = null): LinearLayout {
    val r = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(56); setPadding(dp(14), dp(10), dp(14), dp(10))
        if (onClick != null) { isClickable = true; setOnClickListener { haptic(it, Haptic.TAP); onClick(it) } }
    }
    if (leadIcon != null) {
        val f = FrameLayout(ctx).apply { background = round(leadBg, 12f, 0) }
        f.addView(icon(leadIcon, 18, leadColor), FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
        r.addView(f, lp(dp(36), dp(36), right = 12))
    }
    val tx = col()
    tx.addView(text(title, 15f, titleColor))
    if (subtitle != null) tx.addView(text(subtitle, 12.5f, p.mut).apply { setPadding(0, dp(3), 0, 0) })
    r.addView(tx, lp(0, weight = 1f))
    if (trailing != null) r.addView(trailing)
    return r
}

fun Ui.divided(group: LinearLayout, items: List<View>): LinearLayout {
    items.forEachIndexed { i, v ->
        if (i > 0) group.addView(View(ctx).apply { setBackgroundColor(p.ln) }, lp(h = 1))
        group.addView(v)
    }
    return group
}
