package app.tessera.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextPaint
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.ScrollView
import kotlin.math.hypot
import kotlin.math.roundToInt

/** The scrolling page around the tiles. */
class StartPage(ctx: Context, skin: Skin) : ScrollView(ctx) {
    val start = StartView(ctx, skin, this)

    init {
        isVerticalScrollBarEnabled = false
        isFillViewport = true
        addView(start, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    // ---- pull down at the top for notifications, so your thumb doesn't have to reach the status bar ----

    private var fromY = 0f
    private var fromX = 0f
    private var armed = false
    var onPullDown: () -> Unit = {}

    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> { fromX = e.rawX; fromY = e.rawY; armed = scrollY == 0 && start.editing == null }
            android.view.MotionEvent.ACTION_MOVE -> if (armed) {
                val dy = e.rawY - fromY; val dx = kotlin.math.abs(e.rawX - fromX)
                if (scrollY != 0 || start.editing != null || dx > maxOf(dy, 48 * resources.displayMetrics.density)) armed = false
                else if (dy > 84 * resources.displayMetrics.density) { armed = false; onPullDown() }
            }
        }
        return super.dispatchTouchEvent(e)
    }

    override fun requestDisallowInterceptTouchEvent(no: Boolean) { if (no) armed = false; super.requestDisallowInterceptTouchEvent(no) }

    override fun onScrollChanged(l: Int, t: Int, ol: Int, ot: Int) {
        super.onScrollChanged(l, t, ol, ot)
        start.onScrolled()
    }
}

