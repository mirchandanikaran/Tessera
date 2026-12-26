package app.tessera.launcher

import java.text.Normalizer
import kotlin.math.hypot

/**
 * The words the keyboard can recognise, with how common each one is. Read once from the lists in the app's assets;
 * nothing you type is ever added. No Android in here, so it can be unit tested.
 */
class Lexicon(lists: List<String>) {
    val words: Array<String>
    /** How common, from 0 to 255. Each step up is a fixed ratio, so it adds up like a score. */
    val common: IntArray
    /** The keys a finger passes for each word, 0 for a to 25 for z. A double letter is one key. */
    val keys: Array<ByteArray>
    private val ends = arrayOfNulls<IntArray>(26 * 26)
    /** Word numbers in alphabetical order, for finishing a word from its first letters. */
    private val sorted: IntArray

    init {
        val best = HashMap<String, Int>()
        for (text in lists) {
            var n = 0
            for (line in text.lineSequence()) {
                if (line.startsWith("=")) n = line.substring(1).trim().toInt()
                else for (w in line.split(' ')) if (w.isNotEmpty() && n > (best[w] ?: -1)) best[w] = n
            }
        }
        val kept = best.entries.mapNotNull { (w, n) -> path(w).takeIf { it.size > 1 }?.let { Triple(w, n, it) } }
        words = Array(kept.size) { kept[it].first }
        common = IntArray(kept.size) { kept[it].second }
        keys = Array(kept.size) { kept[it].third }
        val groups = HashMap<Int, ArrayList<Int>>()
        keys.forEachIndexed { i, k -> groups.getOrPut(k.first() * 26 + k.last()) { ArrayList() }.add(i) }
        for ((g, l) in groups) ends[g] = l.toIntArray()
        sorted = words.indices.sortedBy { words[it].lowercase() }.toIntArray()
    }

    /** Words that start on key [a] and end on key [b]. */
    fun between(a: Int, b: Int): IntArray? = ends[a * 26 + b]

    /** The most common words that begin with what has been typed so far. */
    fun starting(typed: String, most: Int): List<String> {
        val t = typed.lowercase()
        if (t.isEmpty()) return emptyList()
        var lo = 0; var hi = sorted.size
        while (lo < hi) { val m = (lo + hi) / 2; if (words[sorted[m]].lowercase() < t) lo = m + 1 else hi = m }
        val found = ArrayList<Int>()
        while (lo < sorted.size && words[sorted[lo]].lowercase().startsWith(t)) found += sorted[lo++]
        return found.sortedByDescending { common[it] }.map { words[it] }.distinctBy { it.lowercase() }.take(most)
    }

    companion object {
        private val MARKS = Regex("\\p{Mn}+")
        fun path(word: String): ByteArray {
            val plain = if (word.all { it.code < 128 }) word else Normalizer.normalize(word, Normalizer.Form.NFD).replace(MARKS, "")
            val out = ByteArray(plain.length); var n = 0
            for (ch in plain) {
                val k = ch.lowercaseChar() - 'a'
                if (k in 0..25) { if (n == 0 || out[n - 1].toInt() != k) out[n++] = k.toByte() } else if (ch != '\'') return ByteArray(0)
            }
            return out.copyOf(n)
        }
    }
}

/**
 * Word Flow: works out which word a finger drew by sliding from letter to letter without lifting.
 *
 * Every word that starts and ends near where the finger did is a candidate. Each one's ideal path, straight lines
 * between its keys, is laid over the drawn path, and two things are measured: how far apart the paths run, and how
 * near the finger came to each of the word's keys, in order. Common words get a head start over rare ones.
 */
object Flow {
    /** Points each path is boiled down to, evenly spaced along it. */
    private const val N = 40
    /** How far from its first and last key, in key widths, a path may start and end. */
    private const val REACH = 1.7f
    // How much each thing counts, settled by trying thousands of simulated swipes. Accuracy changes little around these.
    private const val AWAY = 8f; private const val MISS = 7f; private const val USUAL = 0.048f; private const val LONG = 1.6f

