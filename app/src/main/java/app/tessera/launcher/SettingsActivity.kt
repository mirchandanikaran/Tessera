package app.tessera.launcher

import android.Manifest
import android.animation.ValueAnimator
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
import android.view.View
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.Toast
import java.io.File
import kotlin.concurrent.thread

/** Tessera's settings. Opens the first-run setup the first time. */
class SettingsActivity : PageActivity() {
    override fun onCreate(state: android.os.Bundle?) {
        super.onCreate(state)
        if (state == null && !Prefs.setupDone && Prefs.tiles == null && !isHome()) startActivity(Intent(this, SetupActivity::class.java))
    }

    override fun onResume() { super.onResume(); Defaults.sync(this); render() }
    // The keyboard picker floats over this page without pausing it.
    override fun onWindowFocusChanged(on: Boolean) { super.onWindowFocusChanged(on); if (on) scroll.postDelayed({ if (!isDestroyed) render() }, 250) }

    private fun listenerOn() = BuildConfig.FULL && getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(ComponentName(this, NotifService::class.java))

    override fun build() {
        heading("TESSERA", "settings")

        if (!isHome()) homeButton()
        Trouble.read()?.let { report ->
            section("something went wrong")
            text(report.lines().drop(3).filter { it.isNotBlank() }.take(3).joinToString("\n"), 14f, skin.dim, 6, PLAIN)
            action("copy report", "to paste to whoever is fixing it") {
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Tessera report", report)); say("Report copied")
            }
            action("dismiss", "") { Trouble.clear(); render() }
        }
        if (!ValueAnimator.areAnimatorsEnabled())
            action("animations are off", "your phone has them turned off, so tiles can't move. Tap to open accessibility settings") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }

        section("theme")
        toggle("dark background", if (Prefs.dark) "on" else "off", Prefs.dark) { Prefs.dark = !Prefs.dark; render() }
        text("accent colour: ${ACCENTS[Prefs.accent].name}", 16f, skin.dim, 12, PLAIN)
        swatches()

        section("start")
        toggle("show more tiles", if (Prefs.cols == 6) "six columns" else "four columns, like a small Lumia", Prefs.cols == 6) {
            Prefs.cols = if (Prefs.cols == 6) 4 else 6; render()
        }
        toggle("let apps use their own colour", if (Prefs.ownColors) "third-party tiles are multicoloured" else "every tile uses your accent", Prefs.ownColors) {
            Prefs.ownColors = !Prefs.ownColors; render()
        }
        picture("start background", "showing through your tiles, tap to change", "choose a photo to show through your tiles", Prefs.backdrop, 11)

        action("taskbar", if (!Prefs.buttons) "off; your phone's own buttons or gestures" else if (KeyService.covering) "in every app. Change its buttons, size and colour" else "on Tessera's pages. Keep it in every app, or change its buttons, size and colour") { startActivity(Intent(this, BarActivity::class.java)) }
        if (BuildConfig.FULL) action("notification shade", if (KeyService.live != null && Prefs.shade) "Tessera's own, with a control panel. Choose what's in it" else "Tessera's own shade and control panel in place of Android's") { startActivity(Intent(this, ShadeActivity::class.java)) }
        action("add a widget", "any Android widget, as a tile on Start") { startActivity(Intent(this, WidgetsActivity::class.java)) }
        if (BuildConfig.FULL) toggle("extra gestures", "double-tap an empty part of Start to turn the screen off; hold Back for recent apps", KeyService.live != null) {
            runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }

