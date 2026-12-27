package com.shivam.glasslauncher.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test

class MovingWallpaperTest {
    private fun motion(allowed: Boolean = true, front: Boolean = true, covered: Boolean = false, focused: Boolean = true, opened: Boolean = false, keep: Boolean = false) =
        motionOf(allowed, front, covered, focused, opened, keep)

    @Test fun movesWhileHomeOpensThenIsGone() {
        assertEquals(Motion.Run, motion())
        assertEquals("Home's window gets the focus a little after it comes to the front", Motion.Run, motion(focused = false))
        assertEquals(Motion.Off, motion(opened = true))
        assertEquals(Motion.Off, motion(opened = true, front = false))
    }

    @Test fun keepsMovingOnlyWhereItCanBeSeen() {
        assertEquals(Motion.Run, motion(opened = true, keep = true))
        assertEquals("another app, the settings, the screen is off", Motion.Hold, motion(opened = true, keep = true, front = false))
        assertEquals("the drawer, Today", Motion.Hold, motion(opened = true, keep = true, covered = true))
        assertEquals("notifications, controls", Motion.Hold, motion(opened = true, keep = true, focused = false))
    }

    @Test fun batterySaverAndAnimationsOffAlwaysWin() {
        for (front in listOf(true, false)) for (opened in listOf(true, false)) for (keep in listOf(true, false))
            assertEquals(Motion.Off, motion(allowed = false, front = front, opened = opened, keep = keep))
    }

    @Test fun nothingMovesBehindSomethingElse() {
        for (opened in listOf(true, false)) for (keep in listOf(true, false)) {
            assert(motion(front = false, opened = opened, keep = keep) != Motion.Run)
            assert(motion(covered = true, opened = opened, keep = keep) != Motion.Run)
        }
    }

    @Test fun wayIsChosenOverAdb() {
        assertEquals(Way.Live, wayOf(null, clips = true))
        assertEquals(Way.Video, wayOf("video", clips = true))
        assertEquals("no clips of this one", Way.Live, wayOf("video", clips = false))
        assertEquals(Way.Off, wayOf("off", clips = true))
    }
}
