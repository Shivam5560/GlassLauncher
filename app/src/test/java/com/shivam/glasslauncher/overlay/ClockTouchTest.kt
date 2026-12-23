package com.shivam.glasslauncher.overlay

import com.shivam.glasslauncher.overlay.notifications.onClock
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockTouchTest {
    @Test fun onlyTheClockIsTapped() {
        val d = 2.6f
        assertTrue(onClock(60 * d, 100 * d, 1268f, d, large = false))
        assertFalse("beside the small clock", onClock(300 * d, 100 * d, 1268f, d, large = false))
        assertTrue(onClock(244 * d, 250 * d, 1268f, d, large = true))
        assertFalse("below the large clock", onClock(244 * d, 500 * d, 1268f, d, large = true))
    }
}
