package com.shivam.glasslauncher.overlay

import com.shivam.glasslauncher.overlay.notifications.Tucked
import com.shivam.glasslauncher.overlay.notifications.settle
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

    /** From a screenshot of the lock screen: a stack of two in front, a long message half covered behind it. */
    @Test fun aCoveredCardRestsAsOneLine() {
        val end = 2158
        val front = Tucked(1980f, 1f, 1f, false)
        val message = tucked(offset = 1990, size = 340, end = end, density = 2.6f, last = true)
        assertTrue(message.bottom - front.bottom < message.scale * 340 - 26)
        val rest = settle(listOf(null, front, message), listOf(100, 266, 340), listOf(0, 1, 0), end, 2.6f)
        assertEquals(front, rest[1])
        rest[2]!!.let { assertEquals(1980f + 39 * 2.6f, it.bottom, 0.5f); assertEquals(1f, it.line, 0f); assertEquals(0f, it.full, 0f) }
    }

    @Test fun theStripsAreEvenAndTwoAtMost() {
        val end = 2158
        val cards = (0..4).map { if (it == 0) Tucked(1900f, 1f, 1f, false) else tucked(1920 + 260 * (it - 1), 250, end, 2.6f, last = false) }
        val rest = settle(cards, List(5) { 250 }, List(5) { 0 }, end, 2.6f).filterNotNull()
        assertEquals(rest[1].bottom - rest[0].bottom, rest[2].bottom - rest[1].bottom, 0.5f)
        assertEquals(listOf(1f, 1f, 1f, 0f, 0f), rest.map { it.alpha })
        assertTrue(rest.all { it.bottom <= end })
    }

    @Test fun cardsThatFitStayAsTheyAre() {
        val cards = listOf(Tucked(1700f, 1f, 1f, false), Tucked(1980f, 1f, 1f, false))
        assertEquals(cards, settle(cards, listOf(250, 250), listOf(0, 0), 2158, 2.6f))
    }

    @Test fun withoutRoomForTextOnlyAnEmptyEdgeShows() {
        val rest = settle(listOf(Tucked(2100f, 1f, 1f, false), tucked(2120, 250, 2158, 2.6f, false)), listOf(250, 250), listOf(0, 0), 2158, 2.6f)
        rest[1]!!.let { assertEquals(2126f, it.bottom, 0.5f); assertEquals(0f, it.line, 0f); assertEquals(0f, it.full, 0f) }
    }

    /** A long message, all but its first line in sight, was squeezed into one line and left a hole of 130 dp. */
    @Test fun aLongCardIsNotSqueezedIntoALineThatLeavesAHole() {
        val front = Tucked(1600f, 1f, 1f, false)
        val long = tucked(offset = 1629, size = 520, end = 2158, density = 2.6f, last = false)
        assertEquals(long, settle(listOf(front, long), listOf(266, 520), listOf(0, 0), 2158, 2.6f)[1])
    }

    /** Front card, heading, card: either the heading has its room or the cards close up. */
    @Test fun aHeadingNeverLeavesAHalfEmptyGap() {
        val end = 2158; val d = 2.6f; val gap = 11 * d; val head = 135
        for (y in 1400..2100) {
            val front = tucked(y - 240, 240, end, d, last = true)
            val top = y + gap.toInt() + head + gap.toInt()
            val rest = settle(listOf(front, null, tucked(top, 240, end, d, last = true)), listOf(240, head, 240), listOf(0, 0, 0), end, d)
            val card = rest[2]!!
            val space = card.bottom - 240 * card.scale - rest[0]!!.bottom
            assertTrue("$y: $space", card.alpha < 0.05f || space <= gap + 1f || space >= head)
        }
    }
}
