package com.shivam.glasslauncher.ui.home

import com.shivam.glasslauncher.data.PAGE_SIZE
import com.shivam.glasslauncher.data.Slot
import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageStringTest {
    @Test fun theOthersFollowTheFingersColumnAndArrive() {
        val x = FloatArray(4)
        repeat(10) { pull(x, finger = 1, target = 40f * (it + 1), ms = 8.3f, most = 52f) }
        assertEquals(400f, x[1], 0f)
        assertTrue(x[2] < x[1] && x[3] < x[2] && x[0] < x[1])
        for (i in 1..3) assertTrue(x[i - 1] - x[i] <= 52f)
        // The page has landed: 0.2 s later the last column has, too.
        repeat(24) { pull(x, finger = 1, target = 400f, ms = 8.3f, most = 52f) }
        for (v in x) assertEquals(400f, v, 2f)
    }

    @Test fun wayToAnotherCell() {
        assertEquals(Offset(-3f, 1f), cellsAway(Slot.Page(0, 3), 4))
        assertEquals(Offset(1f, 0f), cellsAway(Slot.Page(0, 23), PAGE_SIZE))
        assertEquals(Offset(1f, 0f), cellsAway(Slot.Dock(0), 1))
    }
}
