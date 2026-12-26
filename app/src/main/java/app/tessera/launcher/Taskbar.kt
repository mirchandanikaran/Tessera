package app.tessera.launcher

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Insets
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import kotlin.math.roundToInt

/** What a button on the bar can do. Those marked [system] need the accessibility switch, which only the full build has. */
enum class BarKey(val title: String, val about: String, val icon: Int, val system: Boolean = false) {
    BACK("back", "hold it for recent apps", R.drawable.g_back),
    START("Start", "always on the bar, so there's a way home", R.drawable.g_start),
    SEARCH("search", "your apps and the web", R.drawable.g_search),
    RECENTS("recent apps", "switch between open apps", R.drawable.g_recents, true),
    APPS("app list", "every app, A to Z", R.drawable.g_list),
    NOTICES("notifications", "pull down the notification shade", R.drawable.g_bell, true),
    QUICK("quick settings", "Wi-Fi, torch and the rest", R.drawable.g_quick, true),
    SLEEP("screen off", "turn off and lock the screen", R.drawable.g_power, true);

    companion object {
        const val MOST = 5
        val USUAL = listOf(BACK, START, SEARCH)

        /** Reads a saved bar, dropping anything unknown or repeated. Start is always there. */
        fun read(s: String?): List<BarKey> {
            val found = s?.split(',')?.mapNotNull { n -> entries.find { it.name == n.trim() } }?.distinct().orEmpty()
            if (found.isEmpty()) return USUAL
            return if (START in found) found.take(MOST).let { if (START in it) it else it.dropLast(1) + START } else found.take(MOST - 1) + START
        }
        fun write(keys: List<BarKey>) = keys.joinToString(",") { it.name }
        fun move(keys: List<BarKey>, k: BarKey, by: Int): List<BarKey> {
            val from = keys.indexOf(k); val to = from + by
            return if (from < 0 || to !in keys.indices) keys else keys.toMutableList().apply { removeAt(from); add(to, k) }
        }
    }
}

/** The look of the bar, shared by Tessera's own pages and the one that floats over other apps. */
object Taskbar {
    val SIZES = listOf("small" to 19, "medium" to 24, "large" to 30)
    val COLOURS = listOf("black", "accent", "white")

    /**
     * These makers' phones treat a large window drawn over another app by an accessibility service as a scam, and turn
     * the service off. The bar alone is left be, so on them Tessera's shade stays off unless the owner insists.
     */
    val guarded = android.os.Build.MANUFACTURER.orEmpty().lowercase() in setOf("oneplus", "oppo", "realme")

    /** Told on the main thread when the bar should be drawn afresh or has moved between pages and apps. */
    val listeners = LinkedHashSet<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    private var shown = ""

    private fun look() = "${Prefs.buttons} ${Prefs.everywhere} ${Prefs.aside} ${Prefs.shade}${Prefs.shadePage} ${Prefs.barKeys} ${Prefs.barSize} ${Prefs.barColour} ${if (Prefs.barColour == 1) Prefs.accent else 0} ${Prefs.startIcon.lastModified()} ${KeyService.live != null}"
    private val check = Runnable { val now = look(); if (now != shown) { shown = now; listeners.toList().forEach { it() } } }

    /** Cheap to call after any change of settings. */
    fun changed() { main.removeCallbacks(check); main.post(check) }

    fun back() = when (Prefs.barColour) { 1 -> ACCENTS[Prefs.accent].color; 2 -> Color.WHITE; else -> Color.BLACK }

