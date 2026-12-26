package app.tessera.launcher

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A named accent colour. */
class Accent(val name: String, val color: Int)

/** Tessera's own palette; every shade is dark enough to carry white text. */
val ACCENTS = listOf(
    "ember" to "#E4472B", "tangerine" to "#E06A10", "marigold" to "#C98A06", "moss" to "#6F8F1F",
    "fern" to "#3C9D3F", "jade" to "#0F9D78", "lagoon" to "#0E93A8", "sky" to "#2389D7",
    "harbour" to "#2457D6", "iris" to "#6A55DB", "grape" to "#8A3FCF", "orchid" to "#BE3BB0",
    "flamingo" to "#DE437E", "cherry" to "#C4203B", "brick" to "#96392B", "cocoa" to "#7A5236",
    "clay" to "#A8694A", "pine" to "#2F6B57", "slate" to "#5B6B7C", "graphite" to "#4A4A54",
).map { Accent(it.first, Color.parseColor(it.second)) }

/** The colours of a page: dark or light, plus the accent. */
class Skin(dark: Boolean, val accent: Int) {
    val isDark = dark
    val bg = if (dark) Color.BLACK else Color.parseColor("#F4F3F1")
    val fg = if (dark) Color.WHITE else Color.parseColor("#1B1B1E")
    val dim = if (dark) Color.parseColor("#9A9AA2") else Color.parseColor("#66666E")
    val panel = if (dark) Color.parseColor("#1F1F24") else Color.WHITE
    val faint = if (dark) Color.parseColor("#2C2C33") else Color.parseColor("#D9D8D5")
}

/** Every setting, the Start layout, and backup and restore. Stored on the phone in one preferences file. */
object Prefs {
    private lateinit var sp: SharedPreferences
    private lateinit var dir: File

    /** Bumped on every visual change so the home screen knows to rebuild itself. */
    var revision = 0
        private set

    fun init(ctx: Context) {
        if (::sp.isInitialized) return
        sp = ctx.applicationContext.getSharedPreferences("tessera", Context.MODE_PRIVATE)
        dir = ctx.applicationContext.filesDir
    }

    private fun put(block: SharedPreferences.Editor.() -> Unit) {
        sp.edit().apply(block).apply()
        revision++
        Taskbar.changed()
    }

    var dark: Boolean
        get() = sp.getBoolean("dark", true)
        set(v) = put { putBoolean("dark", v) }
    var accent: Int
        get() = sp.getInt("accent", 0).coerceIn(ACCENTS.indices)
        set(v) = put { putInt("accent", v) }
    var ownColors: Boolean
        get() = sp.getBoolean("ownColors", false)
        set(v) = put { putBoolean("ownColors", v) }
    var liveCalendar: Boolean
        get() = sp.getBoolean("liveCalendar", false)
        set(v) = put { putBoolean("liveCalendar", v) }
    var livePhotos: Boolean
        get() = sp.getBoolean("livePhotos", false)
        set(v) = put { putBoolean("livePhotos", v) }

    var cols: Int
        get() = sp.getInt("cols", 4)
        set(v) {
            if (v == cols) return
            val repacked = tiles?.let { Grid.reflow(it, v) }
            put { putInt("cols", v) }
            if (repacked != null) tiles = repacked
        }

    /** Show only favourites on the photos tile. */
    var photoFavourites: Boolean
        get() = sp.getBoolean("photoFavourites", false)
        set(v) = put { putBoolean("photoFavourites", v) }

    /** Keys of apps left out of the app list. */
    var hidden: Set<String>
        get() = sp.getStringSet("hidden", null).orEmpty().toSet()
        set(v) = put { putStringSet("hidden", v) }

    /** Jobs Tessera's own tiles have already taken over on Start, so a tile the owner moves or removes stays that way. */
    var adopted: Set<String>
        get() = sp.getStringSet("adopted", null).orEmpty().toSet()
        set(v) = sp.edit().putStringSet("adopted", v).apply()

