package com.shivam.glasslauncher.widgets

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.shivam.glasslauncher.polish.DayPart
import com.shivam.glasslauncher.ui.glass.ResumedLoop
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random
import androidx.compose.ui.platform.LocalWindowInfo

/** How much of the sky is covered, 0..1. */
internal fun cloudiness(glyph: WeatherGlyph) = when (glyph) {
    WeatherGlyph.SUN, WeatherGlyph.MOON -> 0f
    WeatherGlyph.PARTLY_CLOUDY_DAY, WeatherGlyph.PARTLY_CLOUDY_NIGHT -> 0.35f
    WeatherGlyph.CLOUD, WeatherGlyph.DRIZZLE, WeatherGlyph.SNOW -> 0.8f
    WeatherGlyph.FOG, WeatherGlyph.RAIN, WeatherGlyph.SLEET -> 0.9f
    WeatherGlyph.HEAVY_RAIN, WeatherGlyph.THUNDER -> 1f
}

private val Night = listOf(Color(0xFF0A1028), Color(0xFF141D44), Color(0xFF26305F))
private val Dawn = listOf(Color(0xFF2B3A73), Color(0xFF7D6296), Color(0xFFC47661))
private val Day = listOf(Color(0xFF1B59A8), Color(0xFF3073BE), Color(0xFF4A8ACB))
private val Dusk = listOf(Color(0xFF2A2D63), Color(0xFF834B78), Color(0xFFC6664B))

/** The sky from top to bottom at [minute] of a day with this [sun] (DayPart.sun), dark enough for white text; clouds take its colour. */
internal fun skyColors(minute: Int, sun: Pair<Int, Int>, clouds: Float): List<Color> {
    val stops = listOf(sun.first - 70 to Night, sun.first - 5 to Dawn, sun.first + 70 to Day, sun.second - 80 to Day, sun.second to Dusk, sun.second + 60 to Night)
    val i = stops.indexOfLast { minute >= it.first }
    val sky = if (i < 0 || i == stops.lastIndex) Night else {
        val (from, a) = stops[i]
        val (to, b) = stops[i + 1]
        val t = (minute - from).toFloat() / (to - from).coerceAtLeast(1)
        a.zip(b) { x, y -> lerp(x, y, t.coerceIn(0f, 1f)) }
    }
    return sky.map { c ->
        val g = (0.3f * c.red + 0.55f * c.green + 0.15f * c.blue) * 0.78f
        lerp(c, Color(g * 0.92f, g, (g * 1.12f).coerceAtMost(1f)), clouds * 0.85f)
    }
}

private val Slowing = CubicBezierEasing(0.25f, 0.5f, 0.4f, 1f)

private class Bit(val x: Float, val y: Float, val z: Float)

/**
 * The sky over the widget's place: the colours of the hour, with sun, moon, stars, clouds, rain or snow. It moves for
 * a few seconds when the widget comes into view, then comes to rest.
 */
