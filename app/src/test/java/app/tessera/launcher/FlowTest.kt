package app.tessera.launcher

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.Random
import kotlin.math.hypot

/** Draws made-up swipes, shaky and with cut corners like real ones, and checks what the keyboard makes of them. */
class FlowTest {
    companion object {
        private fun list(name: String) = File("src/main/assets/$name").readText()
        val both by lazy { Lexicon(listOf(list("words.txt"), list("hinglish.txt"))) }
        val cx = FloatArray(26); val cy = FloatArray(26)
        init {
            // The same places the keyboard puts its keys, with one key's width as 1 and a row 1.33 high.
            Typing.rows(Board.LETTERS).take(3).forEachIndexed { r, keys ->
                var x = (10 - keys.sumOf { it.weight.toDouble() }.toFloat()) / 2
                for (k in keys) { if (k.kind == KeyKind.CHAR) { val i = k.out[0] - 'a'; cx[i] = x + k.weight / 2; cy[i] = (r + 0.5f) * 1.33f }; x += k.weight }
            }
        }
    }

    /** [shake]: how far, in key widths, the finger typically misses each key. [cut]: how much corners are rounded off. */
    private fun draw(word: String, shake: Float, cut: Float, r: Random): Pair<FloatArray, FloatArray> {
        val k = Lexicon.path(word)
        val lean = (r.nextGaussian() * shake * 0.4f).toFloat(); val drop = (r.nextGaussian() * shake * 0.4f).toFloat()
        val x = FloatArray(k.size) { cx[k[it].toInt()] + lean + (r.nextGaussian() * shake).toFloat() }
        val y = FloatArray(k.size) { cy[k[it].toInt()] + drop + (r.nextGaussian() * shake).toFloat() }
        val ax = ArrayList<Float>(); val ay = ArrayList<Float>()
        for (i in 1 until k.size) {
            val steps = maxOf(2, (hypot(x[i] - x[i - 1], y[i] - y[i - 1]) / 0.12f).toInt())
            for (s in 0 until steps) { ax += x[i - 1] + (x[i] - x[i - 1]) * s / steps; ay += y[i - 1] + (y[i] - y[i - 1]) * s / steps }
        }
        ax += x.last(); ay += y.last()
        val w = (cut / 0.12f).toInt(); val n = ax.size
        fun smooth(v: List<Float>) = FloatArray(n) { i -> val h = minOf(w, i, n - 1 - i); (i - h..i + h).map { v[it] }.average().toFloat() }
        return smooth(ax) to smooth(ay)
    }

    private fun read(word: String, shake: Float, cut: Float, r: Random, lex: Lexicon = both, most: Int = 6): List<String> {
        val (x, y) = draw(word, shake, cut, r)
        return Flow.read(x, y, x.size, cx, cy, 1f, lex, most)
    }

    /** Share of swipes read right first time, and share where the word was at least offered. */
    private fun score(words: List<String>, shake: Float, cut: Float, seed: Long = 7): Pair<Float, Float> {
        val r = Random(seed); var first = 0; var offered = 0
        for (w in words) { val got = read(w, shake, cut, r).map { it.lowercase() }; if (got.firstOrNull() == w.lowercase()) first++; if (w.lowercase() in got) offered++ }
        return first / words.size.toFloat() to offered / words.size.toFloat()
    }

    private val english by lazy { val l = Lexicon(listOf(list("words.txt"))); l.words.indices.sortedByDescending { l.common[it] }.map { l.words[it] }.filter { Lexicon.path(it).size > 1 } }
    private val hinglish by lazy { list("hinglish.txt").lines().filterNot { it.startsWith("=") }.flatMap { it.split(' ') }.filter { Lexicon.path(it).size > 1 } }

    private fun check(words: List<String>, shake: Float, cut: Float, first: Float, offered: Float) {
        val (a, b) = score(words, shake, cut)
        println("FLOW shake=$shake words=${words.size} first=$a offered=$b")
        assertTrue("right first time $a", a >= first); assertTrue("offered $b", b >= offered)
    }

