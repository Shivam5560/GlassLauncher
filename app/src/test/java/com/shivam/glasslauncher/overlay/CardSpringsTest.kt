package com.shivam.glasslauncher.overlay

import com.shivam.glasslauncher.overlay.notifications.CardSprings
import com.shivam.glasslauncher.overlay.notifications.Spot
import com.shivam.glasslauncher.overlay.notifications.Tucked
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardSpringsTest {
    @Test fun trailsThenSettlesWithoutCrossingTheNextCard() {
        val s = CardSprings(density = 2.6f, enabled = true)
        repeat(30) { s.scrolled(-90f); s.step(1 / 120f) } // a fast drag up
        assertTrue("trails below: ${s.lag}", s.lag in 40f..(64 * 2.6f))
        var low = 0f
        var frames = 0
        while (s.moving && frames < 240) { s.step(1 / 120f); low = minOf(low, s.lag); frames++ }
        assertEquals(0f, s.lag)
        assertTrue("one small overshoot: $low", low < 0f && low > -36 * 2.6f)
        assertTrue("settles within a second: $frames", frames < 120)
        repeat(60) { s.scrolled(200f) }
        assertTrue(s.lag >= -36 * 2.6f)
    }

    @Test fun offWithReducedMotion() {
        val s = CardSprings(density = 2.6f, enabled = false)
        s.scrolled(-300f)
        assertFalse(s.moving)
        assertEquals(0f, s.lag)
    }

    private fun spots(vararg s: Pair<String, Int>) = s.mapIndexed { i, it -> Spot(it.first, it.second, 240, i) }
    private fun at(bottom: Int) = Tucked(bottom.toFloat(), 1f, 1f, false)

    @Test fun cardsGlideFromWhereTheyWereDrawn() {
        val s = CardSprings(density = 2.6f, enabled = true).also { it.live = true }
        s.arranged(spots("a" to 0, "b" to 270, "c" to 540), 3)
        s.drawn["a"] = at(240); s.drawn["b"] = at(510); s.drawn["c"] = at(700) // c is tucked: drawn above its place
        s.arranged(spots("b" to 0, "c" to 270, "d" to 540), 4)
        assertEquals(0f, s.blend)
        assertEquals(510f, s.onTheWay("b", 0, at(240)).bottom, 0f)
        assertEquals("no jump to the layout's place first", 700f, s.onTheWay("c", 270, at(510)).bottom, 0f)
        assertEquals("a new card fades in", 0f, s.onTheWay("d", 540, at(780)).alpha, 0f)
        s.blend = 1f
        for (k in listOf("b", "c", "d")) assertEquals(1f, s.onTheWay(k, 0, at(1)).alpha, 0f)
    }

    /** Notifications changed while the panel was hidden: cards came back invisible and kept their room. */
    @Test fun changesOutOfSightAreThereAtOnce() {
        val s = CardSprings(density = 2.6f, enabled = true)
        s.arranged(spots("a" to 0), 1)
        s.arranged(spots("b" to 0, "a" to 270), 2)
        assertEquals(1f, s.onTheWay("b", 0, at(240)).alpha, 0f)
        assertEquals(510f, s.onTheWay("a", 270, at(510)).bottom, 0f)
    }

    @Test fun scrollingIsNoChange() {
        val s = CardSprings(density = 2.6f, enabled = true).also { it.live = true }
        s.arranged(spots("a" to 0, "b" to 270), 9)
        val before = s.changes
        s.arranged(spots("a" to -100, "b" to 170, "c" to 440), 9)
        assertEquals(before, s.changes)
        assertEquals(1f, s.blend)
    }

    /** "Clear all" makes the list too short to stay scrolled: the clock was tall at once, with the heading across it. */
    @Test fun theClockGrowsWithTheCards() {
        val s = CardSprings(density = 2.6f, enabled = true).also { it.live = true }
        s.arranged(spots("clock" to -800, "a" to 700), 2)
        assertEquals(800f, s.clock(800f), 0f)
        s.arranged(spots("clock" to 0, "empty" to 1500), 2)
        assertEquals(800f, s.clock(0f), 0f)
        s.blend = 0.5f
        assertEquals(400f, s.clock(0f), 0f)
        assertEquals("a finger moves it meanwhile", 420f, s.clock(20f), 0f)
        s.blend = 1f
        assertEquals(0f, s.clock(0f), 0f)
    }
}
