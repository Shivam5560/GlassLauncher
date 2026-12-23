package com.shivam.glasslauncher.overlay

import com.shivam.glasslauncher.overlay.notifications.stillAway
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockTurnTest {
    @Test fun springsInFromBelowAndRests() {
        assertEquals(1f, stillAway(0f), 0f)
        assertEquals(0f, stillAway(1f), 0f)
        assertTrue((1..99).minOf { stillAway(it / 100f) } in -0.2f..-0.05f)
        assertEquals(0f, stillAway(0.99f), 0.01f)
    }
}
