package app.tessera.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.viewpager.widget.PagerAdapter
import androidx.viewpager.widget.ViewPager
import kotlin.math.abs
import kotlin.math.roundToInt

/** Swipeable pages under a row of large headings that slides along with them. */
abstract class PivotActivity : Activity() {
    protected lateinit var skin: Skin
    protected lateinit var pager: ViewPager
    protected val dp get() = resources.displayMetrics.density
    protected fun px(v: Int) = (v * dp).roundToInt()
    protected var bottomInset = 0
    private val heads = ArrayList<TextView>()

    abstract val over: String
    abstract fun pages(): List<Pair<String, View>>
    open fun onInsets(bottom: Int) = Unit
    /** A strip of buttons under the pages, for those that have one. */
    open fun bar(): AppBar? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Prefs.init(this); AppRepo.init(this)
        skin = Prefs.skin()
        styleBars(skin)
    }

    protected fun rebuild() {
        val at = if (::pager.isInitialized) pager.currentItem else 0
        val list = pages()
        heads.clear()
        val strip = LinearLayout(this).apply { clipChildren = false }
        list.forEachIndexed { i, (name, _) ->
            strip.addView(TextView(this).apply {
                text = name; textSize = 46f; typeface = LIGHT; setTextColor(skin.fg); includeFontPadding = false; isSingleLine = true
                setPadding(0, 0, px(24), 0)
                setOnClickListener { pager.setCurrentItem(i, true) }
                heads += this
            }, LinearLayout.LayoutParams(-2, -2))
        }
        pager = ViewPager(this).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            offscreenPageLimit = 3
            adapter = object : PagerAdapter() {
                override fun getCount() = list.size
                override fun isViewFromObject(v: View, o: Any) = v === o
                override fun instantiateItem(c: ViewGroup, i: Int): Any = list[i].second.also { c.addView(it) }
                override fun destroyItem(c: ViewGroup, i: Int, o: Any) = c.removeView(o as View)
            }
            addOnPageChangeListener(object : ViewPager.SimpleOnPageChangeListener() {
                override fun onPageScrolled(p: Int, off: Float, x: Int) {
                    val a = heads[p].left; val b = heads.getOrNull(p + 1)?.left ?: a
                    strip.translationX = -(a + (b - a) * off)
                    heads.forEachIndexed { i, h -> h.alpha = 1f - 0.68f * minOf(1f, abs(i - p - off)) }
                }
            })
            currentItem = at
        }
        val tools = bar()
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(skin.bg)
            addView(TextView(context).apply { text = over; textSize = 14f; typeface = PLAIN; setTextColor(skin.fg); setPadding(px(20), px(14), 0, px(2)) })
            // Wide enough for every heading, so later ones aren't squeezed.
            addView(android.widget.HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false; setPadding(px(18), 0, 0, 0); clipToPadding = false
                setOnTouchListener { _, _ -> false }
                addView(strip)
            }, LinearLayout.LayoutParams(-1, px(66)))
            addView(pager, LinearLayout.LayoutParams(-1, 0, 1f))
            if (tools != null) addView(tools, LinearLayout.LayoutParams(-1, -2))
            setOnApplyWindowInsetsListener { v, i ->
                val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(0, b.top, 0, 0)
                val low = if (tools == null) b.bottom else 0.also { tools.setPadding(0, 0, 0, b.bottom) }
                bottomInset = low; onInsets(low)
                WindowInsets.CONSUMED
            }
        }
        setContentView(withButtons(col))
        col.post { heads.forEachIndexed { i, h -> h.alpha = if (i == pager.currentItem) 1f else 0.32f }; strip.translationX = -(heads.getOrNull(pager.currentItem)?.left ?: 0).toFloat() }
    }

    /** A line of advice above a page that already works. */
    protected fun under(advice: String, page: View, tap: () -> Unit): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(TextView(context).apply { text = advice; textSize = 16f; typeface = PLAIN; setTextColor(skin.accent); setPadding(px(20), px(10), px(20), px(10)); dips(); setOnClickListener { tap() } })
        denied()?.let { addView(it.apply { setPadding(px(20), 0, px(20), px(10)) }) }
        addView(page, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    /** Android blocks apps from outside a store until the owner allows them by hand; this says how. */
    protected fun denied(): View? = if (!Defaults.refused) null else TextView(this).apply {
        text = Defaults.HOW; textSize = 16f; typeface = PLAIN; setTextColor(skin.fg); setPadding(0, px(6), 0, px(10)); dips(); setOnClickListener { Defaults.info(this@PivotActivity) }
    }

    /** Message with a button, for pages that still need a permission or have nothing in them. */
    protected fun notice(message: String, button: String? = null, tap: () -> Unit = {}) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(px(20), px(14), px(20), 0)
        addView(TextView(context).apply { text = message; textSize = 20f; typeface = LIGHT; setTextColor(skin.dim) })
        if (button != null) addView(TextView(context).apply {
            text = button; textSize = 21f; typeface = LIGHT; setTextColor(Color.WHITE); setBackgroundColor(skin.accent)
            setPadding(px(16), px(14), px(16), px(16)); dips(); setOnClickListener { tap() }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(20) })
    }
}

/** Someone's photo, or their initials on their own colour. */
@SuppressLint("ViewConstructor")
class FaceView(ctx: Context, private val square: Boolean = false, private val showName: Boolean = false) : View(ctx) {
    private var person: Person? = null
    fun bind(p: Person) { person = p; if (People.face(p) == null) People.loadFace(context, p) { if (person === p) invalidate() }; invalidate() }
    override fun onMeasure(w: Int, h: Int) = if (square) super.onMeasure(w, w) else super.onMeasure(w, h)
    override fun onDraw(c: Canvas) { person?.let { FacePainter.draw(c, it, 0f, 0f, width.toFloat(), height.toFloat(), showName, resources.displayMetrics.density) } }
}

/** Draws a contact's photo or initials; shared by the People tile, lists and pinned contacts. */
object FacePainter {
    private val fill = Paint()
    private val img = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val type = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val src = Rect()
    private val dst = RectF()

    fun draw(c: Canvas, p: Person, x: Float, y: Float, w: Float, h: Float, name: Boolean, dp: Float, initials: Boolean = true) {
        val b = People.face(p)
        if (b != null) {
            val k = minOf(b.width / w, b.height / h); val sw = (w * k).toInt(); val sh = (h * k).toInt()
            src.set((b.width - sw) / 2, (b.height - sh) / 3, (b.width - sw) / 2 + sw, (b.height - sh) / 3 + sh)
            dst.set(x, y, x + w, y + h)
            c.drawBitmap(b, src, dst, img)
            if (name) { fill.color = 0x50000000; c.drawRect(x, y + h - 30 * dp, x + w, y + h, fill) }
        } else {
            fill.color = p.color
            c.drawRect(x, y, x + w, y + h, fill)
            type.typeface = LIGHT; type.textSize = minOf(w, h) * 0.42f; type.textAlign = Paint.Align.CENTER
            if (initials) c.drawText(p.initials, x + w / 2, y + h * if (name) 0.56f else 0.65f, type)
        }
        if (name) {
            type.typeface = PLAIN; type.textSize = 13 * dp; type.textAlign = Paint.Align.LEFT
            c.drawText(android.text.TextUtils.ellipsize(p.name, type, w - 14 * dp, android.text.TextUtils.TruncateAt.END).toString(), x + 7 * dp, y + h - 9 * dp, type)
        }
    }
}
