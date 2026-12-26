package app.tessera.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Telephony
import android.provider.Telephony.Sms
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.widget.Toast
import java.util.concurrent.Executors

/** One conversation, as the list shows it. */
class Chat(val id: Long, val numbers: List<String>, val snippet: String, val date: Long, val unread: Boolean) {
    val group get() = numbers.size > 1
    val title get() = numbers.joinToString(", ") { People.who(it)?.person?.name ?: People.pretty(it) }.ifBlank { "unknown" }
    val known get() = numbers.any { People.who(it) != null }
}

/** One message in a conversation. */
class Msg(val id: Long, val mms: Boolean, val mine: Boolean, val body: String, val date: Long, val state: Int, val sim: Int, val picture: Uri? = null, val from: String? = null) {
    val failed get() = state == Sms.MESSAGE_TYPE_FAILED
    val sending get() = state == Sms.MESSAGE_TYPE_OUTBOX || state == Sms.MESSAGE_TYPE_QUEUED
}

/** Text messages, kept where Android keeps them so any other SMS app sees the same ones. */
object Texts {
    private val main = Handler(Looper.getMainLooper())
    val worker = Executors.newSingleThreadExecutor()!!
    private var app: Context? = null
    private var watching = false
    private val EVERYTHING: Uri = Uri.parse("content://mms-sms/")
    private val PARTS: Uri = Uri.parse("content://mms/part")

    var chats: List<Chat> = emptyList()
        private set
    var loaded = false
        private set
    val listeners = LinkedHashSet<() -> Unit>()

    /** The conversation on screen; its messages are read as they arrive and need no notice. */
    @Volatile var open = 0L

    private val again = Runnable { app?.let(::load) }

    fun allowed(c: Context) = BuildConfig.FULL && c.has(Manifest.permission.READ_SMS)

    fun start(context: Context) {
        val c = context.applicationContext
        app = c
        if (!allowed(c)) return
        if (!watching) watching = runCatching {
            c.contentResolver.registerContentObserver(EVERYTHING, true, object : ContentObserver(main) { override fun onChange(self: Boolean) = soon() })
        }.isSuccess
        load(c)
    }

    fun soon() { main.removeCallbacks(again); main.postDelayed(again, 200) }

    private fun load(c: Context) = worker.execute {
        val list = Trouble.guard("messages", emptyList<Chat>()) { query(c) }
        val note = if (Defaults.texts(c)) Trouble.guard("unread messages", null) { waiting(c) } else null
        main.post {
            chats = list; loaded = true
            Live.setOwn(Role.MESSAGES, note?.let { (n, from, body) -> Note(n, People.who(from)?.person?.name ?: People.pretty(from), body) })
            listeners.toList().forEach { it() }
        }
    }

    private fun query(c: Context): List<Chat> {
        val r = c.contentResolver
        val who = HashMap<Long, String>()
        r.query(Uri.parse("content://mms-sms/canonical-addresses"), null, null, null, null)?.use {
            val id = it.getColumnIndex("_id"); val at = it.getColumnIndex("address")
            while (id >= 0 && at >= 0 && it.moveToNext()) who[it.getLong(id)] = it.getString(at).orEmpty()
        }
        val out = ArrayList<Chat>()
        r.query(Uri.parse("content://mms-sms/conversations?simple=true"), arrayOf("_id", "date", "message_count", "recipient_ids", "snippet", "snippet_cs", "read"), null, null, "date DESC")?.use {
            while (it.moveToNext()) {
                val numbers = it.getString(3).orEmpty().split(' ').mapNotNull { x -> x.toLongOrNull()?.let(who::get) }.filter(String::isNotBlank)
                // Picture messages store their subject as raw bytes.
                val raw = it.getString(4).orEmpty()
                val text = if (it.getInt(5) == 106) String(raw.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8) else raw
                if (numbers.isEmpty() || (it.getInt(2) == 0 && text.isBlank())) continue
                val id = it.getLong(0)
                out += Chat(id, numbers, text.ifBlank { pictures(c, id, 1).firstOrNull()?.body.orEmpty() }.ifBlank { "picture message" }, it.getLong(1), it.getInt(6) == 0)
            }
        }
        return out
    }

