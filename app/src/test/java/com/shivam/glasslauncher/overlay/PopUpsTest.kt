package com.shivam.glasslauncher.overlay

import com.shivam.glasslauncher.overlay.island.IslandKind
import com.shivam.glasslauncher.overlay.notifications.NotifEntry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PopUpsTest {
    private val on = OverlaySettings(island = IslandSettings(enabled = true))
    private fun ours(s: OverlaySettings = on, hidden: Boolean = false, locked: Boolean = false, listening: Boolean = true) = PopUps.ours(s, hidden, locked, listening)
    private fun e(text: String = "Hi", category: String? = "msg", ongoing: Boolean = false, fullScreen: Boolean = false, callType: Int = 0) =
        NotifEntry("k", "com.app", "App", "Asha", text, 1, isOngoing = ongoing, isClearable = !ongoing, category = category, hasFullScreenIntent = fullScreen, callType = callType)

    @Test fun theSystemKeepsItsPopUpsWheneverGlassCannotShowThem() {
        assertTrue(ours())
        assertFalse("game, video, landscape", ours(hidden = true))
        assertFalse(ours(locked = true))
        assertFalse("no notification access", ours(listening = false))
        assertFalse("settings not read yet", ours(on.copy(loaded = false)))
        assertFalse(ours(on.copy(island = on.island.copy(enabled = false))))
        assertFalse(ours(on.copy(island = on.island.copy(onePopUp = false))))
        assertFalse(ours(on.copy(island = on.island.copy(disabledKinds = setOf(IslandKind.Peek)))))
        assertFalse("a call would show nowhere", ours(on.copy(island = on.island.copy(disabledKinds = setOf(IslandKind.IncomingCall)))))
    }

    @Test fun anAlarmOpensItsOwnScreen() {
        assertTrue(PopUps.needsItsScreen(e(category = "alarm", ongoing = true, fullScreen = true)))
        assertFalse("the island has a card for it", PopUps.needsItsScreen(e(category = "call", ongoing = true, fullScreen = true, callType = 1)))
        assertFalse("shown as a message", PopUps.needsItsScreen(e(fullScreen = true)))
        assertFalse(PopUps.needsItsScreen(e(category = "alarm", ongoing = true)))
    }

    @Test fun theNextMessageOfAChatPopsUpToo() {
        assertTrue("swiped away, then the next one", PopUps.alerts(null, e(), once = false))
        assertFalse(PopUps.alerts(null, e(), once = true))
        assertTrue(PopUps.alerts(e("Hi"), e("Are you there?"), once = false))
        assertFalse("the same again", PopUps.alerts(e("Hi"), e("Hi"), once = false))
        assertFalse("the app asked to be quiet", PopUps.alerts(e("Hi"), e("Hi there"), once = true))
        assertFalse("a running clock or a call", PopUps.alerts(e("1:00", ongoing = true), e("1:01", ongoing = true), once = false))
    }

    @Test fun aCallIsNotShownOverItsOwnScreen() {
        val dialer = PopUps.CALL_SCREEN
        fun hides(kind: IslandKind, pkg: String, front: String?, opened: Boolean = false, locked: Boolean = false) = PopUps.onItsOwnScreen(kind, pkg, front, opened, locked)
        assertTrue(hides(IslandKind.IncomingCall, dialer, dialer))
        assertTrue(hides(IslandKind.OngoingCall, dialer, dialer))
        assertTrue("HyperOS's own call card is over the other app", hides(IslandKind.IncomingCall, dialer, "com.other"))
        assertTrue(hides(IslandKind.IncomingCall, dialer, null))
        assertFalse("answered, then another app", hides(IslandKind.OngoingCall, dialer, "com.other"))
        assertFalse("another app's call has no card of HyperOS", hides(IslandKind.IncomingCall, "com.whatsapp", "com.other"))
        assertFalse("reading its chats while it rings", hides(IslandKind.IncomingCall, "com.whatsapp", "com.whatsapp"))
        assertTrue("Glass opened its call screen", hides(IslandKind.IncomingCall, "com.whatsapp", "com.whatsapp", opened = true))
        assertFalse("the lock screen is over it", hides(IslandKind.OngoingCall, dialer, dialer, locked = true))
        assertFalse(hides(IslandKind.Timer, dialer, dialer))
    }
}
