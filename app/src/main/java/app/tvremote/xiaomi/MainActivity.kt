package app.tvremote.xiaomi

import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.tvremote.xiaomi.net.AtvPairing
import app.tvremote.xiaomi.net.AtvRemote
import app.tvremote.xiaomi.net.ConnState
import app.tvremote.xiaomi.net.Discovery
import app.tvremote.xiaomi.net.FoundTv
import app.tvremote.xiaomi.net.IrRemote
import app.tvremote.xiaomi.net.Key
import app.tvremote.xiaomi.net.Kind
import app.tvremote.xiaomi.net.PatchWallRemote
import app.tvremote.xiaomi.net.Press
import app.tvremote.xiaomi.net.Remote
import app.tvremote.xiaomi.net.RemoteListener
import app.tvremote.xiaomi.ui.DPadView
import app.tvremote.xiaomi.ui.Haptic
import app.tvremote.xiaomi.ui.Icons
import app.tvremote.xiaomi.ui.KeyView
import app.tvremote.xiaomi.ui.Pal
import app.tvremote.xiaomi.ui.SwitchView
import app.tvremote.xiaomi.ui.TopToast
import app.tvremote.xiaomi.ui.TouchPadView
import app.tvremote.xiaomi.ui.Ui
import app.tvremote.xiaomi.ui.divided
import app.tvremote.xiaomi.ui.item
import app.tvremote.xiaomi.ui.segmented
import java.util.concurrent.Executors

class MainActivity : Activity(), RemoteListener {

    private lateinit var store: Store
    private lateinit var ui: Ui
    private lateinit var root: FrameLayout
    private var toast: TopToast? = null
    private val main = Handler(Looper.getMainLooper())
    private val bg = Executors.newSingleThreadExecutor()

    private var screen = "remote"
    private var onbPage = 0

    private var remote: Remote? = null
    private var tv: SavedTv? = null
    private var connState = ConnState.IDLE
    private var connDetail: String? = null
    private var volume = -1
    private var volumeMax = 100
    private var muted = false
    private var tvOn = true
    private var imeActive = false
    private var imeApp: String? = null

    private var discovery: Discovery? = null
    private val found = LinkedHashMap<String, FoundTv>()
    private var scanning = false

    private var pairing: AtvPairing? = null
    private var pairTv: SavedTv? = null
    private var pairStep = "starting" // starting | code | checking | bad | error
    private var pairMsg: String? = null
    private var pairCode = ""

    private var kbText = ""
    private var kbSync: Runnable? = null

