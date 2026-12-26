package app.tessera.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlsTest {
    @Test fun everythingShowsUntilChosen() { assertEquals(Control.entries.toList(), Control.read(null)); assertEquals(Control.entries.toList(), Control.read("?")) }
    @Test fun choiceSurvivesSaving() { val l = listOf(Control.TORCH, Control.WIFI); assertEquals(l, Control.read(Control.write(l))); assertEquals(l, Control.read("TORCH,WIFI,TORCH,OLD")) }
    @Test fun brightnessReachesBothEndsOnEitherScale() {
        for ((lo, hi) in listOf(4 to 255, 2 to 4095)) { assertEquals(lo, Controls.level(0f, lo, hi)); assertEquals(hi, Controls.level(1f, lo, hi)); assertEquals(hi, Controls.level(9f, lo, hi)) }
    }
    @Test fun sliderStaysWhereItWasPut() { for (i in 0..20) { val f = i / 20f; assertEquals(f, Controls.share(Controls.level(f, 2, 4095), 2, 4095), 0.02f) } }
    @Test fun oddReadingsStayOnTheSlider() { assertEquals(1f, Controls.share(4675, 2, 4095), 0f); assertEquals(0f, Controls.share(0, 4, 255), 0f); assertTrue(Controls.share(929, 2, 4095) in 0.4f..0.6f) }
}
