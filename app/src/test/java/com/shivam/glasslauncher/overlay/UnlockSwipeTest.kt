package com.shivam.glasslauncher.overlay

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource.Companion.UserInput
import androidx.compose.ui.unit.Velocity
import com.shivam.glasslauncher.overlay.notifications.UnlockSwipe
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class UnlockSwipeTest {
    private var unlocks = 0
    private val swipe = UnlockSwipe(distance = 100f) { unlocks++ }
    private fun drag(consumed: Float, left: Float) = runBlocking {
        swipe.onPostScroll(Offset(0f, consumed), Offset(0f, left), UserInput)
        swipe.onPreFling(Velocity.Zero)
    }

    @Test fun onlyALongSwipeUpThatScrolledNothingUnlocks() {
        drag(consumed = -80f, left = -300f) // scrolled the cards to their end
        drag(consumed = 0f, left = 300f) // down
        drag(consumed = 0f, left = -60f) // short
        assertEquals(0, unlocks)
        drag(consumed = 0f, left = -150f)
        assertEquals(1, unlocks)
    }
}
