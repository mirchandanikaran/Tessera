package app.tessera.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NumTest {
    @Test fun sameLineHoweverItIsWritten() {
        val k = Num.key("+91 98765 43210")
        for (s in listOf("098765 43210", "9876543210", "(98765) 43-210", "0091 9876543210")) assertEquals(s, k, Num.key(s))
        assertFalse(k == Num.key("+91 98765 43211"))
        assertEquals("121", Num.key("121"))
        assertEquals(Num.key("ax-mybank"), Num.key("AX-MYBANK"))
        assertEquals("", Num.key(null))
    }
    @Test fun whoCanBeAnswered() {
        assertTrue(Num.canReply("+15551234")); assertTrue(Num.canReply("121"))
        assertFalse(Num.canReply("AX-MYBANK")); assertFalse(Num.canReply(""))
    }
    @Test fun pastedNumbers() {
        assertEquals("+919876543210", Num.clean("+91 (98765) 43-210"))
        assertEquals("*123#", Num.clean("*123#"))
        assertEquals("12", Num.clean("1+2"))
        assertEquals("123", Num.clean("१२३"))
    }
    @Test fun keypadSpelling() {
        assertTrue(Num.spells("John Smith", "5646")); assertTrue(Num.spells("John Smith", "76484")); assertTrue(Num.spells("John Smith", "56467"))
        assertTrue(Num.spells("Émile", "3645")); assertFalse(Num.spells("John Smith", "646"))
        assertFalse(Num.spells("John", "")); assertFalse(Num.spells("John", "5*")); assertFalse(Num.spells("राम", "7"))
    }
    @Test fun callsFoldTogether() {
        fun c(id: Long, n: String, type: Int) = CallItem(listOf(id), n, false, type, 100 - id, 0, null, id == 2L)
        val g = Num.group(listOf(c(1, "+919876543210", 3), c(2, "9876543210", 3), c(3, "9876543210", 1), c(4, "121", 1), c(5, "121", 1)))
        assertEquals(listOf(listOf(1L, 2L), listOf(3L), listOf(4L, 5L)), g.map { it.ids })
        assertTrue(g[0].fresh); assertFalse(g[1].fresh); assertEquals(99L, g[0].date)
        assertTrue(Num.group(emptyList()).isEmpty())
    }
    @Test fun callLengths() {
        assertEquals("0 sec", Num.length(0)); assertEquals("2 min 5 sec", Num.length(125)); assertEquals("1 hr 1 min", Num.length(3661))
    }
    @Test fun pictureMessageNotices() {
        val pdu = byteArrayOf(0x8C.toByte(), 0x82.toByte(), 0x98.toByte()) + "T1\u0000".toByteArray() + byteArrayOf(0x89.toByte(), 0x18, 0x80.toByte()) + "+15551234/TYPE=PLMN\u0000".toByteArray()
        assertTrue(Num.isMmsNotice(pdu)); assertEquals("+15551234", Num.mmsSender(pdu))
        assertFalse(Num.isMmsNotice(byteArrayOf(0x8C.toByte(), 0x86.toByte(), 0))); assertNull(Num.mmsSender(byteArrayOf(1, 2, 3)))
    }
    @Test fun tilesChangeHandsInPlace() {
        val t = Grid.pack(listOf("a" to TileSize.WIDE, "old" to TileSize.SMALL, "b" to TileSize.MEDIUM), 4)
        val n = Grid.swap(t, "old", "new")
        assertEquals(t.map { Triple(it.x, it.y, it.size) }, n.map { Triple(it.x, it.y, it.size) })
        assertTrue(Grid.holds(n, "new")); assertFalse(Grid.holds(n, "old"))
        val f = Grid.group(t, t.first { it.key == "old" }, "b", FOLDER + "1", 4).let { Grid.swap(it, "old", "new") }
        assertTrue(Grid.holds(f, "new")); assertFalse(f.any { x -> x.kids.any { it.key == "old" } })
    }
}
