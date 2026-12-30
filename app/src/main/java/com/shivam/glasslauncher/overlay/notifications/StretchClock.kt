package com.shivam.glasslauncher.overlay.notifications

import android.graphics.ColorSpace
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.shivam.glasslauncher.GlassApp
import com.shivam.glasslauncher.overlay.ClockColor
import com.shivam.glasslauncher.overlay.ClockLook
import com.shivam.glasslauncher.overlay.ClockShape
import com.shivam.glasslauncher.polish.PaletteExtractor
import com.shivam.glasslauncher.ui.glass.GlassHdr
import com.shivam.glasslauncher.ui.glass.hdrValue
import kotlin.math.cos
import kotlin.math.exp

/**
 * iOS's lock-screen numerals: glass strokes that keep their thickness while the digits stretch. Fonts
 * can't do that (scaling text also thickens its horizontal strokes), so the digits are drawn as strokes.
 * [height] and [bright] (0..1, how white the glass is) are read while drawing only, so stretching never recomposes.
 * [corner] (0..1) shrinks the numerals into their top left corner.
 * When the minute changes in front of someone, the numerals that differ turn over: the old one glides out at the top,
 * the new one springs in from below.
 */
@Composable
internal fun StretchClock(time: String, compact: Float, look: ClockLook, height: () -> Float, modifier: Modifier = Modifier, bright: () -> Float = { 0f }, corner: () -> Float = { 0f }) {
    val palette by GlassApp.from(LocalContext.current).polish.wallpaperPalette.collectAsState()
    val tint = remember(look.color, palette) {
        when (look.color) {
            ClockColor.Glass -> null
            ClockColor.White -> Color.White
            ClockColor.Sand -> Color(0xFFFFD9BF)
            // The wallpaper's own colour, light enough to read on it.
            ClockColor.Wallpaper -> PaletteExtractor.toHsl(palette.accent).let { Color(PaletteExtractor.fromHsl(it[0], it[1].coerceIn(0.45f, 0.8f), 0.8f)) }
        }
    }
    val shapes = remember(look) { Shapes() }
    val context = LocalContext.current
    val last = remember { arrayOf(time) }
    val before = remember(time) { last[0].also { last[0] = time } }
    val turn = remember(time) {
        // Right after the minute it is the clock ticking; at any other moment it only catches up, unseen.
        val ticks = before != time && System.currentTimeMillis() % 60_000 < 1_500 && !com.shivam.glasslauncher.widgets.reducedMotion(context)
        Animatable(if (ticks) 0f else 1f)
    }
    LaunchedEffect(turn) { if (turn.value < 1f) turn.animateTo(1f, tween(TurnMs, easing = LinearEasing)) }
    // A layer of its own cuts off what leaves it, so while a numeral turns over there is room above. Not always: it costs memory.
    val turning by remember(turn) { derivedStateOf { turn.value < 1f } }
    val room = Modifier.layout { measurable, constraints ->
        val above = if (turning) Above.roundToPx() else 0
        val p = measurable.measure(constraints.copy(minHeight = constraints.minHeight + above, maxHeight = constraints.maxHeight + above))
        layout(p.width, p.height - above) { p.place(0, -above) }
    }
    Canvas(modifier.then(room).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        val h = height()
        val above = if (turning) Above.roundToPx().toFloat() else 0f
        val stroke = look.weight.dp.toPx()
        val gap = 11.dp.toPx()
        // Taller digits are a little wider, as on iOS; four of them still have to fit.
        val stretch = ((h - compact) / (compact * 2.8f)).coerceIn(0f, 1f)
        val full = 78.dp.toPx() + 14.dp.toPx() * stretch
        val now = Row(time, size.width, full, gap)
        val away = corner()
        val small = 1f - (1f - CornerSize) * away
        val aside = away * (CornerLeft.toPx() - CornerSize * now.x[0])
        withTransform({ translate(aside, above); scale(small, small, Offset.Zero) }) {
        val pen = Pen(stroke, look.shape, fill(h, tint, bright()), rim(h, tint))
        fun glyph(c: Char, x: Float, y: Float, w: Float) = translate(x, y) {
            if (c == ':') colon(w, h, pen) else digit(c, w - stroke, h - stroke, pen, shapes)
        }
        // As a whole: a numeral's strokes replace what is under them, also the other numeral's.
        fun faded(alpha: Float, x: Float, y: Float, w: Float, c: Char) {
            drawContext.canvas.saveLayer(Rect(x - stroke, y - stroke, x + w + stroke, y + h + stroke), Paint().apply { this.alpha = alpha })
            glyph(c, x, y, w)
            drawContext.canvas.restore()
        }
        val t = turn.value
        if (t >= 1f) {
            for (i in time.indices) glyph(time[i], now.x[i], 0f, now.w[i])
            glow(bright())
            return@withTransform
        }
        val old = Row(before, size.width, full, gap)
        val way = minOf(h * 0.4f, Above.toPx())
        // Counted from the right: 9:59 becomes 10:00 with a numeral more on the left.
        for (k in 0 until maxOf(time.length, before.length)) {
            val i = time.length - 1 - k
            val j = before.length - 1 - k
            if (i >= 0 && j >= 0 && time[i] == before[j]) {
                val m = FastOutSlowInEasing.transform((t * 1.8f).coerceAtMost(1f))
                glyph(time[i], old.x[j] + (now.x[i] - old.x[j]) * m, 0f, old.w[j] + (now.w[i] - old.w[j]) * m)
                continue
            }
            val gone = (t / 0.3f).coerceAtMost(1f)
            if (j >= 0 && gone < 1f) faded(1f - gone, old.x[j], -way * gone * gone, old.w[j], before[j])
            if (i >= 0) { val u = ((t - 0.1f) / 0.9f).coerceAtLeast(0f); if (u > 0f) faded((u * 5f).coerceAtMost(1f), now.x[i], way * stillAway(u), now.w[i], time[i]) }
        }
        }
    }
}