    /** How many are unread, and the newest of them. */
    private fun waiting(c: Context): Triple<Int, String, String>? =
        c.contentResolver.query(Sms.Inbox.CONTENT_URI, arrayOf(Sms.ADDRESS, Sms.BODY), "${Sms.READ}=0", null, "${Sms.DATE} DESC")?.use {
            if (it.moveToFirst()) Triple(it.count, it.getString(0).orEmpty(), it.getString(1).orEmpty()) else null
        }

    /** Newest first. [more] says whether older ones were left out. */
    fun messages(context: Context, chat: Long, limit: Int, done: (list: List<Msg>, more: Boolean) -> Unit) {
        val c = context.applicationContext
        worker.execute {
            val list = Trouble.guard("conversation", emptyList<Msg>()) { (plain(c, chat, limit + 1) + pictures(c, chat, limit + 1)).sortedByDescending { it.date } }
            main.post { done(list.take(limit), list.size > limit) }
        }
    }

    private fun plain(c: Context, chat: Long, limit: Int, where: String = ""): List<Msg> {
        val out = ArrayList<Msg>()
        c.contentResolver.query(Sms.CONTENT_URI, arrayOf(Sms._ID, Sms.TYPE, Sms.BODY, Sms.DATE, Sms.SUBSCRIPTION_ID, Sms.ADDRESS), "${Sms.THREAD_ID}=? AND ${Sms.TYPE}<>${Sms.MESSAGE_TYPE_DRAFT}$where", arrayOf(chat.toString()), "${Sms.DATE} DESC")?.use {
            while (out.size < limit && it.moveToNext()) {
                val t = it.getInt(1)
                out += Msg(it.getLong(0), false, t != Sms.MESSAGE_TYPE_INBOX, it.getString(2).orEmpty(), it.getLong(3), t, it.getInt(4), from = it.getString(5))
            }
        }
        return out
    }

    /** Picture and group messages, which some apps also use to file their own chats. They can be read here but not sent. */
    private fun pictures(c: Context, chat: Long, limit: Int): List<Msg> = runCatching {
        val out = ArrayList<Msg>()
        c.contentResolver.query(Telephony.Mms.CONTENT_URI, arrayOf(Telephony.Mms._ID, Telephony.Mms.MESSAGE_BOX, Telephony.Mms.DATE, Telephony.Mms.MESSAGE_TYPE, Telephony.Mms.SUBSCRIPTION_ID),
            "${Telephony.Mms.THREAD_ID}=? AND ${Telephony.Mms.MESSAGE_BOX}<>${Telephony.Mms.MESSAGE_BOX_DRAFTS}", arrayOf(chat.toString()), "${Telephony.Mms.DATE} DESC")?.use {
            while (out.size < limit && it.moveToNext()) {
                val id = it.getLong(0)
                var words = ""; var pic: Uri? = null
                c.contentResolver.query(PARTS, arrayOf("_id", "ct", "text"), "mid=?", arrayOf(id.toString()), null)?.use { p ->
                    while (p.moveToNext()) {
                        val kind = p.getString(1).orEmpty()
                        if (kind == "text/plain") words = listOf(words, p.getString(2).orEmpty()).filter(String::isNotBlank).joinToString("\n")
                        else if (kind.startsWith("image/") && pic == null) pic = ContentUris.withAppendedId(PARTS, p.getLong(0))
                    }
                }
                val from = c.contentResolver.query(Uri.parse("content://mms/$id/addr"), arrayOf("address"), "type=137", null, null)?.use { a -> if (a.moveToFirst()) a.getString(0) else null }
                if (words.isBlank() && pic == null) words = if (it.getInt(3) == 130) "picture message, not downloaded" else "attachment"
                out += Msg(id, true, it.getInt(1) != Telephony.Mms.MESSAGE_BOX_INBOX, words, it.getLong(2) * 1000, Sms.MESSAGE_TYPE_SENT, it.getInt(4), pic, from)
            }
        }
        out
    }.getOrDefault(emptyList())

