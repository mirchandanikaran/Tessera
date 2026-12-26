package app.tessera.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.roundToInt

/** Square plate with an app glyph, used in the list rows. */
class PlateView(ctx: Context, private val skin: Skin) : View(ctx) {
    private var app: AppEntry? = null
    private var glyph: Glyph? = null
    private val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val white = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
    private val r = RectF()

    fun bind(a: AppEntry) {
        app = a
        glyph = IconStore.peek(a)
        if (glyph == null) IconStore.load(context, a) { if (app === a) { glyph = it; invalidate() } }
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val g = glyph
        c.drawColor(if (Prefs.ownColors && g != null && app?.role?.preferGlyph != true) g.color else skin.accent)
        if (g == null) return
        val s = width * if (g.mono) 0.62f else 1f
        r.set((width - s) / 2, (height - s) / 2, (width + s) / 2, (height + s) / 2)
        p.colorFilter = if (g.mono) white else null
        c.drawBitmap(g.bmp, null, r, p)
    }
}

/** Shared press feedback: a small dip, like the tiles. */
@SuppressLint("ClickableViewAccessibility")
fun View.dips() = setOnTouchListener { v, e ->
    when (e.actionMasked) {
        MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(80).start()
        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
    }
    false
}

/** The A to Z list beside Start: letter headings that open the jump grid, search across names, and a web search row when nothing fits. */
@SuppressLint("ViewConstructor")
class AppListView(ctx: Context, private val skin: Skin) : FrameLayout(ctx) {
    private sealed interface Row {
        class Letter(val c: Char) : Row
        class App(val a: AppEntry) : Row
        class Web(val q: String) : Row
    }

    private val dp = resources.displayMetrics.density
    private fun px(v: Int) = (v * dp).roundToInt()

    var onHold: (AppEntry) -> Unit = {}
    private var rows: List<Row> = emptyList()
    private var query = ""
    private var top = 0
    private var bottom = 0