    /** Words typed to someone but not sent yet. */
    fun draft(to: String): String = sp.getString("draft:$to", null).orEmpty()
    fun draft(to: String, words: String) { if (words != draft(to)) sp.edit().apply { if (words.isBlank()) remove("draft:$to") else putString("draft:$to", words) }.apply() }

    var setupDone: Boolean
        get() = sp.getBoolean("setupDone", false)
        set(v) = put { putBoolean("setupDone", v) }

    /** Back, Start and search along the bottom of Tessera's own screens, in place of Android's buttons. */
    var buttons: Boolean
        get() = sp.getBoolean("buttons", true)
        set(v) = put { putBoolean("buttons", v) }
    /** The same bar in front of other apps too, once the owner has allowed it. */
    var everywhere: Boolean
        get() = sp.getBoolean("everywhere", true)
        set(v) = put { putBoolean("everywhere", v) }
    /** Hide that bar while a video or game fills the screen. */
    var aside: Boolean
        get() = sp.getBoolean("aside", false)
        set(v) = put { putBoolean("aside", v) }
    /** The shade opens as a page of its own, with nothing floating over other apps. Some phones only put up with that. */
    var shadePage: Boolean
        get() = sp.getBoolean("shadePage", Taskbar.guarded)
        set(v) = put { putBoolean("shadePage", v) }
    /** Tessera's notification shade in place of Android's, once the owner has allowed it. */
    var shade: Boolean
        get() = sp.getBoolean("shade", !Taskbar.guarded)
        set(v) = put { putBoolean("shade", v) }
    var controls: List<Control>
        get() = Control.read(sp.getString("controls", null))
        set(v) = put { putString("controls", Control.write(v)) }
    var barKeys: List<BarKey>
        get() = BarKey.read(sp.getString("barKeys", null))
        set(v) = put { putString("barKeys", BarKey.write(v)) }
    var barSize: Int
        get() = sp.getInt("barSize", 1).coerceIn(Taskbar.SIZES.indices)
        set(v) = put { putInt("barSize", v) }
    var barColour: Int
        get() = sp.getInt("barColour", 0).coerceIn(Taskbar.COLOURS.indices)
        set(v) = put { putInt("barColour", v) }

    /** Sliding from letter to letter types a word. */
    var flow: Boolean
        get() = sp.getBoolean("flow", true)
        set(v) = put { putBoolean("flow", v) }
    /** Hindi written in English letters, alongside English. On from the start on phones set to India. */
    var hinglish: Boolean
        get() = sp.getBoolean("hinglish", java.util.Locale.getDefault().country == "IN")
        set(v) = put { putBoolean("hinglish", v) }

    // ---- backup ----

    private val FLAGS = listOf("dark", "ownColors", "liveCalendar", "livePhotos", "photoFavourites", "lockScreen", "lockEvent", "buttons", "everywhere", "aside", "shade", "shadePage", "fahrenheit", "flow", "hinglish")

    /** Everything worth keeping. Widgets are left out: their ids mean nothing on another phone. */
    fun export(): String = JSONObject().put("tessera", 1).put("accent", accent).put("cols", cols).apply {
        for (f in FLAGS) if (sp.contains(f)) put(f, sp.getBoolean(f, false))
        put("hidden", JSONArray(hidden.toList()))
        put("controls", Control.write(controls)); put("barKeys", BarKey.write(barKeys)); put("barSize", barSize); put("barColour", barColour)
        weatherPlace?.let { put("weatherPlace", it) }
        tiles?.let { put("tiles", write(it.filterNot(Tile::isWidget))) }
    }.toString(2)