    fun chatWith(number: String) = chats.firstOrNull { !it.group && Num.key(it.numbers[0]) == Num.key(number) }?.id ?: 0L

    // ---- changing things; Android lets only the default SMS app do these ----

    fun read(context: Context, chat: Long) {
        val c = context.applicationContext
        if (chat == 0L || !Defaults.texts(c)) return
        TextNotes.clear(c, chat)
        worker.execute {
            val v = ContentValues().apply { put(Sms.READ, 1); put(Sms.SEEN, 1) }
            runCatching { c.contentResolver.update(Sms.CONTENT_URI, v, "${Sms.THREAD_ID}=? AND ${Sms.READ}=0", arrayOf(chat.toString())) }
            runCatching { c.contentResolver.update(Telephony.Mms.CONTENT_URI, v, "${Telephony.Mms.THREAD_ID}=? AND ${Telephony.Mms.READ}=0", arrayOf(chat.toString())) }
        }
    }

    fun deleteChat(context: Context, chat: Long) { val c = context.applicationContext; worker.execute { runCatching { c.contentResolver.delete(ContentUris.withAppendedId(Uri.parse("content://mms-sms/conversations"), chat), null, null) }; soon() } }
    fun delete(context: Context, m: Msg) { val c = context.applicationContext; worker.execute { runCatching { c.contentResolver.delete(ContentUris.withAppendedId(if (m.mms) Telephony.Mms.CONTENT_URI else Sms.CONTENT_URI, m.id), null, null) }; soon() } }

    /** Files a message that has just arrived. Returns its conversation, or 0 if Android refused it. */
    fun file(c: Context, from: String, body: String, sent: Long, sim: Int): Long = Trouble.guard("saving a message", 0L) {
        val chat = Telephony.Threads.getOrCreateThreadId(c, from)
        val here = chat == open
        c.contentResolver.insert(Sms.Inbox.CONTENT_URI, ContentValues().apply {
            put(Sms.ADDRESS, from); put(Sms.BODY, body); put(Sms.DATE, System.currentTimeMillis()); put(Sms.DATE_SENT, sent)
            put(Sms.READ, if (here) 1 else 0); put(Sms.SEEN, if (here) 1 else 0); put(Sms.THREAD_ID, chat); if (sim >= 0) put(Sms.SUBSCRIPTION_ID, sim)
        }) ?: return@guard 0L
        chat
    }

    fun unread(c: Context, chat: Long) = plain(c, chat, 6, " AND ${Sms.READ}=0 AND ${Sms.TYPE}=${Sms.MESSAGE_TYPE_INBOX}").reversed()

    /** Sends a text and files it as "sending" until the network answers. [old] is a failed message this one replaces. */
    fun send(context: Context, number: String, body: String, sim: Int, old: Msg? = null) {
        val c = context.applicationContext
        worker.execute {
            var row: Uri? = null
            try {
                // When another app is in charge of texts, Android files the message itself.
                if (Defaults.texts(c)) {
                    old?.let { c.contentResolver.delete(ContentUris.withAppendedId(Sms.CONTENT_URI, it.id), null, null) }
                    row = c.contentResolver.insert(Sms.CONTENT_URI, ContentValues().apply {
                        put(Sms.ADDRESS, number); put(Sms.BODY, body); put(Sms.DATE, System.currentTimeMillis()); put(Sms.READ, 1); put(Sms.SEEN, 1)
                        put(Sms.TYPE, Sms.MESSAGE_TYPE_OUTBOX); put(Sms.THREAD_ID, Telephony.Threads.getOrCreateThreadId(c, number)); if (sim >= 0) put(Sms.SUBSCRIPTION_ID, sim)
                    })
                    soon()
                }
                val sms = c.getSystemService(SmsManager::class.java).let { if (sim >= 0) it.createForSubscriptionId(sim) else it }
                val parts = sms.divideMessage(body)
                val stamp = System.nanoTime()
                sms.sendMultipartTextMessage(number, null, parts, ArrayList(parts.indices.map { i ->
                    PendingIntent.getBroadcast(c, 0, Intent(c, SentReceiver::class.java).setData(Uri.parse("tessera:sent/$stamp/$i")).putExtra("row", row).putExtra("last", i == parts.size - 1).putExtra("number", number), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT)
                }), null)
            } catch (e: Exception) {
                Trouble.note("sending a message", e)
                sent(c, row, number, false, true)
            }
        }
    }

