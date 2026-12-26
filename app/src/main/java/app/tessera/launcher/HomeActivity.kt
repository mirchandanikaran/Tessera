package app.tessera.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.BitmapFactory
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.viewpager.widget.PagerAdapter
import androidx.viewpager.widget.ViewPager
import kotlin.math.roundToInt

fun Activity.styleBars(skin: Skin) {
    window.setDecorFitsSystemWindows(false)
    window.decorView.setBackgroundColor(skin.bg)
    val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
    window.insetsController?.setSystemBarsAppearance(if (skin.isDark) 0 else light, light)
}

/** Hides what scrolls up behind the status bar: solid under its icons, then fading into the page. */
fun topFade(bg: Int) = GradientDrawable().apply {
    orientation = GradientDrawable.Orientation.TOP_BOTTOM
    setColors(intArrayOf(bg, bg, bg and 0x00FFFFFF), floatArrayOf(0f, 0.8f, 1f))
}

/** Cursor, handles and selection in the owner's accent colour instead of Android's teal. */
fun android.widget.EditText.tint(accent: Int) {
    textCursorDrawable = textCursorDrawable?.mutate()?.apply { setTint(accent) }
    textSelectHandle?.mutate()?.let { it.setTint(accent); setTextSelectHandle(it) }
    highlightColor = accent and 0x66FFFFFF
}

