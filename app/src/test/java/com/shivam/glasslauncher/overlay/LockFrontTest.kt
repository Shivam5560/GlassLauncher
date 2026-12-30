package com.shivam.glasslauncher.overlay

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockFrontTest {
    @Test fun leavesWithTheStatusBarAndReturnsWithTheRow() {
        val f = LockFront()
        assertTrue(f.next(statusBar = true, row = true, now = 0))
        assertFalse(f.next(statusBar = false, row = true, now = 40)) // panel being pulled: the row is still there
        assertFalse(f.next(statusBar = false, row = true, now = 80))
        assertFalse(f.next(statusBar = false, row = false, now = 400)) // open
        assertTrue(f.next(statusBar = false, row = true, now = 2000)) // closing: back at once
        assertTrue(f.next(statusBar = false, row = true, now = 3500)) // the status bar takes its time
        assertTrue(f.next(statusBar = true, row = true, now = 3600))
        assertFalse(f.next(statusBar = false, row = true, now = 9000)) // and it leaves again
    }

    @Test fun coveredAgainBeforeTheStatusBarWasBack() {
        val f = LockFront()
        f.next(statusBar = true, row = true, now = 0)
        f.next(statusBar = false, row = false, now = 40)
        assertTrue(f.next(statusBar = false, row = true, now = 1000))
        assertTrue(f.next(statusBar = false, row = true, now = 1040))
        assertFalse(f.next(statusBar = false, row = false, now = 1500))
        assertTrue(f.next(statusBar = false, row = true, now = 3000))
    }

    @Test fun aSwipeBackThatClosedNothingLeavesAgain() {
        val f = LockFront()
        f.next(statusBar = true, row = true, now = 0)
        f.next(statusBar = false, row = false, now = 40)
        f.returning(now = 100)
        assertTrue(f.next(statusBar = false, row = false, now = 200))
        assertFalse(f.next(statusBar = false, row = false, now = 1100))
    }

    @Test fun theControlCentreClosesWhenItsDateTurnsBack() {
        val f = LockFront()
        for (left in listOf(null, 366, 288, 245, 230, 225, 223, 223, 227)) assertFalse(f.closing(left, slop = 20))
        for (left in listOf(306, 369)) assertTrue(f.closing(left, slop = 20))
        assertFalse(f.closing(223, slop = 20)) // let go of, it stays open
        assertFalse(f.closing(null, slop = 20))
        assertFalse(f.closing(366, slop = 20)) // opened anew
    }

    @Test fun aSystemWithoutTheseViewsKeepsTheCards() {
        val f = LockFront()
        for (t in 0L..5L) assertTrue(f.next(statusBar = false, row = false, now = t * 1000))
    }
}