    /** Applies a backup only if all of it makes sense; otherwise throws and changes nothing. */
    fun restore(text: String) {
        val o = JSONObject(text)
        require(o.getInt("tessera") == 1)
        val columns = o.getInt("cols").also { require(it == 4 || it == 6) }
        val layout = o.optJSONArray("tiles")?.let(::read)?.filterNot(Tile::isWidget)?.distinctBy { it.key }?.let { Grid.tidy(it, columns) }
        val away = o.optJSONArray("hidden")?.let { a -> (0 until a.length()).map(a::getString).toSet() }.orEmpty()
        val place = o.optString("weatherPlace").ifEmpty { null }?.also { JSONObject(it) }
        val flags = FLAGS.filter(o::has).associateWith(o::getBoolean)
        val shade = o.getInt("accent").coerceIn(ACCENTS.indices)
        put {
            putInt("accent", shade); putInt("cols", columns); putStringSet("hidden", away)
            flags.forEach { (k, v) -> putBoolean(k, v) }
            // Backups from before 1.4 say nothing about the taskbar or the controls, so those stay as they are.
            if (o.has("controls")) putString("controls", Control.write(Control.read(o.getString("controls"))))
            if (o.has("barKeys")) putString("barKeys", BarKey.write(BarKey.read(o.getString("barKeys"))))
            if (o.has("barSize")) putInt("barSize", o.getInt("barSize"))
            if (o.has("barColour")) putInt("barColour", o.getInt("barColour"))
            putString("weatherPlace", place); remove("weatherCache"); putBoolean("setupDone", true)
            putString("tiles", layout?.let { write(it).toString() })
        }
    }

    /** Tells the home screen that tiles were changed from another page. */
    fun touch() = put { }

    /** Tessera's own cover over the phone's lock screen. Off until asked for. */
    var lockScreen: Boolean
        get() = sp.getBoolean("lockScreen", false)
        set(v) = put { putBoolean("lockScreen", v) }
    var lockEvent: Boolean
        get() = sp.getBoolean("lockEvent", false)
        set(v) = put { putBoolean("lockEvent", v) }

    /** The chosen city as JSON; null until one is picked. */
    var weatherPlace: String?
        get() = sp.getString("weatherPlace", null)
        set(v) = put { putString("weatherPlace", v); remove("weatherCache") }
    var fahrenheit: Boolean?
        get() = if (sp.contains("fahrenheit")) sp.getBoolean("fahrenheit", false) else null
        set(v) = put { putBoolean("fahrenheit", v == true) }

    /** Last forecast. Saved without touching [revision], since it only repaints one tile. */
    var weatherCache: String?
        get() = sp.getString("weatherCache", null)
        set(v) = sp.edit().putString("weatherCache", v).apply()

    /** The owner's own picture for the Start button, if they chose one. */
    val startIcon: File get() = File(dir, "start.png")
    val lockPhoto: File get() = File(dir, "lock.jpg")
    val backdrop: File get() = File(dir, "backdrop.jpg")
    fun backdropChanged() = put { }

    /** Null until the first layout has been made. */
    var tiles: List<Tile>?
        get() = sp.getString("tiles", null)?.let { read(JSONArray(it)) }
        set(v) = sp.edit().putString("tiles", v?.let { write(it).toString() }).apply()

    private fun read(a: JSONArray): List<Tile> = (0 until a.length()).map {
        val o = a.getJSONObject(it)
        Tile(
            o.getString("k"), o.getInt("x"), o.getInt("y"), TileSize.valueOf(o.getString("s")),
            o.optString("n"), o.optJSONArray("c")?.let(::read).orEmpty(),
        )
    }

    private fun write(list: List<Tile>): JSONArray = JSONArray(list.map { t ->
        JSONObject().put("k", t.key).put("x", t.x).put("y", t.y).put("s", t.size.name).apply {
            if (t.name.isNotEmpty()) put("n", t.name)
            if (t.isFolder) put("c", write(t.kids))
        }
    })

    fun resetTiles() = put { remove("tiles") }

    fun skin() = Skin(dark, ACCENTS[accent].color)
}
