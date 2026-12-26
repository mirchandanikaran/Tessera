package app.tessera.launcher

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.DisconnectCause
import android.telecom.InCallService
import android.telecom.TelecomManager
import android.telecom.VideoProfile

/** The calls going on right now. Everything here runs on the main thread. */
object Calls {
    var service: CallService? = null
    val all = ArrayList<Call>()
    val listeners = LinkedHashSet<() -> Unit>()
    var audio: CallAudioState? = null
    /** Why the last call ended, if it wasn't simply hung up. */
    var ending = ""

    private fun top() = all.filter { it.parent == null }
    val ringing get() = top().firstOrNull { it.details.state == Call.STATE_RINGING || it.details.state == Call.STATE_SIMULATED_RINGING }
    val held get() = top().firstOrNull { it.details.state == Call.STATE_HOLDING }
    val talking get() = top().firstOrNull { it.details.state !in setOf(Call.STATE_RINGING, Call.STATE_SIMULATED_RINGING, Call.STATE_HOLDING, Call.STATE_DISCONNECTED) }
    val current get() = ringing ?: talking ?: held

    fun changed() = listeners.toList().forEach { it() }

    fun number(c: Call) = c.details.handle?.takeIf { it.scheme == "tel" }?.schemeSpecificPart.orEmpty()
    private fun shown(c: Call) = c.details.handlePresentation == TelecomManager.PRESENTATION_ALLOWED && number(c).isNotEmpty()
    fun person(c: Call) = if (shown(c)) People.who(number(c)) else null

    fun title(c: Call) = when {
        c.details.hasProperty(Call.Details.PROPERTY_CONFERENCE) -> "conference"
        c.details.handle?.scheme == "voicemail" -> "voicemail"
        !shown(c) -> "private number"
        else -> person(c)?.person?.name ?: c.details.callerDisplayName?.takeIf { it.isNotBlank() } ?: People.pretty(number(c))
    }

    fun answer() { ringing?.answer(VideoProfile.STATE_AUDIO_ONLY) }
    fun ignore() { ringing?.reject(false, null) }
    fun hangUp() { (talking ?: held)?.disconnect() }
    /** Android puts the other call on hold by itself. */
    fun swap() { held?.unhold() }

    fun route(mask: Int) = service?.setAudioRoute(mask)
}

/** Android's link to calls once Tessera is the phone app. If this ever fails, Android falls back to the phone's own call screen. */
class CallService : InCallService() {
    private val main = Handler(Looper.getMainLooper())
    private var near: PowerManager.WakeLock? = null
    private val late = Runnable { if (Calls.ringing != null && !CallActivity.visible) CallNotes.incoming(this) }

    private val watcher = object : Call.Callback() {
        override fun onStateChanged(c: Call, state: Int) = refresh()
        override fun onDetailsChanged(c: Call, d: Call.Details) = refresh()
        override fun onChildrenChanged(c: Call, k: MutableList<Call>?) = refresh()
        override fun onParentChanged(c: Call, p: Call?) = refresh()
        override fun onConferenceableCallsChanged(c: Call, l: MutableList<Call>?) = refresh()
        override fun onPostDialWait(c: Call, rest: String?) { CallActivity.waiting = rest; refresh() }
    }
    private val names: () -> Unit = { refresh() }

    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        Calls.service = this
        People.listeners += names
        People.load(this)
        @Suppress("DEPRECATION")
        near = runCatching { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "tessera:call") }.getOrNull()
    }

    override fun onDestroy() {
        People.listeners -= names
        main.removeCallbacks(late)
        away(false)
        Calls.all.clear(); Calls.service = null; Calls.audio = null
        CallNotes.clear(this)
        Calls.changed()
        super.onDestroy()
    }

    override fun onCallAdded(c: Call) {
        Calls.ending = ""
        c.registerCallback(watcher, main)
        Calls.all += c
        val ring = c.details.state == Call.STATE_RINGING
        show()
        if (ring) {
            // In use and unlocked, the call screen opens by itself; the notice only steps in if Android held it back.
            val idle = !getSystemService(PowerManager::class.java).isInteractive || getSystemService(KeyguardManager::class.java).isKeyguardLocked
            if (idle) CallNotes.incoming(this) else main.postDelayed(late, 900)
        }
        refresh()
    }

    override fun onCallRemoved(c: Call) {
        c.unregisterCallback(watcher)
        Calls.all -= c
        c.details.disconnectCause?.let { d ->
            Calls.ending = when (d.code) {
                DisconnectCause.BUSY -> "busy"
                DisconnectCause.ERROR, DisconnectCause.RESTRICTED -> d.label?.toString()?.takeIf { it.isNotBlank() } ?: "call failed"
                else -> ""
            }
        }
        refresh()
    }

    @Deprecated("Deprecated in Java")
    override fun onCallAudioStateChanged(s: CallAudioState?) { Calls.audio = s; refresh() }
    override fun onBringToForeground(pad: Boolean) = show()

    private fun show() {
        runCatching { startActivity(Intent(this, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)) }.onFailure { Trouble.note("call screen", it) }
    }

    fun refresh() {
        val talking = Calls.talking ?: Calls.held
        if (Calls.ringing == null) { main.removeCallbacks(late); CallNotes.quiet(this) }
        if (talking != null) CallNotes.ongoing(this, talking) else CallNotes.done(this)
        // Held to the ear, the screen goes dark so a cheek can't press anything.
        away(CallActivity.visible && Calls.ringing == null && Calls.talking != null && Calls.audio?.route == CallAudioState.ROUTE_EARPIECE)
        Calls.changed()
    }

    @SuppressLint("WakelockTimeout")
    private fun away(on: Boolean) {
        val w = near ?: return
        runCatching { if (on && !w.isHeld) w.acquire() else if (!on && w.isHeld) w.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY) }
    }
}

