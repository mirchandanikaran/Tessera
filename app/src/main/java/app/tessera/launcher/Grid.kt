package app.tessera.launcher

enum class TileSize(val w: Int, val h: Int) {
    SMALL(1, 1), MEDIUM(2, 2), WIDE(4, 2), LARGE(4, 4);

    fun next() = when (this) {
        MEDIUM -> SMALL
        SMALL -> WIDE
        WIDE, LARGE -> MEDIUM
    }

    /** Widgets need room, so they skip the small size and get a big one instead. */
    fun nextForWidget() = when (this) {
        MEDIUM, SMALL -> WIDE
        WIDE -> LARGE
        LARGE -> MEDIUM
    }
}

const val FOLDER = "folder:"

/** Prefix of an Android widget's tile key; the rest is its widget id on this phone. */
const val WIDGET = "widget:"

/** An app on Start, or a folder: a tile whose key starts with [FOLDER] and which carries its own small grid. */
data class Tile(
    val key: String, val x: Int, val y: Int, val size: TileSize,
    val name: String = "", val kids: List<Tile> = emptyList(),
) {
    val isFolder get() = key.startsWith(FOLDER)
    val isWidget get() = key.startsWith(WIDGET)
    fun grown() = copy(size = if (isWidget) size.nextForWidget() else size.next())
}

/** Pure layout rules for the Start grid. Gaps inside a row are allowed; fully empty rows are not. */
object Grid {
    private fun hits(a: Tile, b: Tile) =
        a.x < b.x + b.size.w && b.x < a.x + a.size.w && a.y < b.y + b.size.h && b.y < a.y + a.size.h

    fun rows(tiles: List<Tile>) = tiles.maxOfOrNull { it.y + it.size.h } ?: 0

    private fun clamp(t: Tile, cols: Int) =
        t.copy(x = t.x.coerceIn(0, cols - t.size.w), y = t.y.coerceAtLeast(0))

    /** Places [anchor] exactly where it asks to be and pushes whatever it covers downwards. */
    fun settle(tiles: List<Tile>, cols: Int, anchor: String? = null): List<Tile> {
        val placed = ArrayList<Tile>(tiles.size)
        val order = tiles.sortedWith(compareBy({ it.key != anchor }, { it.y }, { it.x }))
        for (t in order) {
            var c = clamp(t, cols)
            while (true) {
                val blocker = placed.firstOrNull { hits(it, c) } ?: break
                c = c.copy(y = blocker.y + blocker.size.h)
            }
            placed += c
        }
        return collapse(placed)
    }

    private fun collapse(tiles: List<Tile>): List<Tile> {
        val used = BooleanArray(rows(tiles))
        for (t in tiles) for (r in t.y until t.y + t.size.h) used[r] = true
        val shift = IntArray(used.size)
        var empty = 0
        for (r in used.indices) { shift[r] = empty; if (!used[r]) empty++ }
        return tiles.map { it.copy(y = it.y - shift[it.y]) }.sortedWith(compareBy({ it.y }, { it.x }))
    }

    fun move(tiles: List<Tile>, key: String, x: Int, y: Int, cols: Int) =
        settle(tiles.map { if (it.key == key) it.copy(x = x, y = y) else it }, cols, key)

    fun resize(tiles: List<Tile>, key: String, cols: Int) =
        settle(tiles.map { if (it.key == key) it.grown() else it }, cols, key)

    fun remove(tiles: List<Tile>, key: String, cols: Int) = settle(tiles.filter { it.key != key }, cols)

    fun add(tiles: List<Tile>, key: String, size: TileSize, cols: Int, name: String = ""): List<Tile> {
        var y = (rows(tiles) - 2).coerceAtLeast(0)
        while (true) {
            for (x in 0..cols - size.w) {
                val t = Tile(key, x, y, size, name)
                if (tiles.none { hits(it, t) }) return tiles + t
            }
            y++
        }
    }

    // ---- folders ----

    fun holds(tiles: List<Tile>, key: String) = tiles.any { t -> t.key == key || t.kids.any { it.key == key } }

    /** Every app on Start, including the ones inside folders. */
    fun apps(tiles: List<Tile>) = tiles.flatMap { if (it.isFolder) it.kids else listOf(it) }

    /** Hands a tile over to another app without moving it. */
    fun swap(tiles: List<Tile>, old: String, new: String): List<Tile> =
        tiles.map { t -> if (t.key == old) t.copy(key = new) else if (t.kids.any { it.key == old }) t.copy(kids = swap(t.kids, old, new)) else t }

    /** Removes a tile wherever it lives. */
    fun without(tiles: List<Tile>, key: String, cols: Int) = tidy(lift(tiles, key), cols)

    /** Takes a tile out but leaves the hole, so a drag can decide what fills it. */
    fun lift(tiles: List<Tile>, key: String) =
        tiles.filter { it.key != key }.map { t -> if (t.kids.any { it.key == key }) t.copy(kids = t.kids.filter { it.key != key }) else t }

    /** A folder needs two apps to be worth having; with fewer it turns back into its last app. */
    fun tidy(tiles: List<Tile>, cols: Int) = settle(tiles.mapNotNull { t ->
        when {
            !t.isFolder -> t
            t.kids.size >= 2 -> t.copy(kids = settle(t.kids, cols))
            else -> t.kids.firstOrNull()?.copy(x = t.x, y = t.y, size = t.size)
        }
    }, cols)

    /** Drops [tile] onto [onto], making a folder there or adding to the one that already exists. */
    fun group(tiles: List<Tile>, tile: Tile, onto: String, newKey: String, cols: Int) = settle(tiles.map { t ->
        when {
            t.key != onto -> t
            t.isFolder -> t.copy(kids = add(t.kids, tile.key, tile.size, cols, tile.name))
            else -> Tile(newKey, t.x, t.y, t.size, "folder", reflow(listOf(t, tile).map { it.copy(size = TileSize.MEDIUM) }, cols))
        }
    }, cols)

    /** Undoes a folder, laying its apps out where it stood. */
    fun ungroup(tiles: List<Tile>, key: String, cols: Int): List<Tile> {
        val f = tiles.firstOrNull { it.key == key } ?: return tiles
        val room = rows(f.kids)
        return settle(tiles.filter { it.key != key }.map { if (it.y >= f.y) it.copy(y = it.y + room) else it } +
            f.kids.map { it.copy(y = it.y + f.y) }, cols)
    }

    fun pack(items: List<Pair<String, TileSize>>, cols: Int) = reflow(items.map { Tile(it.first, 0, 0, it.second) }, cols)

    /** First-fit in reading order; used for the first layout and when the column count changes. */
    fun reflow(tiles: List<Tile>, cols: Int): List<Tile> {
        val out = ArrayList<Tile>()
        for (tile in tiles) {
            var y = 0
            search@ while (true) {
                for (x in 0..cols - tile.size.w) {
                    val t = tile.copy(x = x, y = y)
                    if (out.none { hits(it, t) }) { out += t; break@search }
                }
                y++
            }
        }
        return collapse(out.map { if (it.isFolder) it.copy(kids = reflow(it.kids, cols)) else it })
    }
}
