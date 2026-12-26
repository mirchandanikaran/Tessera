package app.tessera.launcher

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.AlarmManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Bundle
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val LIGHT: Typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
val PLAIN: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)

/** The photos tile, in milliseconds: how long a picture takes to come in, and to scroll from top to bottom. */
private const val ENTER = 800L
private const val SCROLL = 6000L
/** How much taller than the tile a picture has to be drawn, so that it can scroll. */
private const val TALLER = 1.3f

/** One tile. Draws its own faces (icon, counts and message, music, forecast, name) and flips between them. */
class TileView(ctx: Context, private val host: StartView) : android.widget.FrameLayout(ctx) {
    private enum class Face { FRONT, NOTE, MEDIA, DAYS, NAME }

    var tile: Tile = Tile("", 0, 0, TileSize.MEDIUM)
    var app: AppEntry? = null
        private set
    private var glyph: Glyph? = null
    private var note: Note? = null
    private var media: NowPlaying? = null
    private var face = Face.FRONT
    private var kids: List<AppEntry> = emptyList()

    private val fill = Paint()
    private val img = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val white = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
    private val light = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = LIGHT; color = Color.WHITE }
    private val plain = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = PLAIN; color = Color.WHITE }
    private val src = Rect()
    private val dst = RectF()
    private val fold = Path()

    private var photo = 0
    private var slide = 1f
    /** How far down its picture the photos tile has scrolled, from 0 at the top to 1 at the bottom. */
    private var pan = if (ValueAnimator.areAnimatorsEnabled()) 0f else 0.38f
    private var reel: ValueAnimator? = null
    private var anim: ValueAnimator? = null

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES; setWillNotDraw(false) }

    private var widget: android.view.View? = null
    val hostsWidget get() = widget != null

    private val showsClock get() = app?.role == Role.CLOCK && tile.size != TileSize.SMALL
    private var person: Person? = null
    private val isPerson get() = tile.key.startsWith(PERSON)
    private val showsPeople get() = app?.role == Role.PEOPLE && tile.size != TileSize.SMALL && People.all.isNotEmpty()
    private val showsWeather get() = app?.role == Role.WEATHER && Weather.now != null
    private val showsDate get() = app?.role == Role.CALENDAR
    private val showsPhotos get() = app?.role == Role.PHOTOS && tile.size != TileSize.SMALL && Live.photos.isNotEmpty()

    fun bind(t: Tile) {
        tile = t
        val a = AppRepo[t.key]
        if (a?.key != app?.key || glyph == null) {
            app = a
            glyph = null
            if (a != null) IconStore.load(context, a) { if (app?.key == a.key) { glyph = it; invalidate() } }
        }
        if (t.isWidget && widget == null) Widgets.view(context, t.key)?.let { widget = it; addView(it, LayoutParams(-1, -1)) }
        person = if (isPerson) People[t.key] else null
        person?.let { p -> People.loadFace(context, p) { invalidate() } }
        if (isPerson && a == null) glyph = null
        kids = t.kids.mapNotNull { AppRepo[it.key] }
        for (k in kids) if (IconStore.peek(k) == null) IconStore.load(context, k) { invalidate() }
        pullLive()
    }

    fun pullLive() {
        val a = app
        note = if (tile.isFolder) kids.sumOf { Live.noteFor(it)?.count ?: 0 }.takeIf { it > 0 }?.let { Note(it, "", "") }
        else a?.let(Live::noteFor)
        media = a?.let { Live.playing[it.pkg] }
        if (face !in faces()) face = Face.FRONT
        contentDescription = listOfNotNull(if (tile.isFolder) "${tile.name}, folder with ${tile.kids.size} apps" else a?.label ?: tile.name, note?.let { "${it.count} new" }).joinToString(", ")
        invalidate()
    }

    private fun faces() = buildList {
        add(Face.FRONT)
        if (tile.size == TileSize.SMALL) return@buildList
        if (note?.let { it.title.isNotBlank() || it.text.isNotBlank() } == true) add(Face.NOTE)
        if (media != null) add(Face.MEDIA)
        if (showsWeather && tile.size == TileSize.MEDIUM) add(Face.DAYS)
        if (isPerson && person != null) add(Face.NAME)
    }

    val canAnimate get() = faces().size > 1 || (showsPeople && People.all.size > cells().size) || (showsPhotos && ValueAnimator.areAnimatorsEnabled())
    /** The photos tile keeps moving by itself instead of taking turns with the others. */
    val rolls get() = showsPhotos

    /** One beat of live-tile life: turn over to the next face, or carry on with the photos. */
    fun tick() {
        if (anim?.isRunning == true) return
        if (showsPhotos) { roll(); return }
        if (showsPeople) { turnOne(); return }
        val f = faces()
        if (f.size < 2) return
        val next = f[(f.indexOf(face) + 1) % f.size]
        cameraDistance = 14f * host.width
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 520
            interpolator = null
            var turned = false
            val a = AccelerateInterpolator(1.3f); val d = DecelerateInterpolator(1.8f)
            addUpdateListener {
                val v = it.animatedValue as Float
                if (v < 0.5f) rotationX = 90f * a.getInterpolation(v * 2)
                else {
                    if (!turned) { turned = true; face = next; invalidate() }
                    rotationX = -90f * (1 - d.getInterpolation(v * 2 - 1))
                }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(x: Animator) { rotationX = 0f; face = next; invalidate() }
            })
            start()
        }
    }

    fun settleNow() { anim?.end(); anim = null }

    /**
     * As on a Lumia: a picture taller than the tile scrolls slowly up, then the next one comes in from below and does
     * the same. The very first starts where it stands. A lone picture scrolls up and back down.
     */
    private fun roll() {
        if (reel?.isStarted == true) return
        val many = Live.photos.size > 1
        val next = many && pan > 0f
        val from = if (!many && pan >= 1f) 1f else 0f
        if (next) { photo = (photo + 1) % Live.photos.size; slide = 0f }
        val enter = if (next) ENTER else 0L
        val ease = DecelerateInterpolator(2.2f); val glide = android.view.animation.PathInterpolator(0.3f, 0.1f, 0.7f, 0.9f)
        reel = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = enter + SCROLL
            interpolator = null
            addUpdateListener {
                val t = it.animatedFraction * (enter + SCROLL)
                slide = if (t >= enter) 1f else ease.getInterpolation(t / enter)
                val p = glide.getInterpolation(((t - enter) / SCROLL).coerceIn(0f, 1f))
                pan = if (from == 0f) p else 1f - p
                invalidate()
            }
            start()
        }
    }

    /** Stops the photos where they are while Start is out of sight, and picks up from there. */
    fun rest(still: Boolean) { reel?.let { if (still) it.pause() else it.resume() } }
    override fun onDetachedFromWindow() { reel?.cancel(); reel = null; slide = 1f; super.onDetachedFromWindow() }

    /** The plate dips towards the finger. */
    fun press(x: Float, y: Float) {
        settleNow()
        resetPivot()
        cameraDistance = 8f * host.width
        val rx = (x / width - 0.5f).coerceIn(-0.5f, 0.5f); val ry = (y / height - 0.5f).coerceIn(-0.5f, 0.5f)
        animate().cancel()
        animate().rotationY(rx * 26f).rotationX(-ry * 26f).scaleX(0.97f).scaleY(0.97f).setStartDelay(0).setDuration(90).start()
    }

    fun release() {
        animate().rotationX(0f).rotationY(0f).scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(180).start()
    }

    fun tint() = colorOf(app, glyph)

    private fun colorOf(a: AppEntry?, g: Glyph?) =
        if (Prefs.ownColors && a?.role?.preferGlyph != true) g?.color ?: host.skin.accent else host.skin.accent

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w == 0f) return
        if (widget != null) return
        c.clipRect(0f, 0f, w, h) // StartView doesn't clip children, so drawColor would flood the page
        val shader = host.backdropFor(this)
        if (shader != null && face != Face.MEDIA) {
            fill.shader = shader
            c.drawRect(0f, 0f, w, h, fill)
            fill.shader = null
            c.drawColor(0x40000000)
        } else c.drawColor(tint())

        val unit = host.cell
        val pad = unit * 0.13f
        when {
            face == Face.MEDIA -> drawMedia(c, w, h, unit, pad)
            tile.isWidget -> { plain.textSize = unit * 0.16f; c.save(); c.translate(pad, pad); para("This widget isn\u2019t available", plain, (w - 2 * pad).toInt(), 3).draw(c); c.restore() }
            isPerson -> drawPerson(c, w, h, unit, pad)
            showsPeople -> drawPeople(c, w, h, unit, pad)
            tile.isFolder -> drawFolder(c, w, h, unit, pad, shader != null)
            face == Face.DAYS -> drawDays(c, w, h, unit, pad)
            showsWeather -> drawWeather(c, w, h, unit, pad)
            face == Face.NOTE -> drawNote(c, w, h, unit, pad)
            showsPhotos -> { drawPhotos(c, w, h); drawFade(c, w, h, unit); label(c, h, unit, pad, w, shadow = true) }
            showsClock -> drawClock(c, w, h, unit, pad)
            showsDate -> drawDate(c, w, h, unit, pad)
            else -> {
                drawGlyph(c, w, h)
                if (tile.size != TileSize.SMALL) label(c, h, unit, pad, w)
            }
        }
        note?.let { if (face != Face.NOTE) drawFold(c, w, unit, it.count) }
    }

    private fun drawGlyph(c: Canvas, w: Float, h: Float) {
        val g = glyph ?: return
        val s = if (tile.size == TileSize.SMALL) h * 0.52f else h * 0.38f
        val cy = if (tile.size == TileSize.SMALL) h / 2 else h * 0.46f
        dst.set((w - s) / 2, cy - s / 2, (w + s) / 2, cy + s / 2)
        img.colorFilter = if (g.mono) white else null
        c.drawBitmap(g.bmp, null, dst, img)
        img.colorFilter = null
    }

    private fun labelSize(unit: Float) = maxOf(unit * 0.165f, 11f * resources.displayMetrics.density)

    private fun label(c: Canvas, h: Float, unit: Float, pad: Float, w: Float, shadow: Boolean = false) {
        plain.textSize = labelSize(unit)
        if (shadow) plain.setShadowLayer(unit * 0.05f, 0f, unit * 0.01f, 0xB0000000.toInt())
        val s = TextUtils.ellipsize(app?.label ?: tile.name, plain, w - 2 * pad, TextUtils.TruncateAt.END)
        c.drawText(s, 0, s.length, pad, h - pad, plain)
        plain.clearShadowLayer()
    }

    /** Keeps the label readable over bright photos. */
    private fun drawFade(c: Canvas, w: Float, h: Float, unit: Float) {
        fill.shader = LinearGradient(0f, h - unit * 0.75f, 0f, h, 0, 0xA0000000.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, h - unit * 0.75f, w, h, fill)
        fill.shader = null
    }

    /** Unread counts sit on a turned-down corner. */
    private fun drawFold(c: Canvas, w: Float, unit: Float, n: Int) {
        val s = unit * if (tile.size == TileSize.SMALL) 0.46f else 0.62f
        fold.rewind(); fold.moveTo(w - s, 0f); fold.lineTo(w, 0f); fold.lineTo(w, s); fold.close()
        fill.color = Color.WHITE; fill.isAntiAlias = true
        c.drawPath(fold, fill)
        plain.color = tint(); plain.textAlign = Paint.Align.CENTER; plain.isFakeBoldText = true
        plain.textSize = s * if (n > 9) 0.34f else 0.44f
        c.drawText(if (n > 99) "99" else n.toString(), w - s * 0.31f, s * 0.45f, plain)
        plain.color = Color.WHITE; plain.textAlign = Paint.Align.LEFT; plain.isFakeBoldText = false
    }

    /** A recessed tray holding a miniature plate for each app inside. */
    private fun drawFolder(c: Canvas, w: Float, h: Float, unit: Float, pad: Float, photo: Boolean) {
        c.drawColor(0x66000000)
        val small = tile.size == TileSize.SMALL
        val g = unit * 0.06f
        val foot = if (small) 0f else unit * 0.3f
        val areaH = h - 2 * pad - foot; val areaW = w - 2 * pad
        val rows = if (small || kids.size <= 4) 2 else 3
        val s = (areaH - g * (rows - 1)) / rows
        val cols = ((areaW + g) / (s + g)).toInt().coerceAtLeast(1)
        kids.take(rows * cols).forEachIndexed { i, k ->
            val gl = IconStore.peek(k)
            val x = pad + (i % cols) * (s + g); val y = pad + (i / cols) * (s + g)
            fill.color = if (photo) 0x40FFFFFF else colorOf(k, gl)
            c.drawRect(x, y, x + s, y + s, fill)
            if (gl == null) return@forEachIndexed
            val m = s * if (gl.mono) 0.21f else 0f
            dst.set(x + m, y + m, x + s - m, y + s - m)
            img.colorFilter = if (gl.mono) white else null
            c.drawBitmap(gl.bmp, null, dst, img)
            img.colorFilter = null
        }
        if (!small) label(c, h, unit, pad, w)
    }

    private fun drawPerson(c: Canvas, w: Float, h: Float, unit: Float, pad: Float) {
        val p = person
        when {
            face == Face.NAME && p != null -> {
                c.drawColor(p.color)
                light.textSize = unit * 0.36f
                c.save(); c.translate(pad, pad); para(p.name, light, (w - 2 * pad).toInt(), 3).draw(c); c.restore()
            }
            p != null -> {
                FacePainter.draw(c, p, 0f, 0f, w, h, false, resources.displayMetrics.density)
                if (tile.size != TileSize.SMALL) { if (People.face(p) != null) drawFade(c, w, h, unit); label(c, h, unit, pad, w) }
            }
            else -> {
                if (tile.size != TileSize.SMALL) drawIcon(c, R.drawable.g_people, w / 2 - h * 0.17f, h * 0.28f, h * 0.34f) else drawIcon(c, R.drawable.g_people, w * 0.25f, h * 0.25f, w * 0.5f)
                if (tile.size != TileSize.SMALL) label(c, h, unit, pad, w)
            }
        }
    }

    // The people tile is a wall of small squares; every beat, one of them turns over to someone else.
    private var wall = IntArray(0)
    private var turning = -1
    private var turnFrom = 0
    private var turn = 1f

    private fun cells(): IntArray {
        val n = if (tile.size == TileSize.WIDE) 18 else 9
        val many = People.all.size
        if (wall.size != n || wall.any { it >= many }) {
            // Favourites and people with photos first, so the wall looks alive.
            val order = People.all.indices.sortedByDescending { i -> People.all[i].let { (if (it.starred) 2 else 0) + if (it.photo != null) 1 else 0 } }
            wall = IntArray(n) { if (it < order.size) order[it] else -1 }
        }
        return wall
    }

    private fun turnOne() {
        val w = cells()
        val spare = People.all.indices.filter { it !in w }
        if (spare.isEmpty()) return
        turning = w.indices.random(); turnFrom = w[turning]; w[turning] = spare.random()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 460
            addUpdateListener { turn = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    private fun drawPeople(c: Canvas, w: Float, h: Float, unit: Float, pad: Float) {
        val wall = cells(); val rows = 3; val cols = wall.size / rows
        val cw = w / cols; val ch = h / rows
        val dp = resources.displayMetrics.density
        plain.textSize = labelSize(unit)
        val named = pad + plain.measureText(app?.label ?: tile.name) // the label needs this much of the bottom row to itself
        for (i in wall.indices) {
            val mid = i == turning && turn < 1f
            val p = People.all.getOrNull(if (mid && turn < 0.5f) turnFrom else wall[i]) ?: continue
            if (People.face(p) == null) People.loadFace(context, p) { invalidate() }
            val x = (i % cols) * cw; val y = (i / cols) * ch
            c.save()
            if (mid) c.scale(1f, kotlin.math.abs(1 - 2 * turn).coerceAtLeast(0.01f), x + cw / 2, y + ch / 2)
            FacePainter.draw(c, p, x, y, cw + 0.5f, ch + 0.5f, false, dp, initials = i / cols < rows - 1 || x > named)
            c.restore()
        }
        drawFade(c, w, h, unit)
        label(c, h, unit, pad, w)
    }

    private fun drawIcon(c: Canvas, res: Int, x: Float, y: Float, s: Float) {
        context.getDrawable(res)?.apply { setBounds(x.toInt(), y.toInt(), (x + s).toInt(), (y + s).toInt()); draw(c) }
    }

    private fun drawWeather(c: Canvas, w: Float, h: Float, unit: Float, pad: Float) {
        val f = Weather.now ?: return
        val temp = Weather.temp(f.temp)
        if (tile.size == TileSize.SMALL) {
            drawIcon(c, Weather.glyph(f.code, f.isDay), w * 0.27f, h * 0.1f, w * 0.46f)
            light.textSize = h * 0.36f
            c.drawText(temp, (w - light.measureText(temp)) / 2, h * 0.9f, light)
            return
        }
        val left = if (tile.size == TileSize.WIDE) (w - unit * 0.1f) / 2 else w
        light.textSize = h * 0.42f
        val room = left - 2 * pad - unit * 0.7f
        light.measureText(temp).let { if (it > room) light.textSize *= room / it }
        c.drawText(temp, pad - light.textSize * 0.03f, pad + light.textSize * 0.8f, light)
        drawIcon(c, Weather.glyph(f.code, f.isDay), left - pad - unit * 0.62f, pad, unit * 0.62f)
        plain.textSize = unit * 0.19f
        val words = TextUtils.ellipsize(Weather.age(f) ?: Weather.words(f.code), plain, left - 2 * pad, TextUtils.TruncateAt.END).toString()
        c.drawText(words, pad, h - pad - unit * 0.27f, plain)
        plain.textSize = maxOf(unit * 0.165f, 11f * resources.displayMetrics.density)
        c.drawText(TextUtils.ellipsize(f.place, plain, left - 2 * pad, TextUtils.TruncateAt.END).toString(), pad, h - pad, plain)
        if (tile.size == TileSize.WIDE) { c.save(); c.translate(w / 2, 0f); drawDays(c, w / 2, h, unit, pad); c.restore() }
    }

    private fun drawDays(c: Canvas, w: Float, h: Float, unit: Float, pad: Float) {
        val f = Weather.now ?: return
        val days = f.days.drop(1).take(3)
        val step = (h - 2 * pad) / 3
        days.forEachIndexed { i, d ->
            val mid = pad + step * (i + 0.5f)
            light.textSize = unit * 0.25f
            val base = mid + light.textSize * 0.35f
            c.drawText(Weather.clock(f, "EEE", d.time), pad, base, light)
            drawIcon(c, Weather.glyph(d.code, true), w * 0.4f, mid - unit * 0.17f, unit * 0.34f)
            val t = "${Weather.temp(d.hi)} ${Weather.temp(d.lo)}"
            plain.textSize = unit * 0.18f
            c.drawText(t, w - pad - plain.measureText(t), base, plain)
        }
    }

    private fun drawClock(c: Canvas, w: Float, h: Float, unit: Float, pad: Float) {
        val now = Date()
        val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
        light.textSize = if (tile.size == TileSize.WIDE) h * 0.56f else h * 0.36f
        val x = pad - light.textSize * 0.04f
        c.drawText(time, x, h * 0.56f, light)
        plain.textSize = unit * 0.19f
        val day = SimpleDateFormat("EEEE", Locale.getDefault()).format(now)
        val date = DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), "dMMMM"), now).toString()
        if (tile.size == TileSize.WIDE) {
            c.drawText("$day, $date", pad, h - pad, plain)
            context.getSystemService(AlarmManager::class.java)?.nextAlarmClock?.let {
                val s = "alarm " + SimpleDateFormat("EEE HH:mm", Locale.getDefault()).format(Date(it.triggerTime))
                c.drawText(s, w - pad - plain.measureText(s), h - pad, plain)
            }
        } else {
            c.drawText(day, pad, h - pad - plain.textSize * 1.3f, plain)
            c.drawText(date, pad, h - pad, plain)
        }
    }

    private fun drawDate(c: Canvas, w: Float, h: Float, unit: Float, pad: Float) {
        val now = Date()
        val num = SimpleDateFormat("d", Locale.getDefault()).format(now)
        if (tile.size == TileSize.SMALL) {
            light.textSize = h * 0.62f
            c.drawText(num, (w - light.measureText(num)) / 2, h * 0.72f, light)
            return
        }
        light.textSize = h * 0.44f
        c.drawText(num, w - pad - light.measureText(num), h - pad, light)
        plain.textSize = unit * 0.19f
        val day = SimpleDateFormat("EEE", Locale.getDefault()).format(now)
        val e = Live.event
        c.drawText(day, pad, h - pad, plain)
        if (e != null) {
            val time = if (e.allDay) "all day" else Stamp.time(e.begin)
            val textW = (w - 2 * pad).toInt()
            light.textSize = unit * 0.25f
            val t = para(e.title, light, textW, if (tile.size == TileSize.WIDE) 2 else 1)
            c.save(); c.translate(pad, pad); t.draw(c); c.translate(0f, t.height + pad * 0.3f)
            para(listOf(time, e.place).filter { it.isNotBlank() }.joinToString("  "), plain, textW, 1).draw(c)
            c.restore()
        }
    }

    private fun drawNote(c: Canvas, w: Float, h: Float, unit: Float, pad: Float) {
        val n = note ?: return
        val textW = (w - 2 * pad).toInt()
        light.textSize = unit * 0.25f
        val room = h - pad * 2 - unit * 0.3f
        c.save()
        c.translate(pad, pad)
        var used = 0f
        if (n.title.isNotBlank()) para(n.title, light, textW, 1).let { it.draw(c); used = it.height + pad * 0.25f; c.translate(0f, used) }
        plain.textSize = unit * 0.18f
        val lines = ((room - used) / (plain.textSize * 1.2f)).toInt().coerceAtLeast(1)
        if (n.text.isNotBlank()) para(n.text, plain, textW, lines).draw(c)
        c.restore()
        label(c, h, unit, pad, w)
    }

    private fun drawMedia(c: Canvas, w: Float, h: Float, unit: Float, pad: Float) {
        val m = media ?: return
        m.art?.let { cover(c, it, w, h, 0f); c.drawColor(0x66000000) }
        val textW = (w - 2 * pad).toInt()
        light.textSize = unit * 0.27f
        c.save(); c.translate(pad, pad)
        val t = para(m.title, light, textW, 2)
        t.draw(c); c.translate(0f, t.height + pad * 0.25f)
        plain.textSize = unit * 0.18f
        para(m.artist, plain, textW, 1).draw(c)
        c.restore()
        label(c, h, unit, pad, w)
    }

    private fun drawPhotos(c: Canvas, w: Float, h: Float) {
        val list = Live.photos
        val now = list[photo % list.size]
        if (slide < 1f) strip(c, list[(photo - 1 + list.size) % list.size], w, h, -h * slide, 1f)
        strip(c, now, w, h, h * (1 - slide), pan)
    }

    /** Part of a picture, [at] of the way down it. Wide pictures are enlarged a little so that there is always some way to go. */
    private fun strip(c: Canvas, b: Bitmap, w: Float, h: Float, dy: Float, at: Float) {
        val k = maxOf(w / b.width, h * TALLER / b.height)
        c.save()
        c.clipRect(0f, dy, w, dy + h)
        // Moving the canvas instead of cutting out whole pixels keeps a slow scroll smooth.
        c.translate((w - b.width * k) / 2, dy - (b.height * k - h) * at)
        c.scale(k, k)
        c.drawBitmap(b, 0f, 0f, img)
        c.restore()
    }

    private fun cover(c: Canvas, b: Bitmap, w: Float, h: Float, dy: Float) {
        val k = minOf(b.width / w, b.height / h)
        val sw = (w * k).toInt(); val sh = (h * k).toInt()
        val l = (b.width - sw) / 2; val t = ((b.height - sh) * 0.38f).toInt()
        src.set(l, t, l + sw, t + sh)
        dst.set(0f, dy, w, dy + h)
        c.drawBitmap(b, src, dst, img)
    }

    private fun para(s: String, p: TextPaint, w: Int, lines: Int): StaticLayout =
        StaticLayout.Builder.obtain(s, 0, s.length, p, w.coerceAtLeast(1)).setMaxLines(lines)
            .setEllipsize(TextUtils.TruncateAt.END).setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build()

    // StartView owns touch, so expose the click to TalkBack and switch access here.
    override fun onInitializeAccessibilityNodeInfo(i: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(i)
        i.className = "android.widget.Button"
        i.isClickable = true; i.isLongClickable = true
        i.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
        i.addAction(AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, "Edit tile"))
    }

    override fun performAccessibilityAction(action: Int, args: Bundle?): Boolean = when (action) {
        AccessibilityNodeInfo.ACTION_CLICK -> { host.activate(this); true }
        AccessibilityNodeInfo.ACTION_LONG_CLICK -> { host.edit(this); true }
        else -> super.performAccessibilityAction(action, args)
    }
}
