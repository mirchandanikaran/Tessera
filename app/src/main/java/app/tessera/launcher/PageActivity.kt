package app.tessera.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.app.role.RoleManager
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import kotlin.concurrent.thread
import android.provider.MediaStore
import android.os.Build
import android.net.Uri
import android.graphics.ImageDecoder
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.roundToInt

/** Flat rectangular on/off switch. */
@SuppressLint("ViewConstructor")
class Flip(ctx: Context, private val skin: Skin, private val on: Boolean) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension((58 * d).roundToInt(), (26 * d).roundToInt())
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val s = 2 * d
        p.style = Paint.Style.STROKE; p.strokeWidth = s; p.color = if (on) skin.accent else skin.dim
        c.drawRect(s / 2, s / 2, w - s / 2, h - s / 2, p)
        p.style = Paint.Style.FILL
        if (on) c.drawRect(s * 2, s * 2, w - s * 2, h - s * 2, p)
        p.color = skin.fg
        if (on) c.drawRect(w - 12 * d, 0f, w, h, p) else c.drawRect(0f, 0f, 12 * d, h, p)
    }
}

/** Shared shape of Tessera's own pages: big light heading, plain rows, everything left aligned. */
abstract class PageActivity : Activity() {
    protected lateinit var skin: Skin
    protected lateinit var body: LinearLayout
    protected lateinit var scroll: ScrollView
    protected val dp get() = resources.displayMetrics.density
    protected fun px(v: Int) = (v * dp).roundToInt()
    private lateinit var fade: View
    private var entered = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Prefs.init(this)
        AppRepo.init(this)
    }

    protected abstract fun build()

    /** Swaps the content in place and keeps the reader where they were. */
    protected fun render() {
        skin = Prefs.skin()
        styleBars(skin)
        if (!::scroll.isInitialized) {
            scroll = ScrollView(this).apply {
                isVerticalScrollBarEnabled = false; clipToPadding = false; clipChildren = false
            }
            fade = View(this)
            setContentView(withButtons(FrameLayout(this).apply {
                addView(scroll, FrameLayout.LayoutParams(-1, -1))
                addView(fade, FrameLayout.LayoutParams(-1, 0))
                setOnApplyWindowInsetsListener { _, i ->
                    val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                    scroll.setPadding(px(20), b.top + px(14), px(20), b.bottom + px(28))
                    fade.layoutParams = fade.layoutParams.apply { height = b.top + px(10) }
                    WindowInsets.CONSUMED
                }
            }))
        }
        val y = scroll.scrollY
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
        build()
        scroll.setBackgroundColor(skin.bg)
        fade.background = topFade(skin.bg)
        scroll.removeAllViews()
        scroll.addView(body)
        body.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, old -> if (old == 0 && v.height > 0) scroll.scrollTo(0, y) }
        if (!entered) { entered = true; swingIn(body) }
    }

    protected fun text(s: String, size: Float, color: Int, gapTop: Int, face: Typeface = LIGHT) = TextView(this).apply {
        text = s; textSize = size; typeface = face; setTextColor(color); includeFontPadding = size < 40f
        body.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(gapTop) })
    }

    protected fun heading(over: String, title: String) {
        text(over, 14f, skin.fg, 0, PLAIN)
        text(title, 54f, skin.fg, 0).apply { isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END }
    }

    protected fun section(s: String) = text(s, 28f, skin.accent, 30)

    protected fun labels(title: String, sub: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(TextView(context).apply { text = title; textSize = 21f; typeface = LIGHT; setTextColor(skin.fg) })
        if (sub.isNotBlank()) addView(TextView(context).apply { text = sub; textSize = 14f; typeface = PLAIN; setTextColor(skin.dim) })
    }

    protected fun toggle(title: String, sub: String, on: Boolean, tap: () -> Unit) {
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, px(9), 0, px(9))
            addView(labels(title, sub), LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(14) })
            addView(Flip(context, skin, on))
            contentDescription = "$title, ${if (on) "on" else "off"}. $sub"
            dips(); setOnClickListener { tap() }
        }
        body.addView(row, LinearLayout.LayoutParams(-1, -2))
    }

    protected fun action(title: String, sub: String, tap: () -> Unit) {
        body.addView(labels(title, sub).apply { setPadding(0, px(9), 0, px(9)); dips(); setOnClickListener { tap() } }, LinearLayout.LayoutParams(-1, -2))
    }

    /** A row in a list the owner can put in order: up, down and take away. */
    protected fun ordered(title: String, sub: String, i: Int, last: Int, goes: Boolean, move: (Int) -> Unit, remove: () -> Unit) = body.addView(LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, px(5), 0, px(5))
        addView(labels(title, sub), LinearLayout.LayoutParams(0, -2, 1f))
        fun tool(icon: Int, name: String, on: Boolean, tap: () -> Unit) = addView(android.widget.ImageView(context).apply {
            setImageResource(icon); setColorFilter(skin.fg); alpha = if (on) 1f else 0.25f; contentDescription = name
            setPadding(px(12), px(12), px(12), px(12)); isEnabled = on
            if (on) { dips(); setOnClickListener { tap() } }
        }, LinearLayout.LayoutParams(px(46), px(46)))
        tool(R.drawable.g_up, "Move $title earlier", i > 0) { move(-1) }
        tool(R.drawable.g_down, "Move $title later", i < last) { move(1) }
        tool(R.drawable.g_close, "Remove $title", goes) { remove() }
    }, LinearLayout.LayoutParams(-1, -2))

    protected fun button(s: String, gapTop: Int = 20, tap: () -> Unit) {
        body.addView(TextView(this).apply {
            text = s; textSize = 21f; typeface = LIGHT; setTextColor(Color.WHITE); setBackgroundColor(skin.accent)
            setPadding(px(16), px(14), px(16), px(16)); dips(); setOnClickListener { tap() }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(gapTop) })
    }

    protected fun say(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    protected fun swatches() {
        val cols = 5; val gap = px(8)
        val w = (resources.displayMetrics.widthPixels - px(40) - gap * (cols - 1)) / cols
        val grid = GridLayout(this).apply { columnCount = cols }
        ACCENTS.forEachIndexed { i, a ->
            grid.addView(View(this).apply {
                background = GradientDrawable().apply { setColor(a.color); if (i == Prefs.accent) setStroke(px(4), skin.fg) }
                contentDescription = a.name
                dips(); setOnClickListener { Prefs.accent = i; render() }
            }, GridLayout.LayoutParams().apply { width = w; height = px(52); setMargins(0, 0, if (i % cols == cols - 1) 0 else gap, gap) })
        }
        body.addView(grid, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
    }

    protected fun permitted(title: String, on: String, off: String, want: Boolean, granted: Boolean, perms: Array<String>, code: Int, set: (Boolean) -> Unit) {
        val active = want && granted
        toggle(title, if (active) on else if (granted) "off" else off, active) {
            set(!active)
            if (!active && !granted) requestPermissions(perms, code) else render()
        }
    }

    // ---- pictures ----

    @Suppress("DEPRECATION")
    protected fun pickPhoto(code: Int) {
        val i = if (Build.VERSION.SDK_INT >= 33) Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*")
        else Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        runCatching { startActivityForResult(i, code) }.onFailure { say("No photo picker found") }
    }

    protected fun saveStartIcon(uri: Uri) = thread {
        val ok = runCatching {
            val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val k = maxOf(info.size.width, info.size.height) / 320f
                if (k > 1f) d.setTargetSize((info.size.width / k).toInt().coerceAtLeast(1), (info.size.height / k).toInt().coerceAtLeast(1))
            }.copy(Bitmap.Config.ARGB_8888, false)
            Prefs.startIcon.outputStream().use { fitStartIcon(bmp).compress(Bitmap.CompressFormat.PNG, 100, it) }
        }.isSuccess
        runOnUiThread {
            if (!ok) say("Couldn't read that picture")
            Prefs.touch()
            if (ok && !isDestroyed) render()
        }
    }

    // ---- becoming the home app ----

    private var askedAt = 0L
    protected var homeRefused = false
    protected fun isHome() = getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)

    protected fun homeButton() {
        button("set as home screen") { askForHome() }
        text(if (homeRefused) "Your phone's own launcher is still in charge. Tap the button again and choose Tessera in the list."
            else "In the box that opens, tap Tessera first, then \u201cSet as default\u201d.", 15f, skin.dim, 10, PLAIN)
        action("it didn't work", "choose Tessera in your phone's settings instead. If it's already chosen, pick the other launcher first, then Tessera") { homeSettings() }
    }

    @Suppress("DEPRECATION")
    private fun askForHome() {
        askedAt = SystemClock.elapsedRealtime()
        Prefs.setupDone = true // Android opens Start before it reports back here, and Start mustn't begin setup again
        runCatching { startActivityForResult(getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_HOME), HOME) }.onFailure { homeSettings() }
    }

    private fun homeSettings() {
        Prefs.setupDone = true
        say("Choose Tessera as your home app here")
        runCatching { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }.onFailure { runCatching { startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) } }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code, result, data)
        if (code != HOME) return
        homeRefused = !isHome()
        // Android stops showing the box after it has been dismissed a few times; it then answers "no" instantly.
        if (!homeRefused) goHome() else if (SystemClock.elapsedRealtime() - askedAt < 900) homeSettings()
    }

    companion object {
        private const val HOME = 10

        /** Rows swing in from the left edge one after another, the way the tiles do. */
        fun swingIn(group: ViewGroup) = group.post {
            val far = group.resources.displayMetrics.widthPixels * 6f
            for (i in 0 until minOf(group.childCount, 16)) group.getChildAt(i).apply {
                cameraDistance = far; pivotX = -left.toFloat(); pivotY = height / 2f
                rotationY = 65f; alpha = 0f
                animate().rotationY(0f).alpha(1f).setStartDelay(i * 22L).setDuration(330).setInterpolator(DecelerateInterpolator(2.2f))
                    .withEndAction { resetPivot() }.start()
            }
        }

        fun dialog(c: Context, dark: Boolean) =
            AlertDialog.Builder(c, if (dark) android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert)
    }
}
