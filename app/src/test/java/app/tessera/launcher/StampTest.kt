package app.tessera.launcher

import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Test

class StampTest {
    private fun at(h: Int, m: Int) = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 26, h, m, 0) }.timeInMillis
    @Test fun timesAreTwentyFourHour() { assertEquals("19:11", Stamp.time(at(19, 11))); assertEquals("07:05", Stamp.time(at(7, 5))); assertEquals("00:00", Stamp.time(at(0, 0))); assertEquals("12:30", Stamp.time(at(12, 30))) }
}
