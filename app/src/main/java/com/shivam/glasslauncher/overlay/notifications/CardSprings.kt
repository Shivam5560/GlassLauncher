package com.shivam.glasslauncher.overlay.notifications

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first

/** An item of the list as it is laid out. */
internal class Spot(val key: Any, val offset: Int, val size: Int, val index: Int)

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
    /** The list is in sight and still: only then do changes of it move. */
    internal var live = false
    /** Where every item was drawn last. */
    internal val drawn = HashMap<Any, Tucked>()
    /** 0..1: how far the items have come from where they were before the list changed. */
    internal var blend by mutableFloatStateOf(1f)
    /** 0..1: how far the cards that are being cleared have faded. */
    internal var clearing by mutableFloatStateOf(0f)
        private set
    /** Counts the changes; each starts [blend] anew. */
    internal var changes by mutableIntStateOf(0)
        private set
    private var spots = emptyMap<Any, Spot>()
    private var keys = emptyMap<Int, Any>()
    private var count = 0
    /** Before the change: where an item was drawn (null for a new one), and its offset since. */
    private var from = emptyMap<Any, Pair<Tucked?, Int>>()
    /** How many thin edges each stack of the list shows below its card, by the item's key. */
    internal val edges = HashMap<Any, Int>()
    private var speed = 0f
    private var clockAt = 0f
    private var clockOff = 0f
    private var clockChange = 0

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

    /** A new arrangement of the list. Scrolling moves all items alike; anything else is a change, and they glide. */
    internal fun arranged(now: List<Spot>, total: Int) {
        val before = spots
        val scrolled = total == count && now.all { n -> before[n.key].let { it == null || it.size == n.size } && keys[n.index].let { it == null || it == n.key } } &&
            now.mapNotNull { n -> before[n.key]?.let { n.offset - it.offset } }.distinct().size <= 1
        spots = now.associateBy { it.key }
        keys = now.associate { it.index to it.key }
        count = total
        if (!scrolled) {
            val glide = enabled && live && before.isNotEmpty()
            from = if (glide) now.associate { it.key to (drawn[it.key]?.takeIf { _ -> it.key in before } to it.offset) } else emptyMap()
            blend = if (glide) 0f else 1f
            changes++
        }
        drawn.keys.retainAll(spots.keys)
    }

    /** [place], or where the item is between there and where it was before the last change. New items fade in. */
    internal fun onTheWay(key: Any, offset: Int, place: Tucked): Tucked {
        val t = blend
        if (t >= 1f) return place
        val (was, at) = from[key] ?: return place
        fun mix(a: Float, b: Float) = a + (b - a) * t
        return if (was == null) Tucked(place.bottom, place.scale * mix(0.94f, 1f), place.alpha * t, place.moved, place.full, place.line)
        else Tucked(mix(was.bottom + offset - at, place.bottom), mix(was.scale, place.scale), mix(was.alpha, place.alpha), was.moved || place.moved, mix(was.full, place.full), mix(was.line, place.line))
    }

    /**
     * How far the clock is scrolled away, in px, for a list that stands at [scrolled]. A list that got too short to
     * stay scrolled jumps back; the clock grows together with the cards that glide down below it.
     */
    internal fun clock(scrolled: Float): Float {
        val t = blend
        if (clockChange != changes) {
            clockChange = changes
            clockOff = if (t < 1f) clockAt - scrolled else 0f
        }
        return (scrolled + clockOff * (1f - t)).also { clockAt = it }
    }

    /** Fades out what [away] is about to remove. */
    internal suspend fun clear(away: () -> Unit) {
        try {
            if (enabled) animate(0f, 1f, animationSpec = tween(150)) { v, _ -> clearing = v }
            away()
        } finally { clearing = 0f }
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
internal fun rememberCardSprings(enabled: Boolean, state: LazyListState, sink: () -> Float = { 0f }): CardSprings {
    val density = LocalDensity.current.density
    val stretch = with(LocalDensity.current) { LockClockStretch.toPx() }
    // While a finger scrolls, covered cards keep their text, as on iOS; once the list rests at its top (the clock
    // short, as on every wake, or taller) they tidy up. Further down iOS leaves them as they are.
    val resting by remember(state, stretch) {
        derivedStateOf { state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset <= stretch + 2f && !state.isScrollInProgress && sink() == 0f }
    }
    // Tidy from the start, instead of tidying up in front of the user.
    val springs = remember(density, enabled) { CardSprings(density, enabled).also { it.sink = sink; if (resting) it.rest = 1f } }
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
    LaunchedEffect(springs) {
        snapshotFlow { springs.changes }.collectLatest {
            if (springs.blend < 1f) animate(0f, 1f, animationSpec = spring(dampingRatio = 1f, stiffness = 380f)) { v, _ -> springs.blend = v }
        }
    }
    LaunchedEffect(springs, resting) {
        val to = if (resting) 1f else 0f
        if (springs.rest == to) return@LaunchedEffect
        if (resting) delay(180)
        if (enabled) animate(springs.rest, to, animationSpec = spring(dampingRatio = 0.9f, stiffness = 320f)) { v, _ -> springs.rest = v.coerceIn(0f, 1f) }
        else springs.rest = to
    }
    return springs
}
