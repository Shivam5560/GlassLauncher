package com.shivam.glasslauncher.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import com.shivam.glasslauncher.ui.glass.GlassShape
import com.shivam.glasslauncher.ui.glass.GlassType
import com.shivam.glasslauncher.ui.glass.ResumedLoop
import kotlinx.coroutines.delay
import java.time.LocalTime

/** The Clock app's icon with hands that tell the time. They move once a second, and only while this is on screen. */
@Composable
fun LiveClockIcon(label: String?, size: Dp, modifier: Modifier = Modifier) {
    var now by remember { mutableStateOf(LocalTime.now()) }
    ResumedLoop {
        while (true) {
            now = LocalTime.now()
            delay(1_000L - System.currentTimeMillis() % 1_000)
        }
    }
    val measurer = rememberTextMeasurer()
    Canvas(modifier.size(size).semantics { if (label != null) contentDescription = label }.clip(GlassShape.Squircle)) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFF242426), Color(0xFF0D0D0E))))
        val s = this.size.minDimension
        val numerals = TextStyle(color = Color.White, fontSize = (s * 0.125f).toSp(), fontWeight = FontWeight.SemiBold, fontFamily = GlassType.Body.fontFamily)
        clockFace(radius = s * 0.47f, ink = Color.White)
        for ((text, x, y) in listOf(Triple("12", 0f, -1f), Triple("3", 1f, 0f), Triple("6", 0f, 1f), Triple("9", -1f, 0f))) {
            val t = measurer.measure(text, numerals)
            drawText(t, topLeft = center + Offset(x, y) * (s * 0.3f) - Offset(t.size.width / 2f, t.size.height / 2f))
        }
        hands(now, radius = s * 0.47f, ink = Color.White, second = Color(0xFFFF8A1E))
    }
}

/** Sixty ticks, every fifth one bold. */
internal fun DrawScope.clockFace(radius: Float, ink: Color) {
    for (i in 0 until 60) rotate(i * 6f) {
        val major = i % 5 == 0
        drawLine(
            ink.copy(alpha = if (major) 0.95f else 0.45f), center - Offset(0f, radius * 0.99f), center - Offset(0f, radius * if (major) 0.83f else 0.88f),
            radius * (if (major) 0.035f else 0.018f),
        )
    }
}

internal fun DrawScope.hands(at: LocalTime, radius: Float, ink: Color, second: Color?) {
    fun hand(turn: Float, length: Float, width: Float, color: Color, back: Float = 0f) = rotate(turn * 360f) {
        drawLine(color, center + Offset(0f, radius * back), center - Offset(0f, radius * length), radius * width, StrokeCap.Round)
    }
    val minutes = at.minute + at.second / 60f
    // A thin neck and a thicker blade, as on a station clock.
    hand((at.hour % 12 + minutes / 60f) / 12f, 0.5f, 0.035f, ink)
    rotate((at.hour % 12 + minutes / 60f) * 30f) { drawLine(ink, center - Offset(0f, radius * 0.17f), center - Offset(0f, radius * 0.5f), radius * 0.085f, StrokeCap.Round) }
    hand(minutes / 60f, 0.82f, 0.035f, ink)
    rotate(minutes * 6f) { drawLine(ink, center - Offset(0f, radius * 0.17f), center - Offset(0f, radius * 0.82f), radius * 0.085f, StrokeCap.Round) }
    drawCircle(ink, radius * 0.06f)
    if (second != null) {
        hand(at.second / 60f, 0.88f, 0.025f, second, back = 0.17f)
        drawCircle(second, radius * 0.045f)
    }
}
