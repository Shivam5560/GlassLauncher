package com.shivam.glasslauncher.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeGesturesTest {

    @Test fun gestureMapRoundTrips() {
        val map = HomeGestureMap.defaults + (HomeGesture.PinchOut to GestureBinding(HomeAction.LaunchApp, "com.a/.Main"))
        assertEquals(map, HomeGestureMap.decode(HomeGestureMap.encode(map)))
    }

    @Test fun unknownEntriesAreSkipped() {
        val m = HomeGestureMap.decode("SwipeUp=Spotlight\nWiggle=AppDrawer\nSwipeDown=Teleport\ngarbage")!!
        assertEquals(mapOf(HomeGesture.SwipeUp to GestureBinding(HomeAction.Spotlight)), m)
        assertNull(HomeGestureMap.decode(null))
    }

    @Test fun ringWithoutLoopIsIdentity() {
        val r = PagerRing(5, infinite = false)
        assertEquals(5, r.pagerCount)
        assertEquals(3, r.of(3))
        assertEquals(4, r.nearest(0, 4))
    }

    @Test fun loopMapsAndTakesShortestWay() {
        val r = PagerRing(5, infinite = true)
        assertEquals(0, r.of(r.start))
        assertEquals(4, r.of(r.start - 1))
        // From Today (ring 0), the App Library (ring 4) is one page back, not four forward.
        assertEquals(r.start - 1, r.nearest(r.start, 4))
        assertEquals(r.start + 2, r.nearest(r.start, 2))
        assertEquals(2, r.beyondViewport)
    }

    @Test fun loopKeepsEveryPageUnderItsKey() {
        for (size in 3..8) {
            val r = PagerRing(size, infinite = true)
            for (at in r.start - size..r.start + size) for (current in listOf(at, at + 1)) {
                // Between two pages both are in view, and the pager composes this many more on each side.
                val keys = (at - r.beyondViewport..at + 1 + r.beyondViewport).map { r.key(it, current) }
                assertEquals("one key per place", keys.size, keys.toSet().size)
                // Every page is there at any moment of a swipe, so none is built again.
                assertEquals((0 until size).toSet(), keys.filter { it < size }.toSet())
                assertEquals(r.of(current), r.key(current, current))
            }
        }
    }
}