    /**
     * The best guesses, most likely first. [xs] and [ys] are the drawn points. [cx] and [cy] are the middles of the
     * 26 letter keys. All are in the same units, and [wide] is the width of one key.
     */
    fun read(xs: FloatArray, ys: FloatArray, count: Int, cx: FloatArray, cy: FloatArray, wide: Float, lexicon: Lexicon, most: Int): List<String> {
        if (count < 2) return emptyList()
        val px = FloatArray(N); val py = FloatArray(N)
        val length = even(xs, ys, count, px, py) / wide
        for (i in 0 until N) { px[i] /= wide; py[i] /= wide }
        val kx = FloatArray(26) { cx[it] / wide }; val ky = FloatArray(26) { cy[it] / wide }
        fun near(x: Float, y: Float) = (0 until 26).filter { hypot(kx[it] - x, ky[it] - y) < REACH }
        val starts = near(px[0], py[0]); val stops = near(px[N - 1], py[N - 1])

        val tx = FloatArray(N); val ty = FloatArray(N)
        val wx = FloatArray(64); val wy = FloatArray(64)
        val row = FloatArray(N)
        val found = ArrayList<Pair<Int, Float>>()
        for (a in starts) for (b in stops) for (w in lexicon.between(a, b) ?: continue) {
            val k = lexicon.keys[w]
            if (k.size > 64) continue
            var ideal = 0f
            for (i in k.indices) {
                wx[i] = kx[k[i].toInt()]; wy[i] = ky[k[i].toInt()]
                if (i > 0) ideal += hypot(wx[i] - wx[i - 1], wy[i] - wy[i - 1])
            }
            // People cut corners, so a drawn path is rarely much longer than the ideal one and often a bit shorter.
            if (length > ideal * 1.5f + 1.5f || length < ideal * 0.55f - 1f) continue
            even(wx, wy, k.size, tx, ty)
            var away = 0f
            for (i in 0 until N) { val dx = px[i] - tx[i]; val dy = py[i] - ty[i]; away += dx * dx + dy * dy }
            away /= N
            val off = (length - ideal) / (ideal + 1.5f)
            found += w to USUAL * lexicon.common[w] - AWAY * away - MISS * missed(px, py, wx, wy, k.size, row) - LONG * off * off
        }
        found.sortByDescending { it.second }
        return found.asSequence().map { lexicon.words[it.first] }.distinctBy { it.lowercase() }.take(most).toList()
    }

    /** Mean squared distance from each key to the path, taking the keys in order along it. */
    private fun missed(px: FloatArray, py: FloatArray, wx: FloatArray, wy: FloatArray, keys: Int, row: FloatArray): Float {
        // row[i]: the least total so far, with the current key matched somewhere up to point i.
        for (j in 0 until keys) {
            var least = Float.MAX_VALUE
            for (i in 0 until N) {
                val dx = px[i] - wx[j]; val dy = py[i] - wy[j]
                val here = dx * dx + dy * dy + if (j == 0) 0f else row[i]
                if (here < least) least = here
                row[i] = least
            }
        }
        return row[N - 1] / keys
    }

    /** Spreads [N] points evenly along a path. Returns its length. */
    private fun even(xs: FloatArray, ys: FloatArray, count: Int, ox: FloatArray, oy: FloatArray): Float {
        var all = 0f
        for (i in 1 until count) all += hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1])
        val step = all / (N - 1)
        var i = 1; var gone = 0f
        ox[0] = xs[0]; oy[0] = ys[0]
        for (n in 1 until N) {
            val want = n * step
            while (i < count - 1 && gone + hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1]) < want) { gone += hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1]); i++ }
            val d = hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1])
            val t = if (d > 0f) ((want - gone) / d).coerceIn(0f, 1f) else 0f
            ox[n] = xs[i - 1] + (xs[i] - xs[i - 1]) * t; oy[n] = ys[i - 1] + (ys[i] - ys[i - 1]) * t
        }
        return all
    }
}
