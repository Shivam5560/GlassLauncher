package com.shivam.glasslauncher.overlay.notifications

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/**
 * iOS's lock-screen numerals: glass strokes that keep their thickness while the digits stretch. Fonts
 * can't do that (scaling text also thickens its horizontal strokes), so the digits are drawn as strokes.
 * [height] is read while drawing only, so stretching never recomposes.
 */
@Composable
internal fun StretchClock(time: String, compact: Float, height: () -> Float, modifier: Modifier = Modifier) {
    Canvas(modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        val h = height()
        val stroke = 20.dp.toPx()
        val gap = 11.dp.toPx()
        // Taller digits are a little wider, as on iOS; four of them still have to fit.
        val stretch = ((h - compact) / (compact * 2.8f)).coerceIn(0f, 1f)
        val full = 78.dp.toPx() + 14.dp.toPx() * stretch
        fun width(scale: Float) = time.sumOf { (digitWidth(it) * full * scale).toDouble() }.toFloat() + gap * (time.length - 1)
        val fit = ((size.width * 0.92f - gap * (time.length - 1)) / (width(1f) - gap * (time.length - 1))).coerceAtMost(1f)
        var x = (size.width - width(fit)) / 2f
        for (c in time) {
            val w = digitWidth(c) * full * fit
            translate(x, 0f) {
                if (c == ':') colon(w, h, stroke) else digit(c, w - stroke, h - stroke, stroke)
            }
            x += w + gap
        }
    }
}

private fun digitWidth(c: Char) = when (c) { ':' -> 0.26f; '1' -> 0.64f; else -> 1f }

private fun fill(h: Float) = Brush.verticalGradient(listOf(Color(0xA6DCE4F6), Color(0x85BCC8E4), Color(0x96CED2E0)), 0f, h)
private fun rim(h: Float) = Brush.verticalGradient(listOf(Color(0xE0FFFFFF), Color(0x9EE4EAFA), Color(0xCCFFFFFF)), 0f, h)

private fun DrawScope.colon(w: Float, h: Float, stroke: Float) {
    val r = stroke * 0.56f
    for (y in listOf(h * 0.29f, h * 0.71f)) {
        drawCircle(rim(h), r, Offset(w / 2, y), blendMode = BlendMode.Src)
        drawCircle(fill(h), r - 1.dp.toPx(), Offset(w / 2, y), blendMode = BlendMode.Src)
    }
}

/** The rim is the same stroke a little wider underneath. Src replaces instead of adding up where strokes cross. */
private fun DrawScope.digit(c: Char, w: Float, h: Float, stroke: Float) = translate(stroke / 2, stroke / 2) {
    val p = digitPath(c, w, h)
    drawPath(p, rim(h), style = Stroke(stroke, join = StrokeJoin.Round), blendMode = BlendMode.Src)
    drawPath(p, fill(h), style = Stroke(stroke - 2.dp.toPx(), join = StrokeJoin.Round), blendMode = BlendMode.Src)
}

/** Centre line of [c] in a [w] x [h] box. Curves keep their radius; only the straight parts grow with [h]. */
internal fun digitPath(c: Char, w: Float, h: Float): Path = Path().apply {
    val r = minOf(w / 2, h / 4)
    fun box(l: Float, t: Float, right: Float, b: Float) = Rect(Offset(l, t), Size(right - l, b - t))
    fun loop(l: Float, t: Float, right: Float, b: Float) {
        val k = minOf((right - l) / 2, (b - t) / 2)
        addRoundRect(androidx.compose.ui.geometry.RoundRect(box(l, t, right, b), androidx.compose.ui.geometry.CornerRadius(k, k)))
    }
    when (c) {
        '0' -> loop(0f, 0f, w, h)
        '1' -> { moveTo(0f, w * 0.72f); lineTo(w, 0f); lineTo(w, h) }
        '2' -> {
            moveTo(0f, r * 1.1f); arcTo(box(0f, 0f, w, 2 * r), 180f, 180f, false)
            cubicTo(w, r + h * 0.24f, w * 0.72f, h * 0.55f, 0f, h); lineTo(w, h)
        }
        '3' -> {
            val m = h * 0.47f
            val q = minOf(r, m - r, h - r - m).coerceAtLeast(1f)
            arcTo(box(0f, 0f, w, 2 * r), 190f, 170f, true)
            lineTo(w, m - q); arcTo(box(w - 2 * q, m - 2 * q, w, m), 0f, 90f, false); lineTo(w * 0.36f, m)
            lineTo(w - q, m); arcTo(box(w - 2 * q, m, w, m + 2 * q), 270f, 90f, false)
            lineTo(w, h - r); arcTo(box(0f, h - 2 * r, w, h), 0f, 170f, false)
        }
        '4' -> { moveTo(w * 0.78f, h); lineTo(w * 0.78f, 0f); lineTo(0f, h * 0.7f); lineTo(w * 1.06f, h * 0.7f) }
        '5' -> {
            val b = h * 0.42f
            moveTo(w * 0.94f, 0f); lineTo(w * 0.1f, 0f); lineTo(w * 0.04f, b + r * 0.35f)
            cubicTo(w * 0.24f, b - r * 0.15f, w, b - r * 0.4f, w, b + r); lineTo(w, h - r)
            arcTo(box(0f, h - 2 * r, w, h), 0f, 170f, false)
        }
        '6', '9' -> {
            val b = h * 0.4f
            loop(0f, b, w, h)
            arcTo(box(0f, 0f, w, 2 * r), -14f, -166f, true); lineTo(0f, h - r)
            // A nine is a six turned upside down.
            if (c == '9') transform(androidx.compose.ui.graphics.Matrix().apply { translate(w, h); rotateZ(180f) })
        }
        '7' -> { moveTo(0f, 0f); lineTo(w, 0f); lineTo(w * 0.3f, h) }
        '8' -> { val m = h * 0.47f; loop(w * 0.05f, 0f, w * 0.95f, m); loop(0f, m, w, h) }
    }
}