    /** One part of a message went out or didn't. Any part failing means the message failed. */
    fun sent(c: Context, row: Uri?, number: String, ok: Boolean, last: Boolean) {
        if (row != null) runCatching {
            if (!ok) c.contentResolver.update(row, ContentValues().apply { put(Sms.TYPE, Sms.MESSAGE_TYPE_FAILED) }, null, null)
            else if (last) c.contentResolver.update(row, ContentValues().apply { put(Sms.TYPE, Sms.MESSAGE_TYPE_SENT) }, "${Sms.TYPE}=${Sms.MESSAGE_TYPE_OUTBOX}", null)
        }
        if (!ok) main.post { Toast.makeText(c, "Your message to ${People.who(number)?.person?.name ?: number} wasn't sent", Toast.LENGTH_LONG).show() }
        soon()
    }
}

/** Notices for new texts, with a reply box. */
object TextNotes {
    private const val TAG = "text"

    private fun channel(c: Context) = c.getSystemService(NotificationManager::class.java).apply {
        createNotificationChannel(NotificationChannel("messages", "Text messages", NotificationManager.IMPORTANCE_HIGH).apply { enableVibration(true) })
    }

    fun clear(c: Context, chat: Long) = c.getSystemService(NotificationManager::class.java).cancel(TAG, chat.toInt())

