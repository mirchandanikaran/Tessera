package app.tessera.launcher

import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt

/** One notice, as the shade shows it. */
class Alert(val key: String, val group: String, val app: String, val title: String, val text: String, val time: Long, val clears: Boolean, val progress: Float?, val n: Notification)

/** A flat Lumia slider: a filled track and a square thumb. */
@SuppressLint("ViewConstructor")
private class Slide(ctx: Context, private val skin: Skin, private val name: String, private val moved: (Float) -> Unit) : View(ctx) {
    private val p = Paint()
    private val d = resources.displayMetrics.density
    private val thumb = 11 * d
    var held = false; private set
    var at = 0f; set(v) { if (!held) { field = v.coerceIn(0f, 1f); tell(); invalidate() } }
    private fun tell() { contentDescription = "$name, ${(at * 100).roundToInt()} percent" }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (44 * d).roundToInt())
    override fun onDraw(c: Canvas) {
        val mid = height / 2f; val x = at * (width - thumb)
        p.color = skin.faint; c.drawRect(0f, mid - 3 * d, width.toFloat(), mid + 3 * d, p)
        p.color = skin.accent; c.drawRect(0f, mid - 3 * d, x, mid + 3 * d, p)
        p.color = skin.fg; c.drawRect(x, mid - 11 * d, x + thumb, mid + 11 * d, p)
    }
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent.requestDisallowInterceptTouchEvent(true)
                held = false; at = (e.x - thumb / 2) / (width - thumb); held = true; moved(at)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> held = false
        }
        return true
    }
}

/** A row that can be pushed off to the right. Rows that can't be cleared give a little and spring back. */
@SuppressLint("ViewConstructor")
private class Pushable(ctx: Context, private val can: Boolean, private val gone: () -> Unit) : FrameLayout(ctx) {
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var x0 = 0f; private var y0 = 0f; private var going = false
    private var speed: VelocityTracker? = null
    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = e.rawX; y0 = e.rawY; going = false }
            MotionEvent.ACTION_MOVE -> if (!going && e.rawX - x0 > slop && e.rawX - x0 > abs(e.rawY - y0) * 1.3f) { going = true; x0 = e.rawX; parent.requestDisallowInterceptTouchEvent(true) }
        }
        return going
    }
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!going) { if (e.actionMasked == MotionEvent.ACTION_MOVE) onInterceptTouchEvent(e); return true }
        val v = speed ?: VelocityTracker.obtain().also { speed = it }
        val x = (e.rawX - x0).coerceAtLeast(0f)
        v.addMovement(MotionEvent.obtain(e).apply { setLocation(e.rawX, e.rawY) })
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> { translationX = if (can) x else x * 0.15f; alpha = if (can) 1f - 0.7f * x / width else 1f }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                v.computeCurrentVelocity(1000)
                val away = can && e.actionMasked == MotionEvent.ACTION_UP && (x > width * 0.35f || v.xVelocity > 1400)
                v.recycle(); speed = null; going = false
                if (away) animate().translationX(width.toFloat()).alpha(0f).setDuration(140).withEndAction(gone).start()
                else animate().translationX(0f).alpha(1f).setDuration(160).start()
            }
        }
        return true
    }
}

/** The sheet itself. It follows the finger up when there is nothing further down to read. */
@SuppressLint("ViewConstructor")
private class Sheet(ctx: Context, private val shade: Shade) : FrameLayout(ctx) {
    lateinit var scroll: ScrollView
    lateinit var grip: View
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var x0 = 0f; private var y0 = 0f; private var low = false; private var going = false
    private var speed: VelocityTracker? = null

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = e.x; y0 = e.y; going = false; low = e.y >= grip.top || !scroll.canScrollVertically(1) }
            MotionEvent.ACTION_MOVE -> if (low && y0 - e.y > slop && y0 - e.y > abs(e.x - x0) * 1.5f) { going = true; y0 = e.y }
        }
        return going
    }
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!going) { onInterceptTouchEvent(e); if (!going) return true }
        val v = speed ?: VelocityTracker.obtain().also { speed = it }
        v.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> shade.drag(height + (e.y - y0).coerceAtMost(0f))
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { v.computeCurrentVelocity(1000); val s = v.yVelocity; v.recycle(); speed = null; going = false; shade.release(s) }
        }
        return true
    }
}

/**
 * Notifications and controls, pulled down over any app. Needs [KeyService], so only the full build can show it.
 * Either it has a window of its own above the other apps, or it fills [page].
 */