    /** Puts the owner's buttons in [bar]. [thick] is the bar's narrow side in pixels. */
    fun fill(bar: LinearLayout, thick: Int, flip: Boolean, press: (BarKey) -> Unit, hold: (BarKey) -> Boolean) {
        val dark = Prefs.barColour == 2
        val upright = bar.orientation == LinearLayout.VERTICAL
        val pad = ((thick - SIZES[Prefs.barSize].second * bar.resources.displayMetrics.density) / 2).roundToInt().coerceAtLeast(0)
        val own = Prefs.startIcon.takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
        val keys = Prefs.barKeys.filter { !it.system || KeyService.live != null }
        bar.removeAllViews()
        bar.setBackgroundColor(back())
        for (k in if (flip) keys.reversed() else keys) bar.addView(ImageView(bar.context).apply {
            if (k == BarKey.START && own != null) { setImageBitmap(own); if (dark && pale(own)) setColorFilter(Color.BLACK) }
            else { setImageResource(k.icon); setColorFilter(if (dark) Color.BLACK else Color.WHITE) }
            contentDescription = k.title.replaceFirstChar(Char::uppercase)
            if (upright) setPadding(pad, 0, pad, 0) else setPadding(0, pad, 0, pad)
            dips(); defaultFocusHighlightEnabled = false
            setOnClickListener { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); press(k) }
            setOnLongClickListener { hold(k) }
        }, if (upright) LinearLayout.LayoutParams(thick, 0, 1f) else LinearLayout.LayoutParams(0, thick, 1f))
    }

    /** A white picture would vanish on a white bar. */
    private fun pale(b: Bitmap): Boolean {
        val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        val seen = px.filter { Color.alpha(it) > 24 }
        return seen.isNotEmpty() && seen.sumOf { minOf(Color.red(it), Color.green(it), Color.blue(it)) } / seen.size > 225
    }

    /** How far the floating bar reaches past the space Android already keeps free at the bottom. */
    fun extra(low: Int) = if (KeyService.covering) (KeyService.low - low).coerceAtLeast(0) else 0
}

/**
 * Presses system buttons and keeps the bar in front of every app. It listens to nothing and can't read the screen.
 * Full build only.
 */
class KeyService : AccessibilityService() {
    private lateinit var wm: WindowManager
    private lateinit var bar: LinearLayout
    private lateinit var shade: Shade
    private lateinit var edge: View
    private var edgeUp = 0
    private var up = false
    private var side = Gravity.NO_GRAVITY
    private val main = Handler(Looper.getMainLooper())