    // ---------- lifecycle ----------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        root = FrameLayout(this)
        setContentView(root)
        @Suppress("DEPRECATION")
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        root.setOnApplyWindowInsetsListener { v, insets -> applyInsets(v, insets); insets }
        screen = when {
            !store.onboarded -> "onb"
            store.current != null -> "remote"
            else -> "scan"
        }
        savedInstanceState?.getString("screen")?.let { if (it != "pair") screen = it }
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putString("screen", screen) }

    override fun onStart() {
        super.onStart()
        if (remote == null) store.current?.let { connectTo(it, quiet = true) }
        if (screen == "scan") startScan()
    }

    override fun onStop() {
        super.onStop()
        remote?.close(); remote = null
        discovery?.stop(); discovery = null; scanning = false
    }

    override fun onConfigurationChanged(newConfig: Configuration) { super.onConfigurationChanged(newConfig); render() }

    @Suppress("DEPRECATION")
    private fun applyInsets(v: View, insets: WindowInsets) {
        if (Build.VERSION.SDK_INT >= 30) {
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val ime = insets.getInsets(WindowInsets.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
        } else {
            v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
        }
    }

    private fun isDark(): Boolean = when (store.theme) {
        "dark" -> true
        "light" -> false
        else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    @Suppress("DEPRECATION")
    private fun styleWindow(p: Pal) {
        if (Build.VERSION.SDK_INT < 35) { window.statusBarColor = p.bg; window.navigationBarColor = p.bg }
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (p.dark) 0 else light, light)
        } else {
            var f = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            if (!p.dark) f = f or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or (if (Build.VERSION.SDK_INT >= 26) View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0)
            window.decorView.systemUiVisibility = f
        }
        if (store.awake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    // ---------- navigation ----------

    private fun go(s: String) {
        if (screen == "scan" && s != "scan") { discovery?.stop(); discovery = null; scanning = false }
        if (screen == "pair" && s != "pair") { val pr = pairing; pairing = null; bg.execute { pr?.close() } }
        screen = s
        render(animate = true)
        if (s == "scan") startScan()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when (screen) {
            "remote", "onb" -> @Suppress("DEPRECATION") super.onBackPressed()
            "scan" -> if (tv != null) go("remote") else @Suppress("DEPRECATION") super.onBackPressed()
            "pair" -> go("scan")
            else -> go("remote")
        }
    }

    private fun render(animate: Boolean = false) {
        val p = Pal(isDark())
        ui = Ui(this, p, store.big, store.haptic)
        styleWindow(p)
        root.removeAllViews()
        root.setBackgroundColor(p.bg)
        val content: View = when (screen) {
            "onb" -> onboarding()
            "scan" -> scanScreen()
            "pair" -> pairScreen()
            "touch" -> withNav(touchScreen())
            "num" -> withNav(numScreen())
            "apps" -> withNav(appsScreen())
            "kbd" -> keyboardScreen()
            "set" -> settingsScreen()
            else -> withNav(remoteScreen())
        }
        root.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        toast = TopToast(ui).also { root.addView(it, TopToast.params(ui)) }
        if (animate) {
            content.alpha = 0f; content.translationX = ui.dp(14f).toFloat()
            content.animate().alpha(1f).translationX(0f).setDuration(280).start()
        }
        root.requestApplyInsets()
    }

    private fun say(text: String, detail: String? = null) = toast?.show(text, detail)

    // ---------- connection ----------

    private fun connectTo(t: SavedTv, quiet: Boolean = false) {
        remote?.close()
        tv = t
        store.currentId = t.id
        volume = -1; tvOn = true; imeActive = false
        val r: Remote = when (t.kind) {
            Kind.ATV -> AtvRemote(applicationContext, t.host)
            Kind.PATCHWALL -> PatchWallRemote(t.host)
            Kind.IR -> IrRemote(applicationContext, store.irPower)
        }
        r.listener = this
        remote = r
        connState = ConnState.CONNECTING
        r.connect()
        if (!quiet) render()
    }

    override fun onState(state: ConnState, detail: String?) {
        val prev = connState
        connState = state; connDetail = detail
        if (state == ConnState.NEED_PAIRING) {
            tv?.let { if (it.kind == Kind.ATV) { startPairing(it.copy(paired = false)); return } }
        }
        if (state == ConnState.CONNECTED && prev != ConnState.CONNECTED && prev != ConnState.IDLE) {
            ui.haptic(root, Haptic.OK)
        }
        if (screen in NAV_SCREENS || screen == "kbd") {
            if (prev != state) render()
        }
    }

    override fun onVolume(level: Int, max: Int, muted: Boolean) {
        volume = level; volumeMax = if (max > 0) max else 100; this.muted = muted
        root.findViewWithTag<TextView>("volv")?.text = volumeText()
    }

    override fun onIme(active: Boolean, app: String?) {
        val was = imeActive
        imeActive = active; if (app != null) imeApp = app
        if (active && !was && screen in NAV_SCREENS) {
            say("ТВ ждёт текст — откройте «Текст»")
        }
    }

    override fun onPower(on: Boolean) {
        if (tvOn != on) { tvOn = on; if (screen in NAV_SCREENS) render() }
    }

    private fun volumeText() = if (volume < 0) "—" else if (muted) "🔇" else volume.toString()

    /** Sends a key, with haptics already done by the view. Returns true when the key exists for this TV. */
    private fun send(k: Key, press: Press = Press.SHORT) {
        val r = remote
        if (r == null) { ui.haptic(root, Haptic.ERROR); say("Сначала выберите телевизор"); return }
        if (connState == ConnState.FAILED && r.kind != Kind.IR) { r.connect() }
        val ok = r.key(k, press)
        if (!ok) { ui.haptic(root, Haptic.ERROR); say("Нет на этой модели", k.label); return }
        if (r.kind == Kind.IR) flashIr()
        if (press == Press.LONG_END) return
        when (k) {
            Key.VOL_UP, Key.VOL_DOWN -> {
                if (r.kind != Kind.ATV && volume >= 0) volume = (volume + if (k == Key.VOL_UP) 1 else -1).coerceIn(0, volumeMax)
                say(if (volume >= 0) "Громкость $volume" else k.label, keyCode(k))
                root.findViewWithTag<TextView>("volv")?.text = volumeText()
            }
            else -> say(k.label, keyCode(k))
        }
    }

    private fun keyCode(k: Key): String = when (remote?.kind) {
        Kind.ATV -> android.view.KeyEvent.keyCodeToString(k.code)
        Kind.PATCHWALL -> "keycode=${k.patchwall}"
        Kind.IR -> "IR 0x%02X".format(k.ir ?: 0)
        null -> ""
    }

    private fun flashIr() {
        val b = root.findViewWithTag<View>("irled") ?: return
        b.background = ui.oval(0xFFFF4D6D.toInt())
        b.postDelayed({ b.background = ui.oval(ui.p.s3) }, 140)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val vk = event.keyCode
        if (store.volKeys && remote != null && screen in NAV_SCREENS && (vk == KeyEvent.KEYCODE_VOLUME_UP || vk == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            if (event.action == KeyEvent.ACTION_DOWN) { ui.haptic(root, Haptic.REPEAT); send(if (vk == KeyEvent.KEYCODE_VOLUME_UP) Key.VOL_UP else Key.VOL_DOWN) }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    // ---------- shared pieces ----------

    private fun statusOf(): Triple<Int, String, Int> {
        val p = ui.p
        val t = tv ?: return Triple(p.mut, "Не выбран", 0)
        if (t.kind == Kind.IR) return Triple(p.mut, "ИК · протокол Xiaomi", 0)
        if (!tvOn && connState == ConnState.CONNECTED) return Triple(p.mut, "ТВ в режиме ожидания", 0)
        return when (connState) {
            ConnState.CONNECTED -> Triple(p.ok, "Подключено", 1)
            ConnState.CONNECTING -> Triple(p.warn, "Подключение…", 0)
            ConnState.LOST -> Triple(p.warn, "Переподключение…", 0)
            ConnState.NEED_PAIRING -> Triple(p.warn, "Нужно сопряжение", 0)
            ConnState.FAILED -> Triple(p.err, "Нет связи", 0)
            ConnState.IDLE -> Triple(p.mut, "Не подключено", 0)
        }
    }

    private fun header(): View {
        val p = ui.p
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = ui.dp(56) }
        val dev = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = ui.round(p.s1, 18f); setPadding(ui.dp(8), ui.dp(7), ui.dp(10), ui.dp(7))
            isClickable = true; contentDescription = "Выбрать телевизор"
            setOnClickListener { ui.haptic(it, Haptic.TAP); go("scan") }
        }
        val isIr = tv?.kind == Kind.IR
        val tile = FrameLayout(this).apply { background = ui.round(if (isIr) 0x29FF4D6D else p.accC, 12f, 0) }
        tile.addView(ui.icon(if (isIr) "ir" else "tv", 20, if (isIr) 0xFFFF4D6D.toInt() else p.acc), FrameLayout.LayoutParams(ui.dp(20), ui.dp(20), Gravity.CENTER))
        dev.addView(tile, ui.lp(ui.dp(38), ui.dp(38), right = 10))
        val tx = ui.col()
        tx.addView(ui.text(tv?.name ?: "Телевизор не выбран", 15f, p.ink, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        val (c, s, glow) = statusOf()
        val st = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(3), 0, 0) }
        st.addView(ui.dot(c).apply { if (glow == 1) background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c); setStroke(ui.dp(2), p.alpha(c, 0.3f)) } }, ui.lp(ui.dp(9), ui.dp(9), right = 6))
        val kindTxt = tv?.kind?.takeIf { it != Kind.IR }?.let { " · " + it.title } ?: ""
        st.addView(ui.text(s + kindTxt, 12.5f, p.mut).apply { maxLines = 1 })
        tx.addView(st)
        dev.addView(tx, ui.lp(0, weight = 1f))
        dev.addView(ui.icon("chevD", 18, p.mut))
        row.addView(dev, ui.lp(0, weight = 1f))
        row.addView(ui.iconButton("gear", "Настройки") { go("set") }, ui.lp(ui.dp(44), ui.dp(44), left = 4, right = 4))
        val pw = KeyView(ui, "power", null, null, haptic = Haptic.POWER, bgColor = p.mix(p.s2, p.err, 0.16f), fg = p.err, radiusDp = 26f) { send(Key.POWER) }
        pw.minimumHeight = ui.dp(52)
        row.addView(pw, ui.lp(ui.dp(52), ui.dp(52)))
        return row
    }

    private fun withNav(body: View): View {
        val p = ui.p
        val col = ui.col()
        col.addView(body, ui.lp(h = 0, weight = 1f))
        col.addView(View(this).apply { setBackgroundColor(p.ln) }, ui.lp(h = 1))
        val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(ui.dp(10), ui.dp(6), ui.dp(10), ui.dp(4)) }
        listOf(Triple("remote", "Пульт", "remote"), Triple("touch", "Тачпад", "touch"), Triple("num", "Цифры", "num"), Triple("apps", "Приложения", "apps")).forEach { (id, label, ic) ->
            val on = screen == id
            val b = ui.col().apply {
                gravity = Gravity.CENTER_HORIZONTAL; minimumHeight = ui.dp(56); isClickable = true; contentDescription = label
                setOnClickListener { if (!on) { ui.haptic(it, Haptic.TAP); go(id) } }
            }
            val pill = FrameLayout(this).apply { background = if (on) ui.round(p.accC, 16f, 0) else null }
            pill.addView(ui.icon(ic, 22, if (on) p.acc else p.mut), FrameLayout.LayoutParams(ui.dp(22), ui.dp(22), Gravity.CENTER))
            b.addView(pill, ui.lp(ui.dp(58), ui.dp(32)).apply { gravity = Gravity.CENTER_HORIZONTAL })
            b.addView(ui.text(label, 12.5f, if (on) p.ink else p.mut, on).apply { gravity = Gravity.CENTER; setPadding(0, ui.dp(4), 0, 0) }, ui.lp())
            nav.addView(b, ui.lp(0, weight = 1f))
        }
        col.addView(nav, ui.lp())
        return col
    }

    private fun scroll(content: View, fill: Boolean = true): ScrollView = ScrollView(this).apply {
        isFillViewport = fill; isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER
        addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun bar(title: String, back: (() -> Unit)?, right: View? = null): View {
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = ui.dp(52) }
        if (back != null) r.addView(ui.iconButton("left", "Назад") { back() }) else r.addView(View(this), ui.lp(ui.dp(44), ui.dp(44)))
        r.addView(ui.text(title, 16f, ui.p.ink, true).apply { gravity = Gravity.CENTER }, ui.lp(0, weight = 1f))
        r.addView(right ?: View(this), ui.lp(ui.dp(44), ui.dp(44)))
        return r
    }

    private fun key(k: Key, icon: String, caption: String? = null, repeat: Boolean = false): KeyView =
        KeyView(ui, icon, caption, null, repeat = repeat) { send(k) }

    private fun banner(text: String, action: String?, onAction: () -> Unit): View {
        val p = ui.p
        val b = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = ui.round(p.mix(p.s1, p.warn, 0.16f), 16f, 0); setPadding(ui.dp(12), ui.dp(8), ui.dp(8), ui.dp(8))
        }
        b.addView(Spinner(this, p.warn), ui.lp(ui.dp(16), ui.dp(16), right = 10))
        b.addView(ui.text(text, 14f), ui.lp(0, weight = 1f))
        if (action != null) b.addView(ui.textButton(action, onAction))
        return b
    }

    // ---------- screens ----------

    private fun remoteScreen(): View {
        val p = ui.p
        val frame = FrameLayout(this)
        val c = ui.col(18).apply { setPadding(ui.dp(18), ui.dp(4), ui.dp(18), ui.dp(14)) }
        c.addView(header())
        val isIr = tv?.kind == Kind.IR
        if (isIr) {
            val irb = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; background = ui.round(p.s1, 14f); minimumHeight = ui.dp(40) }
            irb.addView(View(this).apply { tag = "irled"; background = ui.oval(p.s3) }, ui.lp(ui.dp(10), ui.dp(10), right = 10))
            irb.addView(ui.text("Направьте телефон на телевизор", 13.5f, p.mut))
            c.addView(irb, ui.lp(top = 4))
        } else if (connState == ConnState.LOST || connState == ConnState.CONNECTING && tv != null) {
            c.addView(banner(if (connState == ConnState.LOST) "Связь потеряна, пробуем снова" else "Подключаемся к телевизору…",
                if (connState == ConnState.LOST) "Сейчас" else null) { tv?.let { connectTo(it) } }, ui.lp(top = 4))
        }
        c.addView(ui.spacer(1f, 10))
        c.addView(ui.grid(4, 10, listOf(
            key(Key.SOURCE, "source", "Источник"),
            key(Key.MUTE, "mute", "Без звука"),
            KeyView(ui, "kbd", "Текст", null) { go("kbd") },
            key(Key.SETTINGS, "gear", "Настройки")
        )))
        c.addView(ui.spacer(1f, 12))
        val dp = DPadView(ui) { d ->
            send(when (d) { DPadView.UP -> Key.UP; DPadView.DOWN -> Key.DOWN; DPadView.LEFT -> Key.LEFT; DPadView.RIGHT -> Key.RIGHT; else -> Key.OK })
        }
        c.addView(dp, ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL })
        c.addView(ui.spacer(1f, 12))
        c.addView(ui.grid(4, 10, listOf(
            key(Key.BACK, "back", "Назад"),
            key(Key.HOME, "home", "Домой"),
            key(Key.PLAY_PAUSE, "pp", "Пауза"),
            key(Key.MENU, "dots", "Ещё")
        )))
        c.addView(ui.spacer(1f, 12))
        c.addView(rockers())
        frame.addView(scroll(c))

        if (tv == null) frame.addView(overlay("tv", p.acc, "Телевизор не выбран", "Найдём телевизор в вашей сети или включим ИК-пульт.", "Найти телевизор") { go("scan") })
        else if (!isIr && connState == ConnState.FAILED) frame.addView(overlay("wifioff", p.warn, "Нет связи с телевизором",
            "Проверьте, что ТВ включён и телефон в той же сети Wi‑Fi.\n" + (connDetail ?: ""), "Повторить", "Выбрать другой ТВ", { go("scan") }) { tv?.let { connectTo(it) } })
        else if (!isIr && !tvOn && connState == ConnState.CONNECTED) frame.addView(overlay("power", p.err, "Телевизор в режиме ожидания",
            "Нажмите, чтобы включить его по сети.", "Включить ТВ") { ui.haptic(root, Haptic.POWER); send(Key.POWER) })
        return frame
    }

    private fun overlay(icon: String, color: Int, title: String, text: String, primary: String, secondary: String? = null,
                        onSecondary: (() -> Unit)? = null, onPrimary: () -> Unit): View {
        val p = ui.p
        val o = ui.col(24).apply {
            gravity = Gravity.CENTER; setBackgroundColor(p.alpha(p.bg, 0.94f)); isClickable = true
        }
        val big = FrameLayout(this).apply { background = ui.oval(p.mix(p.s1, color, 0.15f)) }
        big.addView(ui.icon(icon, 40, color), FrameLayout.LayoutParams(ui.dp(40), ui.dp(40), Gravity.CENTER))
        o.addView(big, ui.lp(ui.dp(96), ui.dp(96), bottom = 16).apply { gravity = Gravity.CENTER_HORIZONTAL })
        o.addView(ui.title(title).apply { gravity = Gravity.CENTER; setTextSize(TypedValue.COMPLEX_UNIT_SP, 23f) })
        o.addView(ui.sub(text.trim()).apply { gravity = Gravity.CENTER })
        o.addView(ui.button(primary, true) { onPrimary() }, ui.lp().apply { width = ui.dp(270); gravity = Gravity.CENTER_HORIZONTAL })
        if (secondary != null) o.addView(ui.button(secondary, false) { onSecondary?.invoke() }, ui.lp(top = 10).apply { width = ui.dp(270); gravity = Gravity.CENTER_HORIZONTAL })
        return FrameLayout(this).apply {
            addView(o, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply { topMargin = ui.dp(64) })
        }
    }

    private fun rocker(upIcon: String, downIcon: String, up: Key, down: Key, label: String, valueTag: String?, value: String): View {
        val p = ui.p
        val r = ui.col().apply { background = ui.round(p.s2, 30f); gravity = Gravity.CENTER_HORIZONTAL }
        r.addView(KeyView(ui, upIcon, null, null, repeat = true, bgColor = Color.TRANSPARENT, radiusDp = 30f) { send(up) }.apply { minimumHeight = ui.kdp(60); contentDescription = up.label }, ui.lp())
        val lab = ui.col().apply { gravity = Gravity.CENTER_HORIZONTAL }
        lab.addView(ui.text(label, 12f, p.mut).apply { gravity = Gravity.CENTER })
        lab.addView(ui.text(value, 18f, p.ink, true).apply { gravity = Gravity.CENTER; tag = valueTag })
        r.addView(lab, ui.lp())
        r.addView(KeyView(ui, downIcon, null, null, repeat = true, bgColor = Color.TRANSPARENT, radiusDp = 30f) { send(down) }.apply { minimumHeight = ui.kdp(60); contentDescription = down.label }, ui.lp())
        return r
    }

    private fun rockers(): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val vol = rocker("plus", "minus", Key.VOL_UP, Key.VOL_DOWN, "Громк.", "volv", volumeText())
        val ch = rocker("up", "down", Key.CH_UP, Key.CH_DOWN, "Канал", null, "⇅")
        val mid = ui.col()
        mid.addView(key(Key.ASSIST, "mic", "Ассистент"), ui.lp(h = 0, weight = 1f))
        mid.addView(key(Key.GUIDE, "guide", "Телегид"), ui.lp(h = 0, weight = 1f, top = 10))
        val left = if (store.lefty) ch else vol
        val right = if (store.lefty) vol else ch
        row.addView(left, ui.lp(ui.dp(84)))
        row.addView(mid, ui.lp(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f, left = 12, right = 12))
        row.addView(right, ui.lp(ui.dp(84)))
        return row
    }

    private fun touchScreen(): View {
        val c = ui.col(18).apply { setPadding(ui.dp(18), ui.dp(4), ui.dp(18), ui.dp(14)) }
        c.addView(header())
        val pad = TouchPadView(ui) { g ->
            when (g) {
                "up" -> send(Key.UP); "down" -> send(Key.DOWN); "left" -> send(Key.LEFT); "right" -> send(Key.RIGHT)
                "ok" -> send(Key.OK); "menu" -> send(Key.MENU)
            }
        }
        c.addView(pad, ui.lp(h = 0, weight = 1f, top = 6, bottom = 12).apply { height = 0 })
        pad.minimumHeight = ui.dp(300)
        c.addView(ui.grid(4, 10, listOf(
            key(Key.BACK, "back", "Назад"), key(Key.HOME, "home", "Домой"),
            key(Key.VOL_DOWN, "minus", "Громк.", true), key(Key.VOL_UP, "plus", "Громк.", true)
        )))
        return c
    }

    private fun numScreen(): View {
        val p = ui.p
        val c = ui.col(18).apply { setPadding(ui.dp(18), ui.dp(4), ui.dp(18), ui.dp(14)) }
        c.addView(header())
        val digits = (1..9).map { n -> KeyView(ui, null, null, n.toString(), textSizeSp = 24f) { send(Key.digits[n]) }.apply { minimumHeight = ui.kdp(56) } }
        val bottom = listOf(
            KeyView(ui, null, null, "Гид", textSizeSp = 14f, fg = p.mut) { send(Key.GUIDE) },
            KeyView(ui, null, null, "0", textSizeSp = 24f) { send(Key.D0) },
            KeyView(ui, null, null, "Пред.", textSizeSp = 14f, fg = p.mut) { send(Key.LAST_CH) }
        ).onEach { it.minimumHeight = ui.kdp(56) }
        c.addView(ui.grid(3, 10, digits + bottom), ui.lp(top = 6))
        c.addView(ui.cap("Цветные кнопки"))
        val colors = listOf(Triple(Key.RED, "A", 0xFFFF4D4D.toInt()), Triple(Key.GREEN, "B", 0xFF2FC46B.toInt()),
            Triple(Key.YELLOW, "C", 0xFFF5C400.toInt()), Triple(Key.BLUE, "D", 0xFF3A8BFF.toInt()))
        c.addView(ui.grid(4, 10, colors.map { (k, l, col) ->
            val kv = KeyView(ui, null, null, l, textSizeSp = 13f) { send(k) }
            kv.addView(View(this).apply { background = ui.round(col, 2f, 0) }, 0, ui.lp(h = ui.dp(4), left = 14, right = 14, bottom = 6))
            kv.minimumHeight = ui.kdp(46); kv
        }))
        c.addView(ui.cap("Медиа"))
        c.addView(ui.grid(5, 8, listOf(
            key(Key.REWIND, "rew"), key(Key.PLAY_PAUSE, "pp"), key(Key.FORWARD, "ff"), key(Key.STOP, "stop"), key(Key.CAPTIONS, "cc")
        ).onEach { it.minimumHeight = ui.kdp(50) }))
        c.addView(ui.spacer(0f, 10))
        c.addView(ui.grid(4, 8, listOf(
            key(Key.PREV, "prev"), key(Key.NEXT, "next"), key(Key.INFO, "info"), key(Key.SEARCH, "search")
        ).onEach { it.minimumHeight = ui.kdp(50) }))
        return scroll(c)
    }

    private fun appsScreen(): View {
        val p = ui.p
        val c = ui.col(18).apply { setPadding(ui.dp(18), ui.dp(4), ui.dp(18), ui.dp(18)) }
        c.addView(header())
        val r = remote
        val canApps = r?.supportsApps() == true
        val tiles = Store.APPS + store.customApps.map { pkg -> AppTile(pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }, pkg, p.mut, pkg.substringAfterLast('.').take(1).uppercase()) }
        val search = EditText(this).apply {
            hint = "Найти или ввести имя пакета"; setHintTextColor(p.mut); setTextColor(p.ink); textSize = 15f
            background = ui.round(p.s1, 16f); setPadding(ui.dp(14), 0, ui.dp(14), 0); minHeight = ui.dp(48)
            isSingleLine = true; imeOptions = EditorInfo.IME_ACTION_GO
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setCompoundDrawablesRelativeWithIntrinsicBounds(Icons.get("search", p.mut).apply { setBounds(0, 0, ui.dp(20), ui.dp(20)) }, null, null, null)
            compoundDrawablePadding = ui.dp(10)
        }
        // intrinsic size -1 means we must set explicit bounds
        search.setCompoundDrawablesRelative(Icons.get("search", p.mut).apply { setBounds(0, 0, ui.dp(20), ui.dp(20)) }, null, null, null)
        c.addView(search, ui.lp(top = 6))
        val gridHolder = ui.col()
        fun fill(filter: String) {
            gridHolder.removeAllViews()
            val list = tiles.filter { filter.isBlank() || it.name.contains(filter, true) || it.pkg.contains(filter, true) }
            if (list.isEmpty() && filter.contains('.')) {
                gridHolder.addView(ui.button("Запустить $filter", true, "send") { launchApp(filter.trim(), remember = true) }, ui.lp(top = 12))
                return
            }
            gridHolder.addView(ui.grid(4, 8, list.map { appTile(it) }), ui.lp(top = 14))
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c2: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c2: Int) {}
            override fun afterTextChanged(s: Editable?) { fill(s?.toString() ?: "") }
        })
        search.setOnEditorActionListener { v, _, _ -> val t = v.text.toString().trim(); if (t.contains('.')) launchApp(t, remember = true); true }
        c.addView(ui.cap("Приложения"))
        c.addView(gridHolder)
        fill("")
        c.addView(ui.cap("Источник"))
        val srcs = listOf(Triple(Key.TV, "ТВ", "антенна"), Triple(Key.HDMI1, "HDMI 1", "вход"), Triple(Key.HDMI2, "HDMI 2", "вход"), Triple(Key.SOURCE, "Все", "список"))
        c.addView(ui.grid(4, 8, srcs.map { (k, a, b) ->
            KeyView(ui, null, b, a, textSizeSp = 14f) { send(k) }.apply { minimumHeight = ui.dp(56) }
        }))
        val info = when (r?.kind) {
            Kind.ATV -> "Приложение запускается, если оно установлено на ТВ. Любое другое: введите имя пакета, например com.example.app."
            Kind.PATCHWALL -> "Старые модели на PatchWall запускают приложения по имени пакета. Входы HDMI выбираются кнопкой «Все»."
            Kind.IR -> "В ИК-режиме приложения не запускаются: это умеет только Wi‑Fi подключение."
            null -> "Сначала выберите телевизор."
        }
        val infoRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; background = ui.round(p.s1, 14f); setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10)) }
        infoRow.addView(ui.icon("info", 18, p.mut), ui.lp(ui.dp(18), ui.dp(18), right = 10))
        infoRow.addView(ui.text(info, 13.5f, p.mut), ui.lp(0, weight = 1f))
        c.addView(infoRow, ui.lp(top = 14))
        if (!canApps) gridHolder.alpha = 0.5f
        return scroll(c, fill = false)
    }

    private fun appTile(a: AppTile): View {
        val p = ui.p
        val v = ui.col().apply { gravity = Gravity.CENTER_HORIZONTAL; isClickable = true; contentDescription = a.name }
        val sq = TextView(this).apply {
            text = a.letter; setTextColor(Color.WHITE); textSize = 20f; gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD; background = ui.round(a.color, 20f, 0)
        }
        v.addView(sq, ui.lp(ui.dp(60), ui.dp(60)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        v.addView(ui.text(a.name, 12.5f, p.ink).apply { gravity = Gravity.CENTER; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, ui.dp(6), 0, 0) }, ui.lp())
        v.setOnClickListener { ui.haptic(it, Haptic.OK); launchApp(a.pkg, name = a.name) }
        v.setOnLongClickListener {
            if (store.customApps.contains(a.pkg)) { store.customApps = store.customApps - a.pkg; say("Убрано: ${a.name}"); render() }
            true
        }
        ui.pressScale(v)
        return v
    }

    private fun launchApp(pkg: String, name: String? = null, remember: Boolean = false) {
        val r = remote
        if (r == null || !r.supportsApps()) { ui.haptic(root, Haptic.ERROR); say(if (r == null) "Сначала выберите телевизор" else "Нужно подключение по Wi‑Fi"); return }
        if (r.launch(pkg)) {
            if (remember && Store.APPS.none { it.pkg == pkg }) store.customApps = listOf(pkg) + store.customApps
            say("Запуск: ${name ?: pkg}")
        } else say("Не удалось запустить")
    }

    private fun keyboardScreen(): View {
        val p = ui.p
        val c = ui.col(18).apply { setPadding(ui.dp(18), ui.dp(4), ui.dp(18), ui.dp(14)) }
        c.addView(bar("Ввод на ТВ", { go("remote") }))
        val r = remote
        val canText = r?.supportsText() == true
        val ctxRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = ui.round(p.s1, 14f); setPadding(ui.dp(12), ui.dp(9), ui.dp(12), ui.dp(9)) }
        ctxRow.addView(ui.icon("tv", 18, if (imeActive) p.acc else p.mut), ui.lp(ui.dp(18), ui.dp(18), right = 8))
        val ctxText = when {
            !canText -> "Ввод текста работает только с Android TV и Google TV"
            imeActive -> "ТВ ждёт текст" + (imeApp?.let { " · " + it.substringAfterLast('.') } ?: "")
            else -> "Откройте поиск на ТВ, затем печатайте здесь"
        }
        ctxRow.addView(ui.text(ctxText, 13.5f, p.mut), ui.lp(0, weight = 1f))
        c.addView(ctxRow, ui.lp(bottom = 12))

        val field = EditText(this).apply {
            setText(kbText); setSelection(kbText.length)
            hint = "Что найти?"; setHintTextColor(p.mut); setTextColor(p.ink); textSize = 22f
            background = GradientDrawable().apply { setColor(p.s1); cornerRadius = ui.dp(20f).toFloat(); setStroke(ui.dp(2), p.acc) }
            setPadding(ui.dp(18), ui.dp(14), ui.dp(18), ui.dp(14)); minHeight = ui.dp(64)
            isSingleLine = true; imeOptions = EditorInfo.IME_ACTION_SEARCH
            inputType = InputType.TYPE_CLASS_TEXT
            isEnabled = canText
        }
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c2: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c2: Int) {}
            override fun afterTextChanged(s: Editable?) {
                kbText = s?.toString() ?: ""
                kbSync?.let { main.removeCallbacks(it) }
                val run = Runnable { remote?.text(kbText) }
                kbSync = run; main.postDelayed(run, 300)
            }
        })
        field.setOnEditorActionListener { _, _, _ -> submitText(); true }
        c.addView(field, ui.lp())

        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        store.recentTexts.forEach { t ->
            chips.addView(ui.text(t, 14f).apply {
                background = ui.round(p.s2, 999f); setPadding(ui.dp(14), ui.dp(9), ui.dp(14), ui.dp(9))
                setOnClickListener { ui.haptic(it, Haptic.TAP); field.setText(t); field.setSelection(t.length) }
            }, ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, right = 8))
        }
        if (store.recentTexts.isNotEmpty()) c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) }, ui.lp(top = 12))

        c.addView(ui.grid(3, 10, listOf(
            KeyView(ui, "clip", "Вставить", null) {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val t = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
                if (t.isNullOrEmpty()) say("Буфер обмена пуст") else { field.append(t) }
            },
            KeyView(ui, "x", "Очистить", null) { field.setText("") },
            KeyView(ui, "send", "Отправить", null, fg = p.acc) { submitText() }
        )), ui.lp(top = 12))
        c.addView(ui.grid(4, 10, listOf(
            key(Key.LEFT, "left", "Влево"), key(Key.RIGHT, "right", "Вправо"), key(Key.DEL, "bs", "Стереть", true), key(Key.BACK, "back", "Назад")
        )), ui.lp(top = 10))
        c.addView(ui.spacer(1f, 8))
        if (canText) field.post {
            field.requestFocus()
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(field, InputMethodManager.SHOW_IMPLICIT)
        }
        return scroll(c)
    }

    private fun submitText() {
        val r = remote ?: return
        if (!r.supportsText()) { say("Не поддерживается"); return }
        kbSync?.let { main.removeCallbacks(it) }
        r.text(kbText)
        main.postDelayed({ r.key(Key.ENTER) }, 150)
        if (kbText.isNotBlank()) store.recentTexts = listOf(kbText) + store.recentTexts.filter { it != kbText }
        ui.haptic(root, Haptic.OK)
        say("Отправлено на ТВ")
    }

    // ---------- onboarding ----------

    private fun onboarding(): View {
        val p = ui.p
        val c = ui.col(18).apply { setPadding(ui.dp(18), ui.dp(4), ui.dp(18), ui.dp(14)) }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
        top.addView(ui.textButton("Пропустить") { finishOnboarding() })
        c.addView(top)
        val art = FrameLayout(this)
        when (onbPage) {
            0 -> art.addView(HeroArt(this, p), FrameLayout.LayoutParams(ui.dp(300), ui.dp(225), Gravity.CENTER))
            1 -> art.addView(modesList(), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            else -> {
                val col = ui.col().apply { gravity = Gravity.CENTER_HORIZONTAL }
                val sh = FrameLayout(this).apply { background = ui.round(p.accC, 40f, 0) }
                sh.addView(ui.icon("shield", 64, p.acc), FrameLayout.LayoutParams(ui.dp(64), ui.dp(64), Gravity.CENTER))
                col.addView(sh, ui.lp(ui.dp(128), ui.dp(128), bottom = 20).apply { gravity = Gravity.CENTER_HORIZONTAL })
                col.addView(mode("wifi", "Только ваша сеть", "Связь идёт напрямую с телевизором, без облака и аккаунтов.", p.accC, p.acc), ui.lp())
                col.addView(mode("lock", "Без лишних разрешений", "Ни геолокации, ни контактов. Только сеть, вибрация и ИК-порт.", p.s3, p.ink), ui.lp(top = 10))
                art.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            }
        }
        c.addView(art, ui.lp(h = 0, weight = 1f))
        val dots = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        for (i in 0..2) dots.addView(View(this).apply { background = ui.round(if (i == onbPage) p.acc else p.s3, 4f, 0) }, ui.lp(ui.dp(if (i == onbPage) 24 else 8), ui.dp(8), left = 3, right = 3))
        c.addView(dots, ui.lp(top = 8, bottom = 14))
        val titles = listOf("Телефон стал пультом", "Три способа связи", "Ничего лишнего")
        val texts = listOf(
            "Управляйте телевизорами Xiaomi, Redmi и приставками Mi Box по Wi‑Fi или через ИК-порт телефона.",
            "Приложение само определит подходящий способ для вашей модели.",
            "Приложение ничего не отправляет в интернет и не собирает данные."
        )
        c.addView(ui.title(titles[onbPage]).apply { gravity = Gravity.CENTER })
        c.addView(ui.sub(texts[onbPage]).apply { gravity = Gravity.CENTER })
        c.addView(ui.button(if (onbPage < 2) "Далее" else "Найти телевизор", true) {
            if (onbPage < 2) { onbPage++; render(true) } else finishOnboarding()
        })
        return c
    }

    private fun finishOnboarding() { store.onboarded = true; go(if (store.current != null) "remote" else "scan") }

    private fun mode(icon: String, title: String, text: String, tileBg: Int, tileFg: Int): View {
        val p = ui.p
        val m = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = ui.round(p.s1, 20f); setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14)) }
        val t = FrameLayout(this).apply { background = ui.round(tileBg, 14f, 0) }
        t.addView(ui.icon(icon, 22, tileFg), FrameLayout.LayoutParams(ui.dp(22), ui.dp(22), Gravity.CENTER))
        m.addView(t, ui.lp(ui.dp(44), ui.dp(44), right = 12))
        val tx = ui.col()
        tx.addView(ui.text(title, 15f, p.ink, true))
        tx.addView(ui.text(text, 13f, p.mut).apply { setPadding(0, ui.dp(3), 0, 0) })
        m.addView(tx, ui.lp(0, weight = 1f))
        return m
    }

    private fun modesList(): View {
        val p = ui.p
        val col = ui.col()
        col.addView(mode("wifi", "Wi‑Fi · Android TV и Google TV", "Mi TV, Xiaomi TV, Redmi TV, Mi Box, Mi TV Stick. Один раз ввести код с экрана.", p.accC, p.acc))
        col.addView(mode("wifi", "Wi‑Fi · PatchWall (MIUI TV)", "Старые Mi TV для китайского рынка. Без сопряжения.", p.alpha(p.warn, 0.18f), p.warn), ui.lp(top = 10))
        col.addView(mode("ir", "ИК-порт телефона", "Без сети, если в телефоне есть ИК-передатчик: Xiaomi, Redmi, POCO.", 0x29FF4D6D, 0xFFFF4D6D.toInt()), ui.lp(top = 10))
        return col
    }

    // ---------- scan ----------

    private fun startScan() {
        if (scanning) return
        discovery?.stop()
        scanning = true
        found.clear()
        val d = Discovery(applicationContext, { f ->
            found[f.host] = f
            if (screen == "scan") render()
        }, {
            scanning = false
            if (screen == "scan") render()
        })
        discovery = d
        d.start()
        if (screen == "scan") render()
    }

    private fun scanScreen(): View {
        val p = ui.p
        val c = ui.col(18).apply { setPadding(ui.dp(18), ui.dp(4), ui.dp(18), ui.dp(18)) }
        c.addView(bar("Подключение", if (tv != null) ({ go("remote") }) else null,
            ui.iconButton("refresh", "Искать снова") { ui.haptic(it, Haptic.TAP); discovery?.stop(); scanning = false; startScan() }))
        c.addView(ui.title("Выберите телевизор"))
        val saved = store.tvs
        val list = LinkedHashMap<String, Triple<String, String, Kind>>() // key -> name, subtitle, kind
        val savedById = saved.associateBy { it.id }
        for (t in saved) list[t.id] = Triple(t.name, if (t.kind == Kind.IR) "ИК-порт этого телефона" else t.host, t.kind)
        for (f in found.values) {
            val id = "${f.kind}:${f.host}"
            val old = savedById[id]
            list[id] = Triple(old?.name ?: f.name, f.host, f.kind)
        }
        val n = found.size
        val st = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        st.addView(ui.dot(if (scanning) p.warn else if (n > 0) p.ok else p.mut), ui.lp(ui.dp(8), ui.dp(8), right = 8))
        st.addView(ui.text(if (scanning) "Ищем в вашей сети… найдено $n" else "Поиск завершён · найдено $n", 15f, p.mut))
        c.addView(st, ui.lp(bottom = 6))
        c.addView(Radar(this, p, scanning, n), ui.lp(h = ui.dp(140)))

        val lst = ui.col()
        list.forEach { (id, v) ->
            val (name, sub, kind) = v
            val isFound = found.values.any { "${it.kind}:${it.host}" == id }
            val isCurrent = tv?.id == id
            lst.addView(tvCard(name, sub, kind, isCurrent, savedById.containsKey(id), isFound) { pickTv(id, name, sub, kind) }, ui.lp(bottom = 8))
        }
        c.addView(lst)

        if (!scanning && n == 0) {
            c.addView(ui.cap("Не нашли свой телевизор?"))
            val chk = ui.col()
            listOf("Телевизор включён, а не в режиме ожидания", "Телефон и ТВ в одной сети Wi‑Fi", "На Android TV: Настройки → Система → Удалённое управление включено")
                .forEach { t ->
                    val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = ui.round(p.s1, 14f); setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10)) }
                    r.addView(ui.icon("check", 18, p.ok), ui.lp(ui.dp(18), ui.dp(18), right = 10))
                    r.addView(ui.text(t, 14f), ui.lp(0, weight = 1f))
                    chk.addView(r, ui.lp(bottom = 8))
                }
            c.addView(chk)
        }

        c.addView(ui.cap("Другие способы"))
        val ir = IrRemote(applicationContext, 0)
        val g = ui.group()
        ui.divided(g, listOf(
            ui.item("Ввести IP-адрес", "Если ТВ не нашёлся автоматически", "edit", trailing = ui.icon("chevR", 18, p.mut)) { askIp() },
            ui.item("ИК-пульт этого телефона", if (ir.available) "ИК-передатчик найден" else "В этом телефоне нет ИК-передатчика",
                "ir", 0xFFFF4D6D.toInt(), trailing = ui.icon("chevR", 18, p.mut)) {
                if (!ir.available) { ui.haptic(it, Haptic.ERROR); say("Нет ИК-передатчика") }
                else { val t = SavedTv("ir", "ИК-пульт телефона", "", Kind.IR, true); store.upsert(t); connectTo(t); go("remote") }
            }
        ))
        c.addView(g)
        return scroll(c, fill = false)
    }

    private fun tvCard(name: String, sub: String, kind: Kind, current: Boolean, saved: Boolean, online: Boolean, onClick: () -> Unit): View {
        val p = ui.p
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = ui.round(p.s1, 20f); setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
            isClickable = true; setOnClickListener { ui.haptic(it, Haptic.TAP); onClick() }
        }
        val ic = FrameLayout(this).apply { background = ui.round(p.s3, 14f, 0) }
        ic.addView(ui.icon(if (kind == Kind.IR) "ir" else "tv", 22, if (online || kind == Kind.IR) p.ink else p.mut), FrameLayout.LayoutParams(ui.dp(22), ui.dp(22), Gravity.CENTER))
        card.addView(ic, ui.lp(ui.dp(44), ui.dp(44), right = 12))
        val tx = ui.col()
        val nameRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        nameRow.addView(ui.text(name, 15f, p.ink, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, weight = 0f))
        if (current) nameRow.addView(ui.text("Текущий", 11.5f, p.ok, true), ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, left = 6))
        else if (saved) nameRow.addView(ui.text("Сохранён", 11.5f, p.mut, true), ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, left = 6))
        tx.addView(nameRow)
        tx.addView(ui.text(sub + if (!online && kind != Kind.IR && saved) " · не в сети" else "", 12.5f, p.mut).apply { setPadding(0, ui.dp(3), 0, 0) })
        card.addView(tx, ui.lp(0, weight = 1f))
        val (bgc, fgc) = when (kind) { Kind.ATV -> p.accC to p.acc; Kind.PATCHWALL -> p.alpha(p.warn, 0.18f) to p.warn; Kind.IR -> p.s3 to p.mut }
        card.addView(ui.text(kind.title, 12f, fgc, true).apply { background = ui.round(bgc, 999f, 0); setPadding(ui.dp(9), ui.dp(4), ui.dp(9), ui.dp(4)) })
        return card
    }

    private fun pickTv(id: String, name: String, host: String, kind: Kind) {
        val existing = store.tvs.firstOrNull { it.id == id }
        if (kind == Kind.IR) { existing?.let { connectTo(it); go("remote") }; return }
        val t = existing?.copy(host = host) ?: SavedTv(id, name, host, kind, paired = kind == Kind.PATCHWALL)
        if (kind == Kind.ATV && !t.paired) { startPairing(t); return }
        store.upsert(t)
        connectTo(t)
        go("remote")
    }

    private fun askIp() {
        val p = ui.p
        val input = EditText(this).apply {
            hint = "192.168.1.50"; inputType = InputType.TYPE_CLASS_PHONE; setTextColor(p.ink); setHintTextColor(p.mut)
        }
        val box = FrameLayout(this).apply { setPadding(ui.dp(22), ui.dp(8), ui.dp(22), 0); addView(input) }
        AlertDialog.Builder(this, if (p.dark) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
            .setTitle("IP-адрес телевизора")
            .setMessage("Его видно на ТВ: Настройки → Сеть → Wi‑Fi или Ethernet.")
            .setView(box)
            .setPositiveButton("Подключить") { _, _ ->
                val host = input.text.toString().trim()
                if (host.isEmpty()) return@setPositiveButton
                say("Проверяем $host…")
                bg.execute {
                    val kind = Discovery.probe(host)
                    main.post {
                        if (kind == null) { ui.haptic(root, Haptic.ERROR); say("По адресу $host ТВ не отвечает", null) }
                        else pickTv("$kind:$host", "Xiaomi TV · $host", host, kind)
                    }
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    // ---------- pairing ----------

    private fun startPairing(t: SavedTv) {
        remote?.close(); remote = null
        pairTv = t; pairCode = ""; pairStep = "starting"; pairMsg = null
        if (screen != "pair") go("pair") else render()
        val old = pairing
        val pr = AtvPairing(applicationContext, t.host)
        pairing = pr
        bg.execute {
            old?.close()
            try {
                pr.start(Build.MODEL ?: "Телефон")
                main.post { if (pairing === pr) { pairStep = "code"; render() } }
            } catch (e: Exception) {
                main.post { if (pairing === pr) { pairStep = "error"; pairMsg = e.message ?: e.javaClass.simpleName; ui.haptic(root, Haptic.ERROR); render() } }
            }
        }
    }

    private fun pairInput(ch: String) {
        if (pairStep != "code" && pairStep != "bad") return
        if (pairStep == "bad") pairStep = "code"
        pairCode = if (ch == "del") pairCode.dropLast(1) else (pairCode + ch).take(6)
        if (pairCode.length == 6) submitPair() else render()
    }

    private fun submitPair() {
        val pr = pairing ?: return
        val t = pairTv ?: return
        val code = pairCode
        pairStep = "checking"; render()
        bg.execute {
            try {
                pr.finish(code)
                main.post {
                    pairing = null
                    val done = t.copy(paired = true)
                    store.upsert(done)
                    ui.haptic(root, Haptic.DOUBLE)
                    connectTo(done, quiet = true)
                    go("remote")
                    say("${done.name}: подключено")
                }
            } catch (e: AtvPairing.BadCode) {
                main.post { pairStep = "bad"; pairCode = ""; ui.haptic(root, Haptic.ERROR); render() }
            } catch (e: Exception) {
                main.post { pairStep = "error"; pairMsg = e.message; ui.haptic(root, Haptic.ERROR); render() }
            }
        }
    }

    private fun pairScreen(): View {
        val p = ui.p
        val t = pairTv
        val c = ui.col(18).apply { setPadding(ui.dp(18), ui.dp(4), ui.dp(18), ui.dp(14)) }
        c.addView(bar(t?.name ?: "Сопряжение", { go("scan") }))
        val art = FrameLayout(this).apply { background = ui.round(p.accC, 28f, 0) }
        art.addView(ui.icon("lock", 40, p.acc), FrameLayout.LayoutParams(ui.dp(40), ui.dp(40), Gravity.CENTER))
        c.addView(art, ui.lp(ui.dp(84), ui.dp(84), top = 4, bottom = 6).apply { gravity = Gravity.CENTER_HORIZONTAL })
        c.addView(ui.title("Введите код с экрана ТВ").apply { gravity = Gravity.CENTER })
        val subText = when (pairStep) {
            "starting" -> "Отправляем запрос на телевизор…"
            "error" -> "Не получилось начать сопряжение. Проверьте, что ТВ включён.\n${pairMsg ?: ""}"
            else -> "Телевизор показывает 6 символов: цифры и буквы A–F. Это нужно один раз."
        }
        c.addView(ui.sub(subText.trim()).apply { gravity = Gravity.CENTER })
        val boxes = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        for (i in 0 until 6) {
            val ch = pairCode.getOrNull(i)?.toString() ?: ""
            val cur = i == pairCode.length && pairStep == "code"
            val stroke = when { pairStep == "bad" -> p.err; pairStep == "checking" -> p.ok; cur -> p.acc; else -> 0 }
            val b = ui.text(ch, 26f, if (pairStep == "checking") p.ok else p.ink, true).apply {
                gravity = Gravity.CENTER
                background = GradientDrawable().apply { setColor(p.s1); cornerRadius = ui.dp(14f).toFloat(); if (stroke != 0) setStroke(ui.dp(2), stroke) }
            }
            boxes.addView(b, ui.lp(ui.dp(44), ui.dp(58), left = 4, right = 4))
        }
        c.addView(boxes, ui.lp(top = 4, bottom = 8))
        val status = when (pairStep) {
            "bad" -> "Код не подошёл, введите ещё раз" to p.err
            "checking" -> "Проверяем…" to p.ok
            else -> "" to p.mut
        }
        c.addView(ui.text(status.first, 14f, status.second, true).apply { gravity = Gravity.CENTER; minHeight = ui.dp(22) }, ui.lp(bottom = 6))
        c.addView(ui.spacer(1f, 8))
        if (pairStep == "error") {
            c.addView(ui.button("Попробовать снова", true, "refresh") { t?.let { startPairing(it) } })
            c.addView(ui.button("Выбрать другой ТВ", false) { go("scan") }, ui.lp(top = 10))
        } else {
            val keys = "123A456B789CD0EF".map { ch ->
                KeyView(ui, null, null, ch.toString(), textSizeSp = 22f) { pairInput(ch.toString()) }.apply { minimumHeight = ui.dp(54) } as View
            }
            c.addView(ui.grid(4, 8, keys))
            c.addView(ui.grid(3, 8, listOf(
                KeyView(ui, "clip", null, null) {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val clip = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.uppercase()?.filter { it in "0123456789ABCDEF" }
                    if (clip.isNullOrEmpty()) say("Буфер обмена пуст") else { pairCode = ""; clip.take(6).forEach { pairInput(it.toString()) } }
                }.apply { contentDescription = "Вставить" },
                KeyView(ui, "refresh", null, null) { t?.let { startPairing(it) } }.apply { contentDescription = "Новый код" },
                KeyView(ui, "bs", null, null) { pairInput("del") }.apply { contentDescription = "Стереть" }
            ).onEach { it.minimumHeight = ui.dp(54) }), ui.lp(top = 8))
        }
        return scroll(c)
    }

    // ---------- settings ----------

    private fun settingsScreen(): View {
        val p = ui.p
        val c = ui.col(18).apply { setPadding(ui.dp(18), ui.dp(4), ui.dp(18), ui.dp(24)) }
        c.addView(bar("Настройки", { go("remote") }))
        fun sw(title: String, sub: String?, get: () -> Boolean, set: (Boolean) -> Unit): View {
            val s = SwitchView(ui, get())
            return ui.item(title, sub, trailing = s) { set(!get()); s.on = get(); s.invalidate(); if (title.startsWith("Крупные") || title.startsWith("Режим")) render() }
        }
        fun label(t: String) = ui.text(t, 14f, p.ink, true).apply { setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(8)) }

        c.addView(ui.cap("Внешний вид"))
        val look = ui.group()
        look.addView(label("Тема"))
        look.addView(ui.segmented(listOf("system" to "Системная", "light" to "Светлая", "dark" to "Тёмная"), store.theme) { store.theme = it; render() },
            ui.lp(left = 14, right = 14, bottom = 14))
        ui.divided(look, listOf(
            sw("Крупные кнопки", "Все кнопки на 15% больше", { store.big }) { store.big = it },
            sw("Режим для левши", "Громкость справа, каналы слева", { store.lefty }) { store.lefty = it }
        ))
        c.addView(look)

        c.addView(ui.cap("Отклик"))
        val fb = ui.group()
        fb.addView(label("Вибрация"))
        fb.addView(ui.segmented(listOf("0" to "Выкл", "1" to "Лёгкая", "2" to "Сильная"), store.haptic.toString()) { store.haptic = it.toInt(); render() },
            ui.lp(left = 14, right = 14, bottom = 14))
        c.addView(fb)

        c.addView(ui.cap("Управление"))
        val ctl = ui.group()
        ui.divided(ctl, listOf(
            sw("Кнопки громкости телефона", "Меняют громкость ТВ, пока открыт пульт", { store.volKeys }) { store.volKeys = it },
            sw("Не гасить экран", "Пока открыто приложение", { store.awake }) { store.awake = it; styleWindow(p) }
        ))
        c.addView(ctl)

        c.addView(ui.cap("Телевизоры"))
        val tvs = ui.group()
        val rows = store.tvs.map { t ->
            val del = ui.iconButton("trash", "Забыть") { _ ->
                if (tv?.id == t.id) { remote?.close(); remote = null; tv = null }
                store.forget(t.id); say("Забыли: ${t.name}"); render()
            }
            val sub = when (t.kind) { Kind.IR -> "ИК-порт телефона"; Kind.ATV -> "Android TV · ${t.host}"; Kind.PATCHWALL -> "PatchWall · ${t.host}" }
            ui.item(t.name, sub + if (tv?.id == t.id) " · сейчас" else "", if (t.kind == Kind.IR) "ir" else "tv", trailing = del) { _ ->
                connectTo(t); go("remote")
            }
        } + ui.item("Добавить телевизор", null, "plus", p.acc, p.accC, titleColor = p.acc) { go("scan") }
        ui.divided(tvs, rows)
        c.addView(tvs)

        c.addView(ui.cap("ИК-режим"))
        val irg = ui.group()
        irg.addView(label("Код кнопки питания"))
        irg.addView(ui.segmented(listOf("0" to "Вариант A", "1" to "Вариант B"), store.irPower.toString()) {
            store.irPower = it.toInt()
            if (tv?.kind == Kind.IR) tv?.let { t -> connectTo(t, quiet = true) }
            render()
        }, ui.lp(left = 14, right = 14, bottom = 8))
        irg.addView(ui.text("Если телевизор не включается по ИК, попробуйте другой вариант. Протокол Xiaomi, 36 кГц.", 12.5f, p.mut).apply {
            setPadding(ui.dp(14), 0, ui.dp(14), ui.dp(14))
        })
        c.addView(irg)

        c.addView(ui.text("Пульт для Xiaomi TV ${versionName()}", 14f, p.mut).apply { gravity = Gravity.CENTER; setPadding(0, ui.dp(18), 0, 0) })
        return scroll(c, fill = false)
    }

    private fun versionName(): String = runCatching { packageManager.getPackageInfo(packageName, 0).versionName ?: "" }.getOrDefault("")

    companion object {
        private val NAV_SCREENS = setOf("remote", "touch", "num", "apps")
    }
}

/** Small spinning arc used in "reconnecting" banners. */
class Spinner(ctx: Context, private val color: Int) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private var angle = 0f
    private val anim = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 900; repeatCount = ValueAnimator.INFINITE; interpolator = android.view.animation.LinearInterpolator()
        addUpdateListener { angle = it.animatedValue as Float; invalidate() }
    }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }
    override fun onDraw(c: Canvas) {
        paint.color = color; paint.strokeWidth = width / 8f
        val i = paint.strokeWidth
        c.drawArc(i, i, width - i, height - i, angle, 270f, false, paint)
    }
}

