package com.shivam.glasslauncher.polish

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DayPartTest {
    private val sun = 390 to 1110 // 6:30 and 18:30

    @Test fun theDayHasFourParts() {
        assertEquals(listOf(DayPart.Night, DayPart.Night, DayPart.Dawn, DayPart.Day, DayPart.Day, DayPart.Dusk, DayPart.Night),
            listOf(0, 349, 350, 460, 1059, 1060, 1150).map { DayPart.at(it, sun) })
    }

    @Test fun theNextPartIsAlwaysAhead() {
        assertEquals(110, DayPart.untilNext(350, sun))
        assertEquals(1440 - 1150 + 350, DayPart.untilNext(1150, sun)) // over midnight
        for (m in 0 until 1440) {
            val wait = DayPart.untilNext(m, sun)
            assertTrue(wait in 1..1440)
            assertTrue("at $m", DayPart.at((m + wait) % 1440, sun) != DayPart.at((m + wait - 1) % 1440, sun))
        }
    }

    @Test fun sunTimesMatchTheAlmanac() {
        fun near(expected: Pair<Int, Int>, got: Pair<Int, Int>) =
            assertTrue("$got, not $expected", kotlin.math.abs(expected.first - got.first) <= 6 && kotlin.math.abs(expected.second - got.second) <= 6)
        near(7 * 60 + 10 to 17 * 60 + 29, DayPart.sun(356, 28.61, 77.21, 330)) // Delhi, 22 December
        near(4 * 60 + 43 to 21 * 60 + 21, DayPart.sun(172, 51.51, -0.13, 60)) // London, 21 June
        assertEquals(sun, DayPart.sun(172, null, null, 60))
        DayPart.sun(172, 78.2, 15.6, 120).let { assertTrue(it.second - it.first == 1440) } // Svalbard: no sunset
    }
}
