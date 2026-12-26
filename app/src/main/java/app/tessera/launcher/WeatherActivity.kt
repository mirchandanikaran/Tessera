package app.tessera.launcher

import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

class WeatherActivity : PageActivity() {
    private var choosing = false
    private var failed = false
    private val onLive: () -> Unit = { if (!choosing) render() }

    override fun onStart() {
        super.onStart()
        choosing = Weather.place == null
        Live.listeners += onLive
        Weather.refresh { ok -> failed = !ok; if (!choosing && !isDestroyed) render() }
        render()
    }

    override fun onStop() { Live.listeners -= onLive; super.onStop() }

    override fun build() = if (choosing) search() else forecast()

    private fun forecast() {
        val f = Weather.now
        heading("WEATHER", (Weather.place?.name ?: "weather").lowercase())
        if (f == null) {
            text(if (failed) "Couldn't reach the weather service. Check your connection and try again." else "Getting the forecast\u2026", 20f, skin.dim, 24)
            if (failed) button("try again") { failed = false; render(); Weather.refresh(true) { failed = !it; render() } }
        } else {
            val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            top.addView(icon(Weather.glyph(f.code, f.isDay)), LinearLayout.LayoutParams(px(92), px(92)).apply { marginEnd = px(18) })
            top.addView(TextView(this).apply { text = Weather.temp(f.temp); textSize = 92f; typeface = LIGHT; setTextColor(skin.fg); includeFontPadding = false })
            body.addView(top, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(18) })
            text(Weather.words(f.code), 30f, skin.fg, 6)
            text("feels like ${Weather.temp(f.feels)}   humidity ${f.humidity}%   wind ${wind(f.wind)}", 15f, skin.dim, 4, PLAIN)

            section("next hours")
            val row = LinearLayout(this)
            f.hours.filter { it.time > System.currentTimeMillis() - 3600_000 }.forEach { h ->
                row.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(cell(Weather.clock(f, if (android.text.format.DateFormat.is24HourFormat(context)) "HH" else "h a", h.time), 14f, skin.dim))
                    addView(icon(Weather.glyph(h.code, h.isDay)), LinearLayout.LayoutParams(px(32), px(32)).apply { setMargins(0, px(8), 0, px(8)) })
                    addView(cell(Weather.temp(h.temp), 19f, skin.fg))
                }, LinearLayout.LayoutParams(px(66), -2))
            }
            body.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })

            section("this week")
            f.days.forEachIndexed { i, d ->
                val line = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(8), 0, px(8)) }
                line.addView(TextView(this).apply { text = if (i == 0) "today" else Weather.clock(f, "EEEE", d.time).lowercase(); textSize = 21f; typeface = LIGHT; setTextColor(skin.fg) }, LinearLayout.LayoutParams(0, -2, 1f))
                line.addView(cell(if (d.rain >= 10) "${d.rain}%" else "", 15f, skin.dim).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(px(48), -2))
                line.addView(icon(Weather.glyph(d.code, true)), LinearLayout.LayoutParams(px(30), px(30)).apply { setMargins(px(12), 0, px(12), 0) })
                line.addView(cell(Weather.temp(d.hi), 21f, skin.fg).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(px(48), -2))
                line.addView(cell(Weather.temp(d.lo), 21f, skin.dim).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(px(48), -2))
                body.addView(line)
            }
            text((Weather.age(f)?.let { "This forecast is $it. " } ?: "Updated ${android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(f.fetched))}. ") +
                "Weather data by Open-Meteo.com", 14f, skin.dim, 18, PLAIN).setOnClickListener {
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://open-meteo.com/"))) }
            }
        }
        section("options")
        action("change city", Weather.place?.let { listOf(it.name, it.region).filter(String::isNotBlank).joinToString(", ") }.orEmpty()) { choosing = true; render() }
        toggle("show in fahrenheit", if (Weather.fahrenheit) "\u00b0F" else "\u00b0C", Weather.fahrenheit) { Prefs.fahrenheit = !Weather.fahrenheit; Live.changed() }
    }

    private fun search() {
        heading("WEATHER", "your city")
        text("Tessera looks up the city you type and fetches its forecast from Open-Meteo. It doesn't use your location.", 15f, skin.dim, 8, PLAIN)
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val status = TextView(this).apply { textSize = 18f; typeface = LIGHT; setTextColor(skin.dim); setPadding(0, px(14), 0, 0) }
        val field = EditText(this).apply {
            hint = "city name"; setHintTextColor(skin.dim); setTextColor(skin.fg); textSize = 24f; typeface = LIGHT
            isSingleLine = true; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setBackgroundColor(skin.faint); setPadding(px(14), px(12), px(14), px(12)); tint(skin.accent)
        }
        fun go() {
            val q = field.text.toString().trim()
            if (q.length < 2) { status.text = "Type at least two letters."; return }
            status.text = "Searching\u2026"; results.removeAllViews()
            Weather.search(q) { found ->
                if (isDestroyed) return@search
                status.text = when { found == null -> "Couldn't reach the weather service. Check your connection."; found.isEmpty() -> "No city called \u201c$q\u201d."; else -> "" }
                found.orEmpty().forEach { p ->
                    results.addView(labels(p.name, p.region).apply { setPadding(0, px(9), 0, px(9)); dips(); setOnClickListener { pick(p) } })
                }
                swingIn(results)
                if (!found.isNullOrEmpty()) { field.clearFocus(); getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(field.windowToken, 0) }
            }
        }
        field.setOnEditorActionListener { _, _, _ -> go(); true }
        body.addView(field, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(18) })
        button("search", 12) { go() }
        body.addView(status); body.addView(results)
        field.requestFocus()
        field.postDelayed({ getSystemService(InputMethodManager::class.java).showSoftInput(field, 0) }, 350)
    }

    private fun pick(p: Place) {
        currentFocus?.let { getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken, 0) }
        Weather.choose(p)
        AppRepo.pin(Role.WEATHER)
        choosing = false; failed = false
        render()
        Weather.refresh(true) { failed = !it; if (!isDestroyed) render() }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (choosing && Weather.place != null) { choosing = false; render() } else @Suppress("DEPRECATION") super.onBackPressed()
    }

    private fun wind(kmh: Double) = if (Weather.fahrenheit) "${(kmh * 0.621).roundToInt()} mph" else "${kmh.roundToInt()} km/h"
    private fun icon(res: Int) = ImageView(this).apply { setImageResource(res); setColorFilter(skin.fg) }
    private fun cell(s: String, size: Float, color: Int) = TextView(this).apply { text = s; textSize = size; typeface = if (size < 18f) PLAIN else LIGHT; setTextColor(color) }
}
