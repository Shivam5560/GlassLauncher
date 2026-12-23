package com.shivam.glasslauncher.overlay

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource.Companion.SideEffect
import androidx.compose.ui.input.nestedscroll.NestedScrollSource.Companion.UserInput
import androidx.compose.ui.unit.Velocity
import com.shivam.glasslauncher.overlay.notifications.LockReveal
import com.shivam.glasslauncher.overlay.notifications.UnlockSwipe
import com.shivam.glasslauncher.overlay.notifications.centreDim
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockRevealTest {
    private val reveal = LockReveal(range = 100f, stretch = 50)
    private fun up(by: Float) = reveal.onPreScroll(Offset(0f, -by), UserInput).y
    private fun pulledAtTop(by: Float) = reveal.onPostScroll(Offset.Zero, Offset(0f, by), UserInput).y

    @Test fun withNothingNewASwipeBringsTheOldCardsBeforeTheListScrolls() {
        reveal.news(false)
        assertEquals(0f, reveal.shown)
        assertEquals(0, reveal.list.firstVisibleItemScrollOffset)
        assertEquals(-60f, up(60f))
        assertEquals(-40f, up(70f), 0.01f) // the other 30 scroll the list
        assertTrue(reveal.older)
        assertEquals(0f, up(30f))
        assertEquals(100f, pulledAtTop(140f), 0.01f)
        assertFalse(reveal.older)
    }

    @Test fun theWallpaperIsDarkestInTheOpenListAsOnIos() {
        assertEquals(0f, centreDim(0f, 1f))
        assertEquals(0.28f, centreDim(1f, 1f, open = 0f), 0.001f)
        assertEquals(0.48f, centreDim(1f, 1f), 0.001f)
    }

    @Test fun whatIsNewStaysInSight() {
        reveal.news(true)
        assertEquals(1f, reveal.shown)
        assertFalse(reveal.older)
        assertEquals(0f, up(10f))
        assertTrue(reveal.older)
        assertEquals(0f, pulledAtTop(10f))
        assertFalse(reveal.older)
        assertEquals(1f, reveal.shown)
    }

    @Test fun bringingTheCardsIsNoSwipeForTheUnlock() = runBlocking {
        var unlocks = 0
        val unlock = UnlockSwipe(distance = 100f, moved = { reveal.used }) { unlocks++ }
        reveal.news(false)
        fun swipe() { val left = -300f - up(300f); unlock.onPostScroll(Offset.Zero, Offset(0f, left), UserInput) }
        swipe(); unlock.onPreFling(Velocity.Zero); reveal.onPreFling(Velocity.Zero)
        assertEquals(0, unlocks)
        swipe(); unlock.onPreFling(Velocity.Zero)
        assertEquals(1, unlocks)
    }

    @Test fun aFlingBackStopsWithTheClockShort() = runBlocking {
        reveal.news(true)
        reveal.list.requestScrollToItem(0, 90)
        reveal.onPreFling(Velocity.Zero)
        assertEquals(0f, reveal.onPreScroll(Offset(0f, 30f), SideEffect).y)
        assertEquals(20f, reveal.onPreScroll(Offset(0f, 60f), SideEffect).y)
    }
}