class Shade(private val s: KeyService, private val wm: WindowManager, private val page: PullActivity? = null) {
    private val ctx = ContextThemeWrapper(page ?: s, android.R.style.Theme_Material_NoActionBar)
    private val dp = s.resources.displayMetrics.density
    private fun px(v: Int) = (v * dp).roundToInt()
    private val main = Handler(Looper.getMainLooper())

    private var root: FrameLayout? = null
    private lateinit var sheet: Sheet
    private lateinit var skin: Skin
    private lateinit var squares: LinearLayout
    private lateinit var sliders: LinearLayout
    private lateinit var list: LinearLayout
    private lateinit var clock: TextView
    private lateinit var facts: TextView
    private lateinit var more: TextView
    private lateinit var light: Slide
    private lateinit var auto: TextView
    private lateinit var sound: Slide
    private var full = false
    private var tall = 0
    private val opened = HashSet<String>()
    private var reply: EditText? = null
    val showing get() = root != null
    private var behind = false
    /** Not needed while the page has the focus, because Android's shade takes it as it opens. */
    private val hush = Runnable { if (root != null && page?.hasWindowFocus() != true) s.hush() }

    private val tick = object : Runnable { override fun run() { if (root != null) { state(); main.postDelayed(this, 1000) } } }
    private val fresh: () -> Unit = { if (root != null && reply == null) notices() }

    fun toggle(all: Boolean) { if (showing) { if (all && !full) spread(true) else close() } else show(all) }
    fun show(all: Boolean) { if (!grab(all)) return; sheet.post { settle(true) } }

    /**
     * The window stays put for as long as the service runs, empty and out of sight, and is added before the bar.
     * That order keeps the bar in front, and lets the keyboard come between them when a reply is being typed.
     */
    private val frame = object : FrameLayout(ctx) {
        // Keys arrive at the outermost view, whether or not anything inside has focus.
        override fun dispatchKeyEvent(e: KeyEvent): Boolean {
            if (e.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(e)
            if (e.action == KeyEvent.ACTION_UP) back()
            return true
        }
    }.apply { visibility = View.GONE }
    var there = false; private set

    private fun shape(): WindowManager.LayoutParams {
        val m = wm.currentWindowMetrics
        val room = KeyService.room
        tall = m.bounds.height() - room.bottom
        return WindowManager.LayoutParams(
            m.bounds.width() - room.left - room.right, tall, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or if (room.left > 0) Gravity.RIGHT else Gravity.LEFT
            title = "Tessera shade"; fitInsetsTypes = 0; windowAnimations = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        }
    }
    fun attach() { there = if (page != null) { page.setContentView(frame); true } else runCatching { wm.addView(frame, shape()) }.isSuccess }
    fun detach() { drop(); if (there) { there = false; if (page == null) runCatching { wm.removeViewImmediate(frame) } } }

    /** On a page, leave the strip that the bar or Android's own buttons take. */
    private fun fit() {
        val m = wm.currentWindowMetrics
        val nav = m.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars())
        val room = android.graphics.Insets.max(KeyService.room, nav)
        tall = m.bounds.height() - room.bottom
        frame.setPadding(room.left, 0, room.right, room.bottom)
    }

    /** Builds the sheet just above the screen, ready to be drawn down. */
    fun grab(all: Boolean): Boolean {
        if (root != null) return true
        if (!there) return false
        full = all; skin = Prefs.skin(); opened.clear(); reply = null
        sheet = build()
        if (page == null) wm.updateViewLayout(frame, shape()) else fit()
        frame.removeAllViews()
        frame.addView(sheet, FrameLayout.LayoutParams(-1, -1))
        sheet.translationY = -tall.toFloat()
        frame.visibility = View.VISIBLE
        root = frame
        Live.listeners += fresh
        Controls.follow(s) { state() }
        drawn = ""; state(); notices()
        main.postDelayed(tick, 1000)
        return true
    }

    fun drag(y: Float) { if (root != null) { sheet.animate().cancel(); sheet.translationY = (y - tall).coerceIn(-tall.toFloat(), 0f) } }
    fun release(speed: Float) { if (root != null) settle(if (abs(speed) > 900) speed > 0 else sheet.translationY > -tall * 0.6f) }

