package com.shivam.glasslauncher.overlay.notifications

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/**
 * The cards hang on a spring: scrolling leaves the lower ones a little behind, and they settle once the finger
 * rests. [lag] is how far the lowest card trails, in px; it is read while drawing, and nothing runs at rest.
 */
class CardSprings(private val density: Float, private val enabled: Boolean) : NestedScrollConnection {
    var lag by mutableFloatStateOf(0f)
        private set
    var moving by mutableStateOf(false)
        private set
    /** 0..1: the pile has settled under the clock (see [settle]). */
    var rest by mutableFloatStateOf(0f)
        internal set
    /** How far below their place all cards are drawn, in px (see [LockReveal]). */
    internal var sink: () -> Float = { 0f }
    /** How many thin edges each stack of the list shows below its card, by the item's key. */
    internal val edges = HashMap<Any, Int>()
    private var speed = 0f

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        scrolled(consumed.y)
        return Offset.Zero
    }

    fun scrolled(by: Float) {
        if (!enabled || by == 0f) return
        // Cards are 11 dp apart: trailing upwards may close that gap, never cross it.
        lag = (lag - by * 0.3f).coerceIn(-36f * density, 64f * density)
        moving = true
    }

    /** One frame of [seconds]. */
    fun step(seconds: Float) {
        // Small steps keep a stiff spring stable when a frame is late.
        repeat(4) {
            val t = seconds / 4
            speed += (-STIFFNESS * lag - DAMPING * speed) * t
            lag += speed * t
        }
        if (kotlin.math.abs(lag) < 0.4f && kotlin.math.abs(speed) < 12f) { lag = 0f; speed = 0f; moving = false }
    }

    private companion object {
        const val STIFFNESS = 260f
        /** About 0.62 of critical: one small overshoot. */
        const val DAMPING = 20f
    }
}

@Composable
internal fun rememberCardSprings(enabled: Boolean, state: LazyListState): CardSprings {
    val density = LocalDensity.current.density
    val springs = remember(density, enabled) { CardSprings(density, enabled) }
    LaunchedEffect(springs) {
        while (true) {
            snapshotFlow { springs.moving }.first { it }
            var last = withFrameNanos { it }
            while (springs.moving) {
                val now = withFrameNanos { it }
                springs.step(((now - last) / 1e9f).coerceIn(0.001f, 0.05f))
                last = now
            }
        }
    }
    // While a finger scrolls, covered cards keep their text, as on iOS; once the list rests at its top (the clock
    // short, as on every wake, or taller) they tidy up. Further down iOS leaves them as they are.
    val stretch = with(LocalDensity.current) { LockClockStretch.toPx() }
    val resting by remember(state, stretch) {
        derivedStateOf { state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset <= stretch + 2f && !state.isScrollInProgress }
    }
    LaunchedEffect(springs, resting) {
        val to = if (resting) 1f else 0f
        if (resting) delay(180)
        if (enabled) animate(springs.rest, to, animationSpec = spring(dampingRatio = 0.9f, stiffness = 320f)) { v, _ -> springs.rest = v.coerceIn(0f, 1f) }
        else springs.rest = to
    }
    return springs
}
