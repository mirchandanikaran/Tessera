package app.tessera.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.TextPaint
import android.util.SparseArray
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.view.textservice.SentenceSuggestionsInfo
import android.view.textservice.SpellCheckerSession
import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import android.view.textservice.TextServicesManager
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A flat, square keyboard. What you type goes straight to the app you're typing in: nothing is kept, logged
 * or sent. Suggestions come from the phone's own spell checker, and are off wherever an app asks for that.
 */
class Keyboard : InputMethodService(), SpellCheckerSession.SpellCheckerSessionListener {
    private var view: KeysView? = null
    private var checker: SpellCheckerSession? = null
    private var suggest = false
    private var sequence = 0
    private var asked = 0
    private val ui = Handler(Looper.getMainLooper())
    private val ask = Runnable { askForWords() }

    override fun onCreateInputView(): View = KeysView(this).also { view = it }
    override fun onEvaluateFullscreenMode() = false

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        val kind = info.inputType and InputType.TYPE_MASK_CLASS
        val shape = info.inputType and InputType.TYPE_MASK_VARIATION
        val text = kind == InputType.TYPE_CLASS_TEXT
        val secret = (text && shape in listOf(InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) ||
            (kind == InputType.TYPE_CLASS_NUMBER && shape == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        val address = text && shape in listOf(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS)
        val link = text && shape == InputType.TYPE_TEXT_VARIATION_URI
        suggest = text && !secret && !address && !link &&
            info.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS == 0 && info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING == 0
        view?.start(
            if (kind == InputType.TYPE_CLASS_PHONE || kind == InputType.TYPE_CLASS_NUMBER) Board.PAD else if (kind == InputType.TYPE_CLASS_DATETIME) Board.SYMBOLS else Board.LETTERS,
            if (address) "@" else if (link) "/" else ",", kind == InputType.TYPE_CLASS_PHONE, secret, actionIcon(info),
        )
        checker?.close()
        checker = if (suggest) runCatching {
            getSystemService(TextServicesManager::class.java)?.newSpellCheckerSession(
                SpellCheckerSession.SpellCheckerSessionParams.Builder().setLocale(Locale.getDefault()).setSupportedAttributes(
                    SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY or SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO or
                        SuggestionsInfo.RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS or SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_GRAMMAR_ERROR,
                ).build(), mainExecutor, this)
        }.getOrNull() else null
        caps(); refresh()
    }

    override fun onFinishInputView(finishing: Boolean) {
        super.onFinishInputView(finishing)
        ui.removeCallbacks(ask); view?.letGo()
        checker?.close(); checker = null
    }

    override fun onUpdateSelection(os: Int, oe: Int, ns: Int, ne: Int, cs: Int, ce: Int) {
        super.onUpdateSelection(os, oe, ns, ne, cs, ce)
        caps(); refresh()
    }

    private fun actionIcon(i: EditorInfo): Int = when (if (i.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) 0 else i.imeOptions and EditorInfo.IME_MASK_ACTION) {
        EditorInfo.IME_ACTION_SEARCH -> R.drawable.g_search
        EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_SEND, EditorInfo.IME_ACTION_NEXT, EditorInfo.IME_ACTION_DONE -> R.drawable.g_arrow
        else -> R.drawable.k_enter
    }

    // ---- typing ----

    private fun before(n: Int) = currentInputConnection?.getTextBeforeCursor(n, 0)?.toString().orEmpty()
    private fun caps() {
        val i = currentInputEditorInfo ?: return
        view?.auto(i.inputType != 0 && (currentInputConnection?.getCursorCapsMode(i.inputType) ?: 0) != 0)
    }

    fun type(s: String) { currentInputConnection?.commitText(s, 1) }

    fun space() {
        val ic = currentInputConnection ?: return
        if (suggest && Typing.endsSentence(before(2))) {
            ic.beginBatchEdit(); ic.deleteSurroundingText(1, 0); ic.commitText(". ", 1); ic.endBatchEdit()
        } else ic.commitText(" ", 1)
    }

    fun delete() = sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)