/** Radar pulses while searching, with a dot per TV found. */
class Radar(ctx: Context, private val p: Pal, private val active: Boolean, private val count: Int) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var t = 0f
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 2400; repeatCount = ValueAnimator.INFINITE; interpolator = android.view.animation.LinearInterpolator()
        addUpdateListener { t = it.animatedValue as Float; invalidate() }
    }
    private val wifi = Icons.get("wifi", Color.WHITE)
    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (active) anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }
    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val d = resources.displayMetrics.density
        if (active) for (k in 0..2) {
            val ph = (t + k / 3f) % 1f
            paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f * d
            paint.color = p.alpha(p.acc, 0.8f * (1 - ph))
            c.drawCircle(cx, cy, 15 * d + ph * 110 * d, paint)
        }
        paint.style = Paint.Style.FILL
        val spots = listOf(-0.28f to -0.25f, 0.25f to 0.12f, -0.12f to 0.36f, 0.33f to -0.3f, -0.38f to 0.15f)
        for (i in 0 until minOf(count, spots.size)) {
            val (sx, sy) = spots[i]
            paint.color = p.bg; c.drawCircle(cx + sx * width * 0.6f, cy + sy * height, 9 * d, paint)
            paint.color = p.ok; c.drawCircle(cx + sx * width * 0.6f, cy + sy * height, 6 * d, paint)
        }
        paint.color = p.acc; c.drawCircle(cx, cy, 28 * d, paint)
        val s = (13 * d).toInt()
        wifi.setBounds((cx - s).toInt(), (cy - s).toInt(), (cx + s).toInt(), (cy + s).toInt()); wifi.draw(c)
    }
}