    private val screen = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = place() }
    private val shut = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = clear() }
    private val turns = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) = Unit
        override fun onDisplayRemoved(id: Int) = Unit
        override fun onDisplayChanged(id: Int) = place()
    }
    private val redraw: () -> Unit = { layer(); side = Gravity.NO_GRAVITY; place() }
    /** Android doesn't tell a window like this one when an app goes full screen, so look now and then while it matters. */
    private val look = object : Runnable { override fun run() = place() }

    override fun onServiceConnected() {
        Prefs.init(this)
        wm = getSystemService(WindowManager::class.java)
        bar = LinearLayout(this)
        shade = Shade(this, wm)
        edge = View(this).apply { setOnTouchListener(pull) }
        live = this
        layer()
        registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT) })
        // Android says this when Home or recent apps is opened some other way, such as by a gesture.
        registerReceiver(shut, IntentFilter("android.intent.action.CLOSE_SYSTEM_DIALOGS"), RECEIVER_EXPORTED)
        getSystemService(DisplayManager::class.java).registerDisplayListener(turns, main)
        Taskbar.listeners += redraw
        place()
        Taskbar.changed()
    }

    override fun onUnbind(i: Intent?): Boolean { stop(); return super.onUnbind(i) }
    override fun onDestroy() { stop(); super.onDestroy() }

    private fun stop() {
        if (live !== this) return
        live = null
        main.removeCallbacksAndMessages(null)
        Taskbar.listeners -= redraw
        unregisterReceiver(screen); unregisterReceiver(shut)
        getSystemService(DisplayManager::class.java).unregisterDisplayListener(turns)
        if (up) { up = false; runCatching { wm.removeViewImmediate(bar) } }
        shade.detach(); edge(0)
        low = 0; room = Insets.NONE
        Taskbar.changed()
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    /** The shade on screen, or else the one that would open: on a page of its own, or in this service's window. */
    private val sheet get() = PullActivity.live?.shade ?: shade

    /** The shade's window exists only while the shade is wanted there, and always goes in behind the bar. */
    private fun layer() {
        val want = Prefs.shade && !Prefs.shadePage
        if (want == shade.there) return
        if (!want) { shade.detach(); return }
        if (up) { up = false; runCatching { wm.removeViewImmediate(bar) } }
        shade.attach()
    }

    private fun asleep() = !getSystemService(android.os.PowerManager::class.java).isInteractive

    /** Shows, moves or hides the bar to suit the moment. Safe to call at any time. */
    private fun place() {
        if (live !== this) return
        val m = wm.currentWindowMetrics
        val nav = m.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars())
        val dp = resources.displayMetrics.density
        // With Android's three buttons on, every app already keeps this strip clear, so match it exactly.
        fun thick(inset: Int) = if (inset >= 36 * dp) inset else (48 * dp).roundToInt()
        val at = when { nav.right > 0 -> Gravity.RIGHT; nav.left > 0 -> Gravity.LEFT; else -> Gravity.BOTTOM }
        val size = thick(maxOf(nav.right, nav.left, nav.bottom))
        val was = low
        low = if (covering && at == Gravity.BOTTOM) size else 0
        if (was != low) Taskbar.listeners.toList().forEach { if (it !== redraw) it() }

        // The lock screen has an emergency button and a PIN pad down there, so the bar stays off it.
        room = if (!covering) Insets.NONE else when (at) { Gravity.RIGHT -> Insets.of(0, 0, size, 0); Gravity.LEFT -> Insets.of(size, 0, 0, 0); else -> Insets.of(0, 0, 0, size) }
        val locked = asleep() || lockPage || getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val hide = !covering || locked || (Prefs.aside && !m.windowInsets.isVisible(WindowInsets.Type.navigationBars()))
        if (locked) sheet.drop()
        val stat = WindowInsets.Type.statusBars()
        edge(if (Prefs.shade && !locked && m.windowInsets.isVisible(stat)) m.windowInsets.getInsetsIgnoringVisibility(stat).top else 0)
        main.removeCallbacks(look)
        if (!locked && (Prefs.shade || (Prefs.aside && covering))) main.postDelayed(look, 500)
        if (!covering) { if (up) { up = false; wm.removeViewImmediate(bar) }; return }
        bar.visibility = if (hide) View.GONE else View.VISIBLE
        val spot = at * 10000 + size
        if (up && spot == side) return
        side = spot
        bar.orientation = if (at == Gravity.BOTTOM) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        Taskbar.fill(bar, size, at == Gravity.RIGHT, ::press, ::hold)
        val lp = params(at, size)
        if (up) wm.updateViewLayout(bar, lp) else runCatching { wm.addView(bar, lp) }.onSuccess { up = true }
    }

    /** An unseen strip over the status bar that catches the pull. Gone in full-screen apps, which use that space themselves. */
    private fun edge(high: Int) {
        if (high == edgeUp) return
        if (high == 0) { edgeUp = 0; runCatching { wm.removeViewImmediate(edge) }; return }
        val lp = params(Gravity.TOP, high).apply { title = "Tessera edge"; format = PixelFormat.TRANSLUCENT }
        if (edgeUp > 0) wm.updateViewLayout(edge, lp) else runCatching { wm.addView(edge, lp) }.onFailure { return }
        edgeUp = high
    }

    @SuppressLint("ClickableViewAccessibility")
    private val pull = object : View.OnTouchListener {
        var y0 = 0f; var x0 = 0f; var going = false; var sent = false; var speed: android.view.VelocityTracker? = null
        /** A pull from the right-hand third opens all the controls. */
        private fun right() = x0 > resources.displayMetrics.widthPixels * 0.66f
        /** The page can't follow the finger, so it opens once the pull is clearly meant. */
        private fun send() { if (!sent) { sent = true; PullActivity.open(this@KeyService, right(), true) } }
        override fun onTouch(v: View, e: android.view.MotionEvent): Boolean {
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { x0 = e.rawX; y0 = e.rawY; going = false; sent = false; speed = android.view.VelocityTracker.obtain() }
                android.view.MotionEvent.ACTION_MOVE -> {
                    if (!going && !sheet.showing && !Prefs.shadePage && e.rawY - y0 > 8 * resources.displayMetrics.density) going = shade.grab(right())
                    if (going) shade.drag(e.rawY)
                    // Over some screens, Start among them, Android never takes the swipe away, so don't wait for that.
                    else if (Prefs.shadePage && !sheet.showing && e.rawY - y0 > 24 * resources.displayMetrics.density) send()
                }
                android.view.MotionEvent.ACTION_UP -> if (going) { speed?.computeCurrentVelocity(1000); shade.release(speed?.yVelocity ?: 0f) }
                // Android hands any swipe from the top edge to its own shade after a short way. Finish the job without the finger.
                android.view.MotionEvent.ACTION_CANCEL -> {
                    // On a quick flick that comes before this strip has even seen the finger move.
                    if (!going && !sheet.showing && edgeUp > 0 && e.rawY - y0 > 4 * resources.displayMetrics.density) {
                        if (Prefs.shadePage) send() else going = shade.grab(right())
                    }
                    if (going) shade.takeOver()
                }
            }
            speed?.addMovement(e)
            if (e.actionMasked == android.view.MotionEvent.ACTION_UP || e.actionMasked == android.view.MotionEvent.ACTION_CANCEL) { speed?.recycle(); speed = null }
            return true
        }
    }

    @SuppressLint("RtlHardcoded")
    private fun params(at: Int, size: Int) = WindowManager.LayoutParams(
        if (at == Gravity.BOTTOM || at == Gravity.TOP) -1 else size, if (at == Gravity.BOTTOM || at == Gravity.TOP) size else -1,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.OPAQUE
    ).apply {
        gravity = at; title = "Tessera bar"; fitInsetsTypes = 0; windowAnimations = 0
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    }

    /** Something more important needs the screen, such as a call. */
    fun clear() = sheet.close()

    fun press(k: BarKey) {
        if (sheet.showing) when (k) {
            BarKey.BACK -> { sheet.back(); return }
            BarKey.NOTICES, BarKey.QUICK -> Unit
            else -> sheet.close()
        }
        when (k) {
            BarKey.BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
            BarKey.START -> performGlobalAction(GLOBAL_ACTION_HOME)
            BarKey.SEARCH -> open(Intent.ACTION_SEARCH)
            BarKey.APPS -> open(HomeActivity.APPS)
            BarKey.RECENTS -> recents()
            BarKey.NOTICES -> shade()
            BarKey.QUICK -> open(true)
            BarKey.SLEEP -> lock()
        }
    }
    private fun hold(k: BarKey) = if (k == BarKey.BACK) recents() else false
    private fun open(what: String) = startActivity(Intent(this, HomeActivity::class.java).setAction(what).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    fun lock() = performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
    fun recents() = performGlobalAction(GLOBAL_ACTION_RECENTS)
    fun shot() = performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
    fun hush() = performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
    /** Tessera's shade if the owner uses it, otherwise Android's. */
    fun shade() = open(false)
    private fun open(all: Boolean) = when {
        !Prefs.shade -> { android(all); Unit }
        Prefs.shadePage && !sheet.showing -> PullActivity.open(this, all)
        else -> sheet.toggle(all)
    }
    /** Android's own shade, or its quick settings. */
    fun android(quick: Boolean) = performGlobalAction(if (quick) GLOBAL_ACTION_QUICK_SETTINGS else GLOBAL_ACTION_NOTIFICATIONS)

    companion object {
        var live: KeyService? = null; private set
        /** True while the floating bar stands in for the one on Tessera's own pages. */
        val covering get() = live != null && Prefs.buttons && Prefs.everywhere
        /** Height the floating bar takes from the bottom of the screen; nothing when it's at the side. */
        var low = 0; private set
        /** The strip of screen the bar takes, on whichever side it is. */
        var room: Insets = Insets.NONE; private set
        /** Tessera's lock screen cover is showing. */
        var lockPage = false; set(v) { field = v; live?.place() }
    }
}