    fun enter() {
        val i = currentInputEditorInfo
        val act = i.imeOptions and EditorInfo.IME_MASK_ACTION
        if (i.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION == 0 && act != EditorInfo.IME_ACTION_NONE && act != EditorInfo.IME_ACTION_UNSPECIFIED)
            currentInputConnection?.performEditorAction(act)
        else sendKeyChar('\n')
    }

    fun switch() = getSystemService(InputMethodManager::class.java).showInputMethodPicker()

    // ---- suggestions ----

    private fun refresh() { ui.removeCallbacks(ask); if (suggest) ui.postDelayed(ask, 110) else view?.words = emptyList() }

    private fun askForWords() {
        val text = before(160)
        sequence++
        if (Typing.word(text).length < 2) { view?.words = emptyList(); return }
        // The whole sentence, because checkers judge a word by the ones around it.
        val line = Typing.sentence(text)
        asked = line.length
        runCatching { checker?.getSentenceSuggestions(arrayOf(TextInfo(line, 0, line.length, 0, sequence)), 6) }
    }

    override fun onGetSentenceSuggestions(r: Array<out SentenceSuggestionsInfo>?) {
        val all = r?.firstOrNull() ?: return
        // Only the word at the cursor matters: the one that ends where the text we sent ends.
        val i = (0 until all.suggestionsCount).lastOrNull { all.getOffsetAt(it) + all.getLengthAt(it) == asked } ?: return
        val s = all.getSuggestionsInfoAt(i)
        ui.post { show(s) }
    }

    @Deprecated("Deprecated in Java")
    override fun onGetSuggestions(r: Array<out SuggestionsInfo>?) = Unit

    private fun show(s: SuggestionsInfo) {
        if (s.sequence != sequence) return // you've typed on since
        val w = Typing.word(before(48))
        view?.words = (0 until s.suggestionsCount.coerceAtLeast(0)).map { Typing.match(w, s.getSuggestionAt(it)) }.filter { it != w }.distinct()
    }

    fun take(word: String) {
        val ic = currentInputConnection ?: return
        val w = Typing.word(before(48))
        ic.beginBatchEdit(); ic.deleteSurroundingText(w.length, 0); ic.commitText("$word ", 1); ic.endBatchEdit()
        view?.words = emptyList()
    }
}