/** Notices for a ringing call and for one that carries on behind other apps. */
object CallNotes {
    private const val RING = 71
    private const val ON = 72
    private const val MISSED = 73

    private fun open(c: Context, action: String? = null) = PendingIntent.getActivity(c, action.hashCode(),
        Intent(c, CallActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun send(c: Context, action: String) = PendingIntent.getBroadcast(c, action.hashCode(), Intent(c, CallReceiver::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)

    fun incoming(c: Context) {
        val call = Calls.ringing ?: return
        val nm = c.getSystemService(NotificationManager::class.java)
        // Silent: Android itself plays the ringtone.
        nm.createNotificationChannel(NotificationChannel("incoming", "Incoming calls", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null); enableVibration(false); lockscreenVisibility = Notification.VISIBILITY_PUBLIC })
        val who = android.app.Person.Builder().setName(Calls.title(call)).setImportant(true).apply { Calls.person(call)?.let { p -> People.face(p.person)?.let { setIcon(Icon.createWithBitmap(it)) } } }.build()
        runCatching {
            nm.notify(RING, Notification.Builder(c, "incoming").setSmallIcon(R.drawable.g_phone).setColor(Prefs.skin().accent)
                .setStyle(Notification.CallStyle.forIncomingCall(who, send(c, CallReceiver.IGNORE), open(c, CallActivity.ANSWER)))
                .setContentText("Incoming call").setContentIntent(open(c)).setFullScreenIntent(open(c), true)
                .setCategory(Notification.CATEGORY_CALL).setOngoing(true).setVisibility(Notification.VISIBILITY_PUBLIC).build())
        }.onFailure { Trouble.note("call notice", it) }
    }

    fun ongoing(c: Context, call: Call) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("ongoing", "Current call", NotificationManager.IMPORTANCE_LOW))
        val since = call.details.connectTimeMillis
        runCatching {
            nm.notify(ON, Notification.Builder(c, "ongoing").setSmallIcon(R.drawable.g_phone).setColor(Prefs.skin().accent).setContentTitle(Calls.title(call))
                .setContentText(if (since > 0) "On a call" else "Calling").setContentIntent(open(c)).setOngoing(true).setCategory(Notification.CATEGORY_CALL)
                .setShowWhen(since > 0).setWhen(since).setUsesChronometer(since > 0)
                .addAction(Notification.Action.Builder(Icon.createWithResource(c, R.drawable.g_hangup), "End call", send(c, CallReceiver.END)).build()).build())
        }
    }

    /** [number] is the latest caller, or null if it was hidden. */
    fun missed(c: Context, count: Int, number: String?) {
        val nm = c.getSystemService(NotificationManager::class.java)
        if (count <= 0) { nm.cancel(MISSED); return }
        nm.createNotificationChannel(NotificationChannel("missed", "Missed calls", NotificationManager.IMPORTANCE_DEFAULT).apply { setSound(null, null) })
        val name = number?.let { People.find(c, it)?.name ?: People.pretty(it) } ?: "private number"
        fun page(i: Intent, id: Int) = PendingIntent.getActivity(c, id, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val title = if (count == 1) "Missed call" else "$count missed calls"
        val b = Notification.Builder(c, "missed").setSmallIcon(R.drawable.g_phone).setColor(Prefs.skin().accent).setContentTitle(title)
            .setContentText(if (count == 1) name else "Latest from $name").setAutoCancel(true).setCategory(Notification.CATEGORY_MISSED_CALL).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(Notification.Builder(c, "missed").setSmallIcon(R.drawable.g_phone).setContentTitle(title).build())
            .setContentIntent(page(Intent(c, PhoneActivity::class.java), 731))
        if (number != null && Num.canReply(number)) {
            // The keypad with the number filled in, so a stray tap on the notice never places a call.
            b.addAction(Notification.Action.Builder(Icon.createWithResource(c, R.drawable.g_phone), "Call back", page(Intent(Intent.ACTION_DIAL, android.net.Uri.fromParts("tel", number, null), c, KeypadActivity::class.java), 732)).build())
            if (Defaults.texts(c)) b.addAction(Notification.Action.Builder(Icon.createWithResource(c, R.drawable.g_messages), "Text", page(Intent(Intent.ACTION_SENDTO, android.net.Uri.fromParts("smsto", number, null), c, ChatActivity::class.java), 733)).build())
        }
        runCatching { nm.notify(MISSED, b.build()) }.onFailure { Trouble.note("missed call notice", it) }
    }

    fun quiet(c: Context) = c.getSystemService(NotificationManager::class.java).cancel(RING)
    fun done(c: Context) = c.getSystemService(NotificationManager::class.java).cancel(ON)
    fun clear(c: Context) { quiet(c); done(c) }
}

/** Android tells the phone app how many missed calls are waiting; 0 means they have been seen. */
class MissedReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION) return
        val count = i.getIntExtra(TelecomManager.EXTRA_NOTIFICATION_COUNT, 0)
        val number = i.getStringExtra(TelecomManager.EXTRA_NOTIFICATION_PHONE_NUMBER)?.takeIf { it.isNotBlank() }
        val wait = goAsync()
        Thread { try { Trouble.guard("missed call notice", Unit) { CallNotes.missed(c, count, number) } } finally { wait.finish() } }.start()
    }
}

/** Buttons on those notices. */
class CallReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { when (i.action) { IGNORE -> Calls.ignore(); END -> Calls.hangUp() } }
    companion object { const val IGNORE = "app.tessera.IGNORE"; const val END = "app.tessera.END" }
}