    /**
     * Android's own shade is now following the finger behind this one. Drop the rest of the way, and put Android's
     * away: now, again once the finger has probably lifted, and once more on closing.
     */
    fun takeOver() {
        if (root == null) return
        behind = true
        settle(true)
        // A page comes up behind Android's shade, not in front of it, so there it has to go at once.
        val times = if (page == null) listOf(0L, 300, 800, 1500) else (0L..2000L step 100).toList()
        for (t in times) main.postDelayed(hush, t)
    }

    private fun settle(open: Boolean) {
        if (!open && behind) { main.removeCallbacks(hush); s.hush() }
        val to = if (open) 0f else -tall.toFloat()
        val far = abs(sheet.translationY - to) / tall.coerceAtLeast(1)
        sheet.animate().translationY(to).setDuration((90 + 190 * far).toLong()).setInterpolator(android.view.animation.DecelerateInterpolator(1.8f)).withEndAction { if (!open) drop() }.start()
    }

    fun close() { if (root != null) settle(false) }
    /** Back closes a half-written reply first, then the sheet. */
    fun back() { if (reply != null) { reply = null; keys(null); notices() } else close() }

    fun drop() {
        val r = root ?: return
        root = null; reply = null
        main.removeCallbacks(tick); main.removeCallbacks(hush)
        if (behind) { behind = false; s.hush() }
        Live.listeners -= fresh
        Controls.follow(s, null)
        r.visibility = View.GONE; r.removeAllViews()
        page?.leave()
    }

    // ---- the sheet ----

