package app.tessera.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Bundle
import android.provider.BlockedNumberContract.BlockedNumbers
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Settings
import android.telecom.TelecomManager
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.roundToInt

/** Call history and speed dial. */
class PhoneActivity : PivotActivity() {
    override val over get() = Sims.carrier(this)
    private val rows by lazy { Rows({ LineRow(this, skin, R.drawable.g_phone) }, ::bindCall) }
    private var shown = ""
    private var strip: AppBar? = null
    private val refresh: () -> Unit = { update() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        update()
        History.listeners += refresh; People.listeners += refresh; AppRepo.listeners += refresh
    }
    override fun onDestroy() { History.listeners -= refresh; People.listeners -= refresh; AppRepo.listeners -= refresh; super.onDestroy() }
    override fun onStart() { super.onStart(); Defaults.sync(this); History.start(this); People.load(this); update() }
    override fun onStop() { History.seen(this); super.onStop() }

    /** Pages are only laid out afresh when they change shape; new calls just refill the list. */
    private fun update() {
        val fav = favourites()
        val now = "${History.allowed(this)} ${History.loaded} ${History.calls.isEmpty()} ${People.allowed(this)} ${Defaults.phone(this)} ${Defaults.refused} ${fav.map { it.person.key + it.number }}"
        rows.items = Num.group(History.calls)
        if (now != shown) { shown = now; rebuild() }
    }

    /** One line per starred person: their first number. */
    private fun favourites() = People.lines.filter { it.person.starred }.distinctBy { it.person.key }

