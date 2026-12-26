package app.tessera.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.telecom.TelecomManager
import java.util.concurrent.Executors

/** The phone's own call history, read and never copied. */
object History {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var app: Context? = null
    private var watching = false
    var calls: List<CallItem> = emptyList()
        private set
    var loaded = false
        private set
    val listeners = LinkedHashSet<() -> Unit>()
    private val again = Runnable { app?.let(::load) }

    fun allowed(c: Context) = BuildConfig.FULL && c.has(Manifest.permission.READ_CALL_LOG)

    fun start(context: Context) {
        val c = context.applicationContext
        app = c
        if (!allowed(c)) return
        if (!watching) watching = runCatching {
            c.contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, object : ContentObserver(main) {
                override fun onChange(self: Boolean) { main.removeCallbacks(again); main.postDelayed(again, 250) }
            })
        }.isSuccess
        load(c)
    }

    private fun load(c: Context) = worker.execute {
        val list = Trouble.guard("call history", emptyList<CallItem>()) { query(c) }
        val mine = Defaults.phone(c)
        main.post {
            calls = list; loaded = true
            val missed = if (mine) list.filter { it.fresh && it.type == CallLog.Calls.MISSED_TYPE } else emptyList()
            Live.setOwn(Role.PHONE, missed.firstOrNull()?.let { Note(missed.size, name(it), "missed call, ${Stamp.time(it.date)}") })
            listeners.toList().forEach { it() }
        }
    }

    private fun query(c: Context): List<CallItem> {
        val out = ArrayList<CallItem>()
        val k = CallLog.Calls.CONTENT_URI.buildUpon().appendQueryParameter(CallLog.Calls.LIMIT_PARAM_KEY, "600").build()
        c.contentResolver.query(k, arrayOf(CallLog.Calls._ID, CallLog.Calls.NUMBER, CallLog.Calls.NUMBER_PRESENTATION, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION, CallLog.Calls.PHONE_ACCOUNT_ID, CallLog.Calls.NEW), null, null, "${CallLog.Calls.DATE} DESC")?.use {
            while (it.moveToNext()) {
                val n = it.getString(1).orEmpty()
                val hidden = n.isBlank() || it.getInt(2) != CallLog.Calls.PRESENTATION_ALLOWED
                out += CallItem(listOf(it.getLong(0)), n, hidden, it.getInt(3), it.getLong(4), it.getLong(5), it.getString(6), it.getInt(7) == 1)
            }
        }
        return out
    }

    fun name(i: CallItem) = if (i.hidden) "private number" else People.who(i.number)?.person?.name ?: People.pretty(i.number)

    fun kind(type: Int) = when (type) {
        CallLog.Calls.INCOMING_TYPE, CallLog.Calls.ANSWERED_EXTERNALLY_TYPE -> "incoming"
        CallLog.Calls.OUTGOING_TYPE -> "outgoing"
        CallLog.Calls.MISSED_TYPE -> "missed"
        CallLog.Calls.REJECTED_TYPE -> "ignored"
        CallLog.Calls.BLOCKED_TYPE -> "blocked"
        CallLog.Calls.VOICEMAIL_TYPE -> "voicemail"
        else -> "call"
    }

    /** Missed calls stop counting once the owner has looked at the list. */
    @SuppressLint("MissingPermission")
    fun seen(c: Context) {
        if (!Defaults.phone(c) || calls.none { it.fresh }) return
        worker.execute {
            runCatching { c.contentResolver.update(CallLog.Calls.CONTENT_URI, ContentValues().apply { put(CallLog.Calls.NEW, 0); put(CallLog.Calls.IS_READ, 1) }, "${CallLog.Calls.NEW}=1", null) }
            runCatching { c.getSystemService(TelecomManager::class.java).cancelMissedCallsNotification() }
        }
    }

    /** Null [ids] clears everything. */
    fun delete(c: Context, ids: List<Long>?) = worker.execute {
        runCatching {
            if (ids == null) c.contentResolver.delete(CallLog.Calls.CONTENT_URI, null, null)
            else ids.chunked(200).forEach { c.contentResolver.delete(CallLog.Calls.CONTENT_URI, "${CallLog.Calls._ID} IN (${it.joinToString(",")})", null) }
        }
        main.post(again)
    }
}