    private fun words(t: String, size: Float, color: Int, face: android.graphics.Typeface = PLAIN) = TextView(ctx).apply { text = t; textSize = size; typeface = face; setTextColor(color); includeFontPadding = false }
    private fun link(t: String, tap: () -> Unit) = words(t, 15f, skin.accent).apply { setPadding(0, px(11), 0, px(11)); dips(); setOnClickListener { tap() } }
    private fun row(vararg v: View, weight: Int = 0) = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL; v.forEachIndexed { i, x -> addView(x, if (i == weight) LinearLayout.LayoutParams(0, -2, 1f) else LinearLayout.LayoutParams(-2, -2)) } }

    private fun build(): Sheet {
        clock = words("", 34f, skin.fg, LIGHT)
        facts = words("", 13f, skin.dim).apply { gravity = Gravity.END; setLineSpacing(px(3).toFloat(), 1f) }
        squares = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        light = Slide(ctx, skin, "Brightness") { if (Controls.mayWrite(s)) Controls.bright(s, it) }
        auto = words("auto", 15f, skin.dim).apply { setPadding(px(14), px(12), 0, px(12)); dips(); setOnClickListener { if (Controls.mayWrite(s)) { Controls.autoBright(s, !Controls.autoBright(s)); state() } else if (Controls.askWrite(s)) close() } }
        sound = Slide(ctx, skin, "Media volume") { Controls.volume(s, it) }
        sliders = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        more = link("") { spread(!full) }
        list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val page = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(row(clock, facts), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(12) })
            addView(squares)
            addView(sliders)
            addView(row(link("all settings") { leave(Intent(Settings.ACTION_SETTINGS)) }, more))
            addView(list)
        }
        val scroll = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; clipToPadding = false; addView(page) }
        val grip = FrameLayout(ctx).apply {
            contentDescription = "Close"; setBackgroundColor(skin.bg); setOnClickListener { close() }
            addView(View(ctx).apply { setBackgroundColor(skin.dim) }, FrameLayout.LayoutParams(px(44), px(4), Gravity.CENTER))
        }
        return Sheet(ctx, this).apply {
            this.scroll = scroll; this.grip = grip
            setBackgroundColor(skin.bg); isClickable = true; defaultFocusHighlightEnabled = false
            addView(scroll, FrameLayout.LayoutParams(-1, -1).apply { bottomMargin = px(26) })
            addView(grip, FrameLayout.LayoutParams(-1, px(26), Gravity.BOTTOM))
            val top = wm.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()).top
            scroll.setPadding(px(16), top + px(8), px(16), px(8))
            setOnApplyWindowInsetsListener { _, i ->
                scroll.setPadding(px(16), top + px(8), px(16), px(8) + (i.getInsets(WindowInsets.Type.ime()).bottom - KeyService.room.bottom).coerceAtLeast(0))
                WindowInsets.CONSUMED
            }
        }
    }

    private fun spread(all: Boolean) { full = all; state() }

    private var drawn = ""
    /** Squares and sliders. Redrawn only when something about them has changed. */
    private fun state() {
        if (root == null) return
        clock.text = Stamp.time(System.currentTimeMillis())
        val b = s.getSystemService(BatteryManager::class.java)
        facts.text = "${java.text.SimpleDateFormat("EEEE d MMMM", java.util.Locale.getDefault()).format(java.util.Date())}\n${b.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)}%${if (b.isCharging) ", charging" else ""}"
        val keys = Prefs.controls.filter { Controls.has(s, it) }.let { if (full) it else it.take(Control.ROW) }
        val now = "$full ${keys.map { "$it${Controls.on(s, it)}${Controls.label(s, it)}" }} ${Controls.mayWrite(s)}"
        if (now != drawn) {
            drawn = now
            squares.removeAllViews()
            keys.chunked(Control.ROW).forEach { line ->
                squares.addView(LinearLayout(ctx).apply {
                    for (i in 0 until Control.ROW) addView(line.getOrNull(i)?.let(::square) ?: View(ctx), LinearLayout.LayoutParams(0, px(74), 1f).apply { if (i > 0) marginStart = px(6) })
                }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(6) })
            }
            more.text = if (full) "less" else "more controls"
            sliders.removeAllViews()
            if (full) {
                fun icon(i: Int) = ImageView(ctx).apply { setImageResource(i); setColorFilter(skin.fg); setPadding(0, 0, px(14), 0) }
                (listOf(light, auto, sound)).forEach { (it.parent as? android.view.ViewGroup)?.removeView(it) }
                sliders.addView(row(icon(R.drawable.g_bright), light, auto, weight = 1))
                sliders.addView(row(icon(R.drawable.g_ring), sound, weight = 1))
                if (!Controls.mayWrite(s)) sliders.addView(link("let Tessera change brightness and rotation") { if (Controls.askWrite(s)) close() })
                sliders.addView(link("open Android's own panel") { drop(); s.android(true) })
            }
        }
        light.at = Controls.bright(s); light.alpha = if (Controls.mayWrite(s)) 1f else 0.4f; sound.at = Controls.volume(s)
        auto.setTextColor(if (Controls.autoBright(s)) skin.accent else skin.dim)
        auto.contentDescription = "Automatic brightness, ${if (Controls.autoBright(s)) "on" else "off"}"
    }

    private fun square(k: Control) = LinearLayout(ctx).apply {
        val on = Controls.on(s, k)
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(px(4), px(13), px(4), 0)
        setBackgroundColor(if (on) skin.accent else if (skin.isDark) skin.panel else skin.faint)
        val ink = if (on) Color.WHITE else skin.fg
        addView(ImageView(ctx).apply { setImageResource(k.icon); setColorFilter(ink) }, LinearLayout.LayoutParams(px(27), px(27)))
        addView(words(Controls.label(s, k), 11.5f, ink).apply { gravity = Gravity.CENTER; isSingleLine = true; ellipsize = TextUtils.TruncateAt.END; setPadding(0, px(7), 0, 0) }, LinearLayout.LayoutParams(-1, -2))
        contentDescription = "${Controls.label(s, k)}${if (k == Control.SHOT || k == Control.HOTSPOT || k == Control.RING || k == Control.ROTATE) "" else if (on) ", on" else ", off"}${if (k.opens) ". Opens Android's switch" else ""}"
        dips(); setOnClickListener { if (Controls.tap(s, k)) close() else { state(); for (t in longArrayOf(350, 900)) main.postDelayed({ state() }, t) } }
    }

    // ---- notifications ----

    private fun notices() {
        list.removeAllViews()
        if (NotifService.live == null) {
            list.addView(words("Tessera needs notification access to show what's new here.", 18f, skin.dim, LIGHT).apply { setPadding(0, px(18), 0, px(4)) })
            list.addView(link("turn it on") { leave(Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(s, NotifService::class.java).flattenToString())) })
            list.addView(link("open Android's own notifications") { drop(); s.android(false) })
            return
        }
        Live.track?.let(::music)
        val all = Live.alerts
        val head = words("notifications", 22f, skin.accent, LIGHT)
        list.addView(if (all.any { it.clears }) row(head, link("clear all") { NotifService.live?.cancelAllNotifications() }) else row(head), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8); bottomMargin = px(4) })
        if (all.isEmpty()) list.addView(words("Nothing new.", 18f, skin.dim, LIGHT).apply { setPadding(0, px(8), 0, 0) })
        for ((_, group) in all.groupBy { it.group }) {
            list.addView(LinearLayout(ctx).apply {
                gravity = Gravity.CENTER_VERTICAL
                val icon = runCatching { group[0].n.smallIcon?.loadDrawable(s) }.getOrNull()
                if (icon != null) addView(ImageView(ctx).apply {
                    val full = coloured(icon)
                    setImageDrawable(icon.mutate())
                    if (!full) { setColorFilter(Color.WHITE); setBackgroundColor(skin.accent); setPadding(px(3), px(3), px(3), px(3)) }
                }, LinearLayout.LayoutParams(px(22), px(22)).apply { marginEnd = px(9) })
                addView(words(group[0].app, 14.5f, skin.dim))
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(13); bottomMargin = px(1) })
            group.forEach { list.addView(notice(it), LinearLayout.LayoutParams(-1, -2)) }
        }
    }

    /** Notice icons are meant to be plain white shapes, but some phones swap in the app's own full-colour icon. */
    private fun coloured(d: android.graphics.drawable.Drawable): Boolean {
        val n = 24
        val b = android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, n, n); d.draw(Canvas(b))
        val dots = IntArray(n * n); b.getPixels(dots, 0, n, 0, 0, n, n); b.recycle()
        val seen = dots.filter { Color.alpha(it) > 128 }
        val vivid = seen.count { maxOf(Color.red(it), Color.green(it), Color.blue(it)) - minOf(Color.red(it), Color.green(it), Color.blue(it)) > 40 }
        return seen.size > dots.size * 0.8f || vivid > seen.size * 0.1f
    }

    private fun notice(a: Alert): View {
        val out = a.key in opened
        val acts = a.n.actions.orEmpty().filter { !it.title.isNullOrBlank() }
        val long = a.text.length > 90 || '\n' in a.text
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; setPadding(0, px(6), 0, px(7)); setBackgroundColor(skin.bg)
            val title = words(a.title.ifBlank { a.text.ifBlank { a.app } }, 19f, skin.fg, LIGHT).apply { isSingleLine = !out; if (!out) ellipsize = TextUtils.TruncateAt.END }
            val time = words(if (a.time > 0) Stamp.short(s, a.time) else "", 12.5f, skin.dim).apply { setPadding(px(10), 0, 0, 0) }
            val line = row(title, time)
            if (acts.isNotEmpty() || long) line.addView(ImageView(ctx).apply {
                setImageResource(if (out) R.drawable.g_less else R.drawable.g_expand); setColorFilter(skin.dim); contentDescription = if (out) "Less" else "More"
                setPadding(px(9), px(5), 0, px(5)); setOnClickListener { if (!opened.remove(a.key)) opened += a.key; notices() }
            }, LinearLayout.LayoutParams(px(30), px(31)))
            addView(line)
            if (a.title.isNotBlank() && a.text.isNotBlank()) addView(words(a.text, 14.5f, skin.dim).apply { maxLines = if (out) 14 else 2; ellipsize = TextUtils.TruncateAt.END; setPadding(0, px(2), px(24), 0); setLineSpacing(px(2).toFloat(), 1f) })
            a.progress?.let { f -> addView(object : View(ctx) {
                val p = Paint()
                override fun onDraw(c: Canvas) { p.color = skin.faint; c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p); p.color = skin.accent; c.drawRect(0f, 0f, width * f, height.toFloat(), p) }
            }, LinearLayout.LayoutParams(-1, px(4)).apply { topMargin = px(7) }) }
            if (out) for (x in acts.take(4)) {
                val box = x.remoteInputs?.firstOrNull { it.allowFreeFormInput }
                addView(link(x.title.toString().lowercase()) { if (box != null) write(this, a, x, box) else { fire(x.actionIntent); if (!stays(x.actionIntent)) close() } })
            }
            setOnClickListener { a.n.contentIntent?.let { if (fire(it)) { if (a.n.flags and Notification.FLAG_AUTO_CANCEL != 0) NotifService.live?.cancelNotification(a.key); close() } } }
        }
        return Pushable(ctx, a.clears) { NotifService.live?.cancelNotification(a.key) }.apply { addView(col) }
    }

    private fun stays(p: PendingIntent) = !p.isActivity

    /** A reply typed right here, sent through the app's own reply action. */
    private fun write(col: LinearLayout, a: Alert, act: Notification.Action, box: RemoteInput) {
        reply?.let { (it.parent as? View)?.visibility = View.GONE }
        val field = EditText(ctx).apply {
            hint = "reply to ${a.title}"; textSize = 17f; typeface = PLAIN; setTextColor(Color.BLACK); setHintTextColor(Color.GRAY); setBackgroundColor(Color.WHITE); tint(skin.accent)
            setPadding(px(11), px(10), px(11), px(10)); maxLines = 4; imeOptions = EditorInfo.IME_ACTION_SEND
            setRawInputType(android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or android.text.InputType.TYPE_TEXT_FLAG_AUTO_CORRECT)
        }
        fun send() {
            val said = field.text.toString().trim().ifEmpty { return }
            val i = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            RemoteInput.addResultsToIntent(act.remoteInputs, i, Bundle().apply { putCharSequence(box.resultKey, said) })
            RemoteInput.setResultsSource(i, RemoteInput.SOURCE_FREE_FORM_INPUT)
            val ok = runCatching { act.actionIntent.send(s, 0, i, null, null, null, allow()) }.isSuccess
            reply = null; keys(null)
            if (!ok) android.widget.Toast.makeText(s, "That app didn't take the reply", android.widget.Toast.LENGTH_LONG).show() else opened -= a.key
            notices()
        }
        field.setOnEditorActionListener { _, id, _ -> if (id == EditorInfo.IME_ACTION_SEND) { send(); true } else false }
        field.setOnKeyListener { _, c, e -> if (c == KeyEvent.KEYCODE_ENTER && !e.isShiftPressed) { if (e.action == KeyEvent.ACTION_DOWN) send(); true } else false }
        reply = field
        col.addView(row(field, ImageView(ctx).apply { setImageResource(R.drawable.g_send); imageTintList = ColorStateList.valueOf(skin.fg); contentDescription = "Send"; setPadding(px(14), px(9), px(4), px(9)); dips(); setOnClickListener { send() } }), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(4) })
        field.requestFocus()
        field.post { keys(field) }
        field.postDelayed({ if (reply === field) field.requestRectangleOnScreen(android.graphics.Rect(0, 0, field.width, field.height + px(30))) }, 500)
    }

    private fun keys(f: View?) {
        val imm = ctx.getSystemService(InputMethodManager::class.java)
        if (f != null) imm.showSoftInput(f, 0) else root?.let { imm.hideSoftInputFromWindow(it.windowToken, 0) }
    }

    private fun music(t: Track) {
        fun key(i: Int, name: String, tap: () -> Unit) = ImageView(ctx).apply { setImageResource(i); setColorFilter(skin.fg); contentDescription = name; setPadding(px(9), px(9), px(9), px(9)); dips(); setOnClickListener { tap() }; layoutParams = LinearLayout.LayoutParams(px(44), px(44)) }
        val name = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            for ((w, size, c) in listOf(Triple(t.title, 19f, skin.fg), Triple(t.artist, 14f, skin.dim))) if (w.isNotBlank()) addView(words(w, size, c, if (size > 15) LIGHT else PLAIN).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END; setPadding(0, 0, 0, px(3)) })
        }
        list.addView(LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(8), 0, px(12))
            addView(name, LinearLayout.LayoutParams(0, -2, 1f))
            addView(key(R.drawable.g_prev, "Previous") { t.controls.skipToPrevious() })
            addView(if (t.playing) key(R.drawable.g_pause, "Pause") { t.controls.pause() } else key(R.drawable.g_play, "Play") { t.controls.play() })
            addView(key(R.drawable.g_next, "Next") { t.controls.skipToNext() })
        })
    }

    // ---- leaving ----

    private fun allow(): Bundle? = ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle()
    private fun fire(p: PendingIntent) = runCatching { p.send(s, 0, null, null, null, null, allow()) }.isSuccess
    private fun leave(i: Intent) { runCatching { s.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }; close() }
}

