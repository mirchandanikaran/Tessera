package app.tessera.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.roundToInt

/** One line of a menu: its words and what it does. */
typealias Choice = Pair<String, () -> Unit>

/** A ringed button on an [AppBar]. */
class BarButton(val icon: Int, val name: String, val tap: () -> Unit)

/** The strip along the bottom of a page: ringed icons, and three dots that lift it to show their names and a menu. */
@SuppressLint("ViewConstructor")
class AppBar(ctx: Context, private val skin: Skin) : LinearLayout(ctx) {
    private val dp = resources.displayMetrics.density
    private fun px(v: Int) = (v * dp).roundToInt()
    private val row = LinearLayout(ctx).apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(px(48), 0, 0, 0) }
    private val items = LinearLayout(ctx).apply { orientation = VERTICAL; visibility = GONE; setPadding(px(20), px(4), px(20), px(14)) }
    private val names = ArrayList<TextView>()
    private val rings = HashMap<String, View>()
    private val dots = ImageView(ctx).apply {
        setImageResource(R.drawable.g_more); setColorFilter(skin.fg); setPadding(px(12), px(4), px(12), px(28)); contentDescription = "More"
        setOnClickListener { if (open) close() else lift() }
    }
    private var open = false

    init {
        orientation = VERTICAL
        setBackgroundColor(if (skin.isDark) skin.panel else skin.faint)
        isClickable = true
        addView(LinearLayout(ctx).apply {
            addView(row, LayoutParams(0, -2, 1f)); addView(dots, LayoutParams(px(48), px(56)))
        }, LayoutParams(-1, -2))
        addView(items, LayoutParams(-1, -2))
    }

    fun set(buttons: List<BarButton>, menu: List<Choice> = emptyList()) {
        row.removeAllViews(); items.removeAllViews(); names.clear(); rings.clear(); close()
        for (b in buttons) row.addView(LinearLayout(context).apply {
            orientation = VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, px(8), 0, px(8)); contentDescription = b.name
            addView(ImageView(context).apply {
                setImageResource(b.icon); setColorFilter(skin.fg); setPadding(px(10), px(10), px(10), px(10))
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setStroke(px(2), skin.fg) }
            }, LayoutParams(px(40), px(40)))
            addView(TextView(context).apply { text = b.name; textSize = 12f; typeface = PLAIN; setTextColor(skin.fg); isSingleLine = true; visibility = GONE; setPadding(0, px(3), 0, 0); names += this }, LayoutParams(-2, -2))
            dips(); setOnClickListener { close(); b.tap() }
            rings[b.name] = this
        }, LayoutParams(px(76), -2))
        for ((name, tap) in menu) items.addView(TextView(context).apply {
            text = name; textSize = 22f; typeface = LIGHT; setTextColor(skin.fg); setPadding(0, px(9), 0, px(9)); dips(); setOnClickListener { close(); tap() }
        })
    }

    fun enable(name: String, on: Boolean) { rings[name]?.apply { isEnabled = on; alpha = if (on) 1f else 0.35f } }

    private fun lift() { open = true; names.forEach { it.visibility = VISIBLE }; items.visibility = if (items.childCount > 0) VISIBLE else GONE; dots.contentDescription = "Less" }
    fun close(): Boolean {
        if (!open) return false
        open = false; names.forEach { it.visibility = GONE }; items.visibility = GONE; dots.contentDescription = "More"
        return true
    }
}

/** A list of choices that slides up from the bottom edge. */
fun Activity.choose(skin: Skin, title: String, choices: List<Choice>): Dialog {
    val dp = resources.displayMetrics.density
    fun px(v: Int) = (v * dp).roundToInt()
    val d = Dialog(this, android.R.style.Theme_Material_Dialog_NoActionBar)
    d.requestWindowFeature(Window.FEATURE_NO_TITLE)
    val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(22), px(18), px(22), px(22)) }
    fun row(s: String, size: Float, color: Int) = TextView(this).apply {
        text = s; textSize = size; typeface = LIGHT; setTextColor(color); setPadding(0, px(9), 0, px(9)); panel.addView(this, LinearLayout.LayoutParams(-1, -2))
    }
    row(title, 17f, skin.accent)
    for ((name, tap) in choices) row(name, 24f, skin.fg).apply { dips(); setOnClickListener { d.dismiss(); tap() } }
    d.setContentView(ScrollView(this).apply { setBackgroundColor(skin.panel); isVerticalScrollBarEnabled = false; addView(panel) })
    d.window?.apply {
        setBackgroundDrawable(ColorDrawable(skin.panel)); setGravity(Gravity.BOTTOM); setLayout(-1, -2)
        setWindowAnimations(android.R.style.Animation_InputMethod)
    }
    d.show()
    return d
}

/** Asks before anything that can't be undone. */
fun Activity.confirm(skin: Skin, question: String, yes: String, act: () -> Unit) {
    val d = PageActivity.dialog(this, skin.isDark).setMessage(question).setPositiveButton(yes) { _, _ -> act() }.setNegativeButton("Cancel", null).show()
    for (b in listOf(android.app.AlertDialog.BUTTON_POSITIVE, android.app.AlertDialog.BUTTON_NEGATIVE)) d.getButton(b)?.setTextColor(if (skin.isDark) skin.fg else skin.accent)
}