/** The tiles: laying them out by [Grid]'s rules, dragging, resizing, folders, and turning them over. [Prefs] keeps the result. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class StartView(ctx: Context, val skin: Skin, private val page: ScrollView) : ViewGroup(ctx) {
    var cell = 0f
        private set
    private var gap = 0f
    private var margin = 0f
    private var topInset = 0
    private var bottomInset = 0
    private val dp = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val ui = Handler(Looper.getMainLooper())

    private var tiles: List<Tile> = emptyList()
    private val views = LinkedHashMap<String, TileView>()

    var onOpenList: () -> Unit = {}
    var onEditChanged: (Boolean) -> Unit = {}
    var onRename: (Tile) -> Unit = {}

    private val more = round(R.drawable.g_arrow, "All apps", filled = false)
    private val unpin = round(R.drawable.g_close, "Unpin", filled = true).apply { visibility = GONE }
    private val grow = round(R.drawable.g_resize, "Resize", filled = true).apply { visibility = GONE }

    var editing: TileView? = null
        private set
    val dragActive get() = dragging != null

    var backdrop: Bitmap? = null
        set(v) { field = v; shader = v?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }; invalidateTiles() }
    private var shader: BitmapShader? = null
    private val shaderMatrix = Matrix()

    init {
        clipChildren = false
        setWillNotDraw(false)
        addView(more); addView(unpin); addView(grow)
    }

    private fun round(icon: Int, label: String, filled: Boolean) = ImageView(context).apply {
        setImageResource(icon)
        contentDescription = label
        val fg = if (filled) skin.bg else skin.fg
        setColorFilter(fg)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (filled) setColor(skin.fg) else setStroke((1.6f * dp).roundToInt(), skin.fg)
        }
        val p = (10 * dp).roundToInt()
        setPadding(p, p, p, p)
    }

    // ---- content ----

    fun show(list: List<Tile>, animate: Boolean = false) {
        val before = if (animate) views.mapValues { (_, v) -> floatArrayOf(v.x, v.y) } else emptyMap()
        tiles = list
        if (folder == null) open = null
        val shown = list + folder?.kids.orEmpty()
        val keys = shown.mapTo(HashSet()) { it.key }
        views.keys.filter { it !in keys }.forEach { k -> removeView(views.remove(k)) }
        for (t in shown) views.getOrPut(t.key) { TileView(context, this).also { addView(it, 0) } }.bind(t)
        if (width > 0) place()
        if (animate) for ((k, v) in views) {
            if (v === dragging) continue
            v.animate().cancel()
            v.rotationY = 0f
            val old = before[k]
            if (old != null) { v.translationX = old[0] - v.left; v.translationY = old[1] - v.top }
            else { v.alpha = 0f; v.rotationX = -50f; v.resetPivot() }
            pose(v, 240)
        }
        requestLayout()
        invalidate()
    }

    /** Animates a tile to where it belongs right now: at rest, dimmed for editing, or about to swallow another. */
    private fun pose(v: TileView, ms: Long) {
        val scale = when {
            editing == null -> 1f
            v === editing -> 1.03f
            v.tile.key == merge -> 0.78f
            else -> 0.9f
        }
        v.animate().translationX(0f).translationY(0f).rotationX(0f).rotationY(0f).scaleX(scale).scaleY(scale)
            .alpha(if (editing == null || v === editing || v.tile.key == merge) 1f else 0.6f)
            .setStartDelay(0).setDuration(ms).setInterpolator(DecelerateInterpolator(2f)).start()
    }

    fun setInsets(top: Int, bottom: Int) { topInset = top; bottomInset = bottom; requestLayout() }

    fun rebind() = views.values.forEach { it.bind(it.tile) }
    fun refreshLive() = views.values.forEach { it.pullLive() }
    fun invalidateTiles() = views.values.forEach { it.invalidate() }
    fun onScrolled() { if (shader != null) invalidateTiles() }

    /** Tiles act as windows onto one shared picture that scrolls slower than they do. */
    fun backdropFor(v: TileView): Shader? {
        val b = backdrop ?: return null
        val viewH = page.height.toFloat(); if (viewH == 0f) return null
        val k = maxOf(width / b.width.toFloat(), viewH * 1.25f / b.height)
        val travel = (b.height * k - viewH).coerceAtLeast(0f)
        val range = (height - page.height).coerceAtLeast(1)
        val shift = travel * (page.scrollY / range.toFloat()).coerceIn(0f, 1f)
        shaderMatrix.setScale(k, k)
        shaderMatrix.postTranslate((width - b.width * k) / 2 - v.x, -shift - (v.y - page.scrollY))
        return shader?.apply { setLocalMatrix(shaderMatrix) }
    }

    // ---- open folder: its apps unfold in a drawer below the folder, pushing later rows down ----

    private var open: String? = null
    private val folder get() = open?.let { k -> tiles.firstOrNull { it.key == k } }
    val folderOpen get() = open != null

    fun closeFolder() { if (open != null) { open = null; show(tiles, animate = true) } }

    private fun toggle(key: String) {
        open = if (open == key) null else key
        show(tiles, animate = true)
        reveal = true
    }

    /** Set when a drawer has just opened; the page scrolls to it once it has been laid out. */
    private var reveal = false

    private fun revealDrawer() {
        reveal = false
        val f = folder ?: return
        val want = (drawerTop() + drawerHeight(f) + bottomInset + 12 * dp - page.height).coerceAtMost(top(f) - topInset - margin)
        if (want > page.scrollY) post { page.smoothScrollTo(0, want.roundToInt()) }
    }

    private val step get() = cell + gap
    private val base get() = topInset + margin * 1.4f
    private val drawerHead get() = cell * 0.62f

    /** First row under the folder that no tile straddles. */
    private fun cut(): Int {
        val f = folder ?: return Int.MAX_VALUE
        var r = f.y + f.size.h
        while (true) r = tiles.firstOrNull { it.y < r && it.y + it.size.h > r }?.let { it.y + it.size.h } ?: return r
    }

    private fun drawerTop() = base + cut() * step
    private fun drawerHeight(f: Tile) = drawerHead + maxOf(1, Grid.rows(f.kids)) * step + gap
    private fun inDrawer(y: Float) = folder?.let { y >= drawerTop() && y < drawerTop() + drawerHeight(it) } ?: false

    private val line = Paint(Paint.ANTI_ALIAS_FLAG)
    private val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = LIGHT }
    private val beak = Path()

    override fun onDraw(c: Canvas) {
        val f = folder ?: return
        val t = drawerTop() - gap / 2; val b = drawerTop() + drawerHeight(f) - gap * 0.7f
        line.color = skin.accent; line.strokeWidth = 1.6f * dp
        c.drawLine(margin, t, width - margin, t, line)
        c.drawLine(margin, b, width - margin, b, line)
        val mid = left(f) + minOf(span(f.size.w) / 2, cell / 2); val s = cell * 0.1f
        beak.rewind(); beak.moveTo(mid - s, t); beak.lineTo(mid + s, t); beak.lineTo(mid, t + s); beak.close()
        c.drawPath(beak, line)
        title.color = skin.fg; title.textSize = cell * 0.27f
        c.drawText(f.name, margin, t + drawerHead * 0.72f, title)
    }

    // ---- layout ----

    private fun left(t: Tile) = margin + t.x * step
    private fun top(t: Tile) = base + t.y * step + (folder?.let { if (t.y >= cut()) drawerHeight(it) else 0f } ?: 0f)
    private fun span(n: Int) = n * cell + (n - 1) * gap

    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws)
        val cols = Prefs.cols
        margin = w * 0.04f
        gap = w * if (cols == 4) 0.021f else 0.016f
        cell = (w - 2 * margin - (cols - 1) * gap) / cols
        val h = base + Grid.rows(tiles) * step + (folder?.let(::drawerHeight) ?: 0f) + 84 * dp + bottomInset
        setMeasuredDimension(w, maxOf(h.roundToInt(), MeasureSpec.getSize(hs)))
    }

    override fun onLayout(c: Boolean, l: Int, t: Int, r: Int, b: Int) { place(); if (reveal) post(::revealDrawer) }

    private fun place() {
        if (cell == 0f) return
        fun put(t: Tile, y: Float) {
            val v = views[t.key] ?: return
            val visual = if (v === dragging) floatArrayOf(v.x, v.y) else null
            val l = left(t).roundToInt(); val tp = y.roundToInt()
            val w = span(t.size.w).roundToInt(); val h = span(t.size.h).roundToInt()
            v.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
            v.layout(l, tp, l + w, tp + h)
            if (visual != null) { v.x = visual[0]; v.y = visual[1] }
        }
        for (t in tiles) put(t, top(t))
        folder?.let { f -> val y = drawerTop() + drawerHead; for (k in f.kids) put(k, y + k.y * step) }
        val s = (44 * dp).roundToInt()
        fun at(v: View, x: Float, y: Float) {
            v.measure(MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY))
            v.layout(x.roundToInt(), y.roundToInt(), x.roundToInt() + s, y.roundToInt() + s)
        }
        at(more, width - margin - s, base + Grid.rows(tiles) * step + (folder?.let(::drawerHeight) ?: 0f) + 12 * dp)
        at(unpin, 0f, 0f); at(grow, 0f, 0f)
        trackHandles()
    }

    private fun trackHandles() {
        val v = editing ?: return
        val s = unpin.width
        unpin.x = (v.x + v.width - s * 0.6f).coerceAtMost(width - s.toFloat()); unpin.y = v.y - s * 0.4f
        grow.x = (v.x + v.width - s * 0.6f).coerceAtMost(width - s.toFloat()); grow.y = v.y + v.height - s * 0.6f
    }

    // ---- touch ----

    private var down: TileView? = null
    private var downX = 0f
    private var downY = 0f
    private var moved = false
    private var lastEmptyTap = 0L
    var onHoldEmpty: () -> Unit = {}
    private val holdEmpty = Runnable { performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); moved = true; onHoldEmpty() }

    private val hold = Runnable {
        val v = down ?: return@Runnable
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        edit(v)
        beginDrag(v)
    }

    private fun tileAt(x: Float, y: Float) =
        views.values.firstOrNull { x >= it.left && x < it.right && y >= it.top && y < it.bottom }

    private fun hit(v: View, x: Float, y: Float) = v.visibility == VISIBLE &&
        hypot(x - (v.x + v.width / 2), y - (v.y + v.height / 2)) < v.width * 0.65f

    /** Set once a hold on a widget has turned into a drag, so the widget stops getting the touch. */
    private var seized = false

    /** Tiles never see touches themselves, but widgets have their own buttons and lists. */
    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                seized = false
                val v = tileAt(e.x, e.y)
                if (editing != null || v == null || !v.hostsWidget) return true
                downX = e.x; downY = e.y; moved = false; down = v
                ui.removeCallbacks(hold)
                ui.postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragging != null) { seized = true; return true }
                if (hypot(e.x - downX, e.y - downY) > slop) { ui.removeCallbacks(hold); down = null }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                ui.removeCallbacks(hold); down = null
                if (dragging != null) { drop(); return true }
            }
        }
        return false
    }

    override fun requestDisallowInterceptTouchEvent(no: Boolean) {
        if (no) ui.removeCallbacks(hold) // a widget's list is being scrolled
        super.requestDisallowInterceptTouchEvent(no)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; moved = false
                if (editing != null && (hit(unpin, e.x, e.y) || hit(grow, e.x, e.y))) return true
                down = tileAt(e.x, e.y)
                if (down == null && editing == null && !hit(more, e.x, e.y)) ui.postDelayed(holdEmpty, ViewConfiguration.getLongPressTimeout().toLong())
                down?.let {
                    if (editing == null) it.press(e.x - it.left, e.y - it.top)
                    if (it === editing) parent.requestDisallowInterceptTouchEvent(true)
                    else { ui.removeCallbacks(hold); ui.postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong()) }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (!moved && hypot(e.x - downX, e.y - downY) > slop) {
                    moved = true
                    if (dragging == null) {
                        ui.removeCallbacks(hold); ui.removeCallbacks(holdEmpty)
                        if (down != null && down === editing) beginDrag(down!!) else if (editing == null) down?.release()
                    }
                }
                dragging?.let { drag(it, e) }
            }
            MotionEvent.ACTION_UP -> { ui.removeCallbacks(hold); ui.removeCallbacks(holdEmpty); finish(e) }
            MotionEvent.ACTION_CANCEL -> {
                ui.removeCallbacks(hold); ui.removeCallbacks(holdEmpty)
                if (dragging != null) drop() else if (editing == null) down?.release()
                down = null
            }
        }
        return true
    }

    private fun finish(e: MotionEvent) {
        val d = down; down = null
        if (dragging != null) { drop(); return }
        if (moved) return
        val cols = Prefs.cols
        editing?.let { sel ->
            val t = sel.tile
            when {
                hit(unpin, e.x, e.y) -> {
                    stopEditing()
                    if (t.isWidget) Widgets.drop(t.key)
                    commit(if (t.isFolder) Grid.ungroup(tiles, t.key, cols) else Grid.without(tiles, t.key, cols))
                }
                hit(grow, e.x, e.y) -> commit(
                    if (tiles.any { it.key == t.key }) Grid.resize(tiles, t.key, cols)
                    else tiles.map { f -> if (f.key == open) f.copy(kids = Grid.resize(f.kids, t.key, cols)) else f }
                )
                d == null || d === sel -> stopEditing()
                else -> edit(d)
            }
            return
        }
        if (hit(more, e.x, e.y)) { onOpenList(); return }
        if (d == null) {
            val f = folder
            if (f == null) {
                if (e.eventTime - lastEmptyTap < ViewConfiguration.getDoubleTapTimeout()) { lastEmptyTap = 0; KeyService.live?.lock() } else lastEmptyTap = e.eventTime
                return
            }
            if (e.y >= drawerTop() && e.y < drawerTop() + drawerHead) onRename(f) else if (!inDrawer(e.y)) closeFolder()
            return
        }
        d.release()
        activate(d)
    }

    fun activate(v: TileView) {
        if (editing != null) { stopEditing(); return }
        if (v.tile.isFolder) { toggle(v.tile.key); return }
        val go: () -> Boolean = when {
            v.tile.key.startsWith(PERSON) -> {
                { runCatching { context.startActivity(android.content.Intent(context, PersonActivity::class.java).putExtra("key", v.tile.key), android.app.ActivityOptions.makeCustomAnimation(context, R.anim.app_in, R.anim.hold).toBundle()) }.isSuccess }
            }
            else -> { val app = v.app ?: return; { AppRepo.launch(app, v) } }
        }
        if (away) return // second tap while the first is still opening
        feather(out = true, tapped = v)
        ui.postDelayed({
            if (!go()) feather(out = false)
            else ui.postDelayed({ if (page.hasWindowFocus()) comeBack() }, 1600)
        }, 230)
    }

    /** True while the tiles are swung out of view for a launch. */
    private var away = false

    /** Nothing covered the home screen after all (crash, dialog, instant exit), so bring the tiles back. */
    fun comeBack() { if (away) feather(out = false) }

    // ---- editing ----

    fun edit(v: TileView) {
        val first = editing == null
        if (v.tile.isFolder && open != null) { open = null; show(tiles, animate = true) }
        editing = v
        unpin.contentDescription = if (v.tile.isFolder) "Ungroup" else "Unpin"
        for (o in views.values) { o.settleNow(); o.resetPivot(); pose(o, 180) }
        v.bringToFront(); unpin.bringToFront(); grow.bringToFront()
        unpin.visibility = VISIBLE; grow.visibility = VISIBLE
        trackHandles()
        if (first) onEditChanged(true)
    }

    fun stopEditing() {
        if (editing == null) return
        editing = null; dragging = null; merge = null
        ui.removeCallbacks(edgeScroll); ui.removeCallbacks(reflow)
        unpin.visibility = GONE; grow.visibility = GONE
        views.values.forEach { pose(it, 180) }
        onEditChanged(false)
    }

    private fun commit(list: List<Tile>) {
        Prefs.tiles = list
        show(list, animate = true)
        ui.post { trackHandles() }
    }

    // ---- dragging ----

    /** A place a dragged tile could land: a cell on Start itself or in the open folder. */
    private data class Spot(val inFolder: Boolean, val x: Int, val y: Int)

    private var dragging: TileView? = null
    private var carried = Tile("", 0, 0, TileSize.SMALL)
    private var rest: List<Tile> = emptyList()
    private var spot = Spot(false, 0, 0)
    private var pending: Spot? = null
    private var merge: String? = null
    private var grabX = 0f
    private var grabY = 0f
    private var lastX = 0f
    private var lastScreenY = 0f

    /** Waits for the finger to linger, so you can cross a tile's edge on the way to its middle. */
    private val reflow = Runnable { pending?.let(::arrange) }

    private fun beginDrag(v: TileView) {
        parent.requestDisallowInterceptTouchEvent(true)
        v.animate().cancel()
        v.rotationX = 0f; v.rotationY = 0f; v.scaleX = 1.03f; v.scaleY = 1.03f; v.alpha = 1f
        dragging = v
        carried = v.tile
        rest = Grid.lift(tiles, v.tile.key)
        spot = Spot(tiles.none { it.key == v.tile.key }, v.tile.x, v.tile.y)
        pending = null; merge = null
        grabX = downX - v.x; grabY = downY - v.y
    }

    private fun drag(v: TileView, e: MotionEvent) {
        lastScreenY = e.y - page.scrollY
        follow(v, e.x, e.y)
        ui.removeCallbacks(edgeScroll)
        if (edgeSpeed() != 0) ui.post(edgeScroll)
    }

    private fun follow(v: TileView, x: Float, y: Float) {
        v.x = x - grabX; v.y = y - grabY
        lastX = x
        trackHandles()
        val cx = v.x + v.width / 2; val cy = v.y + v.height / 2
        val whole = carried.isFolder || carried.isWidget // neither fits inside a folder
        val inside = !whole && inDrawer(cy)
        aim(if (inside || whole) null else tiles.firstOrNull { t ->
            val o = views[t.key]
            o != null && !t.isWidget && o !== v && hypot(cx - (o.left + o.width / 2f), cy - (o.top + o.height / 2f)) < cell * 0.32f
        }?.key)
        if (merge != null) { pending = null; ui.removeCallbacks(reflow); return }
        val col = ((v.x - margin) / step).roundToInt().coerceIn(0, Prefs.cols - carried.size.w)
        val next = if (inside) Spot(true, col, ((v.y - drawerTop() - drawerHead) / step).roundToInt().coerceIn(0, Grid.rows(folder!!.kids)))
        else {
            val f = folder
            val below = f != null && cy >= drawerTop() + drawerHeight(f)
            Spot(false, col, ((v.y - base - if (below) drawerHeight(f!!) else 0f) / step).roundToInt().coerceIn(0, Grid.rows(rest) + 1))
        }
        if (next == (pending ?: spot)) return
        ui.removeCallbacks(reflow)
        if (next == spot) { pending = null; return }
        pending = next
        ui.postDelayed(reflow, 130)
    }

    /** Marks the tile that will become (or join) a folder if the finger lets go now. */
    private fun aim(key: String?) {
        if (key == merge) return
        val old = merge
        merge = key
        listOfNotNull(old, key).forEach { k -> views[k]?.let { it.resetPivot(); pose(it, 140) } }
        if (key != null) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    private fun arrange(s: Spot) {
        val v = dragging ?: return
        pending = null
        spot = s
        val cols = Prefs.cols
        val t = carried.copy(x = s.x, y = s.y)
        val list = if (s.inFolder) Grid.settle(rest.map { f ->
            if (f.key == open) f.copy(kids = Grid.settle(f.kids + t, cols, t.key)) else f
        }, cols) else Grid.settle(rest + t, cols, t.key)
        show(list, animate = true)
        v.bringToFront(); unpin.bringToFront(); grow.bringToFront()
    }

    private fun edgeSpeed(): Int {
        val zone = 90 * dp
        return when {
            lastScreenY < topInset + zone && page.scrollY > 0 -> -(9 * dp).toInt()
            lastScreenY > page.height - zone && page.scrollY < height - page.height -> (9 * dp).toInt()
            else -> 0
        }
    }

    private val edgeScroll = object : Runnable {
        override fun run() {
            val v = dragging ?: return
            val s = edgeSpeed(); if (s == 0) return
            page.scrollBy(0, s)
            follow(v, lastX, lastScreenY + page.scrollY)
            ui.postDelayed(this, 16)
        }
    }

    private fun drop() {
        val v = dragging ?: return
        ui.removeCallbacks(edgeScroll); ui.removeCallbacks(reflow)
        val onto = merge
        if (onto != null) {
            val fresh = FOLDER + System.currentTimeMillis().toString(36)
            val list = Grid.tidy(Grid.group(rest, carried, onto, fresh, Prefs.cols), Prefs.cols)
            stopEditing()
            if (!onto.startsWith(FOLDER)) open = fresh
            commit(list)
            reveal = open != null
            return
        }
        pending?.let(::arrange)
        dragging = null
        val neat = Grid.tidy(tiles, Prefs.cols)
        Prefs.tiles = neat
        show(neat, animate = true)
        v.animate().setUpdateListener { trackHandles() }.withEndAction { v.animate().setUpdateListener(null); trackHandles() }
    }

    // ---- motion ----

    private fun onScreen() = views.values.filter { it.bottom > page.scrollY && it.top < page.scrollY + page.height }

    /** Tiles swing like pages hinged on the left edge of the screen, one after another. */
    fun feather(out: Boolean, tapped: TileView? = null) {
        if (editing != null) return
        away = out
        for (v in views.values) { v.settleNow(); v.animate().cancel(); v.translationX = 0f; v.translationY = 0f }
        for (v in onScreen()) {
            v.pivotX = -v.left.toFloat()
            v.pivotY = page.scrollY + page.height / 2f - v.top
            v.cameraDistance = 6f * width
            v.scaleX = 1f; v.scaleY = 1f; v.rotationX = 0f
            val row = (v.top - page.scrollY) / step
            val col = (v.left / step)
            if (out) {
                val delay = if (v === tapped) 110L else ((Prefs.cols - col) * 12 + row * 6).toLong().coerceAtLeast(0)
                v.animate().rotationY(-80f).alpha(0f).setStartDelay(delay).setDuration(190).setInterpolator(AccelerateInterpolator(1.4f)).start()
            } else {
                v.rotationY = 70f; v.alpha = 0f
                v.animate().rotationY(0f).alpha(1f).setStartDelay((row * 16 + col * 10).toLong().coerceAtLeast(0))
                    .setDuration(340).setInterpolator(DecelerateInterpolator(2.2f)).withEndAction { rest(v) }.start()
            }
        }
        more.animate().alpha(if (out) 0f else 1f).setDuration(200).start()
    }

    private fun rest(v: TileView) {
        v.rotationX = 0f; v.rotationY = 0f; v.alpha = 1f; v.scaleX = 1f; v.scaleY = 1f
        v.translationX = 0f; v.translationY = 0f; v.resetPivot()
    }

    fun restAll() { away = false; views.values.forEach { it.animate().cancel(); rest(it) }; more.alpha = 1f }

    // ---- live tiles ----

    private val beat = object : Runnable {
        override fun run() {
            if (editing == null && down == null && !away) {
                val (photos, others) = onScreen().filter { it.canAnimate }.partition { it.rolls }
                photos.forEach { it.tick() }
                others.randomOrNull()?.tick()
            }
            ui.postDelayed(this, 2400)
        }
    }

    fun setAlive(on: Boolean) { ui.removeCallbacks(beat); views.values.forEach { it.rest(!on) }; if (on) ui.postDelayed(beat, 1800) }

    override fun onDetachedFromWindow() { ui.removeCallbacksAndMessages(null); super.onDetachedFromWindow() }
}