        section("live tiles")
        if (BuildConfig.FULL) {
            toggle("notifications and music", if (listenerOn()) "counts, message previews and what's playing" else "needs notification access", listenerOn()) { openListener() }
            if (!listenerOn() || KeyService.live == null) action("does it say \u201crestricted setting\u201d?", "open app info, tap the three dots at the top, then \u201cAllow restricted settings\u201d. Only do this for apps you trust") {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            }
        } else text("Message counts and what's playing are in the full version, because some phones refuse to install apps that ask to read notifications.", 14f, skin.dim, 6, PLAIN)
        permitted("next event", "on your calendar tile", "needs calendar access", Prefs.liveCalendar, Live.canReadCalendar(this), arrayOf(Manifest.permission.READ_CALENDAR), 1) { Prefs.liveCalendar = it }
        permitted("photos", "from your camera folder, on your photos tile", "needs photo access", Prefs.livePhotos, Live.canReadPhotos(this), Live.photoPermissions(), 2) { Prefs.livePhotos = it }
        if (Prefs.livePhotos && Live.canReadPhotos(this))
            toggle("favourites only", if (Prefs.photoFavourites) "the tile shows camera photos you've marked as favourites" else "the tile shows the newest photos in your camera folder", Prefs.photoFavourites) { Prefs.photoFavourites = !Prefs.photoFavourites; render() }
        val people = People.allowed(this)
        action("people", if (people) "contacts are on; open the page to pin someone to Start" else "needs contacts access") {
            if (people) startActivity(Intent(this, PeopleActivity::class.java)) else requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 3)
        }
        action("weather", Weather.place?.let { "${it.name}, tap to see the forecast" } ?: "choose your city") { startActivity(Intent(this, WeatherActivity::class.java)) }

        section("phone and messages")
        if (BuildConfig.FULL) {
            val phone = Defaults.phone(this); val texts = Defaults.texts(this)
            toggle("Tessera Phone", if (phone) "your phone app; tap to choose another" else "history, keypad and call screen. Call recording and spam warnings stay in your current phone app", phone) { if (phone) Defaults.list(this) else Defaults.ask(this, Defaults.PHONE, 30) }
            toggle("Tessera Messages", if (texts) "your SMS app; tap to choose another" else "plain texts only. Picture messages and RCS chats need your current app", texts) { if (texts) Defaults.list(this) else Defaults.ask(this, Defaults.TEXTS, 31) }
            if (Defaults.refused) action("did it say access was denied?", "open app info, tap the three dots at the top, then \u201cAllow restricted settings\u201d. Only do this for apps you trust") { Defaults.info(this) }
            action("open Phone", "") { startActivity(Intent(this, PhoneActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            action("open Messages", "") { startActivity(Intent(this, MessagesActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        } else text("Tessera's own Phone and Messages are in the full version, because some phones refuse to install apps that ask to read texts.", 14f, skin.dim, 6, PLAIN)

        section("keyboard")
        val imm = getSystemService(android.view.inputmethod.InputMethodManager::class.java)
        val mine = imm.enabledInputMethodList.any { it.packageName == packageName }
        val used = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith("$packageName/") == true
        toggle("Tessera keyboard", if (used) "in use; tap to choose another" else if (mine) "turned on; tap to start using it" else "flat square keys in your accent colour", used) {
            if (mine) imm.showInputMethodPicker()
            else { say("Turn on Tessera keyboard here, then come back"); runCatching { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) } }
        }
        if (mine) {
            toggle("word flow", if (Prefs.flow) "slide from letter to letter without lifting; spaces are added for you" else "off; tap each letter", Prefs.flow) { Prefs.flow = !Prefs.flow; render() }
            toggle("Hinglish words", if (Prefs.hinglish) "kya, nahi, theek and the rest, together with English" else "off; English only", Prefs.hinglish) { Prefs.hinglish = !Prefs.hinglish; render() }
        }
        text("Android warns that any added keyboard could collect what you type. This one doesn't keep or send any of it. Suggestions come from your phone's spell checker and word lists inside Tessera. Hold the space bar to switch keyboards.", 14f, skin.dim, 2, PLAIN)

        section("lock screen")
        toggle("Tessera lock screen", if (Prefs.lockScreen) "swipe up, then unlock with your fingerprint or PIN as usual" else "a Lumia-style cover on top of your phone's own lock", Prefs.lockScreen) {
            if (!Prefs.lockScreen && !isHome()) say("Set Tessera as your home screen first") else { Prefs.lockScreen = !Prefs.lockScreen; render() }
        }
        if (Prefs.lockScreen) {
            toggle("next event", if (Prefs.lockEvent) "anyone who picks up the phone can read it" else "kept off the lock screen", Prefs.lockEvent) { Prefs.lockEvent = !Prefs.lockEvent; render() }
            picture("lock screen photo", "tap to change", "uses your start background until you choose one", Prefs.lockPhoto, 12)
            action("preview", "see it now") { LockActivity.open(this) }
        }

        val hidden = AppRepo.apps.filter { it.key in Prefs.hidden }
        if (hidden.isNotEmpty()) {
            section("hidden apps")
            hidden.forEach { a -> action(a.label, "tap to show it in the app list again") { Prefs.hidden -= a.key; render() } }
        }

        section("privacy")
        text("Tessera goes online only for weather: it sends the city you type or picked to Open-Meteo. Your contacts, photos, calendar, calls, texts and notifications are read on this phone and never sent anywhere.", 15f, skin.dim, 6, PLAIN)

        section("backup")
        action("save a backup", "your tiles, folders and settings as a file. It includes your city and the names of pinned contacts") {
            hand(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, "tessera-backup.json"), 20)
        }
        action("restore a backup", "replaces your current layout and settings; widgets need adding again") {
            hand(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE), 21)
        }

        section("reset")
        action("reset start layout", "rebuild the starting set of tiles") {
            dialog(this, skin.isDark).setMessage("Replace your current tiles and folders with the starting layout?")
                .setPositiveButton("Reset") { _, _ -> Prefs.resetTiles(); Widgets.sweep(); say("Start layout reset") }
                .setNegativeButton("Cancel", null).show()
        }
        if (isHome()) action("change home app", "switch back to your phone's own launcher") { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
        text("Tessera ${BuildConfig.VERSION_NAME}${if (BuildConfig.FULL) " full" else ""}", 14f, skin.dim, 24, PLAIN)
    }

    private fun picture(title: String, has: String, none: String, file: File, code: Int) {
        action(title, if (file.exists()) has else none) { pickPhoto(code) }
        if (file.exists()) action("remove ${title.removePrefix("start ")}", "") { file.delete(); Prefs.backdropChanged(); render() }
    }

    // ---- system hand-offs ----

    @Suppress("DEPRECATION")
    private fun hand(i: Intent, code: Int) { runCatching { startActivityForResult(i, code) }.onFailure { say("No files app found") } }

    private fun openListener() {
        val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(this, NotifService::class.java).flattenToString())
        runCatching { startActivity(detail) }.onFailure { runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code, result, data)
        if (code == 30 || code == 31) { Defaults.answered(this, if (code == 30) Defaults.PHONE else Defaults.TEXTS); render(); return }
        val uri = data?.data ?: return
        if (result != RESULT_OK) return
        if (code == 20) say(if (runCatching { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(Prefs.export().toByteArray()) } }.isSuccess) "Backup saved" else "Couldn't write that file")
        else if (code == 21) {
            val ok = runCatching { Prefs.restore(contentResolver.openInputStream(uri)!!.use { it.readNBytes(2_000_000) }.decodeToString()) }.isSuccess
            say(if (ok) "Layout and settings restored" else "That isn't a Tessera backup. Nothing was changed.")
            if (ok) { Widgets.sweep(); render() }
        } else savePicture(uri, if (code == 12) Prefs.lockPhoto else Prefs.backdrop)
    }

    private fun savePicture(uri: Uri, to: File) = thread {
        val ok = runCatching {
            val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val k = maxOf(info.size.width, info.size.height) / 3000f
                if (k > 1f) d.setTargetSize((info.size.width / k).toInt(), (info.size.height / k).toInt())
            }
            to.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        }.isSuccess
        runOnUiThread {
            if (ok) Prefs.backdropChanged() else say("Couldn't read that photo")
            if (!isDestroyed) render()
        }
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(code, p, r)
        if (code == 90) return // asked after becoming the phone or SMS app; Android normally allows notices along with that
        val granted = when (code) { 1 -> Live.canReadCalendar(this); 2 -> Live.canReadPhotos(this); else -> People.allowed(this) }
        if (!granted) say("That's still off. You can allow it in App info, under Permissions.")
        else if (code == 3) { People.load(this); AppRepo.pin(Role.PEOPLE) }
        render()
    }
}
