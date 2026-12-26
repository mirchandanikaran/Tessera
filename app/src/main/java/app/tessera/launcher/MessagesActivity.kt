package app.tessera.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.telephony.SmsManager
import android.telephony.SmsMessage
import android.text.InputType
import android.text.util.Linkify
import android.util.LruCache
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/** Every conversation, newest first. */
class MessagesActivity : PivotActivity() {
    override val over = "MESSAGING"
    private val every by lazy { Rows({ LineRow(this, skin) }, ::bindChat) }
    private val known by lazy { Rows({ LineRow(this, skin) }, ::bindChat) }
    private var shown = ""
    private var strip: AppBar? = null
    private val refresh: () -> Unit = { update() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        update()
        Texts.listeners += refresh; People.listeners += refresh; AppRepo.listeners += refresh
    }
    override fun onDestroy() { Texts.listeners -= refresh; People.listeners -= refresh; AppRepo.listeners -= refresh; super.onDestroy() }
    override fun onStart() { super.onStart(); Defaults.sync(this); Texts.start(this); People.load(this); update() }

    private fun update() {
        every.items = Texts.chats
        known.items = Texts.chats.filter { it.known }
        val now = "${Texts.allowed(this)} ${Texts.loaded} ${every.items.isEmpty()} ${known.items.isEmpty()} ${Defaults.texts(this)} ${Defaults.refused}"
        if (now != shown) { shown = now; rebuild() }
    }

    override fun pages(): List<Pair<String, View>> {
        if (!Texts.allowed(this)) return listOf("threads" to notice("Make Tessera your SMS app to read, send and receive texts here. You can switch back at any time.\n\nIt handles plain texts only. Picture messages and RCS chats, such as the ones in Google Messages, need another app.", "set as SMS app") { Defaults.ask(this, Defaults.TEXTS, 1) }.apply {
            addView(TextView(context).apply {
                text = "just let me read and send from here"; textSize = 18f; typeface = LIGHT; setTextColor(skin.accent); setPadding(0, px(18), 0, px(18)); dips()
                setOnClickListener { requestPermissions(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS, Manifest.permission.READ_PHONE_STATE), 2) }
            })
            denied()?.let { addView(it) }
        })
        if (!Texts.loaded) return listOf("threads" to notice("Loading\u2026"))
        fun page(r: Rows<Chat>, none: String): View = if (r.items.isEmpty()) notice(none) else RecyclerView(this).apply { layoutManager = LinearLayoutManager(context); clipToPadding = false; setPadding(0, px(4), 0, px(16)); itemAnimator = null; adapter = r }
        return listOf("threads" to page(every, "No messages yet.").let { v -> if (Defaults.texts(this)) v else under("Tessera isn't your SMS app yet, so new texts won't show up as notices here. Tap to change that.", v) { Defaults.ask(this, Defaults.TEXTS, 1) } }, "contacts" to page(known, "Texts from people in your contacts appear here."))
    }

    override fun bar() = AppBar(this, skin).also { b ->
        strip = b
        b.set(listOf(BarButton(R.drawable.g_add, "new") { startActivity(Intent(this, PickActivity::class.java)) }), buildList {
            if (!Defaults.texts(this@MessagesActivity)) add("set as SMS app" to { Defaults.ask(this@MessagesActivity, Defaults.TEXTS, 1) })
            else add("notification settings" to { startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) })
        })
    }

    private fun bindChat(v: View, t: Chat) = (v as LineRow).run {
        set(t.title, t.snippet.replace('\n', ' '), Stamp.short(context, t.date), t.unread)
        setOnClickListener { startActivity(Intent(context, ChatActivity::class.java).putExtra("chat", t.id)) }
        setOnLongClickListener {
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            val mine = Defaults.texts(this@MessagesActivity)
            choose(skin, t.title, buildList {
                add("open" to { startActivity(Intent(context, ChatActivity::class.java).putExtra("chat", t.id)) })
                if (mine && t.unread) add("mark as read" to { Texts.read(context, t.id) })
                if (mine) add("delete thread" to { confirm(skin, "Delete every message with ${t.title}? This can't be undone.", "Delete") { Texts.deleteChat(context, t.id) } })
            })
            true
        }
    }

    @Deprecated("Deprecated in Java")
    @SuppressLint("GestureBackNavigation")
    override fun onBackPressed() { if (strip?.close() != true) @Suppress("DEPRECATION") super.onBackPressed() }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) { super.onActivityResult(code, result, data); if (code == 1) { Defaults.answered(this, Defaults.TEXTS); update() } }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(code, p, r)
        if (code != 2) return
        if (!Texts.allowed(this) && !shouldShowRequestPermissionRationale(Manifest.permission.READ_SMS)) {
            Toast.makeText(this, "Allow SMS under Permissions", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        } else { Texts.start(this); update() }
    }
}

