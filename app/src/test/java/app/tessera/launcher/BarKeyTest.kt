package app.tessera.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyTest {
    @Test fun nothingSavedGivesTheUsualBar() { assertEquals(BarKey.USUAL, BarKey.read(null)); assertEquals(BarKey.USUAL, BarKey.read("")); assertEquals(BarKey.USUAL, BarKey.read("NOPE,?")) }
    @Test fun orderSurvivesSaving() { val k = listOf(BarKey.SEARCH, BarKey.START, BarKey.RECENTS, BarKey.BACK); assertEquals(k, BarKey.read(BarKey.write(k))) }
    @Test fun unknownAndRepeatedButtonsAreDropped() = assertEquals(listOf(BarKey.START, BarKey.BACK), BarKey.read("START,BACK,BACK,WAT,START"))
    @Test fun startCantBeLost() {
        assertEquals(listOf(BarKey.BACK, BarKey.START), BarKey.read("BACK"))
        val full = BarKey.read(BarKey.entries.filter { it != BarKey.START }.joinToString(",") { it.name })
        assertTrue(BarKey.START in full); assertEquals(BarKey.MOST, full.size)
        val late = BarKey.read((BarKey.entries - BarKey.START + BarKey.START).joinToString(",") { it.name })
        assertTrue(BarKey.START in late); assertEquals(BarKey.MOST, late.size)
    }
    @Test fun movingStopsAtTheEnds() {
        val k = BarKey.USUAL
        assertEquals(listOf(BarKey.START, BarKey.BACK, BarKey.SEARCH), BarKey.move(k, BarKey.BACK, 1))
        assertEquals(k, BarKey.move(k, BarKey.BACK, -1)); assertEquals(k, BarKey.move(k, BarKey.SEARCH, 1)); assertEquals(k, BarKey.move(k, BarKey.QUICK, 1))
    }
}
