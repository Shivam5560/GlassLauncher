package com.shivam.glasslauncher.overlay.notifications

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * What the lock screen shows of its list, as on iOS: what is new stays in sight, everything older waits below the
 * pile's edge. A swipe up brings it, pulling down at the top puts it back. The way there is [range] px of scrolling
 * before the list's own; the first [stretch] px of that shorten the clock.
 */
class LockReveal(private val range: Float, val stretch: Int, private val enabled: Boolean = true) : NestedScrollConnection {
    val list = LazyListState(0, stretch)
    /** 0: only the clock, 1: the cards are where the list has them. Read it while drawing only. */
    var shown by mutableFloatStateOf(if (enabled) 0f else 1f)
        private set
    /** The older cards are on screen, too. */
    var older by mutableStateOf(!enabled)
        private set
    /** Something is new; null until that is known. */
    var news by mutableStateOf<Boolean?>(null)
        private set
    /** This touch brought cards or put them back; it doesn't ask for the unlock. */
    var used = false
        private set
    /** How far below their place the cards are, in px. */
    val sink get() = (1f - shown) * range
    /** Runs the animations; it needs Compose's frame clock. */
    var scope: CoroutineScope? = null
    /** The cards' movement; the clock in its own window goes along with it. */
    internal var springs: CardSprings? = null
    private var job: Job? = null
    private var deep = false

    fun news(on: Boolean, empty: Boolean = false) {
        val before = news
        news = on
        if (!enabled) return
        if (empty) older = false
        when {
            before == null -> rest()
            on -> go(1f)
            !older -> { job?.cancel(); shown = 0f; scope?.launch { list.animateScrollToItem(0) } }
        }
    }

    /** How every wake starts: the clock as short as what is new needs it, or alone. */
    fun rest() {
        job?.cancel()
        if (enabled) { older = false; shown = if (news == true) 1f else 0f }
        list.requestScrollToItem(0, if (news == true) stretch else 0)
    }

    private fun go(to: Float, velocity: Float = 0f) {
        job?.cancel()
        job = scope?.launch { animate(shown, to, velocity / range, spring(dampingRatio = 0.95f, stiffness = 200f)) { v, _ -> move(v) } }
    }

    private fun move(to: Float) {
        shown = to.coerceIn(0f, 1f)
        if (news != true) older = shown > 0.5f
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        val y = available.y
        if (!enabled || y == 0f) return Offset.Zero
        if (source == NestedScrollSource.UserInput) job?.cancel()
        if (y > 0f) return stopAtClock(y, source)
        if (news == true) { older = true; if (shown < 1f) move(1f); return Offset.Zero }
        if (shown >= 1f) return Offset.Zero
        val take = maxOf(y, -sink)
        move(shown - take / range)
        used = true
        return Offset(0f, take)
    }

    /** Flung back from further down, the list stops with the clock short; the next pull makes it taller. */
    private fun stopAtClock(y: Float, source: NestedScrollSource): Offset {
        if (!deep || source == NestedScrollSource.UserInput || list.firstVisibleItemIndex > 0) return Offset.Zero
        val room = (list.firstVisibleItemScrollOffset - stretch).coerceAtLeast(0).toFloat()
        if (y <= room) return Offset.Zero
        scope?.launch { list.stopScroll() }
        return Offset(0f, y - room)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (!enabled || available.y <= 0f) return Offset.Zero
        if (news == true) { older = false; return Offset.Zero }
        val take = minOf(available.y, shown * range)
        if (take > 0f) { move(shown - take / range); used = true }
        return Offset(0f, take)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        used = false
        deep = list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > stretch + 8
        return Velocity.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        val v = consumed.y + available.y
        // Never half way: on in the direction of the swipe, or to the nearer end.
        if (enabled && news != true && shown > 0f && shown < 1f) go(if (v < -200f) 1f else if (v > 200f || shown < 0.5f) 0f else 1f, -available.y)
        return Velocity.Zero
    }
}

/** 0 while only what is new lies under the clock, 1 with the list open. */
@Composable
internal fun LockReveal.opened(): State<Float> =
    animateFloatAsState(if (news == true && !older) 0f else 1f, spring(stiffness = 200f), label = "opened")

/**
 * How much darker the wallpaper is behind the cards, measured in an HDR recording of an iPhone 15: a little behind what
 * is new ([open] 0), more in the open list, and more still the shorter its clock ([short] 0..1).
 */
internal fun centreDim(shown: Float, short: Float, open: Float = 1f) = shown * (0.28f + (0.06f + 0.14f * short) * open)
