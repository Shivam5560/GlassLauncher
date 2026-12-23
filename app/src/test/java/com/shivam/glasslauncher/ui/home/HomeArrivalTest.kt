package com.shivam.glasslauncher.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeArrivalTest {
    @Test fun everythingStartsAwayAndEndsInPlace() {
        for (distance in listOf(0f, 0.5f, 1f, 1.3f)) {
            assertEquals(0f, arrived(0f, distance), 0f)
            assertEquals(1f, arrived(1f, distance), 0f)
            for (i in 1..20) assertTrue(arrived(i / 20f, distance) >= arrived((i - 1) / 20f, distance))
        }
        assertTrue(arrived(0.4f, 0f) > arrived(0.4f, 1f))
    }
}
