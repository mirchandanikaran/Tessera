package app.tessera.launcher

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** The city the forecast is for. */
class Place(val name: String, val region: String, val lat: Double, val lon: Double)
/** The forecast for one hour. [code] is a WMO weather code. */
class Hour(val time: Long, val temp: Double, val code: Int, val isDay: Boolean)
/** The forecast for one day, with the chance of rain in percent. */
class Day(val time: Long, val code: Int, val hi: Double, val lo: Double, val rain: Int)
/** Everything one download brings. */
class Forecast(
    val place: String, val zone: String, val fetched: Long,
    val temp: Double, val feels: Double, val humidity: Int, val wind: Double, val code: Int, val isDay: Boolean,
    val hours: List<Hour>, val days: List<Day>,
)

/**
 * The only part of Tessera that goes online. It talks to Open-Meteo, sending a city search or the
 * coordinates of the city that was picked, and nothing else.
 */
object Weather {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var lastTry = 0L

    var now: Forecast? = null
        private set

    val place: Place? get() = Prefs.weatherPlace?.let { s ->
        runCatching { JSONObject(s).run { Place(getString("name"), optString("region"), getDouble("lat"), getDouble("lon")) } }.getOrNull()
    }

    /** Shows the saved forecast at once, then fetches a new one if it is older than half an hour. */
    fun refresh(force: Boolean = false, done: (Boolean) -> Unit = {}) {
        val p = place
        if (p == null) { now = null; done(false); return }
        if (now?.let { it.place != p.name } == true) forget() // another city was chosen or restored
        if (now == null) now = Prefs.weatherCache?.let { runCatching { parse(JSONObject(it)) }.getOrNull() }
        val t = System.currentTimeMillis()
        val fresh = now?.let { t - it.fetched < 30 * 60_000L } == true
        if (!force && (fresh || t - lastTry < 3 * 60_000L)) { done(now != null); return }
        lastTry = t
        worker.execute {
            val r = runCatching {
                val o = JSONObject(get("https://api.open-meteo.com/v1/forecast?latitude=${"%.2f".format(Locale.US, p.lat)}&longitude=${"%.2f".format(Locale.US, p.lon)}" +
                    "&current=temperature_2m,apparent_temperature,relative_humidity_2m,wind_speed_10m,weather_code,is_day" +
                    "&hourly=temperature_2m,weather_code,is_day&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
                    "&timezone=auto&forecast_days=7&forecast_hours=24&timeformat=unixtime"))
                o.put("t_place", p.name).put("t_fetched", System.currentTimeMillis())
                parse(o) to o.toString()
            }.getOrNull()
            main.post {
                if (r != null && place?.name == p.name) { now = r.first; Prefs.weatherCache = r.second; Live.changed() }
                done(r != null)
            }
        }
    }

    fun forget() { now = null; lastTry = 0 }

    fun search(q: String, done: (List<Place>?) -> Unit) = worker.execute {
        val r = runCatching {
            val a = JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?count=8&format=json&language=${Locale.getDefault().language}&name=${URLEncoder.encode(q, "UTF-8")}"))
                .optJSONArray("results") ?: JSONArray()
            (0 until a.length()).map { i ->
                a.getJSONObject(i).run {
                    Place(getString("name"), listOf(optString("admin1"), optString("country")).filter { it.isNotBlank() }.joinToString(", "), getDouble("latitude"), getDouble("longitude"))
                }
            }
        }.getOrNull()
        main.post { done(r) }
    }

    fun choose(p: Place) {
        forget()
        Prefs.weatherPlace = JSONObject().put("name", p.name).put("region", p.region).put("lat", p.lat).put("lon", p.lon).toString()
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 10_000
        c.setRequestProperty("User-Agent", "Tessera") // the default would name the phone model
        try {
            check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    private fun parse(o: JSONObject): Forecast {
        val c = o.getJSONObject("current"); val h = o.getJSONObject("hourly"); val d = o.getJSONObject("daily")
        fun JSONObject.at(k: String, i: Int) = getJSONArray(k).optDouble(i, 0.0)
        return Forecast(
            o.getString("t_place"), o.optString("timezone", "GMT"), o.getLong("t_fetched"),
            c.getDouble("temperature_2m"), c.getDouble("apparent_temperature"), c.optInt("relative_humidity_2m"),
            c.optDouble("wind_speed_10m", 0.0), c.getInt("weather_code"), c.optInt("is_day", 1) == 1,
            (0 until h.getJSONArray("time").length()).map {
                Hour(h.getJSONArray("time").getLong(it) * 1000, h.at("temperature_2m", it), h.at("weather_code", it).toInt(), h.at("is_day", it) > 0)
            },
            (0 until d.getJSONArray("time").length()).map {
                Day(d.getJSONArray("time").getLong(it) * 1000, d.at("weather_code", it).toInt(), d.at("temperature_2m_max", it), d.at("temperature_2m_min", it), d.at("precipitation_probability_max", it).toInt())
            },
        )
    }

    // ---- wording ----

    val fahrenheit get() = Prefs.fahrenheit ?: (Locale.getDefault().country in setOf("US", "LR", "BS", "BZ", "KY", "PW", "FM", "MH"))

    fun temp(c: Double) = "${(if (fahrenheit) c * 9 / 5 + 32 else c).roundToInt()}\u00b0"

    fun clock(f: Forecast, pattern: String, time: Long): String =
        SimpleDateFormat(pattern, Locale.getDefault()).apply { timeZone = TimeZone.getTimeZone(f.zone) }.format(Date(time))

    /** Says so when the reading is too old to trust; null while it is current. */
    fun age(f: Forecast): String? {
        val h = (System.currentTimeMillis() - f.fetched) / 3600_000
        return when { h < 3 -> null; h < 48 -> "$h hours old"; else -> "${h / 24} days old" }
    }

    fun words(code: Int) = when (code) {
        0 -> "Clear"; 1 -> "Mostly clear"; 2 -> "Partly cloudy"; 3 -> "Cloudy"
        45, 48 -> "Fog"
        51, 53, 55 -> "Drizzle"; 56, 57, 66, 67 -> "Freezing rain"
        61, 80 -> "Light rain"; 63, 81 -> "Rain"; 65, 82 -> "Heavy rain"
        71, 85 -> "Light snow"; 73, 77 -> "Snow"; 75, 86 -> "Heavy snow"
        95 -> "Thunderstorm"; 96, 99 -> "Storm with hail"
        else -> "Unsettled"
    }

    fun glyph(code: Int, day: Boolean) = when (code) {
        0 -> if (day) R.drawable.g_w_sun else R.drawable.g_w_moon
        1, 2 -> if (day) R.drawable.g_w_partly else R.drawable.g_w_cloud
        45, 48 -> R.drawable.g_w_fog
        in 71..77, 85, 86 -> R.drawable.g_w_snow
        95, 96, 99 -> R.drawable.g_w_storm
        in 51..67, in 80..82 -> R.drawable.g_w_rain
        else -> R.drawable.g_w_cloud
    }
}
