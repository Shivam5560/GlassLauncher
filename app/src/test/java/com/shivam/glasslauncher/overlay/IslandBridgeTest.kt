package com.shivam.glasslauncher.overlay

import com.shivam.glasslauncher.overlay.island.bridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandBridgeTest {
    @Test fun thinnerTheFurtherAndTornAtTheEnd() {
        val waists = (0..9).map { bridge(it * 10f, r = 40f, tears = 100f)!!.second }
        assertEquals(38f, waists[0], 0.01f)
        for (i in 1..9) assertTrue(waists[i] < waists[i - 1])
        assertNull(bridge(100f, 40f, 100f))
        assertTrue(bridge(-5f, 40f, 100f)!!.second <= 40f)
    }
}