    override fun pages(): List<Pair<String, View>> {
        val history: View = when {
            !History.allowed(this) -> notice("Make Tessera your phone app to call, answer and see your history here. You can switch back at any time.", "set as phone app") { Defaults.ask(this, Defaults.PHONE, 1) }.apply {
                addView(TextView(context).apply {
                    text = "just show my history and let me call from here"; textSize = 18f; typeface = LIGHT; setTextColor(skin.accent); setPadding(0, px(18), 0, px(18)); dips()
                    setOnClickListener { requestPermissions(arrayOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.CALL_PHONE, Manifest.permission.READ_PHONE_STATE), 2) }
                })
                denied()?.let { addView(it) }
            }
            !History.loaded -> notice("Loading\u2026")
            History.calls.isEmpty() -> notice("No calls yet.")
            else -> RecyclerView(this).apply { layoutManager = LinearLayoutManager(context); clipToPadding = false; setPadding(0, px(4), 0, px(16)); adapter = rows }
        }.let { v -> if (Defaults.phone(this) || !History.allowed(this)) v else under("Tessera isn't your phone app yet, so calls open in the other one. Tap to change that.", v) { Defaults.ask(this, Defaults.PHONE, 1) } }
        val fav = favourites()
        val speed: View = if (fav.isEmpty()) notice(if (People.allowed(this)) "Star people in your contacts and they'll be one tap away here." else "Allow contacts to see your favourites here.") else grid(fav)
        return listOf("history" to history, "speed dial" to speed)
    }

    override fun bar() = AppBar(this, skin).also { b ->
        strip = b
        val menu = buildList<Choice> {
            if (!Defaults.phone(this@PhoneActivity)) add("set as phone app" to { Defaults.ask(this@PhoneActivity, Defaults.PHONE, 1) })
            if (has(Manifest.permission.CALL_PHONE)) add("call voicemail" to { Sims.voicemail(this@PhoneActivity) })
            if (has(Manifest.permission.WRITE_CALL_LOG) && History.calls.isNotEmpty()) add("delete all history" to {
                confirm(skin, "Delete your whole call history? This can't be undone.", "Delete") { History.delete(this@PhoneActivity, null) }
            })
            if (Defaults.phone(this@PhoneActivity)) add("blocked numbers" to { runCatching { startActivity(getSystemService(TelecomManager::class.java).createManageBlockedNumbersIntent()) } })
            add("call settings" to { runCatching { startActivity(Intent(TelecomManager.ACTION_SHOW_CALL_SETTINGS)) } })
        }
        b.set(listOf(
            BarButton(R.drawable.g_keypad, "keypad") { startActivity(Intent(this, KeypadActivity::class.java)) },
            BarButton(R.drawable.g_people, "people") { startActivity(Intent(this, PeopleActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
        ), menu)
    }

    private fun bindCall(v: View, i: CallItem) = (v as LineRow).run {
        val line = if (i.hidden) null else People.who(i.number)
        val many = if (i.ids.size > 1) " (${i.ids.size})" else ""
        set(History.name(i), listOf(History.kind(i.type) + many, line?.kind.orEmpty()).filter { it.isNotBlank() }.joinToString(", "), Stamp.full(context, i.date), i.type == CallLog.Calls.MISSED_TYPE)
        square?.apply {
            contentDescription = "Call ${History.name(i)}"; alpha = if (i.hidden) 0.4f else 1f; isEnabled = !i.hidden
            setOnClickListener { Sims.call(this@PhoneActivity, skin, i.number) }
        }
        setOnClickListener { if (!i.hidden) CallerActivity.open(this@PhoneActivity, i.number) }
        setOnLongClickListener {
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            choose(skin, History.name(i), buildList {
                if (!i.hidden) { add("call" to { Sims.call(this@PhoneActivity, skin, i.number) }); add("text" to { People.text(this@PhoneActivity, i.number) }) }
                if (has(Manifest.permission.WRITE_CALL_LOG)) add("delete from history" to { History.delete(this@PhoneActivity, i.ids) })
            })
            true
        }
    }

    private fun grid(fav: List<Line>): View = RecyclerView(this).apply {
        layoutManager = GridLayoutManager(context, 3); clipToPadding = false; setPadding(px(16), px(6), px(8), px(16))
        adapter = Rows<Line>({
            FrameLayout(context).apply { setPadding(0, 0, px(8), px(8)); addView(FaceView(context, square = true, showName = true)); dips() }
        }, { v, l ->
            ((v as ViewGroup).getChildAt(0) as FaceView).bind(l.person); v.contentDescription = "Call ${l.person.name}"
            v.setOnClickListener { Sims.call(this@PhoneActivity, skin, l.number) }
            v.setOnLongClickListener { CallerActivity.open(this@PhoneActivity, l.number); true }
        }).apply { items = fav }
    }

    @Deprecated("Deprecated in Java")
    @SuppressLint("GestureBackNavigation")
    override fun onBackPressed() { if (strip?.close() != true) @Suppress("DEPRECATION") super.onBackPressed() }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) { super.onActivityResult(code, result, data); if (code == 1) { Defaults.answered(this, Defaults.PHONE); update() } }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(code, p, r)
        if (code != 2) return
        if (!History.allowed(this) && !shouldShowRequestPermissionRationale(Manifest.permission.READ_CALL_LOG)) {
            Toast.makeText(this, "Allow Call logs and Phone under Permissions", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        } else { History.start(this); update() }
    }
}

/** Twelve square keys. Digits act on touch, not on release, so tones follow the finger. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class KeypadView(ctx: Context, skin: Skin, high: Int, private val down: (Char) -> Unit, private val up: () -> Unit = {}, private val hold: (Char) -> Boolean = { false }) : LinearLayout(ctx) {
    private val dp = resources.displayMetrics.density

    init {
        orientation = VERTICAL
        val gap = (2 * dp).roundToInt()
        val letters = mapOf('1' to "", '2' to "ABC", '3' to "DEF", '4' to "GHI", '5' to "JKL", '6' to "MNO", '7' to "PQRS", '8' to "TUV", '9' to "WXYZ", '0' to "+")
        for (r in listOf("123", "456", "789", "*0#")) addView(LinearLayout(ctx).apply {
            for (c in r) addView(LinearLayout(ctx).apply {
                orientation = VERTICAL; gravity = Gravity.CENTER; setBackgroundColor(skin.faint)
                contentDescription = when (c) { '*' -> "star"; '#' -> "hash"; else -> c.toString() }
                addView(TextView(ctx).apply { text = c.toString(); textSize = 30f; typeface = LIGHT; setTextColor(skin.fg); includeFontPadding = false; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }, LayoutParams(-2, -2))
                addView(TextView(ctx).apply { text = letters[c].orEmpty(); textSize = 11f; typeface = PLAIN; setTextColor(skin.dim); includeFontPadding = false; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }, LayoutParams(-2, -2))
                val held = Runnable { if (hold(c)) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
                setOnTouchListener { v, e ->
                    when (e.actionMasked) {
                        MotionEvent.ACTION_DOWN -> { setBackgroundColor(skin.accent); performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); down(c); v.postDelayed(held, ViewConfiguration.getLongPressTimeout().toLong()) }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { setBackgroundColor(skin.faint); v.removeCallbacks(held); up() }
                    }
                    true
                }
                setOnClickListener { down(c); up() } // screen readers click instead of touching
            }, LayoutParams(0, -1, 1f).apply { setMargins(gap, gap, gap, gap) })
        }, LayoutParams(-1, high))
    }
}

/** The dialler. Other apps' "call this number" links open here with the number filled in. */
class KeypadActivity : ColumnActivity() {
    private var typed = ""
    private lateinit var field: TextView
    private lateinit var found: LinearLayout
    private var tones: ToneGenerator? = null
    private val onPeople: () -> Unit = { show() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        typed = state?.getString("typed") ?: given(intent)
        lay {
            addView(words(Sims.carrier(context), 14f, skin.fg, PLAIN).apply { setPadding(px(20), px(14), px(20), 0) })
            found = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.BOTTOM }
            addView(found, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(px(20), px(6), px(6), px(6))
                field = words("", 40f, skin.fg).apply {
                    ellipsize = android.text.TextUtils.TruncateAt.START; minHeight = px(52); gravity = Gravity.CENTER_VERTICAL
                    setAutoSizeTextTypeUniformWithConfiguration(22, 40, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                    setOnLongClickListener { paste(); true }
                }
                addView(field, LinearLayout.LayoutParams(0, px(56), 1f))
                addView(ImageView(context).apply {
                    setImageResource(R.drawable.k_delete); setColorFilter(skin.fg); setPadding(px(14), px(14), px(14), px(14)); contentDescription = "Delete"; dips()
                    setOnClickListener { typed = typed.dropLast(1); show() }
                    setOnLongClickListener { typed = ""; show(); true }
                }, LinearLayout.LayoutParams(px(56), px(56)))
            })
            val high = (resources.displayMetrics.heightPixels * 0.095f).roundToInt().coerceAtMost(px(84))
            addView(KeypadView(context, skin, high, ::press, hold = ::held), LinearLayout.LayoutParams(-1, -2).apply { marginStart = px(14); marginEnd = px(14) })
            addView(LinearLayout(context).apply {
                setPadding(px(16), px(8), px(16), px(14))
                fun big(s: String, color: Int, ink: Int, tap: () -> Unit) = words(s, 21f, ink).apply {
                    gravity = Gravity.CENTER; setBackgroundColor(color); dips(); setOnClickListener { tap() }
                }
                addView(big("call", skin.accent, android.graphics.Color.WHITE) { call(false) }.apply { setOnLongClickListener { call(true); true } }, LinearLayout.LayoutParams(0, px(56), 1f).apply { marginEnd = px(8) })
                addView(big("save", skin.faint, skin.fg) { save() }, LinearLayout.LayoutParams(0, px(56), 1f))
            })
        }
        People.listeners += onPeople
        People.load(this)
        show()
    }

    override fun onNewIntent(i: Intent?) { super.onNewIntent(i); i?.let { val n = given(it); if (n.isNotEmpty()) { typed = n; show() } } }
    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putString("typed", typed) }
    override fun onStart() { super.onStart(); tones = runCatching { ToneGenerator(AudioManager.STREAM_DTMF, 70) }.getOrNull() }
    override fun onStop() { tones?.release(); tones = null; super.onStop() }
    override fun onDestroy() { People.listeners -= onPeople; super.onDestroy() }

    private fun given(i: Intent) = i.data?.takeIf { it.scheme == "tel" }?.schemeSpecificPart?.let(Num::clean).orEmpty()

    private fun press(c: Char) {
        typed += c
        if (Settings.System.getInt(contentResolver, Settings.System.DTMF_TONE_WHEN_DIALING, 1) == 1) tones?.startTone(TONES.getValue(c), 130)
        if (Sims.special(this, typed)) typed = ""
        show()
    }

    /** Holding 0 makes a plus; holding 1 on an empty line rings voicemail. */
    private fun held(c: Char): Boolean = when {
        c == '0' && typed.endsWith("0") -> { typed = typed.dropLast(1) + "+"; show(); true }
        c == '1' && typed == "1" && has(Manifest.permission.CALL_PHONE) -> { typed = ""; show(); Sims.voicemail(this); true }
        else -> false
    }

    private fun paste() {
        val s = getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        val n = Num.clean(s)
        if (n.length in 2..24) { typed = n; show() } else Toast.makeText(this, "No phone number copied", Toast.LENGTH_SHORT).show()
    }

    private fun show() {
        field.text = if (typed.any { it == '*' || it == '#' || it == ',' || it == ';' }) typed else People.pretty(typed)
        field.contentDescription = if (typed.isEmpty()) "Number, hold to paste" else typed.toList().joinToString(" ")
        found.removeAllViews()
        if (typed.length < 2) return
        val hits = People.lines.filter { Num.spells(it.person.name, typed) || it.number.filter(Char::isDigit).contains(typed.trimStart('+')) }
            .sortedBy { if (it.person.starred) 0 else 1 }.take(3)
        for (l in hits) found.addView(LineRow(this, skin).apply {
            set(l.person.name, listOf(l.kind, l.number).filter { it.isNotBlank() }.joinToString("  "), "", false)
            setOnClickListener { typed = Num.clean(l.number); show() }
        })
    }

    private fun call(pick: Boolean) {
        if (typed.isEmpty()) { // like most phones: the first press brings back the last number
            History.calls.firstOrNull { it.type == CallLog.Calls.OUTGOING_TYPE && !it.hidden }?.let { typed = it.number; show() }
            return
        }
        Sims.call(this, skin, typed, pick)
    }

    private fun save() {
        if (typed.isEmpty()) return
        runCatching { startActivity(Intent(Intent.ACTION_INSERT_OR_EDIT).setType(ContactsContract.Contacts.CONTENT_ITEM_TYPE).putExtra(ContactsContract.Intents.Insert.PHONE, typed)) }
            .onFailure { Toast.makeText(this, "No contacts app found", Toast.LENGTH_SHORT).show() }
    }

    private companion object {
        val TONES = mapOf(
            '0' to ToneGenerator.TONE_DTMF_0, '1' to ToneGenerator.TONE_DTMF_1, '2' to ToneGenerator.TONE_DTMF_2, '3' to ToneGenerator.TONE_DTMF_3, '4' to ToneGenerator.TONE_DTMF_4, '5' to ToneGenerator.TONE_DTMF_5,
            '6' to ToneGenerator.TONE_DTMF_6, '7' to ToneGenerator.TONE_DTMF_7, '8' to ToneGenerator.TONE_DTMF_8, '9' to ToneGenerator.TONE_DTMF_9, '*' to ToneGenerator.TONE_DTMF_S, '#' to ToneGenerator.TONE_DTMF_P,
        )
    }
}