    private val lm = LinearLayoutManager(ctx)
    private val list = RecyclerView(ctx).apply {
        layoutManager = lm
        clipToPadding = false
        itemAnimator = null
        adapter = Rows()
    }
    private val empty = TextView(ctx).apply {
        textSize = 22f; typeface = LIGHT; setTextColor(skin.dim); visibility = GONE; setPadding(px(18), 0, px(18), 0)
    }
    private val field = EditText(ctx).apply {
        hint = "search apps"
        setHintTextColor(skin.dim); setTextColor(skin.fg)
        textSize = 20f; typeface = LIGHT
        background = null
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        setPadding(px(4), 0, px(8), 0)
        tint(skin.accent)
    }
    private val bar = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(skin.panel) }
    private val jump = ScrollView(ctx).apply { setBackgroundColor(if (skin.isDark) 0xF2000000.toInt() else 0xF7F4F3F1.toInt()); visibility = GONE; isFillViewport = true }

    init {
        addView(list, LayoutParams(-1, -1))
        addView(empty, LayoutParams(-1, -2))
        bar.addView(ImageView(ctx).apply { setImageResource(R.drawable.g_search); setColorFilter(skin.fg); setPadding(px(18), px(14), px(10), px(14)) }, LinearLayout.LayoutParams(px(54), px(56)))
        bar.addView(field, LinearLayout.LayoutParams(0, px(56), 1f))
        bar.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.g_letters); setColorFilter(skin.fg); setPadding(px(16), px(16), px(16), px(16))
            contentDescription = "Jump to letter"
            setOnClickListener { openJump() }
        }, LinearLayout.LayoutParams(px(60), px(56)))
        addView(bar, LayoutParams(-1, -2, Gravity.BOTTOM))
        addView(jump, LayoutParams(-1, -1))
        field.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable) { query = s.toString().trim(); rebuild() }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
        })
        field.setOnEditorActionListener { v, _, _ ->
            rows.firstNotNullOfOrNull { (it as? Row.App)?.a }?.let { open(it, v) } ?: query.takeIf { it.isNotEmpty() }?.let(::web)
            true
        }
        rebuild()
    }

    fun setInsets(t: Int, b: Int) {
        top = t; bottom = b
        bar.setPadding(0, 0, 0, b)
        list.setPadding(0, t + px(10), 0, b + px(56) + px(12))
        (empty.layoutParams as LayoutParams).topMargin = t + px(24)
        empty.requestLayout()
        jump.setPadding(0, t, 0, b)
        fitJump()
    }

    fun rebuild() {
        val q = query
        rows = if (q.isEmpty()) buildList {
            var last: Char? = null
            for (a in AppRepo.visible) {
                if (a.section != last) { add(Row.Letter(a.section)); last = a.section }
                add(Row.App(a))
            }
        } else AppRepo.visible.filter { it.label.contains(q, true) }
            .sortedBy { a -> if (a.label.startsWith(q, true)) 0 else if (a.label.split(' ').any { it.startsWith(q, true) }) 1 else 2 }
            .map { Row.App(it) } + Row.Web(q)
        empty.visibility = GONE
        @SuppressLint("NotifyDataSetChanged")
        list.adapter?.notifyDataSetChanged()
        if (q.isNotEmpty()) list.scrollToPosition(0)
    }

    /** Returns true if something was open and got closed. */
    fun back(): Boolean {
        if (jump.visibility == VISIBLE) { closeJump(); return true }
        if (query.isNotEmpty() || field.hasFocus()) { reset(); return true }
        return false
    }

    fun reset() {
        jump.visibility = GONE
        hideKeyboard()
        if (query.isNotEmpty()) field.setText("")
    }

    /** The search button: straight to typing. */
    fun search() {
        reset()
        field.requestFocus()
        wantsKeys = true
        postDelayed(::showKeys, 120)
    }

    private var wantsKeys = false

    /** Android ignores the request until this window is in front, which takes a moment coming from another page. */
    private fun showKeys() {
        if (!wantsKeys || !hasWindowFocus()) return
        wantsKeys = false
        context.getSystemService(InputMethodManager::class.java).showSoftInput(field, 0)
    }

    override fun onWindowFocusChanged(on: Boolean) { super.onWindowFocusChanged(on); if (on) postDelayed(::showKeys, 60) }

    /** Hands the words to the phone's own search app or browser. */
    private fun web(q: String) {
        val ways = listOf(
            android.content.Intent(android.content.Intent.ACTION_WEB_SEARCH).putExtra(android.app.SearchManager.QUERY, q),
            android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://www.google.com/search?q=" + android.net.Uri.encode(q))),
        )
        if (ways.none { runCatching { context.startActivity(it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess })
            android.widget.Toast.makeText(context, "No browser found", android.widget.Toast.LENGTH_SHORT).show()
    }

    fun hideKeyboard() {
        wantsKeys = false
        field.clearFocus()
        context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
    }

    // ---- motion ----

    private var away = false

    private fun open(a: AppEntry, from: View) {
        if (away) return
        hideKeyboard()
        swing(true)
        postDelayed({ if (!AppRepo.launch(a, from)) comeBack() else postDelayed({ if (hasWindowFocus()) comeBack() }, 1600) }, 200)
    }

    fun comeBack() { if (away) swing(false) }

    /** The whole list turns like a page hinged on the left, row by row. */
    private fun swing(out: Boolean) {
        away = out
        for (i in 0 until list.childCount) list.getChildAt(i).apply {
            pivotX = 0f; pivotY = height / 2f; cameraDistance = 6f * this@AppListView.width
            animate().cancel()
            if (!out) { rotationY = 70f; alpha = 0f }
            animate().rotationY(if (out) -80f else 0f).alpha(if (out) 0f else 1f).setStartDelay(i * if (out) 7L else 14L)
                .setDuration(if (out) 170 else 320).setInterpolator(if (out) android.view.animation.AccelerateInterpolator(1.4f) else DecelerateInterpolator(2.2f)).start()
        }
        bar.animate().alpha(if (out) 0f else 1f).setDuration(180).start()
    }

    // ---- jump grid ----

    private fun openJump() {
        reset()
        val have = rows.filterIsInstance<Row.Letter>().map { it.c }.toSet()
        val all = listOf('#') + ('a'..'z') + AppEntry.OTHER
        val cols = 4
        val gap = px(8)
        val w = (width - px(32) - gap * (cols - 1)) / cols
        val grid = GridLayout(context).apply { columnCount = cols; setPadding(px(16), px(16), px(16), px(16)) }
        all.forEachIndexed { i, c ->
            val on = c in have
            grid.addView(TextView(context).apply {
                text = c.toString()
                contentDescription = "Jump to $c"
                textSize = 32f; typeface = LIGHT
                gravity = Gravity.BOTTOM or Gravity.START
                setPadding(px(10), 0, 0, px(6))
                setTextColor(if (on) Color.WHITE else skin.dim)
                setBackgroundColor(if (on) skin.accent else skin.faint)
                alpha = 0f; rotationX = -80f
                animate().alpha(1f).rotationX(0f).setStartDelay((i / cols) * 22L).setDuration(220).setInterpolator(DecelerateInterpolator(2f)).start()
                isEnabled = on
                if (on) setOnClickListener {
                    closeJump()
                    lm.scrollToPositionWithOffset(rows.indexOfFirst { r -> r is Row.Letter && r.c == c }, 0)
                }
            }, GridLayout.LayoutParams().apply {
                width = w; height = w
                setMargins(0, 0, if (i % cols == cols - 1) 0 else gap, gap)
            })
        }
        jump.removeAllViews()
        jump.addView(grid, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        grid.setOnClickListener { closeJump() }
        jump.animate().cancel()
        jump.alpha = 1f
        jump.visibility = VISIBLE
        fitJump()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); post(::fitJump) }

    /** Squares that all fit on screen. Runs again when the keyboard goes away, because that frees up half the height. */
    private fun fitJump() {
        val grid = jump.getChildAt(0) as? GridLayout ?: return
        if (jump.visibility != VISIBLE || height == 0) return
        val gap = px(8)
        val h = minOf((width - px(32) - gap * 3) / 4, (height - top - bottom - px(48) - gap * 6) / 7)
        for (i in 0 until grid.childCount) grid.getChildAt(i).let { v -> if (v.layoutParams.height != h) v.layoutParams = v.layoutParams.apply { height = h } }
    }

    private fun closeJump() {
        jump.animate().alpha(0f).setDuration(140).withEndAction { jump.visibility = GONE }.start()
    }

    // ---- rows ----

    private inner class Holder(v: View) : RecyclerView.ViewHolder(v)

    private inner class Rows : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = rows.size
        override fun getItemViewType(i: Int) = when (rows[i]) { is Row.Letter -> 0; is Row.App -> 1; is Row.Web -> 2 }

        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder {
            val ctx = parent.context
            if (type == 0) {
                val box = TextView(ctx).apply {
                    textSize = 26f; typeface = LIGHT; setTextColor(if (skin.isDark) skin.fg else skin.accent)
                    gravity = Gravity.BOTTOM or Gravity.START
                    setPadding(px(8), 0, 0, px(3))
                    background = GradientDrawable().apply { setStroke(px(2), skin.accent) }
                    dips()
                    setOnClickListener { openJump() }
                }
                return Holder(FrameLayout(ctx).apply {
                    addView(box, LayoutParams(px(50), px(50)).apply { setMargins(px(16), px(10), 0, px(6)) })
                    layoutParams = RecyclerView.LayoutParams(-1, -2)
                })
            }
            if (type == 2) return Holder(TextView(ctx).apply {
                textSize = 21f; typeface = LIGHT; setTextColor(skin.accent); setPadding(px(18), px(14), px(18), px(14)); dips()
                layoutParams = RecyclerView.LayoutParams(-1, -2)
            })
            return Holder(LinearLayout(ctx).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(16), px(5), px(16), px(5))
                addView(PlateView(ctx, skin), LinearLayout.LayoutParams(px(50), px(50)))
                addView(TextView(ctx).apply {
                    textSize = 23f; typeface = LIGHT; setTextColor(skin.fg)
                    isSingleLine = true; ellipsize = TextUtils.TruncateAt.END
                    setPadding(px(14), 0, 0, px(2))
                }, LinearLayout.LayoutParams(0, -2, 1f))
                layoutParams = RecyclerView.LayoutParams(-1, -2)
                pivotX = 0f
                dips()
            })
        }

        override fun onBindViewHolder(h: Holder, i: Int) {
            h.itemView.rotationY = 0f; h.itemView.alpha = 1f
            when (val r = rows[i]) {
                is Row.Letter -> ((h.itemView as ViewGroup).getChildAt(0) as TextView).apply {
                    text = r.c.toString(); contentDescription = "Section ${r.c}, jump to letter"
                }
                is Row.Web -> (h.itemView as TextView).apply { text = "search the web for \u201c${r.q}\u201d"; setOnClickListener { web(r.q) } }
                is Row.App -> (h.itemView as ViewGroup).apply {
                    (getChildAt(0) as PlateView).bind(r.a)
                    (getChildAt(1) as TextView).text = r.a.listed
                    contentDescription = r.a.listed
                    setOnClickListener { open(r.a, getChildAt(0)) }
                    setOnLongClickListener { performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); onHold(r.a); true }
                }
            }
        }
    }
}
