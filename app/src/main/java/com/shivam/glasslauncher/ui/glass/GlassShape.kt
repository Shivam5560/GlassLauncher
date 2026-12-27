package com.shivam.glasslauncher.ui.glass

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A rectangle whose corners are quarter superellipses `|x|^n + |y|^n = r^n`.
 * The lens shader uses the same signed-distance function, so the refracting rim follows the
 * outline exactly. [cornerRadius] null means [cornerFraction] of the short side: half of it, unless told otherwise.
 *
 * [exponent] null gives iOS continuous corners: as round as a circular arc of [cornerRadius], but
 * easing into the edges from 1.53 radii away. (A plain superellipse of that radius looks ~40% tighter.)
 * When the short side leaves no room to ease, the corner turns circular, ending in a capsule.
 */
@Immutable
class GlassShape(val cornerRadius: Dp?, val exponent: Float?, private val cornerFraction: Float = 0.5f) : Shape {

    private fun nominalPx(size: Size, density: Density): Float {
        val side = min(size.width, size.height)
        return cornerRadius?.let { with(density) { it.toPx() }.coerceAtMost(side / 2f) } ?: (side * cornerFraction)
    }

    /** How far from the corner the curve starts. */
    fun radiusPx(size: Size, density: Density): Float {
        val r = nominalPx(size, density)
        return if (exponent != null) r else (r * CONTINUOUS_REACH).coerceAtMost(min(size.width, size.height) / 2f)
    }

    fun exponentFor(size: Size, density: Density): Float =
        exponent ?: continuousExponent(nominalPx(size, density), radiusPx(size, density))

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val radius = radiusPx(size, density)
        val n = exponentFor(size, density)
        // Circular corners are drawn and clipped by the GPU itself. A path is filled on the CPU and uploaded, as a clip in every frame.
        if (n == 2f) return Outline.Rounded(RoundRect(0f, 0f, size.width, size.height, CornerRadius(radius)))
        val path = Path()
        addSuperellipseRect(path, size.width, size.height, radius, n)
        return Outline.Generic(path)
    }

    override fun equals(other: Any?) = other is GlassShape && other.cornerRadius == cornerRadius && other.exponent == exponent && other.cornerFraction == cornerFraction
    override fun hashCode() = 31 * (31 * (cornerRadius?.hashCode() ?: 0) + exponent.hashCode()) + cornerFraction.hashCode()

    companion object {
        /** Continuous-corner panel radius used for dock, folders and cards. */
        fun rounded(radius: Dp) = GlassShape(radius, null)
        val Panel = rounded(28.dp)
        val Card = rounded(22.dp)
        val Row = rounded(16.dp)
        /** Fully rounded ends (buttons, search fields, pills). */
        val Capsule = GlassShape(null, 2f)
        /** The iOS 27 app icon, measured from an iPhone recording: rounder corners and straighter sides than one superellipse. */
        const val ICON_CORNER = 0.31f
        const val ICON_EXPONENT = 2.6f
        val Squircle = GlassShape(null, ICON_EXPONENT, ICON_CORNER)
        val Circle = GlassShape(null, 2f)
    }
}

/**
 * Cuts moving pictures to [shape] without a clip: a clip to an iOS corner is a mask made on the CPU and uploaded for
 * every frame. Here the GPU fills the shape and keeps the result, so nothing is drawn again while it only slides with its page.
 */
fun Modifier.cutTo(shape: GlassShape): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawOutline(shape.createOutline(size, layoutDirection, this), Color.Black)
    drawIntoCanvas {
        it.saveLayer(size.toRect(), Paint().apply { blendMode = BlendMode.SrcIn })
        drawContent()
        it.restore()
    }
}

/** Reach of an iOS continuous corner along each edge, in radii. */
private const val CONTINUOUS_REACH = 1.528665f

/** Exponent whose curve, starting [reach] from the corner, cuts it exactly as deep as a circle of [radius]. */
internal fun continuousExponent(radius: Float, reach: Float): Float =
    if (radius <= 0f || reach <= radius) 2f else (-ln(2f) / ln(1f - (1f - sqrt(0.5f)) * radius / reach))

/** Appends a superellipse-cornered rectangle to [path]. */
fun addSuperellipseRect(path: Path, w: Float, h: Float, radius: Float, n: Float, left: Float = 0f, top: Float = 0f) {
    val r = radius.coerceIn(0f, min(w, h) / 2f)
    val seg = 14
    val e = 2.0 / n
    fun cx(t: Double) = (cos(t).coerceAtLeast(0.0)).pow(e).toFloat() * r
    fun cy(t: Double) = (sin(t).coerceAtLeast(0.0)).pow(e).toFloat() * r
    // corner centres
    val l = left + r; val t0 = top + r; val rr = left + w - r; val b = top + h - r
    // top-left: from left edge (theta 0) to top edge (theta pi/2)
    for (i in 0..seg) {
        val th = i * (PI / 2) / seg
        val x = l - cx(th); val y = t0 - cy(th)
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    for (i in seg downTo 0) { val th = i * (PI / 2) / seg; path.lineTo(rr + cx(th), t0 - cy(th)) }
    for (i in 0..seg) { val th = i * (PI / 2) / seg; path.lineTo(rr + cx(th), b + cy(th)) }
    for (i in seg downTo 0) { val th = i * (PI / 2) / seg; path.lineTo(l - cx(th), b + cy(th)) }
    path.close()
}

/** Same outline as an [android.graphics.Path], used for icon masking and View-based glass. */
fun superellipseRectPath(w: Float, h: Float, radius: Float, n: Float, left: Float = 0f, top: Float = 0f): android.graphics.Path {
    val p = Path()
    addSuperellipseRect(p, w, h, radius, n, left, top)
    return p.asAndroidPath()
}
