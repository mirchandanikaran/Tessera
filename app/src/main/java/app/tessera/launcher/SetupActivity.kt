package app.tessera.launcher

import android.Manifest
import android.content.Intent
import android.os.Bundle

/** The first few minutes: colour, live tiles, weather, then becoming the home screen. Every step can be skipped. */
class SetupActivity : PageActivity() {
    private var step = 0

    override fun onCreate(state: Bundle?) { super.onCreate(state); step = state?.getInt("step") ?: 0 }
    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putInt("step", step) }
    override fun onResume() { super.onResume(); render() }

    private fun go(to: Int) { step = to; render(); scroll.scrollTo(0, 0); swingIn(body) }

    override fun build() {
        when (step) {
            0 -> {
                heading("TESSERA", "hello")
                text("Your phone, as a wall of live tiles. Pick a colour to start with; you can change everything later.", 20f, skin.dim, 10)
                swatches()
                toggle("dark background", if (Prefs.dark) "on" else "off", Prefs.dark) { Prefs.dark = !Prefs.dark; render() }
                button("next") { go(1) }
            }
            1 -> {
                heading("TESSERA", "live tiles")
                text("Switch on what your tiles may show. It's all read on this phone and never sent anywhere.", 20f, skin.dim, 10)
                permitted("people", "faces and favourites", "needs contacts access", true, People.allowed(this), arrayOf(Manifest.permission.READ_CONTACTS), 3) { }
                permitted("photos", "from your camera folder, on your photos tile", "needs photo access", Prefs.livePhotos, Live.canReadPhotos(this), Live.photoPermissions(), 2) { Prefs.livePhotos = it }
                permitted("next event", "on your calendar tile", "needs calendar access", Prefs.liveCalendar, Live.canReadCalendar(this), arrayOf(Manifest.permission.READ_CALENDAR), 1) { Prefs.liveCalendar = it }
                button("next") { go(2) }
            }
            2 -> {
                heading("TESSERA", "weather")
                text("The weather tile is the one thing that uses the internet. It asks Open-Meteo for the city you pick and doesn't use your location.", 20f, skin.dim, 10)
                action(Weather.place?.name ?: "choose your city", if (Weather.place == null) "or skip this" else "tap to change it") { startActivity(Intent(this, WeatherActivity::class.java)) }
                button("next") { go(3) }
            }
            else -> {
                heading("TESSERA", "last step")
                if (isHome()) button("go to start") { done(); goHome() }
                else {
                    text("Make Tessera your home screen. You can switch back at any time in its settings.", 20f, skin.dim, 10)
                    homeButton()
                    action("not now", "look around in settings first") { done(); finish() }
                }
            }
        }
    }

    private fun done() { Prefs.setupDone = true }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(code, p, r)
        if (code == 3 && People.allowed(this)) People.load(this)
        render()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (step > 0) go(step - 1) else @Suppress("DEPRECATION") super.onBackPressed() }
}
