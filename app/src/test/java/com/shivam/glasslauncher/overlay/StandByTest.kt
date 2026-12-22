package com.shivam.glasslauncher.overlay

import org.junit.Assert.assertEquals
import org.junit.Test

class StandByTest {
    @Test fun turnsWithThePhoneAndKeepsStillInBetween() {
        assertEquals(-90, quarterTurn(90, 0))
        assertEquals(90, quarterTurn(270, 0))
        assertEquals(0, quarterTurn(350, 90))
        // Tilted half way, or flat on the table.
        assertEquals(90, quarterTurn(45, 90))
        assertEquals(-90, quarterTurn(-1, -90))
    }
}