    private fun page(c: Context, chat: Long, number: String) = PendingIntent.getActivities(c, chat.toInt(), arrayOf(
        Intent(c, MessagesActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        Intent(c, ChatActivity::class.java).putExtra("chat", chat).putExtra("number", number),
    ), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun act(c: Context, what: String, chat: Long, number: String, sim: Int, flags: Int) = PendingIntent.getBroadcast(c, chat.toInt(),
        Intent(c, TextActionReceiver::class.java).setAction(what).putExtra("chat", chat).putExtra("number", number).putExtra("sim", sim), flags or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Runs on a background thread. [latest] is shown even if Android wouldn't file the message, so it is never lost silently. */
    @SuppressLint("MissingPermission")
    fun show(c: Context, chat: Long, number: String, latest: String, sim: Int) {
        val p = People.find(c, number)
        val name = p?.name ?: People.pretty(number)
        val them = android.app.Person.Builder().setName(name).setKey(Num.key(number)).apply { p?.let { People.face(it)?.let { b -> setIcon(Icon.createWithBitmap(b)) } } }.build()
        val style = Notification.MessagingStyle(android.app.Person.Builder().setName("You").build())
        val waiting = if (chat != 0L) runCatching { Texts.unread(c, chat) }.getOrDefault(emptyList()) else emptyList()
        if (waiting.isEmpty()) style.addMessage(latest, System.currentTimeMillis(), them) else waiting.forEach { style.addMessage(it.body, it.date, them) }
        val b = Notification.Builder(c, "messages").setSmallIcon(R.drawable.g_messages).setColor(Prefs.skin().accent).setStyle(style)
            .setContentTitle(name).setContentText(latest).setAutoCancel(true).setCategory(Notification.CATEGORY_MESSAGE).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(Notification.Builder(c, "messages").setSmallIcon(R.drawable.g_messages).setContentTitle("New message").build())
            .setContentIntent(page(c, chat, number))
        if (chat != 0L) {
            if (Num.canReply(number)) b.addAction(Notification.Action.Builder(Icon.createWithResource(c, R.drawable.g_send), "Reply", act(c, TextActionReceiver.REPLY, chat, number, sim, PendingIntent.FLAG_MUTABLE))
                .addRemoteInput(RemoteInput.Builder("reply").setLabel("Reply").build()).setAllowGeneratedReplies(true).setAuthenticationRequired(true).build())
            b.addAction(Notification.Action.Builder(null, "Mark as read", act(c, TextActionReceiver.READ, chat, number, sim, PendingIntent.FLAG_IMMUTABLE)).build())
        }
        runCatching { channel(c).notify(TAG, chat.toInt(), b.build()) }.onFailure { Trouble.note("message notice", it) }
    }

    fun picture(c: Context, from: String?) {
        val who = from?.let { People.find(c, it)?.name ?: People.pretty(it) }
        val text = "Tessera can't open picture messages yet. Ask for it another way, or switch back to your old SMS app and have it sent again."
        runCatching {
            channel(c).notify("picture", from.hashCode(), Notification.Builder(c, "messages").setSmallIcon(R.drawable.g_messages).setColor(Prefs.skin().accent)
                .setContentTitle(if (who == null) "Someone sent you a picture message" else "$who sent you a picture message").setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true).build())
        }
    }
}

/** A text has arrived. Android delivers it only to the default SMS app, which must keep it. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Sms.Intents.SMS_DELIVER_ACTION) return
        val parts = Sms.Intents.getMessagesFromIntent(i)?.filterNotNull().orEmpty()
        val first = parts.firstOrNull() ?: return
        val from = first.displayOriginatingAddress.orEmpty().ifBlank { "unknown" }
        val body = parts.joinToString("") { it.displayMessageBody.orEmpty() }
        val sim = i.getIntExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX, -1)
        val wait = goAsync()
        Prefs.init(c)
        Texts.worker.execute {
            try {
                val chat = Texts.file(c, from, body, first.timestampMillis, sim)
                if (chat == 0L || chat != Texts.open) TextNotes.show(c, chat, from, body, sim)
            } finally { Texts.soon(); wait.finish() }
        }
    }
}

/** A picture message is waiting. Tessera can't fetch those, so it says so instead of dropping it in silence. */
class MmsReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val pdu = i.getByteArrayExtra("data") ?: return
        if (i.action != Sms.Intents.WAP_PUSH_DELIVER_ACTION || !Num.isMmsNotice(pdu)) return
        val wait = goAsync()
        Prefs.init(c)
        Texts.worker.execute { try { TextNotes.picture(c, Num.mmsSender(pdu)) } finally { wait.finish() } }
    }
}

/** Hears from Android whether a text really went out, and marks it sent or failed. */
class SentReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val ok = resultCode == android.app.Activity.RESULT_OK
        @Suppress("DEPRECATION") val row = i.getParcelableExtra<Uri>("row")
        val wait = goAsync()
        Texts.worker.execute { try { Texts.sent(c.applicationContext, row, i.getStringExtra("number").orEmpty(), ok, i.getBooleanExtra("last", true)) } finally { wait.finish() } }
    }
}

/** Reply and "mark as read" on a notice. */
class TextActionReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val chat = i.getLongExtra("chat", 0)
        if (i.action == REPLY) {
            val words = RemoteInput.getResultsFromIntent(i)?.getCharSequence("reply")?.toString()?.trim().orEmpty()
            if (words.isNotEmpty()) Texts.send(c, i.getStringExtra("number").orEmpty(), words, i.getIntExtra("sim", -1))
        }
        Texts.read(c, chat)
    }
    companion object { const val REPLY = "app.tessera.REPLY"; const val READ = "app.tessera.READ" }
}

/** Lets the phone send a quick text when a call is turned down. */
class RespondService : Service() {
    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val number = i?.data?.schemeSpecificPart?.substringBefore('?').orEmpty()
        val words = i?.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        if (i?.action == android.telephony.TelephonyManager.ACTION_RESPOND_VIA_MESSAGE && number.isNotBlank() && words.isNotBlank()) Texts.send(this, number, words, -1)
        stopSelf(id)
        return START_NOT_STICKY
    }
}