/** Makes everything drawn so far brighter than white, in a window that can show it ([GlassHdr.Keep]). */
private fun DrawScope.glow(bright: Float) {
    val v = 1f + (minOf(GlassHdr.peak, hdrValue(GlassHdr.CLOCK)) - 1f) * bright
    if (v <= 1f || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
    val light = android.graphics.Color.pack(v, v, v, 1f, ColorSpace.get(ColorSpace.Named.EXTENDED_SRGB))
    drawIntoCanvas { it.nativeCanvas.drawColor(light, android.graphics.BlendMode.MODULATE) }
}

/** How small the clock is in the corner, and how far from the screen's edge. */
internal const val CornerSize = 0.36f
internal val CornerLeft = 24.dp

private const val TurnMs = 900
private val Above = 52.dp

/** How far a new numeral is from its place at [t] (0..1): from 1 down to 0, a little past it and back. */
internal fun stillAway(t: Float) = if (t >= 1f) 0f else exp(-6.5f * t) * cos(10f * t)

/** Where the characters of [text] stand, in the middle of [room], and how wide they are; [full] is a whole numeral's width. */
private class Row(text: String, room: Float, full: Float, gap: Float) {
    val w: FloatArray
    val x: FloatArray
    init {
        val gaps = gap * (text.length - 1)
        val glyphs = text.sumOf { (digitWidth(it) * full).toDouble() }.toFloat()
        val fit = ((room * 0.92f - gaps) / glyphs).coerceAtMost(1f)
        w = FloatArray(text.length) { digitWidth(text[it]) * full * fit }
        x = FloatArray(text.length)
        var at = (room - glyphs * fit - gaps) / 2f
        for (i in text.indices) { x[i] = at; at += w[i] + gap }
    }
}

/**
 * The numerals as last drawn. The GPU keeps a picture of every path it has drawn, by path, not by shape: made anew for
 * each draw they were never found again and piled up to 350 MB. Letting go with [Path.reset] frees the picture at once,
 * not when Java next cleans up.
 */
private class Shapes {
    private val made = HashMap<Pair<Char, Float>, Path>()
    private var height = 0f

    fun of(c: Char, w: Float, h: Float, make: () -> Path): Path {
        // While the clock stretches, no size comes twice; nor do the widths of numerals making room for one more.
        if (h != height || made.size > 24) { made.values.forEach { it.reset() }; made.clear(); height = h }
        return made.getOrPut(c to w, make)
    }
}

private class Pen(val width: Float, val shape: ClockShape, val fill: Brush, val rim: Brush)

private fun digitWidth(c: Char) = when (c) { ':' -> 0.26f; '1' -> 0.64f; else -> 1f }

private fun fill(h: Float, tint: Color?, bright: Float) = Brush.verticalGradient(
    if (tint == null) listOf(
        lerp(Color(0xA6DCE4F6), Color(0xF2E6F6FF), bright), lerp(Color(0x85BCC8E4), Color(0xF5FFFFFF), bright), lerp(Color(0x96CED2E0), Color(0xF5FFFFFF), bright),
    ) else listOf(tint.copy(alpha = 0.9f), tint.copy(alpha = 0.78f), tint.copy(alpha = 0.86f)), 0f, h,
)
private fun rim(h: Float, tint: Color?) = Brush.verticalGradient(
    if (tint == null) listOf(Color(0xE0FFFFFF), Color(0x9EE4EAFA), Color(0xCCFFFFFF)) else listOf(Color(0xF0FFFFFF), tint, Color(0xE0FFFFFF)), 0f, h,
)

private fun DrawScope.colon(w: Float, h: Float, pen: Pen) {
    // Thin numerals keep dots that can still be seen.
    val r = maxOf(pen.width * 0.56f, 6.dp.toPx())
    for (y in listOf(h * 0.29f, h * 0.71f)) {
        drawCircle(pen.rim, r, Offset(w / 2, y), blendMode = BlendMode.Src)
        if (pen.shape == ClockShape.Outline) drawCircle(Color.Black, r - 2.5.dp.toPx(), Offset(w / 2, y), blendMode = BlendMode.Clear)
        else drawCircle(pen.fill, r - 1.dp.toPx(), Offset(w / 2, y), blendMode = BlendMode.Src)
    }
}

/** The rim is the same stroke a little wider underneath. Src replaces instead of adding up where strokes cross. */
private fun DrawScope.digit(c: Char, w: Float, h: Float, pen: Pen, shapes: Shapes) = translate(pen.width / 2, pen.width / 2) {
    val square = pen.shape == ClockShape.Square
    val p = shapes.of(c, w, h) { if (square) squarePath(c, w, h) else digitPath(c, w, h, if (pen.shape == ClockShape.Rounded) 0f else pen.width / 2) }
    val cap = when (pen.shape) { ClockShape.Rounded -> StrokeCap.Round; ClockShape.Square -> StrokeCap.Square; else -> StrokeCap.Butt }
    fun line(width: Float) = Stroke(width, cap = cap, join = StrokeJoin.Round, pathEffect = if (square) PathEffect.cornerPathEffect(pen.width * 0.7f) else null)
    drawPath(p, pen.rim, style = line(pen.width), blendMode = BlendMode.Src)
    if (pen.shape == ClockShape.Outline) drawPath(p, Color.Black, style = line(pen.width - 5.dp.toPx().coerceAtMost(pen.width * 0.6f)), blendMode = BlendMode.Clear)
    else drawPath(p, pen.fill, style = line(pen.width - 2.dp.toPx()), blendMode = BlendMode.Src)
}

/** The numerals as straight lines; the pen rounds their corners. */
private fun squarePath(c: Char, w: Float, h: Float) = Path().apply {
    val m = h * 0.47f
    fun line(vararg p: Float) { moveTo(p[0], p[1]); for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1]) }
    when (c) {
        '0' -> { line(0f, 0f, w, 0f, w, h, 0f, h); close() }
        '1' -> line(0f, 0f, w, 0f, w, h)
        '2' -> line(0f, 0f, w, 0f, w, m, 0f, m, 0f, h, w, h)
        '3' -> { line(0f, 0f, w, 0f, w, h, 0f, h); line(w * 0.3f, m, w, m) }
        '4' -> { line(0f, 0f, 0f, m, w, m); line(w, 0f, w, h) }
        '5' -> line(w, 0f, 0f, 0f, 0f, m, w, m, w, h, 0f, h)
        '6' -> line(w, 0f, 0f, 0f, 0f, h, w, h, w, m, 0f, m)
        '7' -> line(0f, 0f, w, 0f, w, h)
        '8' -> { line(0f, 0f, w, 0f, w, h, 0f, h); close(); line(0f, m, w, m) }
        '9' -> line(w, m, 0f, m, 0f, 0f, w, 0f, w, h, 0f, h)
    }
}

