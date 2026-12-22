package com.shivam.glasslauncher.overlay

import com.shivam.glasslauncher.overlay.notifications.tucked
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Positions from the iPhone recording, in its own pixels (0.4133 dp each); the pile's edge is at 1914. */
class CardPileTest {
    private fun card(bottom: Int, height: Int, last: Boolean = false) = tucked(bottom - height, height, end = 1914, density = 1 / 0.4133f, last = last)

    @Test fun cardsAboveThePileStayWhereTheyAre() {
        assertFalse(card(1719, 280).moved)
        assertFalse(card(1820, 227, last = true).moved)
        assertFalse(card(1914, 227, last = true).moved) // scrolled to the end
    }

    @Test fun theSecondAndThirdCardAreTuckedAsOnTheIPhone() {
        card(1977, 229).let { assertEquals(1852f, it.bottom, 8f); assertEquals(0.967f, it.scale, 0.01f); assertEquals(1f, it.alpha, 0f) }
        card(2233, 227).let { assertEquals(1914f, it.bottom, 4f); assertEquals(0.858f, it.scale, 0.01f); assertEquals(1f, it.alpha, 0f) }
        assertEquals(0f, card(2786, 386).alpha, 0f)
    }

    @Test fun aCardNeverJumpsWhileScrolling() {
        for (last in listOf(false, true)) {
            var before = card(1500, 230, last)
            for (y in 1501..2500) {
                val now = card(y, 230, last)
                assertTrue(kotlin.math.abs(now.bottom - before.bottom) <= 1.6f && before.scale - now.scale in 0f..0.01f && before.alpha - now.alpha in 0f..0.02f)
                before = now
            }
        }
    }
}
