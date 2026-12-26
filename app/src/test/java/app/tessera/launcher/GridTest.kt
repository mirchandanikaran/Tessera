package app.tessera.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class TypingTest {
    @org.junit.Test fun boardsFitTheGrid() {
        for (b in listOf(Board.LETTERS, Board.SYMBOLS, Board.MORE)) for (r in Typing.rows(b)) org.junit.Assert.assertTrue("$b", r.sumOf { it.weight.toDouble() } <= 10.0)
        for (b in Board.entries) org.junit.Assert.assertTrue("$b can be left", b == Board.PAD || Typing.rows(b).flatten().any { it.goes == Board.LETTERS || b == Board.LETTERS })
        org.junit.Assert.assertEquals(('a'..'z').toSet(), Typing.rows(Board.LETTERS).flatten().mapNotNull { it.out.singleOrNull()?.takeIf { c -> c in 'a'..'z' } }.toSet())
    }
    @org.junit.Test fun wordsAndSentences() {
        org.junit.Assert.assertEquals("don't", Typing.word("I don't"))
        org.junit.Assert.assertEquals("", Typing.word("done "))
        org.junit.Assert.assertEquals("hi", Typing.word("say 'hi"))
        org.junit.Assert.assertEquals("see you tomorow", Typing.sentence("Hi there. see you tomorow"))
        org.junit.Assert.assertEquals("tomorow", Typing.sentence("tomorow"))
        org.junit.Assert.assertEquals("", Typing.sentence("Done."))
        org.junit.Assert.assertTrue(Typing.endsSentence("k "))
        org.junit.Assert.assertFalse(Typing.endsSentence(". "))
        org.junit.Assert.assertFalse(Typing.endsSentence("  "))
        org.junit.Assert.assertEquals("Hello", Typing.match("Helo", "hello"))
        org.junit.Assert.assertEquals("HELLO", Typing.match("HELO", "hello"))
    }
}

class GridTest {
    private fun check(tiles: List<Tile>, cols: Int) {
        val seen = HashSet<Pair<Int, Int>>()
        for (t in tiles) for (x in t.x until t.x + t.size.w) for (y in t.y until t.y + t.size.h) {
            assertTrue("off grid $t", x in 0 until cols && y >= 0)
            assertTrue("overlap at $x,$y", seen.add(x to y))
        }
        for (r in 0 until Grid.rows(tiles)) assertTrue("empty row $r", seen.any { it.second == r })
    }

    @Test fun smallTilesStackBesideMedium() {
        val t = Grid.pack(listOf("m" to TileSize.MEDIUM, "a" to TileSize.SMALL, "b" to TileSize.SMALL, "c" to TileSize.SMALL), 4)
        assertEquals(Tile("c", 2, 1, TileSize.SMALL), t.first { it.key == "c" })
    }

    @Test fun movedTileKeepsItsSpot() {
        val t = Grid.pack(listOf("a" to TileSize.WIDE, "b" to TileSize.MEDIUM, "c" to TileSize.MEDIUM), 4)
        val m = Grid.move(t, "c", 0, 0, 4)
        assertEquals(0, m.first { it.key == "c" }.y)
        assertEquals(2, m.first { it.key == "a" }.y)
        check(m, 4)
    }

    @Test fun randomEditsNeverOverlapOrLoseTiles() {
        val rnd = Random(7)
        for (cols in listOf(4, 6)) {
            var t = Grid.pack((0 until 18).map { "t$it" to TileSize.entries[rnd.nextInt(3)] }, cols)
            var n = 18
            repeat(3000) { i ->
                val k = t[rnd.nextInt(t.size)].key
                t = when (rnd.nextInt(8)) {
                    0 -> Grid.resize(t, k, cols)
                    1 -> if (t.size > 5) Grid.remove(t, k, cols).also { n-- } else t
                    2 -> if (t.size < 30) Grid.add(t, "n$i", TileSize.MEDIUM, cols).also { n++ } else t
                    else -> Grid.move(t, k, rnd.nextInt(cols), rnd.nextInt(30), cols)
                }
                assertEquals(n, t.size)
                check(t, cols)
            }
        }
    }

    @Test fun foldersGrowShrinkAndDissolve() {
        var t = Grid.pack(listOf("a" to TileSize.WIDE, "b" to TileSize.MEDIUM, "c" to TileSize.SMALL, "d" to TileSize.SMALL), 4)
        val c = t.first { it.key == "c" }
        t = Grid.group(Grid.lift(t, "c"), c, "b", FOLDER + "1", 4)
        val f = t.first { it.isFolder }
        assertEquals(setOf("b", "c"), f.kids.map { it.key }.toSet())
        assertEquals(setOf("a", "b", "c", "d"), Grid.apps(t).map { it.key }.toSet())
        check(t, 4); check(f.kids, 4)
        t = Grid.group(Grid.lift(t, "d"), t.first { it.key == "d" }, f.key, "unused", 4)
        assertEquals(3, t.first { it.isFolder }.kids.size)
        val six = Grid.reflow(t, 6)
        assertEquals(3, six.first { it.isFolder }.kids.size); check(six, 6)
        val flat = Grid.ungroup(t, f.key, 4)
        assertEquals(4, flat.size); check(flat, 4)
        t = Grid.without(Grid.without(t, "b", 4), "c", 4)
        assertTrue(t.none { it.isFolder }); assertTrue(Grid.holds(t, "d")); check(t, 4)
    }

    @Test fun repackingToFewerColumnsFits() {
        val six = Grid.pack((0 until 20).map { "t$it" to TileSize.entries[it % 3] }, 6)
        check(Grid.pack(six.map { it.key to it.size }, 4), 4)
    }
}