/** First onboarding slide: TV with a phone sending waves, drawn with the palette. */
class HeroArt(ctx: Context, private val p: Pal) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var t = 0f
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 2400; repeatCount = ValueAnimator.INFINITE
        addUpdateListener { t = it.animatedValue as Float; invalidate() }
    }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }
    override fun onDraw(c: Canvas) {
        val s = width / 320f
        c.save(); c.scale(s, s)
        paint.style = Paint.Style.FILL
        paint.color = p.ln; c.drawOval(30f, 214f, 290f, 230f, paint)
        paint.color = p.s3; c.drawRoundRect(18f, 22f, 262f, 172f, 12f, 12f, paint)
        paint.shader = android.graphics.LinearGradient(26f, 30f, 254f, 164f, p.acc, 0xFF5A1E00.toInt(), android.graphics.Shader.TileMode.CLAMP)
        c.drawRoundRect(26f, 30f, 254f, 164f, 6f, 6f, paint); paint.shader = null
        paint.color = Color.WHITE; paint.alpha = 217; c.drawRoundRect(44f, 120f, 164f, 128f, 4f, 4f, paint)
        paint.alpha = 115; c.drawRoundRect(44f, 136f, 120f, 142f, 3f, 3f, paint)
        paint.alpha = 31; c.drawCircle(214f, 64f, 22f, paint); paint.alpha = 255
        paint.color = p.s3
        val stand = android.graphics.Path().apply { moveTo(120f, 172f); lineTo(160f, 172f); lineTo(166f, 194f); lineTo(114f, 194f); close() }
        c.drawPath(stand, paint); c.drawRoundRect(96f, 192f, 184f, 199f, 3.5f, 3.5f, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 4f; paint.strokeCap = Paint.Cap.ROUND
        for (k in 0..1) {
            val ph = (t + k * 0.17f) % 1f
            val a = if (ph < 0.3f) ph / 0.3f else 1f - (ph - 0.3f) / 0.7f
            paint.color = p.alpha(p.acc, a.coerceIn(0f, 1f))
            val r = 30f + k * 16f
            c.drawArc(232f - r, 116f - r, 232f + r, 116f + r, 200f, 60f, false, paint)
        }
        paint.style = Paint.Style.FILL
        c.save(); c.rotate(-12f, 262f, 170f)
        paint.color = p.ink; c.drawRoundRect(232f, 108f, 294f, 226f, 16f, 16f, paint)
        paint.color = p.s1; c.drawRoundRect(237f, 113f, 289f, 221f, 12f, 12f, paint)
        paint.color = p.s3; c.drawCircle(263f, 152f, 17f, paint)
        paint.color = p.acc; c.drawCircle(263f, 152f, 7f, paint)
        paint.color = p.s3
        c.drawRoundRect(246f, 182f, 258f, 194f, 4f, 4f, paint); c.drawRoundRect(268f, 182f, 280f, 194f, 4f, 4f, paint)
        c.drawRoundRect(246f, 200f, 280f, 208f, 4f, 4f, paint)
        c.restore(); c.restore()
    }
}
