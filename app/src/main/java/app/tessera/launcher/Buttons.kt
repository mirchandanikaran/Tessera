package app.tessera.launcher

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Insets
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.accessibility.AccessibilityEvent
import android.widget.ImageView
import android.widget.LinearLayout
import kotlin.math.roundToInt

fun Activity.goHome(search: Boolean = false) = startActivity(
    if (search) Intent(this, HomeActivity::class.java).setAction(Intent.ACTION_SEARCH)
    else Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
)

/**
 * Puts back, Start and search under [content], like the keys below a small Lumia's screen, and tucks
 * Android's own bar away. A swipe up from the bottom edge still brings that back for a moment.
 */
@SuppressLint("GestureBackNavigation")
fun Activity.withButtons(content: View, home: () -> Unit = { goHome() }, search: () -> Unit = { goHome(search = true) }): View {
    val nav = WindowInsets.Type.navigationBars()
    if (!Prefs.buttons) { window.insetsController?.show(nav); return content }
    window.insetsController?.apply { systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; hide(nav) }
    val dp = resources.displayMetrics.density
    val high = (52 * dp).roundToInt()
    val bar = LinearLayout(this).apply { setBackgroundColor(Color.BLACK) }
    val own = Prefs.startIcon.takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
    fun key(icon: Int, name: String, hold: (() -> Boolean)? = null, tap: () -> Unit) = bar.addView(ImageView(this).apply {
        if (icon == R.drawable.g_start && own != null) setImageBitmap(own) else { setImageResource(icon); setColorFilter(Color.WHITE) }
        contentDescription = name
        val p = (14 * dp).roundToInt(); setPadding(0, p, 0, p)
        dips()
        setOnClickListener { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); tap() }
        if (hold != null) setOnLongClickListener { hold() }
    }, LinearLayout.LayoutParams(0, high, 1f))
    @Suppress("DEPRECATION")
    key(R.drawable.g_back, "Back", { KeyService.live?.recents() ?: false }) { onBackPressed() }
    key(R.drawable.g_start, "Start", tap = home)
    key(R.drawable.g_search, "Search", tap = search)
    return LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Color.BLACK)
        addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(bar, LinearLayout.LayoutParams(-1, -2))
        setOnApplyWindowInsetsListener { _, i ->
            val low = i.getInsets(nav).bottom // zero while Android's bar is hidden
            val ime = i.getInsets(WindowInsets.Type.ime()).bottom
            // Android draws its own bar beneath the keyboard, so ours steps aside rather than doubling up.
            val typing = low > 0 && i.isVisible(WindowInsets.Type.ime())
            bar.visibility = if (typing) View.GONE else View.VISIBLE
            setPadding(0, 0, 0, low)
            // The page ends above the keys, so only what the keyboard covers beyond them matters to it.
            content.dispatchApplyWindowInsets(
                WindowInsets.Builder(i).setInsets(nav, Insets.NONE)
                    .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, (ime - low - if (typing) 0 else high).coerceAtLeast(0))).build()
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

/** Presses system buttons for two gestures. It listens to nothing and can't read the screen. Full build only. */
class KeyService : AccessibilityService() {
    override fun onServiceConnected() { live = this }
    override fun onDestroy() { live = null; super.onDestroy() }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    fun lock() = performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
    fun recents() = performGlobalAction(GLOBAL_ACTION_RECENTS)
    fun shade() = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)

    companion object { var live: KeyService? = null; private set }
}