@Composable
internal fun WeatherSky(data: WeatherData, latitude: Double?, longitude: Double?) {
    val context = LocalContext.current
    val glyph = WeatherCodes.glyph(data.current.code, data.current.isDay)
    // The weather is fetched every half an hour or so; that is often enough for the colours, too.
    val local = remember(data) { Instant.now().atOffset(ZoneOffset.ofTotalSeconds(data.utcOffsetSeconds.coerceIn(-64_800, 64_800))) }
    val minute = local.hour * 60 + local.minute
    val sun = remember(data, latitude, longitude) { DayPart.sun(local.dayOfYear, latitude, longitude, data.utcOffsetSeconds / 60) }
    val clouds = cloudiness(glyph)
    val colors = remember(data, sun) { skyColors(minute, sun, clouds) }
    val bits = remember { Random(11).let { r -> List(90) { Bit(r.nextFloat(), r.nextFloat(), r.nextFloat()) } } }
    val clock = remember { mutableFloatStateOf(4f) }
    var seen by remember { mutableStateOf(false) }
    val inFront = LocalWindowInfo.current.isWindowFocused
    ResumedLoop(seen, glyph, inFront) {
        if (!seen || !inFront || reducedMotion(context)) return@ResumedLoop
        // 30 steps a second, like the liquid tank: each has all of Home drawn again, 120 times a second for 7.5 s after every swipe here.
        val from = clock.floatValue
        val start = android.os.SystemClock.uptimeMillis()
        do {
            kotlinx.coroutines.delay(33)
            val t = ((android.os.SystemClock.uptimeMillis() - start) / 7_500f).coerceAtMost(1f)
            clock.floatValue = from + 7f * Slowing.transform(t)
        } while (t < 1f)
    }
    val shape = WidgetShape
    Canvas(Modifier.fillMaxSize().onGloballyPositioned {
        val x = it.positionInRoot().x + it.size.width / 2f
        val now = x > 0f && x < it.findRootCoordinates().size.width
        if (now != seen) seen = now
    }) {
        val t = clock.floatValue
        drawRect(Brush.verticalGradient(colors))
        val night = minute < sun.first - 20 || minute > sun.second + 20
        val day = ((minute - sun.first).toFloat() / (sun.second - sun.first).coerceAtLeast(1)).coerceIn(0f, 1f)
        val wide = size.width > size.height * 1.4f
        // Between the place's name and what stands on the right.
        val light = Offset(size.width * ((if (wide) 0.56f else 0.76f) + (day - 0.5f) * 0.12f), size.height.coerceAtMost(size.width) * (0.40f - 0.2f * sin(PI * day).toFloat()))
        if (night) stars(bits, t, 1f - clouds)
        if (clouds < 0.6f) if (night) moon(light, colors[1]) else sun(light, day)
        if (clouds > 0.1f) clouds(t, clouds, night)
        when (glyph) {
            WeatherGlyph.DRIZZLE -> rain(bits.take(26), t, 0.7f)
            WeatherGlyph.RAIN -> rain(bits.take(48), t, 1f)
            WeatherGlyph.HEAVY_RAIN, WeatherGlyph.THUNDER -> rain(bits, t, 1.25f)
            WeatherGlyph.SNOW -> snow(bits.take(44), t)
            WeatherGlyph.SLEET -> { rain(bits.take(24), t, 0.9f); snow(bits.drop(60), t) }
            WeatherGlyph.FOG -> fog(t)
            else -> Unit
        }
        if (glyph == WeatherGlyph.THUNDER) {
            val since = (t % 7f).let { s -> listOf(1.2f, 1.45f, 4.1f).filter { it <= s }.maxOrNull()?.let { s - it } } ?: 9f
            drawRect(Color.White.copy(alpha = 0.32f * exp(-7f * since)))
        }
        // The hairline of light the glass has at its edge.
        drawOutline(
            shape.createOutline(size, layoutDirection, this),
            Brush.verticalGradient(0f to Color.White.copy(alpha = 0.42f), 0.2f to Color.White.copy(alpha = 0.06f), 0.8f to Color.White.copy(alpha = 0.04f), 1f to Color.White.copy(alpha = 0.26f)),
            style = Stroke(1.2.dp.toPx()),
        )
    }
}

private fun DrawScope.glow(at: Offset, r: Float, color: Color, alpha: Float) =
    drawCircle(Brush.radialGradient(0f to color.copy(alpha = alpha), 0.45f to color.copy(alpha = alpha * 0.38f), 1f to color.copy(alpha = 0f), center = at, radius = r), r, at)

private fun DrawScope.sun(at: Offset, day: Float) {
    val low = 1f - sin(PI * day).toFloat()
    val color = lerp(Color(0xFFFFF3C4), Color(0xFFFFB46B), low)
    glow(at, size.minDimension * 0.62f, color, 0.5f)
    glow(at, 26.dp.toPx(), color, 0.9f)
    drawCircle(lerp(Color(0xFFFFFBEA), color, 0.35f), 12.dp.toPx(), at)
}