/**
 * Centre line of [c] in a [w] x [h] box. Curves keep their radius; only the straight parts grow with [h]. Lines that
 * end at the box go on for [end], half a stroke, so a cut-off 1 stands on the same line as a 2 or a 0.
 */
internal fun digitPath(c: Char, w: Float, h: Float, end: Float): Path = Path().apply {
    val r = minOf(w / 2, h / 4)
    fun box(l: Float, t: Float, right: Float, b: Float) = Rect(Offset(l, t), Size(right - l, b - t))
    fun loop(l: Float, t: Float, right: Float, b: Float) {
        val k = minOf((right - l) / 2, (b - t) / 2)
        addRoundRect(androidx.compose.ui.geometry.RoundRect(box(l, t, right, b), androidx.compose.ui.geometry.CornerRadius(k, k)))
    }
    when (c) {
        '0' -> loop(0f, 0f, w, h)
        '1' -> { moveTo(0f, w * 0.72f); lineTo(w, 0f); lineTo(w, h + end) }
        '2' -> {
            moveTo(0f, r * 1.1f); arcTo(box(0f, 0f, w, 2 * r), 180f, 180f, false)
            cubicTo(w, r + h * 0.24f, w * 0.72f, h * 0.55f, 0f, h); lineTo(w + end, h)
        }
        '3' -> {
            val m = h * 0.47f
            val q = minOf(r, m - r, h - r - m).coerceAtLeast(1f)
            arcTo(box(0f, 0f, w, 2 * r), 190f, 170f, true)
            lineTo(w, m - q); arcTo(box(w - 2 * q, m - 2 * q, w, m), 0f, 90f, false); lineTo(w * 0.36f, m)
            lineTo(w - q, m); arcTo(box(w - 2 * q, m, w, m + 2 * q), 270f, 90f, false)
            lineTo(w, h - r); arcTo(box(0f, h - 2 * r, w, h), 0f, 170f, false)
        }
        '4' -> {
            moveTo(w * 0.78f, h + end); lineTo(w * 0.78f, 0f); lineTo(0f, h * 0.7f)
            // A thick stem reaches the end of the bar: a bar that sticks out by a hair looks like a mistake.
            lineTo(if (end * 1.5f > w * 0.28f) w * 0.78f else w * 1.06f, h * 0.7f)
        }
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
        '7' -> { moveTo(-end, 0f); lineTo(w, 0f); lineTo(w * 0.3f, h) }
        '8' -> { val m = h * 0.47f; loop(w * 0.05f, 0f, w * 0.95f, m); loop(0f, m, w, h) }
    }
}
