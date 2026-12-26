package app.tessera.launcher

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/** Real Android widgets, each living in a tile. */
object Widgets {
    private lateinit var app: Context
    private val host by lazy { AppWidgetHost(app, 520) }
    private val manager get() = AppWidgetManager.getInstance(app)

    fun init(c: Context) { app = c.applicationContext }
    private fun id(key: String) = key.removePrefix(WIDGET).toIntOrNull() ?: AppWidgetManager.INVALID_APPWIDGET_ID

    fun listen(on: Boolean) = Trouble.guard("widgets", Unit) { if (on) host.startListening() else host.stopListening() }

    fun view(c: Context, key: String): View? = Trouble.guard("widget", null) {
        val info = manager.getAppWidgetInfo(id(key)) ?: return@guard null
        Sized(c).let { frame ->
            val v = host.createView(app, id(key), info)
            v.setPadding(0, 0, 0, 0)
            frame.addView(v, FrameLayout.LayoutParams(-1, -1)); frame.inner = v
            frame
        }
    }

    /** Tells the widget how big it really is, so it can pick the right layout. */
    private class Sized(c: Context) : FrameLayout(c) {
        var inner: AppWidgetHostView? = null
        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            super.onSizeChanged(w, h, ow, oh)
            val d = resources.displayMetrics.density
            @Suppress("DEPRECATION")
            runCatching { inner?.updateAppWidgetSize(Bundle(), (w / d).roundToInt(), (h / d).roundToInt(), (w / d).roundToInt(), (h / d).roundToInt()) }
        }
    }

    fun all(): List<AppWidgetProviderInfo> = Trouble.guard("widget list", emptyList()) { manager.installedProviders }
    fun claim() = host.allocateAppWidgetId()
    fun info(id: Int): AppWidgetProviderInfo? = manager.getAppWidgetInfo(id)
    fun bind(id: Int, p: AppWidgetProviderInfo) = manager.bindAppWidgetIdIfAllowed(id, p.profile, p.provider, null)
    fun configure(a: Activity, id: Int, code: Int) = host.startAppWidgetConfigureActivityForResult(a, id, 0, code, null)
    fun drop(key: String) = drop(id(key))
    fun drop(id: Int) { runCatching { host.deleteAppWidgetId(id) } }

    /** Forgets widgets that are no longer on Start, such as ones abandoned halfway through adding. */
    fun sweep() = Trouble.guard("widget tidy", Unit) {
        val used = Prefs.tiles.orEmpty().filter { it.isWidget }.map { id(it.key) }.toSet()
        host.appWidgetIds.filter { it !in used }.forEach { host.deleteAppWidgetId(it) }
    }

    fun sizeFor(p: AppWidgetProviderInfo, density: Float): TileSize {
        val w = p.minWidth / density; val h = p.minHeight / density
        return when { h > 210 -> TileSize.LARGE; w > 210 -> TileSize.WIDE; else -> TileSize.MEDIUM }
    }
}

/** Every widget on the phone, grouped by the app it belongs to. */
class WidgetsActivity : PageActivity() {
    private var pending = AppWidgetManager.INVALID_APPWIDGET_ID
    private var chosen: AppWidgetProviderInfo? = null
    private var open: String? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        pending = state?.getInt("pending") ?: pending
        render()
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putInt("pending", pending) }

    override fun build() {
        heading("TESSERA", "widgets")
        val groups = Widgets.all().groupBy { it.provider.packageName }.map { (pkg, l) ->
            Triple(pkg, runCatching { packageManager.getApplicationInfo(pkg, 0).loadLabel(packageManager).toString() }.getOrDefault(pkg), l)
        }.sortedBy { it.second.lowercase() }
        if (groups.isEmpty()) text("None of your apps offer widgets.", 20f, skin.dim, 16)
        for ((pkg, name, list) in groups) {
            action(name, if (list.size == 1) "1 widget" else "${list.size} widgets") { open = if (open == pkg) null else pkg; render() }
            if (open == pkg) list.forEach(::offer)
        }
    }

    private fun offer(p: AppWidgetProviderInfo) {
        val size = when (Widgets.sizeFor(p, dp)) { TileSize.LARGE -> "large tile"; TileSize.WIDE -> "wide tile"; else -> "medium tile" }
        val row = LinearLayout(this).apply { gravity = android.view.Gravity.CENTER_VERTICAL; setPadding(px(14), px(8), 0, px(8)); dips(); setOnClickListener { add(p) } }
        row.addView(ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageDrawable(runCatching { p.loadPreviewImage(this@WidgetsActivity, 0) ?: p.loadIcon(this@WidgetsActivity, 0) }.getOrNull())
        }, LinearLayout.LayoutParams(px(96), px(72)).apply { marginEnd = px(14) })
        row.addView(labels(p.loadLabel(packageManager), size), LinearLayout.LayoutParams(0, -2, 1f))
        body.addView(row, LinearLayout.LayoutParams(-1, -2))
    }

    @Suppress("DEPRECATION")
    private fun add(p: AppWidgetProviderInfo) {
        chosen = p
        pending = Widgets.claim()
        if (Widgets.bind(pending, p)) { configure(); return }
        // Android asks the owner once whether Tessera may show widgets.
        startActivityForResult(Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pending)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, p.provider)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, p.profile), 1)
    }

    private fun configure() {
        val info = Widgets.info(pending) ?: return give("Couldn't add that widget")
        val optional = info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0
        if (info.configure == null || optional) { place(info); return }
        runCatching { Widgets.configure(this, pending, 2) }.onFailure { give("Couldn't open that widget's setup") }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code, result, data)
        if (code != 1 && code != 2) return
        if (result != RESULT_OK) { give(null); return }
        if (code == 1) configure() else Widgets.info(pending)?.let(::place) ?: give("Couldn't add that widget")
    }

    private fun give(why: String?) { Widgets.drop(pending); pending = AppWidgetManager.INVALID_APPWIDGET_ID; if (why != null) say(why) }

    private fun place(p: AppWidgetProviderInfo) {
        Prefs.tiles = Grid.add(Prefs.tiles.orEmpty(), WIDGET + pending, Widgets.sizeFor(p, dp), Prefs.cols, p.loadLabel(packageManager))
        Prefs.touch()
        pending = AppWidgetManager.INVALID_APPWIDGET_ID
        say("${p.loadLabel(packageManager)} is on Start")
        finish()
    }
}
