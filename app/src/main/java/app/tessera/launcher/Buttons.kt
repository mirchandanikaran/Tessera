package app.tessera.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Insets
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.LinearLayout
import kotlin.math.roundToInt

/** Back to Start, or straight to the search box in the app list. */
fun Activity.goHome(search: Boolean = false) = startActivity(
    if (search) Intent(this, HomeActivity::class.java).setAction(Intent.ACTION_SEARCH)
    else Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
)

/**
 * Puts the owner's buttons under [content], like the keys below a small Lumia's screen, and tucks Android's own
 * bar away. A swipe up from the bottom edge still brings that back for a moment. While [KeyService] keeps the bar
 * in front of every app, the page only leaves room for it.
 */
@SuppressLint("GestureBackNavigation")
fun Activity.withButtons(content: View, home: () -> Unit = { goHome() }, search: () -> Unit = { goHome(search = true) }): View {
    val nav = WindowInsets.Type.navigationBars()
    if (!Prefs.buttons) { window.insetsController?.show(nav); return content }
    val high = (52 * resources.displayMetrics.density).roundToInt()
    val bar = LinearLayout(this)
    @Suppress("DEPRECATION")
    fun press(k: BarKey) = when (k) {
        BarKey.BACK -> onBackPressed()
        BarKey.START -> home()
        BarKey.SEARCH -> search()
        BarKey.APPS -> startActivity(Intent(this, HomeActivity::class.java).setAction(HomeActivity.APPS))
        else -> KeyService.live?.press(k) ?: Unit
    }
    return object : LinearLayout(this) {
        private val redraw = ::dress
        private fun dress() {
            window.insetsController?.apply {
                if (KeyService.covering) show(nav)
                else { systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; hide(nav) }
            }
            setBackgroundColor(Taskbar.back())
            Taskbar.fill(bar, high, false, ::press) { it == BarKey.BACK && KeyService.live?.recents() == true }
            requestApplyInsets()
        }
        override fun onAttachedToWindow() { super.onAttachedToWindow(); Taskbar.listeners += redraw; dress() }
        override fun onDetachedFromWindow() { Taskbar.listeners -= redraw; super.onDetachedFromWindow() }
    }.apply {
        orientation = LinearLayout.VERTICAL
        addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(bar, LinearLayout.LayoutParams(-1, -2))
        setOnApplyWindowInsetsListener { _, i ->
            val over = KeyService.covering
            val low = i.getInsets(nav).bottom.let { it + Taskbar.extra(it) } // zero while Android's bar is hidden
            val ime = i.getInsets(WindowInsets.Type.ime()).bottom
            // Android draws its own bar beneath the keyboard, so ours steps aside rather than doubling up.
            val typing = low > 0 && i.isVisible(WindowInsets.Type.ime())
            bar.visibility = if (over || typing) View.GONE else View.VISIBLE
            setPadding(0, 0, 0, low)
            // The page ends above the keys, so only what the keyboard covers beyond them matters to it.
            content.dispatchApplyWindowInsets(
                WindowInsets.Builder(i).setInsets(nav, Insets.NONE)
                    .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, (ime - low - if (over || typing) 0 else high).coerceAtLeast(0))).build()
            )
            WindowInsets.CONSUMED
        }
    }
}

/**
 * Fits a chosen picture to the Start button: trims see-through edges, and turns dark-on-clear pictures white so
 * they can be seen on the black bar. Anything with colours of its own is left alone.
 */
fun fitStartIcon(b: Bitmap): Bitmap {
    val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
    var l = b.width; var t = b.height; var r = -1; var low = -1; var light = 0L; var seen = 0L
    for (i in px.indices) if (Color.alpha(px[i]) > 24) {
        val x = i % b.width; val y = i / b.width
        if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > low) low = y
        light += maxOf(Color.red(px[i]), Color.green(px[i]), Color.blue(px[i])); seen++
    }
    if (seen == 0L) return b
    if (seen < px.size * 0.98 && light / seen < 70) { for (i in px.indices) px[i] = px[i] or 0xFFFFFF; }
    val out = Bitmap.createBitmap(px, b.width, b.height, Bitmap.Config.ARGB_8888)
    return Bitmap.createBitmap(out, l, t, r - l + 1, low - t + 1)
}
