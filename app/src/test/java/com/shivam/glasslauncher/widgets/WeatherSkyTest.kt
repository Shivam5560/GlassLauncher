package com.shivam.glasslauncher.widgets

import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherSkyTest {
    private val sun = 390 to 1110

    @Test fun whiteTextCanBeReadAtEveryHour() {
        for (minute in 0 until 1440 step 10) for (clouds in listOf(0f, 0.35f, 1f)) for (c in skyColors(minute, sun, clouds))
            assertTrue("$minute $clouds", 1.05f / (c.luminance() + 0.05f) >= 3f)
    }

    @Test fun nightIsDarkAndDayIsBlue() {
        assertTrue(skyColors(120, sun, 0f)[0].luminance() < 0.02f)
        assertEquals(skyColors(1400, sun, 0f), skyColors(0, sun, 0f))
        val noon = skyColors(720, sun, 0f)[2]
        assertTrue(noon.blue > noon.red * 2)
        // Under full cloud hardly any colour is left.
        val grey = skyColors(720, sun, 1f)[2]
        assertTrue(grey.blue - grey.red < 0.25f)
    }
}
