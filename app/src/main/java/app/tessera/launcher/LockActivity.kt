package app.tessera.launcher

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.annotation.SuppressLint
import android.app.Activity
import android.app.KeyguardManager
import android.app.role.RoleManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Shader
import android.media.AudioManager
import android.os.Bundle
import android.provider.Settings
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.AccelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A cover shown on top of the phone's own lock screen. It never unlocks anything by itself: swiping up
 * hands over to Android, which still asks for the fingerprint, PIN or pattern.
 */
class LockActivity : Activity() {
    private lateinit var lock: LockView
    private var handing = false

    private val watcher = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action != Intent.ACTION_USER_PRESENT) { lock.refresh(); return }
            // Without a PIN or fingerprint Android says this on every wake, which would drop the cover before anyone saw it.
            if (handing || c.getSystemService(KeyguardManager::class.java).isDeviceSecure) leave()
        }
    }
    private val onLive: () -> Unit = { lock.refresh() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setShowWhenLocked(true)
        AppRepo.init(this)
        styleBars(Skin(true, Prefs.skin().accent))
        lock = LockView(this, ::handOver)
        setContentView(lock)
        window.insetsController?.apply {
            systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsets.Type.navigationBars())
        }
        registerReceiver(watcher, IntentFilter(Intent.ACTION_TIME_TICK).apply { addAction(Intent.ACTION_USER_PRESENT) })
        Live.listeners += onLive
        AppRepo.listeners += onLive
    }

    override fun onStop() { KeyService.lockPage = false; super.onStop() }
    override fun onStart() { super.onStart(); KeyService.lockPage = true; handing = false; lock.settle(false); lock.refresh() }

    override fun onNewIntent(i: Intent?) { super.onNewIntent(i); handing = false; lock.settle(false); lock.refresh() }

    override fun onDestroy() {
        unregisterReceiver(watcher)
        Live.listeners -= onLive
        AppRepo.listeners -= onLive
        super.onDestroy()
    }

    private fun handOver() {
        val km = getSystemService(KeyguardManager::class.java)
        if (!km.isKeyguardLocked) { leave(); return }
        if (handing) return
        handing = true
        km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() = leave()
            override fun onDismissCancelled() { handing = false; lock.settle(true) }
            override fun onDismissError() { handing = false; lock.settle(true) }
        })
    }

    @Suppress("DEPRECATION")
    private fun leave() {
        if (isFinishing) return
        finish()
        overridePendingTransition(0, android.R.anim.fade_out)
    }

    @Deprecated("Deprecated in Java")
    @SuppressLint("GestureBackNavigation", "MissingSuperCall")
    override fun onBackPressed() = Unit

    companion object {
        /** Called as the screen goes dark, so the cover is already in place when it lights up again. */
        fun cover(c: Context) {
            if (!Prefs.lockScreen || Calls.all.isNotEmpty()) return
            if (!c.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)) return
            if (c.getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL) return // on a call
            Trouble.guard("lock screen", Unit) { open(c) }
        }

        fun open(c: Context) = c.startActivity(
            Intent(c, LockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        )
    }
}