/**
 * The shade as an ordinary page. A window floating over other apps is what scam apps use, and some phones turn a
 * service off for it. A page is slower to appear, can't follow the finger, and pauses the app underneath.
 */
class PullActivity : android.app.Activity() {
    var shade: Shade? = null; private set

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val s = KeyService.live ?: return finish()
        live = this
        shade = Shade(s, windowManager, this).apply { attach() }
        styleBars(Prefs.skin())
        window.decorView.setBackgroundColor(Color.TRANSPARENT)
        pull(intent)
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); pull(i) }

    private fun pull(i: Intent) {
        val sh = shade ?: return
        // The service may have been switched off in between.
        if (KeyService.live == null) return finish()
        sh.show(i.getBooleanExtra(ALL, false))
        if (i.getBooleanExtra(PULLED, false)) window.decorView.post { sh.takeOver() }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { shade?.back() ?: finish() }
    override fun onConfigurationChanged(c: android.content.res.Configuration) { super.onConfigurationChanged(c); shade?.drop() }
    override fun onStop() { super.onStop(); shade?.drop(); leave() }
    override fun onDestroy() { shade?.drop(); shade = null; if (live === this) live = null; super.onDestroy() }

    fun leave() { if (!isFinishing) { finish(); @Suppress("DEPRECATION") overridePendingTransition(0, 0) } }

    companion object {
        private const val ALL = "all"; private const val PULLED = "pulled"
        var live: PullActivity? = null; private set
        /** [pulled]: Android's own shade is coming down behind the finger and has to be put away. */
        fun open(s: KeyService, all: Boolean, pulled: Boolean = false) {
            val i = Intent(s, PullActivity::class.java).putExtra(ALL, all).putExtra(PULLED, pulled)
            runCatching { s.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)) }
        }
    }
}

