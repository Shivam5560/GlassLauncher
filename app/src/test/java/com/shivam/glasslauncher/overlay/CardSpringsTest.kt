package com.shivam.glasslauncher.overlay

import com.shivam.glasslauncher.overlay.notifications.CardSprings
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
}
