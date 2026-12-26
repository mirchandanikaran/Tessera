package app.tessera.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.abs

/** [mono] glyphs are drawn as a flat silhouette; the rest keep their colours. [color] is the app's own hue. */
class Glyph(val bmp: Bitmap, val mono: Boolean, val color: Int)

/** Turns app icons into tile glyphs off the main thread and keeps them in memory until the app changes. */
object IconStore {
    private const val S = 192
    private val cache = ConcurrentHashMap<String, Glyph>()
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())

    fun peek(app: AppEntry) = cache[app.key]

    fun forget(pkg: String) { cache.keys.removeAll { it.startsWith("$pkg/") } }

    fun load(ctx: Context, app: AppEntry, done: (Glyph) -> Unit) {
        cache[app.key]?.let { done(it); return }
        pool.execute {
            val g = runCatching { build(ctx.applicationContext, app) }.getOrNull() ?: return@execute
            cache[app.key] = g
            main.post { done(g) }
        }
    }

    private fun build(ctx: Context, app: AppEntry): Glyph {
        val icon = app.info.getIcon(0) ?: ctx.packageManager.defaultActivityIcon
        val whole = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
        if (icon is AdaptiveIconDrawable) {
            // Full-bleed square crop instead of the phone's icon mask.
            icon.background?.let { layer(it, whole) }
            icon.foreground?.let { layer(it, whole) }
        } else {
            icon.setBounds(0, 0, S, S)
            icon.draw(Canvas(whole))
        }
        val color = legible(dominant(whole))
        val drawn = app.role?.let { r ->
            Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888).also {
                ctx.getDrawable(r.glyph)!!.apply { setBounds(0, 0, S, S) }.draw(Canvas(it))
            }
        }
        if (drawn != null && app.role.preferGlyph) return Glyph(drawn, true, color)
        if (icon is AdaptiveIconDrawable) {
            if (Build.VERSION.SDK_INT >= 33) icon.monochrome?.let { m ->
                silhouette(blank().also { layer(m, it) })?.let { return Glyph(it, true, color) }
            }
            if (drawn == null) icon.foreground?.let { f ->
                val b = blank().also { layer(f, it) }
                if (singleTone(b)) silhouette(b)?.let { return Glyph(it, true, color) }
            }
        }
        return if (drawn != null) Glyph(drawn, true, color) else Glyph(whole, false, color)
    }

    private fun blank() = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)

    /** Adaptive layers are 108 units wide with 72 visible, so overscan by a quarter each side. */
    private fun layer(d: Drawable, into: Bitmap) {
        d.setBounds(-S / 4, -S / 4, S + S / 4, S + S / 4)
        d.draw(Canvas(into))
    }

    private fun pixels(b: Bitmap) = IntArray(S * S).also { b.getPixels(it, 0, S, 0, 0, S, S) }

    /** Crops to the visible shape so every glyph ends up the same optical size. */
    private fun silhouette(b: Bitmap): Bitmap? {
        val px = pixels(b)
        var l = S; var t = S; var r = -1; var bt = -1; var solid = 0
        for (y in 0 until S) for (x in 0 until S) {
            val a = px[y * S + x] ushr 24
            if (a > 40) { if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > bt) bt = y }
            if (a > 128) solid++
        }
        if (r < 0) return null
        val w = r - l + 1; val h = bt - t + 1
        if (solid > S * S * 0.8f || w < S / 8 || h < S / 8) return null
        val side = maxOf(w, h)
        val out = blank()
        val dw = S * w / side; val dh = S * h / side
        val dst = Rect((S - dw) / 2, (S - dh) / 2, (S + dw) / 2, (S + dh) / 2)
        Canvas(out).drawBitmap(b, Rect(l, t, r + 1, bt + 1), dst, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        return out
    }

    private fun singleTone(b: Bitmap): Boolean {
        var n = 0L; var sr = 0L; var sg = 0L; var sb = 0L
        val px = pixels(b).filter { (it ushr 24) > 200 }
        if (px.isEmpty()) return false
        for (p in px) { n++; sr += Color.red(p); sg += Color.green(p); sb += Color.blue(p) }
        val r = (sr / n).toInt(); val g = (sg / n).toInt(); val bl = (sb / n).toInt()
        val dev = px.sumOf { (abs(Color.red(it) - r) + abs(Color.green(it) - g) + abs(Color.blue(it) - bl)).toLong() } / n
        return dev < 24
    }

    private fun dominant(b: Bitmap): Int {
        val small = Bitmap.createScaledBitmap(b, 32, 32, true)
        val weight = FloatArray(24); val r = FloatArray(24); val g = FloatArray(24); val bl = FloatArray(24)
        val hsv = FloatArray(3)
        for (y in 0 until 32) for (x in 0 until 32) {
            val p = small.getPixel(x, y)
            if ((p ushr 24) < 160) continue
            Color.colorToHSV(p, hsv)
            if (hsv[1] < 0.25f || hsv[2] < 0.2f) continue
            val i = (hsv[0] / 15f).toInt().coerceIn(0, 23); val w = hsv[1] * hsv[2]
            weight[i] += w; r[i] += w * Color.red(p); g[i] += w * Color.green(p); bl[i] += w * Color.blue(p)
        }
        val i = weight.indices.maxBy { weight[it] }
        if (weight[i] < 12f) return Color.parseColor("#4A4A54")
        return Color.rgb((r[i] / weight[i]).toInt(), (g[i] / weight[i]).toInt(), (bl[i] / weight[i]).toInt())
    }

    /** Darkens until white text on top reaches at least 3:1 contrast. */
    private fun legible(c: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(c, hsv)
        while (1.05f / (Color.luminance(Color.HSVToColor(hsv)) + 0.05f) < 3f && hsv[2] > 0.1f) hsv[2] -= 0.03f
        return Color.HSVToColor(hsv)
    }
}