    @Test fun neatSwipes() = check(english.take(1500), 0f, 0f, 0.97f, 0.995f)
    @Test fun ordinarySwipes() = check(english.take(1500), 0.22f, 0.35f, 0.91f, 0.985f)
    @Test fun carelessSwipes() = check(english.take(1500), 0.32f, 0.5f, 0.76f, 0.94f)
    @Test fun rarerWords() = check(english.subList(3000, 15000).filterIndexed { i, _ -> i % 10 == 0 }, 0.22f, 0.35f, 0.82f, 0.97f)
    @Test fun hinglishSwipes() = check(hinglish.take(700), 0.22f, 0.35f, 0.85f, 0.98f)

    @Test fun everydayWords() {
        val r = Random(3)
        for (w in listOf("hello", "thanks", "good", "morning", "going", "home", "don't", "colour", "nahi", "kya", "theek", "bahut", "accha", "yaar", "kaise"))
            assertTrue("$w -> ${read(w, 0.12f, 0.25f, r)}", w in read(w, 0.12f, 0.25f, r))
    }

    /** These pairs are the same swipe, so only the list can tell which spelling people mean. */
    @Test fun usualSpellingFirst() {
        for ((usual, other) in listOf("theek" to "thek", "saath" to "sath", "acha" to "accha", "na" to "naa", "pyaar" to "pyar", "shaadi" to "shadi")) {
            val got = read(usual, 0f, 0f, Random(1))
            val a = got.indexOf(usual); val b = got.indexOf(other)
            assertTrue("$usual before $other in $got", a >= 0 && (b < 0 || a < b))
        }
    }

    @Test fun englishOnlyLeavesHindiOut() {
        val plain = Lexicon(listOf(list("words.txt")))
        assertFalse("nahi" in plain.words); assertTrue("nahi" in both.words); assertTrue("hello" in plain.words)
    }

    @Test fun pathsIgnoreMarksAndDoubles() {
        assertEquals("helo", Lexicon.path("Hello").joinToString("") { ('a' + it.toInt()).toString() })
        assertEquals("dont", Lexicon.path("don't").joinToString("") { ('a' + it.toInt()).toString() })
        assertEquals("cafe", Lexicon.path("caf\u00e9").joinToString("") { ('a' + it.toInt()).toString() })
        assertEquals(0, Lexicon.path("e-mail").size)
    }

    @Test fun finishesWords() {
        assertTrue("tomorrow" in both.starting("tomor", 4)); assertTrue("nahi" in both.starting("nah", 4))
        assertTrue(both.starting("", 4).isEmpty()); assertTrue(both.starting("zzzzq", 4).isEmpty())
    }

    @Test fun nonsenseIsHarmless() {
        assertTrue(Flow.read(FloatArray(1), FloatArray(1), 1, cx, cy, 1f, both, 6).isEmpty())
        Flow.read(floatArrayOf(3f, 3f), floatArrayOf(1f, 1f), 2, cx, cy, 1f, both, 6)
        assertTrue(Flow.read(floatArrayOf(-40f, 90f), floatArrayOf(-40f, 90f), 2, cx, cy, 1f, both, 6).isEmpty())
    }

    @Test fun spacesAndCapitals() {
        assertEquals("", Typing.gap("")); assertEquals("", Typing.gap("hi ")); assertEquals(" ", Typing.gap("hi")); assertEquals(" ", Typing.gap("hi,"))
        assertEquals("", Typing.gap("(")); assertEquals("", Typing.gap("say \"")); assertEquals(" ", Typing.gap("say \"hi\""))
        assertEquals("Kya", Typing.cased("kya", true, false)); assertEquals("KYA", Typing.cased("kya", false, true)); assertEquals("Delhi", Typing.cased("Delhi", false, false))
    }
}
