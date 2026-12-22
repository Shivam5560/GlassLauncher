package com.shivam.glasslauncher.overlay

/**
 * Whether the lock screen itself is in front, from two of SystemUI's views. Its status bar is the first to go when
 * a panel or the PIN pad opens but the last to come back (up to 0.8 s after, with HyperOS's own clock showing), and
 * the row at its bottom is back as soon as the closing starts. So leaving follows the first, returning the second.
 */
class LockFront {
    private var front = true
    private var rowGone = false
    private var statusBarKnown = false
    private var holdUntil = 0L
    private var rowSeen = false

    /** Back was swiped: in front until the status bar has had time to follow. */
    fun returning(now: Long) {
        front = true
        rowGone = false
        rowSeen = false
        holdUntil = now + 900L
    }

    fun next(statusBar: Boolean, row: Boolean, now: Long): Boolean {
        if (statusBar) {
            statusBarKnown = true
            front = true
            rowGone = false
            holdUntil = 0L
        } else if (front && now < holdUntil) {
            if (row && !rowSeen) { rowSeen = true; holdUntil = now + 2_500L }
            // Covered again before the status bar was back.
            if (!row && rowSeen) { front = false; rowGone = true }
        } else if (front) {
            // A system without that view keeps the cards, as before.
            if (statusBarKnown) { front = false; rowGone = !row }
        } else if (!row) rowGone = true
        else if (rowGone) { returning(now); rowSeen = true; holdUntil = now + 2_500L }
        return front
    }
}