/** Everything about one number: call, text, save, block, and past calls. */
class CallerActivity : PageActivity() {
    private val number get() = intent.getStringExtra("number").orEmpty()
    private val refresh: () -> Unit = { if (!isDestroyed) render() }

    override fun onCreate(state: Bundle?) { super.onCreate(state); History.listeners += refresh; People.listeners += refresh }
    override fun onNewIntent(i: Intent?) { super.onNewIntent(i); intent = i }
    override fun onStart() { super.onStart(); render() }
    override fun onDestroy() { History.listeners -= refresh; People.listeners -= refresh; super.onDestroy() }

    override fun build() {
        val line = People.who(number)
        heading("PHONE", line?.person?.name ?: People.pretty(number))
        line?.let { l -> body.addView(FaceView(this).apply { bind(l.person) }, LinearLayout.LayoutParams(px(150), px(150)).apply { topMargin = px(18); bottomMargin = px(10) }) }
        action("call ${line?.kind.orEmpty()}".trim(), People.pretty(number)) { Sims.call(this, skin, number) }
        if (Sims.calling(this).size > 1) action("call with another SIM", "choose which one") { Sims.call(this, skin, number, pick = true) }
        if (Num.canReply(number)) action("text", People.pretty(number)) { People.text(this, number) }
        if (line != null) action("contact", "photo, other numbers and pin to start") { startActivity(Intent(this, PersonActivity::class.java).putExtra("key", line.person.key)) }
        else action("save", "add this number to your contacts") {
            runCatching { startActivity(Intent(Intent.ACTION_INSERT_OR_EDIT).setType(ContactsContract.Contacts.CONTENT_ITEM_TYPE).putExtra(ContactsContract.Intents.Insert.PHONE, number)) }
        }
        val past = History.calls.filter { !it.hidden && Num.key(it.number) == Num.key(number) }
        if (past.isNotEmpty()) {
            section("calls")
            for (c in past.take(40)) body.addView(labels(History.kind(c.type), Stamp.full(this, c.date) + if (c.seconds > 0) "  \u00b7  ${Num.length(c.seconds)}" else "").apply { setPadding(0, px(6), 0, px(6)) })
        }
        section("more")
        if (Defaults.phone(this) || Defaults.texts(this)) action("block this number", "no calls or texts from it. Undo this under blocked numbers") {
            confirm(skin, "Block ${line?.person?.name ?: number}?", "Block") { say(if (block(this, number)) "Blocked" else "Couldn't block that number") }
        }
        if (past.isNotEmpty() && has(Manifest.permission.WRITE_CALL_LOG)) action("delete these calls", "from your history") {
            confirm(skin, "Delete ${past.size} ${if (past.size == 1) "call" else "calls"} from your history? This can't be undone.", "Delete") { History.delete(this, past.flatMap { it.ids }) }
        }
    }

    companion object {
        fun open(c: Context, number: String) = c.startActivity(Intent(c, CallerActivity::class.java).putExtra("number", number))
        fun block(c: Context, number: String) = runCatching {
            c.contentResolver.insert(BlockedNumbers.CONTENT_URI, android.content.ContentValues().apply { put(BlockedNumbers.COLUMN_ORIGINAL_NUMBER, number) }) != null
        }.getOrDefault(false)
    }
}