/** The cover itself: clock, date, next event, counts and music, lifted away by a swipe up. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
private class LockView(ctx: Context, private val onOpen: () -> Unit) : FrameLayout(ctx) {
    private val dp = resources.displayMetrics.density
    private fun px(v: Int) = (v * dp).roundToInt()
    private val face = Face(ctx)
    private val player = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL; visibility = GONE }
    private val playPause = key(R.drawable.g_pause, "Pause") { c -> if (Live.track?.playing == true) c.pause() else c.play() }
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var startY = 0f
    private var speed: VelocityTracker? = null
    private var bottomInset = 0

    init {
        setBackgroundColor(Color.BLACK)
        addView(face, LayoutParams(-1, -1))
        player.addView(key(R.drawable.g_prev, "Previous") { it.skipToPrevious() })
        player.addView(playPause)
        player.addView(key(R.drawable.g_next, "Next") { it.skipToNext() })
        face.addView(player, LayoutParams(-2, -2, Gravity.TOP or Gravity.START))
        setOnApplyWindowInsetsListener { _, i ->
            val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            bottomInset = b.bottom
            (player.layoutParams as LayoutParams).setMargins(px(10), b.top + px(74), 0, 0)
            face.insetTop = b.top; face.insetBottom = b.bottom
            face.requestLayout(); face.invalidate()
            WindowInsets.CONSUMED
        }
    }

    private fun key(icon: Int, name: String, tap: (android.media.session.MediaController.TransportControls) -> Unit) = ImageView(context).apply {
        setImageResource(icon); contentDescription = name
        setPadding(px(14), px(14), px(14), px(14))
        layoutParams = LinearLayout.LayoutParams(px(56), px(56))
        dips(); setOnClickListener { Live.track?.controls?.let(tap) }
    }

    fun refresh() {
        val t = Live.track
        player.visibility = if (t == null) GONE else VISIBLE
        playPause.setImageResource(if (t?.playing == true) R.drawable.g_pause else R.drawable.g_play)
        playPause.contentDescription = if (t?.playing == true) "Pause" else "Play"
        face.load()
        val f = SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(Date())
        contentDescription = "Locked. ${Stamp.time(System.currentTimeMillis())}, $f. Swipe up to unlock."
    }

    fun settle(animate: Boolean) {
        face.animate().cancel()
        if (animate) face.animate().translationY(0f).setDuration(320).setInterpolator(OvershootInterpolator(0.8f)).setListener(null).start()
        else face.translationY = 0f
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { startY = e.rawY; speed?.recycle(); speed = VelocityTracker.obtain() }
        speed?.addMovement(e)
        return e.actionMasked == MotionEvent.ACTION_MOVE && abs(e.rawY - startY) > slop
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        speed?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> face.animate().cancel()
            MotionEvent.ACTION_MOVE -> face.translationY = (e.rawY - startY).let { if (it > 0) it * 0.08f else it }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val v = speed?.run { computeCurrentVelocity(1000); yVelocity } ?: 0f
                speed?.recycle(); speed = null
                val far = -face.translationY
                if (e.actionMasked == MotionEvent.ACTION_UP && (far > height * 0.22f || (v < -1400 * dp / 3 && far > slop))) lift() else settle(true)
            }
        }
        return true
    }

    private fun lift() {
        face.animate().translationY(-height.toFloat()).setDuration(200).setInterpolator(AccelerateInterpolator()).setListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(a: Animator) { face.animate().setListener(null); onOpen() }
        }).start()
    }

    override fun onInitializeAccessibilityNodeInfo(i: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(i)
        i.addAction(AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, "Unlock"))
    }

    override fun performAccessibilityAction(action: Int, args: Bundle?): Boolean {
        if (action == AccessibilityNodeInfo.ACTION_CLICK) { lift(); return true }
        return super.performAccessibilityAction(action, args)
    }

    /** The picture with the time, date and counts painted on it. */
    private class Face(ctx: Context) : FrameLayout(ctx) {
        private val dp = resources.displayMetrics.density
        private val skin = Prefs.skin()
        private val photo: Bitmap? = listOf(Prefs.lockPhoto, Prefs.backdrop).firstOrNull { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private val big = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = LIGHT; color = Color.WHITE }
        private val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = PLAIN; color = Color.WHITE }
        private val white = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
        private val box = RectF()
        private var counts: List<Pair<AppEntry, Int>> = emptyList()
        var insetTop = 0
        var insetBottom = 0

        init { setWillNotDraw(false) }

        fun load() {
            val allowed = runCatching { Settings.Secure.getInt(context.contentResolver, "lock_screen_show_notifications", 1) == 1 }.getOrDefault(true)
            counts = if (!allowed) emptyList() else AppRepo.apps.distinctBy { if (it.ours) it.key else Live.noteKey(it.pkg, it.serial) }
                .mapNotNull { a -> Live.noteFor(a)?.let { a to it.count } }.sortedByDescending { it.second }.take(5)
            counts.forEach { (a, _) -> IconStore.load(context, a) { invalidate() } }
            invalidate()
        }

        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            if (photo != null) {
                val k = maxOf(w / photo.width, h / photo.height)
                val x = (w - photo.width * k) / 2; val y = (h - photo.height * k) / 2
                box.set(x, y, x + photo.width * k, y + photo.height * k)
                c.drawBitmap(photo, null, box, paint)
            } else mosaic(c, w, h)
            paint.shader = LinearGradient(0f, h * 0.45f, 0f, h, 0, 0xB0000000.toInt(), Shader.TileMode.CLAMP)
            c.drawRect(0f, h * 0.45f, w, h, paint)
            paint.shader = LinearGradient(0f, 0f, 0f, insetTop + 150 * dp, 0x80000000.toInt(), 0, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, insetTop + 150 * dp, paint)
            paint.shader = null

            val x = 24 * dp
            Live.track?.let {
                small.textSize = 17 * dp
                c.drawText(cut(listOf(it.title, it.artist).filter(String::isNotBlank).joinToString("  \u2013  "), small, w - 2 * x), x, insetTop + 60 * dp, small)
            }
            var y = h - insetBottom - 30 * dp
            if (counts.isNotEmpty()) {
                var cx = x; val s = 24 * dp
                small.textSize = 20 * dp
                for ((a, n) in counts) {
                    IconStore.peek(a)?.let { g ->
                        box.set(cx, y - s * 0.85f, cx + s, y + s * 0.15f)
                        paint.colorFilter = if (g.mono) white else null
                        c.drawBitmap(g.bmp, null, box, paint); paint.colorFilter = null
                    }
                    val t = n.toString()
                    c.drawText(t, cx + s + 7 * dp, y, small)
                    cx += s + 7 * dp + small.measureText(t) + 24 * dp
                }
                y -= 48 * dp
            }
            val e = Live.event
            if (Prefs.lockEvent && e != null) {
                small.textSize = 17 * dp
                val time = if (e.allDay) "all day" else Stamp.time(e.begin)
                c.drawText(cut(listOf(time, e.place).filter(String::isNotBlank).joinToString("  "), small, w - 2 * x), x, y, small); y -= 24 * dp
                c.drawText(cut(e.title, small, w - 2 * x), x, y, small); y -= 42 * dp
            }
            val now = Date()
            big.textSize = 34 * dp
            c.drawText(DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), "dMMMM"), now).toString(), x, y, big); y -= 42 * dp
            c.drawText(SimpleDateFormat("EEEE", Locale.getDefault()).format(now), x, y, big); y -= 52 * dp
            big.textSize = 104 * dp
            c.drawText(Stamp.time(System.currentTimeMillis()), x - 5 * dp, y, big)
        }

        private fun cut(s: String, p: TextPaint, w: Float) = TextUtils.ellipsize(s, p, w, TextUtils.TruncateAt.END).toString()

        /** Default picture: an uneven mosaic in shades of the accent colour. */
        private fun mosaic(c: Canvas, w: Float, h: Float) {
            c.drawColor(Color.BLACK)
            val n = 5; val gap = w * 0.012f; val s = (w + gap) / n
            val rnd = java.util.Random(11); val taken = HashSet<Pair<Int, Int>>(); val hsv = FloatArray(3)
            for (r in 0..(h / s).toInt() + 1) for (q in 0 until n) {
                if (q to r in taken) continue
                val two = rnd.nextInt(3) == 0 && q < n - 1 && (q + 1 to r) !in taken
                val span = if (two) 2 else 1
                for (i in 0 until span) for (j in 0 until span) taken += q + i to r + j
                Color.colorToHSV(skin.accent, hsv)
                hsv[2] *= 0.35f + rnd.nextFloat() * 0.6f
                paint.color = Color.HSVToColor(hsv)
                c.drawRect(q * s, r * s, (q + span) * s - gap, (r + span) * s - gap, paint)
            }
            paint.color = Color.WHITE
        }
    }
}