/** A flat square bubble with a small corner pointing at whoever said it. */
class BubbleShape(private val color: Int, private val mine: Boolean, private val tail: Float) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = this@BubbleShape.color }
    private val path = Path()
    override fun draw(c: Canvas) {
        val b = bounds; val l = b.left.toFloat(); val t = b.top.toFloat(); val r = b.right.toFloat(); val m = b.bottom.toFloat()
        path.rewind()
        if (mine) { c.drawRect(l, t, r, m - tail, p); path.moveTo(r - tail * 2.6f, m - tail); path.lineTo(r - tail * 1.4f, m - tail); path.lineTo(r - tail * 1.4f, m) }
        else { c.drawRect(l, t + tail, r, m, p); path.moveTo(l + tail * 1.4f, t); path.lineTo(l + tail * 1.4f, t + tail); path.lineTo(l + tail * 2.6f, t + tail) }
        path.close(); c.drawPath(path, p)
    }
    override fun setAlpha(a: Int) { p.alpha = a }
    override fun setColorFilter(f: ColorFilter?) { p.colorFilter = f }
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** One conversation. "Text this number" links from other apps open here too; nothing is sent until the owner taps send. */
class ChatActivity : ColumnActivity() {
    private var chat = 0L
    private var number = ""
    private var numbers: List<String> = emptyList()
    private var sim = -1
    private var sims: List<Sim> = emptyList()
    private var limit = 200
    private var more = false
    private lateinit var title: TextView
    private lateinit var sub: TextView
    private lateinit var list: RecyclerView
    private lateinit var field: EditText
    private lateinit var count: TextView
    private val rows by lazy { Rows(::bubble, ::bindMsg) }
    private val refresh: () -> Unit = { fetch() }
    private val names: () -> Unit = { head(); rows.items = rows.items }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        bar = AppBar(this, skin)
        lay {
            addView(words("MESSAGING", 14f, skin.fg, PLAIN).apply { setPadding(px(20), px(14), px(20), 0) })
            title = words("", 38f, skin.fg).apply { setPadding(px(20), px(6), px(20), 0); setOnClickListener { if (numbers.size == 1) CallerActivity.open(context, number) } }
            sub = words("", 14.5f, skin.dim, PLAIN).apply { setPadding(px(20), px(6), px(20), px(8)) }
            addView(title); addView(sub)
            list = RecyclerView(context).apply {
                layoutManager = LinearLayoutManager(context, RecyclerView.VERTICAL, true); itemAnimator = null; adapter = rows; clipToPadding = false; setPadding(0, px(8), 0, px(8))
                addOnScrollListener(object : RecyclerView.OnScrollListener() {
                    override fun onScrolled(r: RecyclerView, x: Int, y: Int) {
                        if (more && (layoutManager as LinearLayoutManager).findLastVisibleItemPosition() > rows.items.size - 20) { more = false; limit += 300; fetch() }
                    }
                })
            }
            addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(LinearLayout(context).apply {
                gravity = Gravity.BOTTOM; setPadding(px(16), px(4), px(16), px(10)); tag = "entry"
                field = EditText(context).apply {
                    setTextColor(Color.parseColor("#1B1B1E")); setHintTextColor(Color.parseColor("#66666E")); setBackgroundColor(if (skin.isDark) Color.parseColor("#E8E8EA") else Color.WHITE)
                    textSize = 19f; typeface = PLAIN; setPadding(px(12), px(10), px(12), px(10)); maxLines = 6; tint(skin.accent)
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
                    imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
                    addTextChangedListener(object : android.text.TextWatcher {
                        override fun afterTextChanged(s: android.text.Editable) = measureText()
                        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                    })
                }
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    count = words("", 13f, skin.dim, PLAIN).apply { gravity = Gravity.END; visibility = View.GONE; setPadding(0, 0, 0, px(4)) }
                    addView(count, LinearLayout.LayoutParams(-1, -2)); addView(field, LinearLayout.LayoutParams(-1, -2))
                }, LinearLayout.LayoutParams(-1, -2))
            }, LinearLayout.LayoutParams(-1, -2))
        }
        Texts.listeners += refresh; People.listeners += names
        take(intent)
    }

    override fun onNewIntent(i: Intent?) { super.onNewIntent(i); keep(); i?.let { intent = it; take(it) } }
    override fun onStart() { super.onStart(); Texts.start(this); if (!People.loaded) People.load(this) }
    override fun onResume() { super.onResume(); Texts.open = chat; Texts.read(this, chat) }
    override fun onPause() { Texts.open = 0; keep(); super.onPause() }
    override fun onDestroy() { Texts.listeners -= refresh; People.listeners -= names; super.onDestroy() }

    /** Unsent words wait here for next time. */
    private fun keep() { if (number.isNotEmpty()) Prefs.draft(Num.key(number), field.text.toString()) }

    private fun take(i: Intent) {
        val link = i.data?.takeIf { it.scheme in setOf("sms", "smsto", "mms", "mmsto") }
        chat = i.getLongExtra("chat", 0)
        number = i.getStringExtra("number") ?: link?.schemeSpecificPart?.substringBefore('?')?.split(',', ';')?.firstOrNull()?.trim().orEmpty()
        numbers = listOf(number).filter { it.isNotEmpty() }; limit = 200; sim = -1; rows.items = emptyList()
        sims = Sims.texting(this)
        place()
        val words = i.getStringExtra("sms_body") ?: i.getStringExtra("words") ?: link?.schemeSpecificPart?.substringAfter('?', "")?.split('&')?.firstOrNull { it.startsWith("body=") }?.removePrefix("body=")
        field.setText(words ?: Prefs.draft(Num.key(number)))
        field.setSelection(field.length())
        head(); fetch()
    }

    /** Matches this page to its conversation once the list of them is known. */
    private fun place() {
        if (chat == 0L && number.isNotEmpty()) chat = Texts.chatWith(number)
        Texts.chats.firstOrNull { it.id == chat }?.let { numbers = it.numbers; if (number.isEmpty()) { number = it.numbers[0]; if (field.text.isEmpty()) field.setText(Prefs.draft(Num.key(number))) } }
        if (hasWindowFocus()) Texts.open = chat
    }

    private fun head() {
        val line = People.who(number)
        title.text = Texts.chats.firstOrNull { it.id == chat }?.title ?: line?.person?.name ?: People.pretty(number)
        sub.text = if (numbers.size > 1) "${numbers.size} people" else listOfNotNull(line?.kind?.takeIf { it.isNotBlank() }, People.pretty(number).takeIf { line != null }, sims.firstOrNull { it.id == sim }?.name?.takeIf { sims.size > 1 }).joinToString("  \u00b7  ").ifBlank { "text" }
        val allowed = has(Manifest.permission.SEND_SMS)
        val can = numbers.size == 1 && Num.canReply(number)
        column.findViewWithTag<View>("entry").visibility = if (can && allowed) View.VISIBLE else View.GONE
        field.hint = "type a text message"
        val b = bar ?: return
        val mine = Defaults.texts(this)
        b.set(buildList {
            if (can && allowed) add(BarButton(R.drawable.g_send, "send", ::send))
            if (can) add(BarButton(R.drawable.g_phone, "call") { Sims.call(this@ChatActivity, skin, number) })
        }, buildList {
            if (sims.size > 1 && can) add("send with another SIM" to { choose(skin, "send with", sims.map { s -> s.name to { sim = s.id; head(); Unit } }); Unit })
            if (numbers.size == 1) add("contact details" to { CallerActivity.open(this@ChatActivity, number) })
            if (!mine) add("set as SMS app" to { Defaults.ask(this@ChatActivity, Defaults.TEXTS, 1) })
            if (mine && chat != 0L) add("delete thread" to { confirm(skin, "Delete every message with ${title.text}? This can't be undone.", "Delete") { Texts.deleteChat(this@ChatActivity, chat); field.setText(""); finish() } })
        })
        measureText()
    }

    private fun fetch() {
        place()
        if (chat == 0L) { head(); return }
        Texts.messages(this, chat, limit) { l, older ->
            if (isDestroyed) return@messages
            val fresh = l.firstOrNull()?.let { it.id != rows.items.firstOrNull()?.id } == true
            val low = !list.canScrollVertically(1)
            if (sim < 0) sim = pickSim(l)
            more = older; rows.items = l
            head()
            if (fresh && (low || l.first().mine)) list.scrollToPosition(0)
            if (Texts.open == chat && l.any { !it.mine }) Texts.read(this, chat)
        }
    }

    /** Answers on the SIM this conversation last used, else the phone's usual one. */
    private fun pickSim(l: List<Msg>): Int {
        if (sims.isEmpty()) return -1
        l.firstOrNull { m -> sims.any { it.id == m.sim } }?.let { return it.sim }
        return SmsManager.getDefaultSmsSubscriptionId().takeIf { d -> sims.any { it.id == d } } ?: sims[0].id
    }

    /** Long texts go out in several parts, which some plans charge for one by one. */
    private fun measureText() {
        val s = field.text.toString()
        bar?.enable("send", s.isNotBlank())
        val (parts, _, left) = if (s.isEmpty()) intArrayOf(1, 0, 160).toList() else SmsMessage.calculateLength(s, false).toList()
        count.visibility = if (parts > 1 || left < 20) View.VISIBLE else View.GONE
        count.text = if (parts > 1) "$left left, $parts messages" else "$left left"
    }

    private fun send() {
        val s = field.text.toString().trim()
        if (s.isEmpty()) return
        if (sim < 0) sim = pickSim(rows.items)
        Texts.send(this, number, s, sim)
        field.setText("")
        Prefs.draft(Num.key(number), "")
        if (!Defaults.texts(this)) list.postDelayed({ Texts.soon() }, 1200)
    }

    /** The owner's own bubbles: the same accent, a shade darker. */
    private val faded by lazy { skin.accent.let { Color.rgb((Color.red(it) * 0.68f).roundToInt(), (Color.green(it) * 0.68f).roundToInt(), (Color.blue(it) * 0.68f).roundToInt()) } }

    private fun bubble(): View = LinearLayout(this).apply {
        setPadding(px(16), px(5), px(16), px(5))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(ImageView(context).apply { adjustViewBounds = true; maxHeight = px(300) }, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = px(6) })
            addView(TextView(context).apply { textSize = 18f; typeface = PLAIN; setTextColor(Color.WHITE); setLinkTextColor(Color.WHITE); highlightColor = 0x40FFFFFF })
            addView(TextView(context).apply { textSize = 12.5f; typeface = PLAIN; setTextColor(0xD0FFFFFF.toInt()); setPadding(0, px(4), 0, 0) }, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.END })
        }, LinearLayout.LayoutParams(-2, -2))
        layoutParams = RecyclerView.LayoutParams(-1, -2)
    }

    private fun bindMsg(v: View, m: Msg) {
        val row = v as LinearLayout; val box = row.getChildAt(0) as LinearLayout
        row.gravity = if (m.mine) Gravity.END else Gravity.START
        val tail = 9 * dp
        box.background = BubbleShape(if (m.mine) faded else skin.accent, m.mine, tail)
        val t = tail.roundToInt()
        box.setPadding(px(12), px(9) + if (m.mine) 0 else t, px(12), px(8) + if (m.mine) t else 0)
        box.minimumWidth = px(120)
        val wide = resources.displayMetrics.widthPixels - px(32) - px(56)
        val pic = box.getChildAt(0) as ImageView; val body = box.getChildAt(1) as TextView
        body.maxWidth = wide - px(24)
        pic.visibility = if (m.picture == null) View.GONE else View.VISIBLE
        pic.tag = m.picture; pic.setImageBitmap(null)
        m.picture?.let { u -> Pictures.load(this, u, wide - px(24)) { b -> if (pic.tag == u) pic.setImageBitmap(b) } }
        body.visibility = if (m.body.isBlank()) View.GONE else View.VISIBLE
        body.text = m.body
        if (Linkify.addLinks(body, Linkify.WEB_URLS or Linkify.EMAIL_ADDRESSES)) body.movementMethod = android.text.method.LinkMovementMethod.getInstance() else body.movementMethod = null
        val who = if (numbers.size > 1 && !m.mine && m.from != null) (People.who(m.from)?.person?.name ?: m.from) + "  " else ""
        (box.getChildAt(2) as TextView).text = who + if (m.failed) "not sent, tap to try again" else if (m.sending) "sending\u2026" else Stamp.full(this, m.date)
        box.contentDescription = "${if (m.mine) "You" else title.text}: ${m.body}. ${(box.getChildAt(2) as TextView).text}"
        val hold = View.OnLongClickListener { it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); options(m); true }
        val tap = if (m.failed) View.OnClickListener { options(m) } else null
        for (x in listOf(box, body)) { x.setOnLongClickListener(hold); x.setOnClickListener(tap); x.isClickable = tap != null || (x === body && body.movementMethod != null) }
    }

    private fun options(m: Msg) = choose(skin, if (m.failed) "not sent" else "message", buildList {
        val mine = Defaults.texts(this@ChatActivity)
        if (m.failed && mine) add("send again" to { Texts.send(this@ChatActivity, number, m.body, if (sim >= 0) sim else pickSim(rows.items), m) })
        if (m.body.isNotBlank()) {
            add("copy" to { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("message", m.body)) })
            add("forward" to { startActivity(Intent(this@ChatActivity, PickActivity::class.java).putExtra("words", m.body)) })
        }
        if (mine) add("delete" to { confirm(skin, "Delete this message? This can't be undone.", "Delete") { Texts.delete(this@ChatActivity, m) } })
    })

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) { super.onActivityResult(code, result, data); if (code == 1) { Defaults.answered(this, Defaults.TEXTS); head() } }
}