/** Settings for the shade and the control panel. */
class ShadeActivity : PageActivity() {
    override fun onResume() { super.onResume(); render() }
    private fun ears() = getSystemService(android.app.NotificationManager::class.java).isNotificationListenerAccessGranted(ComponentName(this, NotifService::class.java))

    override fun build() {
        heading("TESSERA", "notifications")
        section("notification shade")
        val on = KeyService.live != null
        val floats = Taskbar.guarded && !Prefs.shadePage
        if (floats) text("Phones from this maker see a shade over other apps as a possible scam. When it opens, they turn \u201cTessera buttons\u201d off, and the taskbar goes with it. Turn on \u201copen as a page\u201d to avoid that.", 14f, skin.accent, 2, PLAIN)
        fun wanted(risky: Boolean, then: () -> Unit) = if (risky) confirm(skin, "Your phone will probably turn \u201cTessera buttons\u201d off as soon as this shade opens, and the taskbar will vanish from your apps. Use it anyway?", "Use it", then) else then()
        toggle("Tessera's shade", if (on && Prefs.shade) "swipe down from the top of any app. The right-hand side opens all the controls" else if (on) "off; Android's own opens instead" else "tap, then turn on \u201cTessera buttons\u201d in the list that opens", on && Prefs.shade) {
            if (on && Prefs.shade) { Prefs.shade = false; render() }
            else wanted(floats) { Prefs.shade = true; if (on) render() else runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } }
        }
        if (on && Prefs.shade) toggle("open as a page", if (Prefs.shadePage) "nothing floats over your apps; the app underneath pauses while it's open" else "off; it floats over your apps and follows your finger", Prefs.shadePage) {
            if (Prefs.shadePage) wanted(Taskbar.guarded) { Prefs.shadePage = false; render() } else { Prefs.shadePage = true; render() }
        }
        if (on && Prefs.shade) text("On the lock screen, and while an app fills the whole screen, a swipe opens Android's.", 14f, skin.dim, 2, PLAIN)
        toggle("notification access", if (ears()) "on; read on this phone and never sent anywhere" else "needed to list your notifications", ears()) {
            runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(this, NotifService::class.java).flattenToString())) }
        }
        toggle("brightness and rotation", if (Controls.mayWrite(this)) "on; the control panel can change them" else "needs \u201cmodify system settings\u201d", Controls.mayWrite(this)) { Controls.askWrite(this) }

        val have = Prefs.controls
        section("controls")
        text("The first four show straight away; the rest appear under \u201cmore controls\u201d.", 14f, skin.dim, 4, PLAIN)
        have.forEachIndexed { i, k -> ordered(k.title, if (k.opens) "opens Android's own switch" else "works right in the panel", i, have.lastIndex, have.size > 1, { by -> Prefs.controls = have.toMutableList().apply { removeAt(i); add(i + by, k) }; render() }) { Prefs.controls = have - k; render() } }
        val rest = Control.entries - have.toSet()
        if (rest.isNotEmpty()) {
            section("add a control")
            for (k in rest) action(k.title, if (k.opens) "opens Android's own switch" else "works right in the panel") { Prefs.controls = have + k; render() }
        }
    }
}
