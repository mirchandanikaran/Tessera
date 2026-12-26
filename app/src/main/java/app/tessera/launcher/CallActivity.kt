package app.tessera.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.telecom.Call
import android.telecom.CallAudioState
import android.text.TextUtils
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/** The call itself: who it is up top, square buttons below. Shows over the lock screen. */
class CallActivity : Activity() {
    private lateinit var skin: Skin
    private val dp get() = resources.displayMetrics.density
    private fun px(v: Int) = (v * dp).roundToInt()

    private lateinit var face: FaceView
    private lateinit var scrim: View
    private lateinit var status: TextView
    private lateinit var name: TextView
    private lateinit var line: TextView
    private lateinit var other: TextView
    private lateinit var panel: LinearLayout
    private var mode = ""
    private var pad = false
    private var tapped = ""
    private var asking: Dialog? = null
    private val onCalls: () -> Unit = { show() }
    private val tick = object : Runnable { override fun run() { clock(); status.postDelayed(this, 1000) } }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setShowWhenLocked(true); setTurnScreenOn(true)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Prefs.init(this)
        skin = Skin(true, Prefs.skin().accent)
        styleBars(skin)
        fun words(size: Float, f: android.graphics.Typeface) = TextView(this).apply { textSize = size; typeface = f; setTextColor(Color.WHITE); isSingleLine = true; ellipsize = TextUtils.TruncateAt.END; includeFontPadding = false }
        face = FaceView(this).apply { visibility = View.GONE }
        scrim = View(this).apply { background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xB0000000.toInt(), 0x50000000, 0)); visibility = View.GONE }
        status = words(16f, PLAIN); name = words(46f, LIGHT); line = words(19f, LIGHT)
        name.setAutoSizeTextTypeUniformWithConfiguration(26, 46, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        other = words(17f, PLAIN).apply { setBackgroundColor(0x66000000); setPadding(px(20), px(14), px(20), px(14)); visibility = View.GONE; dips(); setOnClickListener { Calls.swap() } }
        panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK) }
        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(px(20), px(18), px(20), 0)
            addView(status); addView(name, LinearLayout.LayoutParams(-1, px(62)).apply { topMargin = px(6) }); addView(line)
        }
        val top = FrameLayout(this).apply {
            setBackgroundColor(skin.accent)
            addView(face, FrameLayout.LayoutParams(-1, -1)); addView(scrim, FrameLayout.LayoutParams(-1, px(260)))
            addView(info, FrameLayout.LayoutParams(-1, -2)); addView(other, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK)
            addView(top, LinearLayout.LayoutParams(-1, 0, 1f)); addView(panel, LinearLayout.LayoutParams(-1, -2))
            setOnApplyWindowInsetsListener { _, i ->
                val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                info.setPadding(px(20), b.top + px(18), px(20), 0); panel.setPadding(px(14), px(14), px(14), b.bottom + Taskbar.extra(b.bottom) + px(14))
                WindowInsets.CONSUMED
            }
        })
        Calls.listeners += onCalls
        KeyService.live?.clear()
        take(intent)
    }

    override fun onNewIntent(i: Intent?) { super.onNewIntent(i); i?.let(::take) }
    private fun take(i: Intent) { if (i.action == ANSWER) { i.action = null; Calls.answer() }; show() }

    override fun onStart() { super.onStart(); visible = true; Calls.service?.let { CallNotes.quiet(it); it.refresh() }; status.post(tick); show() }
    override fun onStop() {
        visible = false; status.removeCallbacks(tick)
        Calls.service?.let { if (Calls.ringing != null) CallNotes.incoming(it); it.refresh() }
        super.onStop()
    }
    override fun onDestroy() { Calls.listeners -= onCalls; status.removeCallbacks(tick); asking?.dismiss(); super.onDestroy() }

    @Deprecated("Deprecated in Java")
    @SuppressLint("GestureBackNavigation")
    override fun onBackPressed() { if (pad) { pad = false; show() } else if (Calls.ringing == null) @Suppress("DEPRECATION") super.onBackPressed() }

    private fun clock() {
        val c = Calls.current ?: return
        val since = c.details.connectTimeMillis
        status.text = when (c.details.state) {
            Call.STATE_RINGING, Call.STATE_SIMULATED_RINGING -> if (Calls.talking != null || Calls.held != null) "call waiting" else "incoming call"
            Call.STATE_ACTIVE -> if (since > 0) DateUtils.formatElapsedTime((System.currentTimeMillis() - since).coerceAtLeast(0) / 1000) else "connected"
            Call.STATE_HOLDING -> "on hold"
            Call.STATE_DISCONNECTING -> "ending call"
            Call.STATE_SELECT_PHONE_ACCOUNT -> "choose a SIM"
            else -> "calling\u2026"
        }
    }

    private fun show() {
        if (isFinishing || isDestroyed) return
        val c = Calls.current
        if (c == null) {
            if (mode == "over") return
            mode = "over"; pad = false; asking?.dismiss()
            status.removeCallbacks(tick)
            status.text = Calls.ending.ifEmpty { "call ended" }
            other.visibility = View.GONE; panel.removeAllViews()
            status.postDelayed({ if (Calls.current == null) finishAndRemoveTask() else { mode = ""; status.post(tick); show() } }, if (Calls.ending.isEmpty()) 900 else 2400)
            return
        }
        val who = Calls.person(c)
        name.text = Calls.title(c)
        val sim = Sims.calling(this).takeIf { it.size > 1 }?.firstOrNull { it.first == c.details.accountHandle }?.second
        val number = Calls.number(c)
        line.text = if (pad) tapped else listOfNotNull(who?.kind?.takeIf { it.isNotBlank() }, People.pretty(number).takeIf { who != null && it.isNotBlank() }, sim).joinToString("  \u00b7  ")
        val pic = who?.person?.takeIf { it.photo != null }
        face.visibility = if (pic != null) View.VISIBLE else View.GONE; scrim.visibility = face.visibility
        pic?.let(face::bind)
        val held = Calls.held
        other.visibility = if (held != null && held != c) View.VISIBLE else View.GONE
        if (held != null) other.text = "${Calls.title(held)} on hold" + if (Calls.ringing == null) ", tap to swap" else ""
        clock()

        val ring = c == Calls.ringing
        val a = Calls.audio
        val can = c.details
        val now = "$ring $pad ${a?.route} ${a?.isMuted} ${a?.supportedRouteMask} ${can.state} ${held != null} ${can.can(Call.Details.CAPABILITY_HOLD)} ${can.can(Call.Details.CAPABILITY_MERGE_CONFERENCE)} ${c.conferenceableCalls.size}"
        if (now != mode) { mode = now; panel.removeAllViews(); if (ring) ringPanel() else talkPanel(c, held) }

        if (c.details.state == Call.STATE_SELECT_PHONE_ACCOUNT && asking == null) {
            asking = choose(skin, "call with", Sims.calling(this).map { (h, n) -> n to { c.phoneAccountSelected(h, false) } }).apply { setOnCancelListener { c.disconnect() }; setOnDismissListener { asking = null } }
        }
        waiting?.let { rest ->
            waiting = null
            confirm(skin, "Send these tones now?  $rest", "Send") { c.postDialContinue(true) }
        }
    }

    private fun wide(s: String, color: Int, tap: () -> Unit) = TextView(this).apply {
        text = s; textSize = 22f; typeface = LIGHT; setTextColor(Color.WHITE); setBackgroundColor(color); gravity = Gravity.CENTER; dips(); setOnClickListener { tap() }
    }

    private fun ringPanel() {
        val gray = Color.parseColor("#3A3A40")
        panel.addView(TextView(this).apply {
            text = "text reply"; textSize = 18f; typeface = LIGHT; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setPadding(0, px(4), 0, px(14)); dips()
            visibility = if (Calls.ringing?.let { Num.canReply(Calls.number(it)) } == true) View.VISIBLE else View.GONE
            setOnClickListener {
                val c = Calls.ringing ?: return@setOnClickListener
                asking = choose(skin, "ignore and send", REPLIES.map { r -> r to { c.reject(true, r) } }).apply { setOnDismissListener { asking = null } }
            }
        })
        panel.addView(LinearLayout(this).apply {
            addView(wide("answer", skin.accent) { Calls.answer() }, LinearLayout.LayoutParams(0, px(72), 1f).apply { marginEnd = px(10) })
            addView(wide("ignore", gray) { Calls.ignore() }, LinearLayout.LayoutParams(0, px(72), 1f))
        })
    }

    private fun talkPanel(c: Call, held: Call?) {
        val a = Calls.audio
        val live = c.details.state == Call.STATE_ACTIVE || c.details.state == Call.STATE_HOLDING
        if (pad) panel.addView(KeypadView(this, skin, px(64), { k -> tapped += k; line.text = tapped; c.playDtmfTone(k) }, { c.stopDtmfTone() }), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(10) })
        else {
            val keys = ArrayList<View>()
            fun key(icon: Int, s: String, on: Boolean = false, enabled: Boolean = true, tap: () -> Unit) {
                keys += LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setBackgroundColor(if (on) skin.accent else skin.faint); alpha = if (enabled) 1f else 0.4f; isEnabled = enabled
                    contentDescription = s + if (on) ", on" else ""; dips(); setOnClickListener { tap() }
                    addView(ImageView(context).apply { setImageResource(icon); setColorFilter(Color.WHITE) }, LinearLayout.LayoutParams(px(30), px(30)))
                    addView(TextView(context).apply { text = s; textSize = 14f; typeface = PLAIN; setTextColor(Color.WHITE); setPadding(0, px(5), 0, 0) }, LinearLayout.LayoutParams(-2, -2))
                }
            }
            val onSpeaker = a?.route == CallAudioState.ROUTE_SPEAKER
            key(R.drawable.g_speaker, "speaker", onSpeaker) { Calls.route(if (onSpeaker) CallAudioState.ROUTE_WIRED_OR_EARPIECE else CallAudioState.ROUTE_SPEAKER) }
            key(R.drawable.g_mute, "mute", a?.isMuted == true) { Calls.service?.setMuted(a?.isMuted != true) }
            if ((a?.supportedRouteMask ?: 0) and CallAudioState.ROUTE_BLUETOOTH != 0) {
                val on = a?.route == CallAudioState.ROUTE_BLUETOOTH
                key(R.drawable.g_bluetooth, "bluetooth", on) { Calls.route(if (on) CallAudioState.ROUTE_WIRED_OR_EARPIECE else CallAudioState.ROUTE_BLUETOOTH) }
            }
            key(R.drawable.g_keypad, "keypad", enabled = live) { pad = true; tapped = ""; mode = ""; show() }
            if (held != null && held != c) {
                key(R.drawable.g_swap, "swap") { Calls.swap() }
                if (c.details.can(Call.Details.CAPABILITY_MERGE_CONFERENCE) || c.conferenceableCalls.isNotEmpty()) key(R.drawable.g_merge, "merge") {
                    c.conferenceableCalls.firstOrNull()?.let(c::conference) ?: c.mergeConference()
                }
            } else {
                val holding = c.details.state == Call.STATE_HOLDING
                key(R.drawable.g_pause, "hold", holding, enabled = live && c.details.can(Call.Details.CAPABILITY_HOLD)) { if (holding) c.unhold() else c.hold() }
                key(R.drawable.g_add, "add call", enabled = live) { startActivity(Intent(this, KeypadActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            for (r in keys.chunked(3)) panel.addView(LinearLayout(this).apply {
                for (i in 0 until 3) addView(r.getOrNull(i) ?: View(context), LinearLayout.LayoutParams(0, px(84), 1f).apply { setMargins(px(3), px(3), px(3), px(3)) })
            })
        }
        panel.addView(LinearLayout(this).apply {
            setPadding(px(3), px(6), px(3), 0)
            if (pad) addView(wide("hide keypad", skin.faint) { pad = false; mode = ""; show() }, LinearLayout.LayoutParams(0, px(64), 1f).apply { marginEnd = px(6) })
            addView(wide("end call", skin.accent) { Calls.hangUp() }, LinearLayout.LayoutParams(0, px(64), 1f))
        })
    }

    companion object {
        const val ANSWER = "app.tessera.ANSWER"
        var visible = false
        /** Tones left to send after a pause in the number, until the owner says so. */
        var waiting: String? = null
        private val REPLIES = listOf("I'll call you back.", "Can't talk right now.", "On my way.", "Can you text me?")
    }
}
