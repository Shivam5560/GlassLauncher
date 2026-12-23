package com.shivam.glasslauncher.ui.glass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrueToneTest {
    private fun rgb(level: Int) = listOf(level shr 16 and 255, level shr 8 and 255, level and 255)

    @Test fun daylightIsNeutralAndABulbIsWarmest() {
        assertEquals(0f, warmthFor(lux = 5000f, visible = 9000f, infrared = 200f))
        assertEquals(0f, warmthFor(lux = 400f, visible = 1000f, infrared = 800f))
        assertEquals(1f, warmthFor(lux = 200f, visible = 1000f, infrared = 3000f))
        assertEquals(0.28f, warmthFor(lux = 200f, visible = 1000f, infrared = 100f))
    }

    @Test fun aDarkRoomDoesNotTrustTheRawCounts() =
        assertEquals(0.6f, warmthFor(lux = 1f, visible = 1700f, infrared = 5000f))

    /** Measured on the Redmi in a room of about 40 lux: at 600 nits the light sensor reports 0. */
    @Test fun aBrightScreenIsNotTakenForADarkRoom() {
        assertEquals(0.28f, warmthFor(lux = 0f, visible = 14402f, infrared = 1575f, screenLevel = 255))
        assertEquals(0.28f, warmthFor(lux = 8f, visible = 9671f, infrared = 1086f, screenLevel = 165))
        assertEquals(0.6f, warmthFor(lux = 0f, visible = 2024f, infrared = 280f, screenLevel = 36))
    }

    @Test fun whiteFadesAsSlowlyAsOnAnIPhoneHoweverOftenTheSensorReports() {
        fun left(seconds: Int, perSecond: Int, dark: Boolean) =
            (1..seconds * perSecond).fold(1f) { left, _ -> left * (1 - fadeStep(1f / perSecond, dark)) }
        assertEquals(left(10, 1, false), left(10, 5, false), 0.001f)
        assertTrue(left(3, 5, false) > 0.5f && left(15, 5, false) < 0.06f)
        assertTrue(left(12, 5, true) > 0.5f && left(60, 5, true) < 0.06f)
    }

    @Test fun anLedRoomGetsTheWhiteAnIPhonePicksInIt() = assertEquals(5940, kelvinFor(warmthFor(35f, 8432f, 918f, 115), 1f))

    @Test fun aBulbNeverGoesBelowWhatPhonesDo() = assertEquals(5000, kelvinFor(1f, 1f))

    @Test fun neutralUsesThePhonesOwnWhite() = assertEquals(2, levelFor(kelvinFor(0f, 1f)))

    @Test fun whiteNearD65IsWhite() = assertTrue(rgb(levelFor(6475)).all { it >= 253 })

    @Test fun warmerLightTakesAwayBlueThenGreenAndStaysInTheCompanionsLimits() {
        val steps = listOf(6200, 5800, 5300, 4500).map { rgb(levelFor(it)) }
        steps.forEach { (r, g, b) -> assertTrue("$r $g $b", r == 255 && g in 180..254 && b in 150 until g) }
        steps.zipWithNext { a, b -> assertTrue(b[1] < a[1] && b[2] < a[2]) }
        assertEquals(0xFF, levelFor(4500) ushr 24)
    }
}