/** Slides between Start and the app list. [locked] holds it still while tiles are being arranged. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
private class HomePager(ctx: Context) : ViewPager(ctx) {
    var locked = false
    override fun onInterceptTouchEvent(e: MotionEvent) = !locked && super.onInterceptTouchEvent(e)
    override fun onTouchEvent(e: MotionEvent) = !locked && super.onTouchEvent(e)
}

/** The home screen: Start on the left, the app list on the right. Rebuilds itself when [Prefs.revision] has moved on. */
class HomeActivity : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var pager: HomePager
    private lateinit var page: StartPage
    private lateinit var list: AppListView
    private lateinit var skin: Skin
    private var sheet: View? = null
    private var builtFor = -1
    private var left = false
    private var bars = 0 to 0

    private val dp get() = resources.displayMetrics.density
    private fun px(v: Int) = (v * dp).roundToInt()

    private val onApps: () -> Unit = {
        syncTiles()
        list.rebuild()
        Defaults.sync(this)
    }
    private val onPeople: () -> Unit = { page.start.rebind() }
    private val onLive: () -> Unit = { page.start.refreshLive() }
    private val clock = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            page.start.invalidateTiles()
            if (i.action != Intent.ACTION_TIME_TICK || System.currentTimeMillis() / 60000 % 15 == 0L) Live.refresh(c)
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Prefs.init(this)
        AppRepo.init(this)
        if (state == null && !Prefs.setupDone && Prefs.tiles == null) startActivity(Intent(this, SetupActivity::class.java))
        Widgets.sweep()
        build()
        if (state == null) root.post { turnTo(intent) }
        AppRepo.listeners += onApps
        Live.listeners += onLive
        People.listeners += onPeople
    }

    override fun onDestroy() {
        AppRepo.listeners -= onApps
        Live.listeners -= onLive
        People.listeners -= onPeople
        super.onDestroy()
    }

    private fun build() {
        builtFor = Prefs.revision
        skin = Prefs.skin()
        sheet = null
        styleBars(skin)
        page = StartPage(this, skin)
        list = AppListView(this, skin)
        pager = HomePager(this).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            val pages = listOf(page, list)
            adapter = object : PagerAdapter() {
                override fun getCount() = 2
                override fun isViewFromObject(v: View, o: Any) = v === o
                override fun instantiateItem(c: ViewGroup, i: Int): Any = pages[i].also { c.addView(it) }
                override fun destroyItem(c: ViewGroup, i: Int, o: Any) = c.removeView(o as View)
            }
            addOnPageChangeListener(object : ViewPager.SimpleOnPageChangeListener() {
                override fun onPageSelected(i: Int) { if (i == 0) list.reset() else page.start.stopEditing() }
            })
        }
        page.start.onOpenList = { pager.setCurrentItem(1, true) }
        page.start.onEditChanged = { pager.locked = it; if (!it) syncTiles() }
        page.start.onRename = ::renameFolder
        page.start.onHoldEmpty = ::openStartMenu
        page.onPullDown = { openShade() }
        list.onHold = ::openSheet
        page.start.backdrop = Prefs.backdrop.takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
        // Tiles and rows fade out under the status bar instead of colliding with its icons.
        val fade = View(this).apply {
            background = topFade(skin.bg)
        }
        root = FrameLayout(this).apply {
            setBackgroundColor(skin.bg)
            addView(pager, FrameLayout.LayoutParams(-1, -1))
            addView(fade, FrameLayout.LayoutParams(-1, 0))
            setOnApplyWindowInsetsListener { _, i ->
                val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val ime = i.getInsets(WindowInsets.Type.ime())
                bars = b.top to b.bottom
                fade.layoutParams = fade.layoutParams.apply { height = b.top + px(10) }
                page.start.setInsets(b.top, b.bottom)
                list.setInsets(b.top, maxOf(b.bottom, ime.bottom))
                WindowInsets.CONSUMED
            }
        }
        setContentView(withButtons(root, home = ::toStart, search = ::toSearch))
        syncTiles()
    }

    private fun syncTiles() {
        if (page.start.dragActive) return // it runs again when the drag ends
        val cols = Prefs.cols
        var t = Prefs.tiles
        if (t == null) {
            if (!AppRepo.loaded || AppRepo.apps.isEmpty()) return
            t = AppRepo.starterTiles(cols)
            Prefs.tiles = t
        } else if (AppRepo.loaded && AppRepo.apps.isNotEmpty()) {
            val gone = Grid.apps(t).filter { !it.isWidget && !it.key.startsWith(PERSON) && AppRepo[it.key] == null && !stillInstalled(it.key) }
            if (gone.isNotEmpty()) {
                t = gone.fold(t) { acc, g -> Grid.without(acc, g.key, cols) }
                Prefs.tiles = t
            }
        }
        page.start.show(t)
    }

    /** Apps on paused profiles or mid-update vanish briefly; only drop tiles that are really gone. */
    private fun stillInstalled(key: String): Boolean {
        val serial = key.substringAfterLast('#').toLongOrNull() ?: return false
        val mine = getSystemService(android.os.UserManager::class.java).getSerialNumberForUser(android.os.Process.myUserHandle())
        if (serial != mine) return true
        return runCatching { packageManager.getApplicationInfo(key.substringBefore('/'), 0).enabled }.getOrDefault(false) &&
            AppRepo.apps.none { it.pkg == key.substringBefore('/') }
    }

    override fun onStart() {
        super.onStart()
        if (builtFor != Prefs.revision) build()
        registerReceiver(clock, IntentFilter(Intent.ACTION_TIME_TICK).apply {
            addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED); addAction(Intent.ACTION_DATE_CHANGED)
        })
        Widgets.listen(true)
        Live.refresh(this)
        People.load(this)
        page.start.invalidateTiles()
        if (left && pager.currentItem == 0 && page.start.editing == null) page.start.feather(out = false) else page.start.restAll()
        left = false
    }

    override fun onResume() { super.onResume(); page.start.comeBack(); list.comeBack(); page.start.setAlive(true) }
    override fun onPause() { page.start.setAlive(false); super.onPause() }

    override fun onStop() {
        left = true
        unregisterReceiver(clock)
        Widgets.listen(false)
        closeSheet()
        super.onStop()
    }

    /** Home pressed while already home: unwind everything back to the top of Start. */
    override fun onNewIntent(i: Intent?) {
        super.onNewIntent(i)
        if (!turnTo(i)) toStart()
    }

    /** The bar's search and app list buttons arrive here from other apps. */
    private fun turnTo(i: Intent?): Boolean {
        when (i?.action) {
            Intent.ACTION_SEARCH -> toSearch()
            APPS -> { closeSheet(); page.start.stopEditing(); page.start.closeFolder(); list.reset(); pager.setCurrentItem(1, !left) }
            else -> return false
        }
        return true
    }

    private fun toSearch() {
        closeSheet()
        page.start.stopEditing()
        page.start.closeFolder()
        pager.setCurrentItem(1, !left)
        list.search()
    }

    private fun toStart() {
        closeSheet()
        page.start.stopEditing()
        page.start.closeFolder()
        list.reset()
        if (pager.currentItem != 0) pager.setCurrentItem(0, !left) else if (!left) page.smoothScrollTo(0, 0)
    }

    @Deprecated("Deprecated in Java")
    @SuppressLint("GestureBackNavigation")
    override fun onBackPressed() {
        when {
            sheet != null -> closeSheet()
            page.start.editing != null -> page.start.stopEditing()
            pager.currentItem == 0 && page.start.folderOpen -> page.start.closeFolder()
            pager.currentItem == 1 -> if (!list.back()) pager.setCurrentItem(0, true)
        }
    }

    private fun renameFolder(f: Tile) {
        val field = android.widget.EditText(this).apply { setText(f.name); setSelectAllOnFocus(true); isSingleLine = true; tint(skin.accent); backgroundTintList = android.content.res.ColorStateList.valueOf(skin.accent); imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE; inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES }
        val wrap = FrameLayout(this).apply { setPadding(px(20), px(8), px(20), 0); addView(field) }
        val d = PageActivity.dialog(this, skin.isDark).setTitle("Name this folder").setView(wrap)
            .setPositiveButton("Save") { _, _ ->
                val name = field.text.toString().trim().ifEmpty { "folder" }
                val t = Prefs.tiles.orEmpty().map { if (it.key == f.key) it.copy(name = name) else it }
                Prefs.tiles = t
                page.start.show(t)
            }.setNegativeButton("Cancel", null).create()
        d.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        d.show()
        for (b in listOf(android.app.AlertDialog.BUTTON_POSITIVE, android.app.AlertDialog.BUTTON_NEGATIVE)) d.getButton(b)?.setTextColor(if (skin.isDark) skin.fg else skin.accent)
        field.setOnEditorActionListener { _, _, _ -> d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick(); true }
        field.requestFocus()
    }

    // ---- long-press menu for the app list ----

    private fun openStartMenu() = sheet("start") { line ->
        line("add a widget") { startActivity(Intent(this, WidgetsActivity::class.java)) }
        line("pin an app") { pager.setCurrentItem(1, true) }
        line("pin a person") { startActivity(Intent(this, PeopleActivity::class.java)) }
        line("settings") { startActivity(Intent(this, SettingsActivity::class.java)) }
    }

    @SuppressLint("WrongConstant", "PrivateApi")
    private fun openShade() {
        if (Prefs.shade) KeyService.live?.let { it.shade(); return }
        runCatching { Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(getSystemService("statusbar")) }
            .onFailure { KeyService.live?.shade() }
    }

    private fun openSheet(app: AppEntry) = sheet(app.label) { line ->
        val pinned = Grid.holds(Prefs.tiles.orEmpty(), app.key)
        line(if (pinned) "unpin from start" else "pin to start") {
            val now = Prefs.tiles.orEmpty()
            Prefs.tiles = if (pinned) Grid.without(now, app.key, Prefs.cols) else Grid.add(now, app.key, TileSize.MEDIUM, Prefs.cols)
            syncTiles()
            if (!pinned) {
                pager.setCurrentItem(0, true)
                page.postDelayed({ page.fullScroll(View.FOCUS_DOWN) }, 260)
            }
        }
        AppRepo.shortcuts(app).forEach { s -> line(s.shortLabel?.toString().orEmpty().lowercase()) { AppRepo.startShortcut(s) } }
        line("hide from this list") { Prefs.hidden += app.key; builtFor = Prefs.revision; list.rebuild() }
        line("app info") { AppRepo.openInfo(app) }
        if (app.info.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM == 0) line("uninstall") { AppRepo.uninstall(this, app) }
    }

    /** A menu that slides up from the bottom edge. */
    private fun sheet(title: String, fill: ((String, () -> Unit) -> Unit) -> Unit) {
        closeSheet()
        list.hideKeyboard() // otherwise the menu opens underneath it
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(skin.panel)
            setPadding(px(22), px(20), px(22), px(16) + bars.second)
            isClickable = true
        }
        fun row(text: String, size: Float, color: Int) = TextView(this).apply {
            this.text = text; textSize = size; typeface = LIGHT; setTextColor(color); setPadding(0, px(9), 0, px(9))
            panel.addView(this)
        }
        row(title, 17f, skin.accent)
        fill { text, tap -> row(text, 24f, skin.fg).apply { dips(); setOnClickListener { closeSheet(); tap() } } }
        val shade = FrameLayout(this).apply {
            setBackgroundColor(0x99000000.toInt())
            setOnClickListener { closeSheet() }
            addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            alpha = 0f
            animate().alpha(1f).setDuration(140).start()
        }
        panel.translationY = 160 * dp
        panel.animate().translationY(0f).setDuration(240).setInterpolator(DecelerateInterpolator(2.4f)).start()
        root.addView(shade, FrameLayout.LayoutParams(-1, -1))
        sheet = shade
    }

    private fun closeSheet() { sheet?.let { root.removeView(it) }; sheet = null }

    companion object { const val APPS = "app.tessera.launcher.APPS" }
}
