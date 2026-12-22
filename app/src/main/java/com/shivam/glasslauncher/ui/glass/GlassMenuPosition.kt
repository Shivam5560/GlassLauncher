package com.shivam.glasslauncher.ui.glass

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Where the item a menu belongs to moves so the menu never covers it, as on iOS. */
@Stable
class MenuLift {
    internal var shift by mutableFloatStateOf(0f)
    internal var scale by mutableFloatStateOf(1f)
}

/** Raises the held item with the menu's [progress]: it grows by [grow] and steps aside if the menu needs its place. */
fun Modifier.menuLift(lift: MenuLift, grow: Float, progress: () -> Float): Modifier = graphicsLayer {
    val p = progress()
    val s = lerp(1f, lift.scale * (1f + grow), p)
    scaleX = s
    scaleY = s
    translationY = lift.shift * p
}

internal data class MenuPlace(val y: Int, val shift: Float = 0f, val scale: Float = 1f)

/**
 * Below the item if the menu fits there, else above it. If it fits on neither side the menu takes
 * the bottom of the safe area and the item moves up (shrinking if it must) to sit above it.
 */
internal fun placeMenu(anchorTop: Float, anchorBottom: Float, menu: Int, top: Int, bottom: Int, gap: Int): MenuPlace {
    val below = anchorBottom.roundToInt() + gap
    if (below + menu <= bottom) return MenuPlace(below.coerceAtLeast(top))
    val above = anchorTop.roundToInt() - gap - menu
    if (above >= top) return MenuPlace(above)
    val y = (bottom - menu).coerceAtLeast(top)
    val height = (anchorBottom - anchorTop).coerceAtLeast(1f)
    val scale = ((y - gap - top) / height).coerceIn(0.4f, 1f)
    val centre = y - gap - height * scale / 2f
    return MenuPlace(y, centre - (anchorTop + anchorBottom) / 2f, scale)
}

/** Keep anchored menus inside the status/navigation safe area, including with hidden system bars. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun Modifier.glassMenuPosition(anchor: Rect, alignEnd: Boolean = false, lift: MenuLift? = null): Modifier {
    val density = LocalDensity.current
    val topInset = WindowInsets.statusBarsIgnoringVisibility.getTop(density)
    val bottomInset = WindowInsets.navigationBarsIgnoringVisibility.getBottom(density)
    return fillMaxSize().layout { measurable, constraints ->
        val margin = 12.dp.roundToPx()
        val top = (topInset + margin).coerceAtMost(constraints.maxHeight)
        val bottom = (constraints.maxHeight - bottomInset - margin).coerceAtLeast(top)
        val child = measurable.measure(constraints.copy(
            minWidth = 0, minHeight = 0,
            maxWidth = (constraints.maxWidth - margin * 2).coerceAtLeast(0),
            maxHeight = bottom - top,
        ))
        layout(constraints.maxWidth, constraints.maxHeight) {
            // A closing menu has no size; keep the item where it is while it settles back.
            val place = placeMenu(anchor.top, anchor.bottom, child.height, top, bottom, margin)
            if (child.height > 0) lift?.let { it.shift = place.shift; it.scale = place.scale }
            val preferredX = if (alignEnd) anchor.right.roundToInt() - child.width
                else anchor.center.x.roundToInt() - child.width / 2
            val x = preferredX.coerceIn(margin, (constraints.maxWidth - child.width - margin).coerceAtLeast(margin))
            child.place(x, place.y)
        }
    }
}