/** Draws the keys itself, so quick typing with overlapping thumbs stays smooth. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
private class KeysView(private val ime: Keyboard) : View(ime) {
    private class Spot(val key: Key, val box: RectF)
    private class Press(var spot: Spot, val x: Float) { var alts = ""; var pick = 0; var done = false }

    private val dp = resources.displayMetrics.density
    private val ui = Handler(Looper.getMainLooper())
    private var skin = Prefs.skin()
    private var board = Board.LETTERS
    private var home = Board.LETTERS
    private var comma = ","
    private var phone = false
    private var secret = false
    private var action = R.drawable.k_enter
    private var spots: List<List<Spot>> = emptyList()
    private val presses = SparseArray<Press>()

    private var shift = false
    private var lock = false
    private var byHand = false
    private var lastShift = 0L

    var words: List<String> = emptyList()
        set(v) { if (v != field) { field = v; invalidate() } }
    private var wordBoxes: List<Pair<String, RectF>> = emptyList()
    private var wordDown: String? = null

    private var low = 0
    private val strip get() = 42 * dp
    private val rowH get() = (if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) 42 else 54) * dp
    private val gap = 2.5f * dp

    private val fill = Paint()
    private val type = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val back get() = if (skin.isDark) 0xFF18181A.toInt() else 0xFFD3D3D7.toInt()
    private val plate get() = if (skin.isDark) 0xFF3B3B40.toInt() else Color.WHITE
    private val quiet get() = if (skin.isDark) 0xFF28282B.toInt() else 0xFFBBBBC1.toInt()

    init {
        isHapticFeedbackEnabled = true
    }

    /**
     * Keeps the bottom row clear of Android's gesture line. Keyboard windows aren't reliably told about it, so
     * compare where this view ends with where that area starts; it comes to nothing if Android already left room.
     */
    private fun clearGestures() {
        val m = ime.getSystemService(android.view.WindowManager::class.java).currentWindowMetrics
        // Many phones also draw "hide" and "switch keyboard" icons there, which make the area taller than the gesture line.
        val icons = rootWindowInsets?.getInsets(WindowInsets.Type.systemBars())?.bottom ?: 0
        val nav = maxOf(icons, m.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom, KeyService.low)
        val at = IntArray(2); getLocationOnScreen(at)
        val b = (at[1] + height - (m.bounds.bottom - nav)).coerceIn(0, nav)
        if (b != low) { low = b; requestLayout() }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) { super.onLayout(changed, l, t, r, b); post { if (isAttachedToWindow && height > 0) clearGestures() } }

    fun start(b: Board, comma: String, phone: Boolean, secret: Boolean, action: Int) {
        skin = Prefs.skin()
        home = b; board = b; this.comma = comma; this.phone = phone; this.secret = secret; this.action = action
        shift = false; lock = false; byHand = false; words = emptyList(); emojiY = 0f
        letGo(); arrange(); requestLayout()
    }

    fun auto(on: Boolean) { if (!lock && !byHand && on != shift) { shift = on; invalidate() } }
    fun letGo() { presses.clear(); ui.removeCallbacksAndMessages(null); wordDown = null; invalidate() }

    // ---- layout ----

    override fun onMeasure(ws: Int, hs: Int) = setMeasuredDimension(MeasureSpec.getSize(ws), (strip + rowH * 4 + 6 * dp + low).roundToInt())
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = arrange()

    private fun arrange() {
        if (width == 0) return
        val rows = Typing.rows(board, comma, phone)
        val side = 3 * dp
        val units = if (board == Board.PAD) 4f else 10f
        val unit = (width - 2 * side) / units
        spots = rows.mapIndexed { r, keys ->
            var x = side + (units - keys.sumOf { it.weight.toDouble() }.toFloat()) / 2 * unit
            val top = strip + (if (board == Board.EMOJI) 3 else r) * rowH
            keys.map { k -> Spot(k, RectF(x + gap, top + gap, x + k.weight * unit - gap, top + rowH - gap)).also { x += k.weight * unit } }
        }
        invalidate()
    }

    /** Nearest key, so the gaps between keys still count. */
    private fun at(x: Float, y: Float): Spot? {
        val row = spots.minByOrNull { abs((it[0].box.top + it[0].box.bottom) / 2 - y) } ?: return null
        return row.minByOrNull { if (x < it.box.left) it.box.left - x else if (x > it.box.right) x - it.box.right else 0f }
    }

    // ---- drawing ----

    private fun shown(k: Key) = if (board == Board.LETTERS && (shift || lock)) k.out.uppercase() else k.out

    private fun icon(c: Canvas, res: Int, b: RectF, color: Int) {
        val s = 23 * dp
        context.getDrawable(res)?.mutate()?.apply {
            setTint(color)
            setBounds((b.centerX() - s / 2).toInt(), (b.centerY() - s / 2).toInt(), (b.centerX() + s / 2).toInt(), (b.centerY() + s / 2).toInt()); draw(c)
        }
    }

    private fun label(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int) {
        type.typeface = PLAIN; type.textSize = size * dp; type.color = color
        c.drawText(s, x, y - (type.ascent() + type.descent()) / 2, type)
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(back)
        if (board == Board.EMOJI) drawEmoji(c) else drawWords(c)
        val held = (0 until presses.size()).map { presses.valueAt(it).spot }
        for (row in spots) for (s in row) {
            val k = s.key; val on = s in held && k.kind != KeyKind.CHAR
            val special = k.kind != KeyKind.CHAR && k.kind != KeyKind.SPACE
            fill.color = if (on) skin.accent else if (special) quiet else plate
            c.drawRect(s.box, fill)
            val ink = if (on) Color.WHITE else skin.fg
            when (k.kind) {
                KeyKind.CHAR -> label(c, shown(k), s.box.centerX(), s.box.centerY(), 23f, ink)
                KeyKind.SHIFT -> icon(c, if (lock) R.drawable.k_caps else if (shift) R.drawable.k_shift_on else R.drawable.k_shift, s.box, ink)
                KeyKind.DELETE -> icon(c, R.drawable.k_delete, s.box, ink)
                KeyKind.ENTER -> icon(c, action, s.box, ink)
                KeyKind.PAGE -> if (k.goes == Board.EMOJI) icon(c, R.drawable.k_smile, s.box, ink) else label(c, k.out, s.box.centerX(), s.box.centerY(), 16f, ink)
                KeyKind.SPACE -> Unit
            }
        }
        for (i in 0 until presses.size()) presses.valueAt(i).let { if (!it.done && it.spot.key.kind == KeyKind.CHAR) pop(c, it) }
    }

    /** The pressed letter jumps up above your thumb in your accent colour. */
    private fun pop(c: Canvas, p: Press) {
        val b = p.spot.box
        if (p.alts.isEmpty()) {
            if (secret) return // nobody should read a password over your shoulder
            val w = maxOf(b.width(), 46 * dp); val x = (b.centerX() - w / 2).coerceIn(0f, width - w); val y = (b.top - 58 * dp).coerceAtLeast(0f)
            fill.color = skin.accent
            c.drawRect(x, y, x + w, y + 56 * dp, fill)
            label(c, shown(p.spot.key), x + w / 2, y + 28 * dp, 32f, Color.WHITE)
        } else {
            val (x, y, w) = altBox(p)
            p.alts.forEachIndexed { i, ch ->
                fill.color = if (i == p.pick) skin.accent else quiet
                c.drawRect(x + i * w, y, x + (i + 1) * w, y + 50 * dp, fill)
                label(c, ch.toString(), x + (i + 0.5f) * w, y + 25 * dp, 25f, if (i == p.pick) Color.WHITE else skin.fg)
            }
        }
    }

    private fun altBox(p: Press): Triple<Float, Float, Float> {
        val w = 42 * dp; val all = w * p.alts.length
        return Triple((p.spot.box.centerX() - w / 2).coerceIn(0f, (width - all).coerceAtLeast(0f)), (p.spot.box.top - 54 * dp).coerceAtLeast(0f), w)
    }

    private fun drawWords(c: Canvas) {
        val out = ArrayList<Pair<String, RectF>>()
        type.typeface = PLAIN; type.textSize = 18 * dp
        var x = 8 * dp
        for (w in words) {
            val wide = type.measureText(w) + 24 * dp
            if (x + wide > width) break
            val box = RectF(x, 0f, x + wide, strip); out += w to box
            if (w == wordDown) { fill.color = skin.accent; c.drawRect(box, fill) }
            label(c, w, box.centerX(), box.centerY(), 18f, if (w == wordDown) Color.WHITE else skin.fg)
            x += wide
        }
        wordBoxes = out
    }

    // ---- emoji ----

    private var emojiY = 0f
    private var emojiFrom = -1f
    private var emojiStart = 0f
    private var emojiMoved = false
    private val across = 8
    private val emojiArea get() = strip + 3 * rowH
    private val emojiCell get() = width / across.toFloat()
    private val emojiMax get() = ((Typing.EMOJI.size + across - 1) / across * emojiCell - emojiArea).coerceAtLeast(0f)

    private fun drawEmoji(c: Canvas) {
        c.save(); c.clipRect(0f, 0f, width.toFloat(), emojiArea)
        Typing.EMOJI.forEachIndexed { i, e ->
            val y = (i / across + 0.5f) * emojiCell - emojiY
            if (y > -emojiCell && y < emojiArea + emojiCell) label(c, e, (i % across + 0.5f) * emojiCell, y, 27f, Color.BLACK)
        }
        c.restore()
    }

    // ---- touch ----

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val i = e.actionIndex; val x = e.getX(i); val y = e.getY(i)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (board == Board.EMOJI && y < emojiArea) { emojiFrom = y; emojiStart = emojiY; emojiMoved = false; return true }
                if (y < strip - 6 * dp && wordBoxes.isNotEmpty()) { wordDown = wordBoxes.firstOrNull { it.second.contains(x, y) }?.first; invalidate(); return true }
                // The next thumb landing finishes the last one's letter, in the right order.
                for (n in 0 until presses.size()) presses.valueAt(n).let { finish(it); it.done = true }
                at(x, y)?.let { press(e.getPointerId(i), it, x) }
            }
            MotionEvent.ACTION_MOVE -> {
                if (emojiFrom >= 0) {
                    if (abs(e.y - emojiFrom) > ViewConfiguration.get(context).scaledTouchSlop) emojiMoved = true
                    if (emojiMoved) { emojiY = (emojiStart + emojiFrom - e.y).coerceIn(0f, emojiMax); invalidate() }
                    return true
                }
                for (n in 0 until e.pointerCount) presses[e.getPointerId(n)]?.let { slide(it, e.getX(n), e.getY(n)) }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                if (emojiFrom >= 0) {
                    if (!emojiMoved) Typing.EMOJI.getOrNull(((y + emojiY) / emojiCell).toInt() * across + (x / emojiCell).toInt().coerceIn(0, across - 1))?.let { tick(); ime.type(it) }
                    emojiFrom = -1f; return true
                }
                wordDown?.let { w -> if (wordBoxes.any { it.first == w && it.second.contains(x, y) }) { tick(); ime.take(w) } }
                wordDown = null
                presses[e.getPointerId(i)]?.let { presses.remove(e.getPointerId(i)); if (!it.done) finish(it) }
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { emojiFrom = -1f; letGo() }
        }
        return true
    }

    private fun tick() = performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)

    private fun press(id: Int, s: Spot, x: Float) {
        tick()
        val p = Press(s, x)
        presses.put(id, p)
        val wait = ViewConfiguration.getLongPressTimeout().toLong()
        when (s.key.kind) {
            KeyKind.SHIFT -> {
                val now = System.currentTimeMillis()
                if (lock) { lock = false; shift = false; byHand = false }
                else if (now - lastShift < 320) { lock = true; shift = true }
                else { shift = !shift; byHand = true }
                lastShift = now
            }
            KeyKind.DELETE -> { ime.delete(); ui.postDelayed(object : Runnable { override fun run() { if (holds(p)) { ime.delete(); ui.postDelayed(this, 45) } } }, wait) }
            KeyKind.SPACE -> ui.postDelayed({ if (holds(p)) { p.done = true; ime.switch() } }, wait + 200)
            KeyKind.CHAR -> if (s.key.alts.isNotEmpty()) ui.postDelayed({
                if (holds(p) && !p.done && p.spot === s) { p.alts = if (shift || lock) s.key.alts.map { it.uppercaseChar() }.joinToString("") else s.key.alts; tick(); invalidate() }
            }, wait)
            else -> Unit
        }
        invalidate()
    }

    private fun holds(p: Press) = presses.indexOfValue(p) >= 0

    private fun slide(p: Press, x: Float, y: Float) {
        if (p.done) return
        if (p.alts.isNotEmpty()) {
            val (left, _, w) = altBox(p)
            val n = ((x - left) / w).toInt().coerceIn(p.alts.indices)
            if (n != p.pick) { p.pick = n; invalidate() }
            return
        }
        if (p.spot.key.kind != KeyKind.CHAR) return
        val s = at(x, y) ?: return
        if (s !== p.spot && s.key.kind == KeyKind.CHAR && !p.spot.box.contains(x, p.spot.box.centerY()).and(abs(y - p.spot.box.centerY()) < rowH * 0.8f)) { p.spot = s; invalidate() }
    }

    private fun finish(p: Press) {
        if (p.done) return
        val k = p.spot.key
        when (k.kind) {
            KeyKind.CHAR -> { ime.type(if (p.alts.isNotEmpty()) p.alts[p.pick].toString() else shown(k)); if (!lock) { shift = false; byHand = false } }
            KeyKind.SPACE -> ime.space()
            KeyKind.ENTER -> ime.enter()
            KeyKind.PAGE -> { board = k.goes ?: home; arrange() }
            else -> Unit
        }
        invalidate()
    }

    override fun onDetachedFromWindow() { letGo(); super.onDetachedFromWindow() }
}