/** A list whose rows all look alike. */
class Rows<T>(private val make: () -> View, private val bind: (View, T) -> Unit) : RecyclerView.Adapter<Rows.Holder>() {
    class Holder(v: View) : RecyclerView.ViewHolder(v)
    var items: List<T> = emptyList()
        @SuppressLint("NotifyDataSetChanged") set(v) { field = v; notifyDataSetChanged() }
    override fun getItemCount() = items.size
    override fun onCreateViewHolder(p: ViewGroup, type: Int) = Holder(make().apply { if (layoutParams == null) layoutParams = RecyclerView.LayoutParams(-1, -2) })
    override fun onBindViewHolder(h: Holder, i: Int) = bind(h.itemView, items[i])
}

/** Two lines of text with a time at the right and, if asked for, a square button at the left. */
@SuppressLint("ViewConstructor")
class LineRow(ctx: Context, private val skin: Skin, icon: Int? = null) : LinearLayout(ctx) {
    private val dp = resources.displayMetrics.density
    private fun px(v: Int) = (v * dp).roundToInt()
    private fun label(size: Float, face: android.graphics.Typeface) = TextView(context).apply { textSize = size; typeface = face; isSingleLine = true; ellipsize = TextUtils.TruncateAt.END; includeFontPadding = false }
    val square = icon?.let { i -> ImageView(ctx).apply { setImageResource(i); setColorFilter(Color.WHITE); setBackgroundColor(skin.accent); setPadding(px(13), px(13), px(13), px(13)); dips() } }
    private val title = label(25f, LIGHT)
    private val sub = label(14.5f, PLAIN)
    private val time = label(13f, PLAIN)

    init {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(px(20), px(9), px(20), px(9)); dips()
        square?.let { addView(it, LayoutParams(px(50), px(50)).apply { marginEnd = px(14) }) }
        addView(LinearLayout(ctx).apply {
            orientation = VERTICAL
            addView(title, LayoutParams(-1, -2))
            addView(LinearLayout(ctx).apply {
                addView(sub, LayoutParams(0, -2, 1f)); addView(time, LayoutParams(-2, -2).apply { marginStart = px(12) })
            }, LayoutParams(-1, -2).apply { topMargin = px(4) })
        }, LayoutParams(0, -2, 1f))
    }

    fun set(name: String, below: String, at: String, strong: Boolean) {
        title.text = name; sub.text = below; time.text = at
        title.setTextColor(skin.fg); sub.setTextColor(if (strong) skin.accent else skin.dim); time.setTextColor(if (strong) skin.accent else skin.dim)
        contentDescription = listOf(name, below, at).filter { it.isNotBlank() }.joinToString(", ")
    }
}

/** A page made of one column that fills the screen, with its own strip at the bottom. */
abstract class ColumnActivity : Activity() {
    protected lateinit var skin: Skin
    protected val dp get() = resources.displayMetrics.density
    protected fun px(v: Int) = (v * dp).roundToInt()
    protected lateinit var column: LinearLayout
    protected var bar: AppBar? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Prefs.init(this); AppRepo.init(this)
        skin = Prefs.skin()
        styleBars(skin)
    }

    protected fun lay(fill: LinearLayout.() -> Unit) {
        column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(skin.bg)
            fill()
            bar?.let { addView(it, LinearLayout.LayoutParams(-1, -2)) }
            setOnApplyWindowInsetsListener { v, i ->
                val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val keys = i.getInsets(WindowInsets.Type.ime()).bottom
                v.setPadding(0, b.top, 0, if (bar == null) maxOf(b.bottom, keys) else keys)
                bar?.setPadding(0, 0, 0, if (keys > 0) 0 else b.bottom)
                WindowInsets.CONSUMED
            }
        }
        setContentView(withButtons(column))
    }

    protected fun words(s: String, size: Float, color: Int, face: android.graphics.Typeface = LIGHT) = TextView(this).apply {
        text = s; textSize = size; typeface = face; setTextColor(color); isSingleLine = true; ellipsize = TextUtils.TruncateAt.END; includeFontPadding = false
    }

    @Deprecated("Deprecated in Java")
    @SuppressLint("GestureBackNavigation")
    override fun onBackPressed() { if (bar?.close() != true) @Suppress("DEPRECATION") super.onBackPressed() }
}

/** How times and dates are written everywhere in Tessera. */
object Stamp {
    /** Always 24-hour, whatever the phone is set to. The owner asked for that. */
    fun time(t: Long): String = f("HH:mm", t)
    private fun f(p: String, t: Long) = java.text.SimpleDateFormat(p, java.util.Locale.getDefault()).format(java.util.Date(t))
    private fun day(t: Long) = java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault()).toLocalDate()

    /** The time today, the weekday this week, the date before that. */
    fun short(c: Context, t: Long): String {
        val today = java.time.LocalDate.now(); val d = day(t)
        return when { d == today -> time(t); d > today.minusDays(7) && d < today -> f("EEE", t); d.year == today.year -> f("d MMM", t); else -> f("d MMM yyyy", t) }
    }
    fun full(c: Context, t: Long): String {
        val today = java.time.LocalDate.now(); val d = day(t)
        return when { d == today -> ""; d > today.minusDays(7) && d < today -> f("EEE ", t); d.year == today.year -> f("d MMM ", t); else -> f("d MMM yyyy ", t) } + time(t)
    }
}