/** The button bar's own settings. */
class BarActivity : PageActivity() {
    override fun onResume() { super.onResume(); render() }
    private fun gestures() = android.provider.Settings.Secure.getInt(contentResolver, "navigation_mode", 0) == 2

    override fun build() {
        heading("TESSERA", "taskbar")

        section("where")
        toggle("on Tessera's pages", if (Prefs.buttons) "in place of Android's buttons" else "your phone's own buttons or gestures", Prefs.buttons) { Prefs.buttons = !Prefs.buttons; recreate() }
        if (Prefs.buttons && BuildConfig.FULL) {
            val on = KeyService.live != null
            toggle("in every app", if (KeyService.covering) "in front of Android's bar, all the time except on the lock screen"
                else if (on) "off" else "tap, then turn on \u201cTessera buttons\u201d in the list that opens", KeyService.covering) {
                if (on) { Prefs.everywhere = !Prefs.everywhere; render() }
                else { Prefs.everywhere = true; runCatching { startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) } }
            }
            if (!on && Taskbar.guarded && Prefs.everywhere) text("Did the bar vanish from your apps by itself? Your phone's fraud protection turned \u201cTessera buttons\u201d off. Turn it on again, and keep Tessera's own notification shade off.", 14f, skin.accent, 2, PLAIN)
            if (!on) {
                text("Android asks for this because the bar presses Back and Home for you. Tessera can't read your screen with it. Some banking apps won't open while any accessibility switch is on.", 14f, skin.dim, 2, PLAIN)
                action("does it say \u201crestricted setting\u201d?", "open app info, tap the three dots at the top, then \u201cAllow restricted settings\u201d. Only do this for apps you trust") { Defaults.info(this) }
            }
            if (KeyService.covering) {
                if (gestures()) action("the bar covers the bottom of your apps", "that's because your phone uses gestures. Tap to change Android's navigation to three buttons; apps then leave room and the bar sits on top of them") { navigation() }
                toggle("make way for full screen", if (Prefs.aside) "hidden while a video or game fills the screen" else "stays in front of videos and games too", Prefs.aside) { Prefs.aside = !Prefs.aside; render() }
            }
        } else if (Prefs.buttons) text("Keeping the bar in every app is in the full version, because some phones refuse to install apps that ask for accessibility access.", 14f, skin.dim, 6, PLAIN)
        if (!Prefs.buttons) return