private fun DrawScope.moon(at: Offset, sky: Color) {
    val r = 11.dp.toPx()
    glow(at, r * 4.5f, Color(0xFFBFD0FF), 0.26f)
    drawCircle(lerp(sky, Color.White, 0.1f), r, at)
    val bite = Offset(at.x + r * 0.55f, at.y - r * 0.3f)
    drawPath(Path.combine(PathOperation.Difference, Path().apply { addOval(Rect(at, r)) }, Path().apply { addOval(Rect(bite, r * 0.92f)) }), Color(0xFFF1F3FF))
}

private fun DrawScope.stars(bits: List<Bit>, t: Float, clear: Float) {
    if (clear <= 0.15f) return
    for (b in bits.take(60)) {
        val twinkle = 0.45f + 0.4f * sin(t * (1.2f + b.z) + b.x * 20f)
        drawCircle(Color.White.copy(alpha = (twinkle * clear * (1f - 0.6f * b.y)).coerceIn(0f, 1f)), (0.5f + 0.8f * b.z * b.z).dp.toPx(), Offset(b.x * size.width, b.y * size.height * 0.85f))
    }
}

private fun DrawScope.clouds(t: Float, cover: Float, night: Boolean) {
    val color = if (night) Color(0xFF8E9BC4) else if (cover > 0.85f) Color(0xFFB9C4D2) else Color.White
    val alpha = (if (night) 0.13f else 0.20f) * (0.7f + 0.3f * cover)
    val u = size.minDimension
    for ((x, y, s) in listOf(Triple(0.78f, 0.34f, 1f), Triple(0.28f, 0.60f, 0.8f), Triple(1.02f, 0.72f, 0.9f), Triple(0.05f, 0.22f, 0.7f)).take(if (cover < 0.5f) 2 else 4)) {
        val c = Offset(size.width * x + u * 0.028f * s * (t - 8f), size.height * y)
        for ((dx, dy, r) in listOf(Triple(-0.30f, 0.05f, 0.24f), Triple(-0.08f, -0.05f, 0.33f), Triple(0.18f, 0f, 0.28f), Triple(0.38f, 0.07f, 0.20f), Triple(0.02f, 0.10f, 0.34f)))
            glow(Offset(c.x + dx * u * s, c.y + dy * u * s), r * u * s * 1.25f, color, alpha * 1.1f)
    }
}

private fun DrawScope.rain(bits: List<Bit>, t: Float, strength: Float) {
    val tilt = 0.10f
    for (b in bits) {
        val length = (8f + 9f * b.z).dp.toPx() * strength
        val way = size.height + length * 2
        val y = ((b.y + t * (0.9f + 0.6f * b.z) * strength) % 1f) * way - length
        val x = b.x * size.width * 1.15f - y * tilt
        drawLine(Color.White.copy(alpha = 0.16f + 0.24f * b.z), Offset(x, y), Offset(x - length * tilt, y + length), (0.8f + 0.5f * b.z).dp.toPx(), StrokeCap.Round)
    }
}

private fun DrawScope.snow(bits: List<Bit>, t: Float) {
    for (b in bits) {
        val y = ((b.y + t * (0.05f + 0.07f * b.z)) % 1f) * (size.height + 8.dp.toPx()) - 4.dp.toPx()
        val x = b.x * size.width + sin(t * 0.9f + b.y * 12f) * 5.dp.toPx()
        drawCircle(Color.White.copy(alpha = 0.45f + 0.4f * b.z), (0.9f + 1.5f * b.z).dp.toPx(), Offset(x, y))
    }
}

private fun DrawScope.fog(t: Float) {
    for (i in 0 until 4) {
        val y = size.height * (0.2f + 0.22f * i)
        val h = size.height * 0.16f
        val x = sin(t * 0.25f + i * 1.7f) * 0.12f
        drawRect(
            Brush.verticalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.10f + 0.05f * abs(x) * 8f), Color.Transparent), y - h, y + h),
            Offset(0f, y - h), androidx.compose.ui.geometry.Size(size.width, h * 2),
        )
    }
}