/** Small copies of pictures in messages, kept in memory only. */
object Pictures {
    private val kept = LruCache<Uri, Bitmap>(24)
    fun load(a: Activity, u: Uri, wide: Int, done: (Bitmap) -> Unit) {
        kept[u]?.let { done(it); return }
        val c = a.applicationContext
        thread {
            val b = runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, u)) { d, i, _ -> val k = i.size.width / wide.toFloat(); if (k > 1) d.setTargetSize(wide, (i.size.height / k).toInt().coerceAtLeast(1)) }
            }.getOrNull() ?: return@thread
            kept.put(u, b)
            a.runOnUiThread { if (!a.isDestroyed) done(b) }
        }
    }
}

/** Who to text: type a name or a number. */
class PickActivity : ColumnActivity() {
    private val rows by lazy { Rows<Pair<String, Line?>>({ LineRow(this, skin) }, { v, (n, l) ->
        (v as LineRow).set(l?.person?.name ?: "text $n", if (l == null) "this number" else listOf(l.kind, l.number).filter { it.isNotBlank() }.joinToString("  "), "", l == null)
        v.setOnClickListener { go(n) }
    }) }
    private lateinit var field: EditText
    private val fill: () -> Unit = { show() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        lay {
            addView(words("MESSAGING", 14f, skin.fg, PLAIN).apply { setPadding(px(20), px(14), px(20), 0) })
            addView(words("new message", 46f, skin.fg).apply { setPadding(px(20), px(6), px(20), px(10)) })
            field = EditText(context).apply {
                hint = "name or number"; setTextColor(Color.parseColor("#1B1B1E")); setHintTextColor(Color.parseColor("#66666E")); setBackgroundColor(if (skin.isDark) Color.parseColor("#E8E8EA") else Color.WHITE)
                textSize = 19f; typeface = PLAIN; setPadding(px(12), px(12), px(12), px(12)); isSingleLine = true; tint(skin.accent)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS; imeOptions = EditorInfo.IME_ACTION_NEXT or EditorInfo.IME_FLAG_NO_EXTRACT_UI
                addTextChangedListener(object : android.text.TextWatcher {
                    override fun afterTextChanged(s: android.text.Editable) = show()
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                })
                setOnEditorActionListener { _, _, _ -> rows.items.firstOrNull()?.let { go(it.first) }; true }
            }
            addView(field, LinearLayout.LayoutParams(-1, -2).apply { marginStart = px(20); marginEnd = px(20); bottomMargin = px(8) })
            addView(RecyclerView(context).apply { layoutManager = LinearLayoutManager(context); adapter = rows; itemAnimator = null }, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        field.requestFocus()
        People.listeners += fill
        People.load(this); show()
    }
    override fun onDestroy() { People.listeners -= fill; super.onDestroy() }

    private fun show() {
        val q = field.text.toString().trim(); val n = Num.clean(q)
        val own = if (Num.canReply(q) && n.length >= 3 && People.who(n) == null) listOf(n to null) else emptyList()
        rows.items = own + People.lines.filter { l -> q.isEmpty() || l.person.name.contains(q, true) || (n.length >= 2 && Num.canReply(q) && Num.clean(l.number).contains(n.trimStart('+'))) }
            .sortedBy { l -> if (q.isEmpty() || l.person.name.startsWith(q, true)) 0 else 1 }.map { it.number to it }
    }

    private fun go(n: String) {
        startActivity(Intent(this, ChatActivity::class.java).putExtra("number", n).apply { intent.getStringExtra("words")?.let { putExtra("words", it) } })
        finish()
    }
}