        val keys = Prefs.barKeys
        section("buttons")
        keys.forEachIndexed { i, k -> ordered(k.title, k.about, i, keys.lastIndex, k != BarKey.START, { by -> Prefs.barKeys = BarKey.move(keys, k, by); render() }) { Prefs.barKeys = keys - k; render() } }
        val more = BarKey.entries.filter { it !in keys && (BuildConfig.FULL || !it.system) }
        if (more.isNotEmpty()) {
            section("add a button")
            if (keys.size >= BarKey.MOST) text("Five is the most that fit. Remove one first.", 14f, skin.dim, 6, PLAIN)
            else for (k in more) {
                val off = k.system && KeyService.live == null
                action(k.title, if (off) "needs \u201cin every app\u201d turned on first" else k.about) { if (off) say("Turn on \u201cin every app\u201d first") else { Prefs.barKeys = keys + k; render() } }
            }
        }

        section("look")
        choice("button size", Taskbar.SIZES.map { it.first }, Prefs.barSize) { Prefs.barSize = it; render() }
        choice("bar colour", Taskbar.COLOURS, Prefs.barColour) { Prefs.barColour = it; render() }
        action("start button picture", if (Prefs.startIcon.exists()) "your own picture, tap to change" else "choose your own; one with a clear background looks best") { pickPhoto(13) }
        if (Prefs.startIcon.exists()) action("use Tessera's mark again", "") { Prefs.startIcon.delete(); Prefs.touch(); render() }
        action("put the bar back to normal", "back, Start and search, medium, black") { Prefs.barKeys = BarKey.USUAL; Prefs.barSize = 1; Prefs.barColour = 0; render() }
    }

    private fun choice(title: String, names: List<String>, at: Int, pick: (Int) -> Unit) {
        text(title, 16f, skin.dim, 12, PLAIN)
        body.addView(LinearLayout(this).apply {
            names.forEachIndexed { i, n ->
                addView(android.widget.TextView(context).apply {
                    text = n; textSize = 19f; typeface = LIGHT; gravity = Gravity.CENTER; setPadding(0, px(11), 0, px(13))
                    setTextColor(if (i == at) Color.WHITE else skin.fg); setBackgroundColor(if (i == at) skin.accent else skin.panel)
                    contentDescription = "$title, $n${if (i == at) ", chosen" else ""}"
                    dips(); setOnClickListener { pick(i) }
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = px(8) })
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(6) })
    }

    /** Phone makers move this page around; try their own first, then Android's. */
    private fun navigation() {
        for (a in listOf("oplus.intent.action.NAVIGATION_BAR_SETTINGS", "com.android.settings.NAVIGATION_MODE_SETTINGS", android.provider.Settings.ACTION_SETTINGS))
            if (runCatching { startActivity(Intent(a)) }.isSuccess) return
        Toast.makeText(this, "Look for navigation in your phone's settings", Toast.LENGTH_LONG).show()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code, result, data)
        if (code == 13 && result == RESULT_OK) data?.data?.let(::saveStartIcon)
    }
}
