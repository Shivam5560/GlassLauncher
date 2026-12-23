package com.shivam.glasslauncher.ui.glass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class GlassGeometryTest {
    /** Distance the corner is cut at 45 degrees, along one axis. */
    private fun cut(reach: Float, n: Float) = reach * (1f - 0.5f.pow(1f / n))

    @Test fun continuousCornersAreAsRoundAsTheirRadius() {
        val circle = cut(24f, 2f)
        assertEquals(circle, cut(24f * 1.528665f, continuousExponent(24f, 24f * 1.528665f)), 0.01f)
        assertEquals(circle, cut(30f, continuousExponent(24f, 30f)), 0.01f) // short panel: less room to ease
        assertEquals(2f, continuousExponent(24f, 24f), 0.01f) // no room: a capsule end
        assertTrue(cut(24f, 3.6f) < circle * 0.65f) // what panels used before
    }

    @Test fun dockCornersAreTheIphones() {
        // 129 of 1268 px on an iPhone 15 is 49.6 dp here; a plain circle of the Redmi's screen corner was 59.
        assertEquals(cut(49.6f, 2f), cut(59f, 2.45f), 0.3f)
    }

    @Test fun menuNeverCoversItsItem() {
        fun check(top: Float, bottom: Float, menu: Int) {
            val p = placeMenu(top, bottom, menu, top = 100, bottom = 2700, gap = 30)
            val centre = (top + bottom) / 2f + p.shift
            val half = (bottom - top) * p.scale / 2f
            assertTrue("menu inside the screen: $p", p.y >= 100 && p.y + menu <= 2700)
            assertTrue("item clear of the menu: $p", centre + half <= p.y + 0.5f || centre - half >= p.y + menu - 0.5f)
            assertTrue("item on screen: $p", centre - half >= 99.5f)
        }
        check(300f, 500f, 900)    // below
        check(2300f, 2500f, 900)  // above
        check(1600f, 1800f, 1600) // neither side: the icon steps up
        check(900f, 2200f, 1000)  // a tall widget shrinks as well
        assertEquals(MenuPlace(530), placeMenu(300f, 500f, 900, 100, 2700, 30))
    }
}
