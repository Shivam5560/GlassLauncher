package com.shivam.glasslauncher.ui.home

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import com.shivam.glasslauncher.data.GRID_COLUMNS
import kotlin.math.abs
import kotlin.math.exp

/**
 * The page style "String": the column under the finger goes with it, each one further away is drawn along by its
 * neighbour. The pages themselves move and land as in every other style; only the columns are held back a little.
 */
internal object PageString {
    private val columns = List(GRID_COLUMNS) { mutableFloatStateOf(0f) }
    private var finger = 0
    /** Where the pages are, in px; null while everything is in its place. */
    private var position by mutableStateOf<(() -> Float)?>(null)

    /** How far a column still has to go, in px; of the columns [from]..[to] a widget covers, the one nearest the finger counts. Read it while drawing only. */
    fun behind(from: Int, to: Int): Float {
        val at = position ?: return 0f
        return at() - columns[finger.coerceIn(from, to)].floatValue
    }

    /** Remembers the column a touch begins in. */
    fun touches() = Modifier.pointerInput(Unit) {
        awaitEachGesture {
            val x = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position.x
            finger = (x / size.width * GRID_COLUMNS).toInt().coerceIn(0, GRID_COLUMNS - 1)
        }
    }

    /** Runs while pages move, until the last column has caught up. [most] is how far one column may fall behind the next, in px. */
    suspend fun follow(moving: () -> Boolean, at: () -> Float, most: Float) {
        try {
            snapshotFlow(moving).collect { on ->
                if (!on) return@collect
                val x = FloatArray(GRID_COLUMNS) { at() }
                columns.forEachIndexed { i, c -> c.floatValue = x[i] }
                position = at
                var last = withFrameNanos { it }
                do {
                    val far = withFrameNanos { now ->
                        val target = at()
                        pull(x, finger, target, (now - last) / 1_000_000f, most)
                        last = now
                        columns.forEachIndexed { i, c -> c.floatValue = x[i] }
                        x.maxOf { abs(target - it) }
                    }
                } while (moving() || far > 0.5f)
                position = null
            }
        } finally { position = null }
    }
}

/** One step of [ms]: the column [finger] is at [target], every other one follows its neighbour on the finger's side. */
internal fun pull(x: FloatArray, finger: Int, target: Float, ms: Float, most: Float) {
    val part = 1f - exp(-ms / FollowMs)
    fun step(i: Int, towards: Float) { x[i] = (x[i] + (towards - x[i]) * part).coerceIn(towards - most, towards + most) }
    x[finger] = target
    for (i in finger + 1 until x.size) step(i, x[i - 1])
    for (i in finger - 1 downTo 0) step(i, x[i + 1])
}

private const val FollowMs = 26f
