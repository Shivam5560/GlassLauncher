package com.shivam.glasslauncher.overlay

import com.shivam.glasslauncher.overlay.island.IslandClassifier
import com.shivam.glasslauncher.overlay.island.IslandKind
import com.shivam.glasslauncher.overlay.notifications.NotifEntry

/**
 * One pop-up for each notification: Glass's or the system's, never both and never none. While Glass can show them, the
 * system's are off (`heads_up_notifications_enabled`, needs WRITE_SECURE_SETTINGS); else they come back at once.
 */
object PopUps {
    const val SETTING = "heads_up_notifications_enabled"

    /**
     * The phone app's call screen: a package that has no other. While it rings HyperOS shows this screen or its own card
     * with both buttons, and the card comes with [SETTING] at 0 too (seen on a Turbo 5, 2026-12-28).
     */
    const val CALL_SCREEN = "com.android.incallui"

    /** Whether Glass shows the pop-ups now. Both kinds have to be on: a call shown by nobody would be missed. */
    fun ours(s: OverlaySettings, hidden: Boolean, locked: Boolean, listening: Boolean): Boolean =
        s.loaded && listening && !hidden && !locked && s.island.enabled && s.island.onePopUp &&
            s.island.isOn(IslandKind.Peek) && s.island.isOn(IslandKind.IncomingCall)

    /** Glass has no card for it (an alarm that rings), so its own screen has to open. */
    fun needsItsScreen(e: NotifEntry): Boolean =
        e.hasFullScreenIntent && IslandClassifier.classify(e) == null && !IslandClassifier.isPeekCandidate(e, "")

    /**
     * Whether a change of a notification is news: apps put the next message of a chat into the one that is there.
     * [before] is null when the user has swiped it away in Glass; [once]: the app asked for no new alert. An answer of the user's own is none.
     */
    fun alerts(before: NotifEntry?, now: NotifEntry, once: Boolean): Boolean =
        !once && !now.fromMe && now.isClearable && !now.isOngoing && (before == null || before.text != now.text || before.title != now.title)

    /**
     * Whether the screen of this call is what the user looks at. Of an app that has more than calls ([front] may be its
     * chats) only when Glass has [opened] the call screen itself, or once the call runs: then the app has a bar for it.
     */
    fun onItsOwnScreen(kind: IslandKind, pkg: String?, front: String?, opened: Boolean, locked: Boolean): Boolean =
        when (kind) {
            IslandKind.IncomingCall -> pkg == CALL_SCREEN || opened && front != null && pkg == front
            IslandKind.OngoingCall -> !locked && front != null && pkg == front
            else -> false
        }
}
