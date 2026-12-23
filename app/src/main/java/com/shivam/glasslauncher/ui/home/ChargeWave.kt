package com.shivam.glasslauncher.ui.home

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.launch

/**
 * Plug the charger in while Home is in front, and light rises like water up to the battery's level and sinks away.
 * Only here: on the lock screen HyperOS plays a full-screen charging animation of its own that no app can switch off
 * (MiuiChargeController), and over other apps it would be in the way.
 */
@Composable
internal fun ChargeWave() {
    val context = LocalContext.current
    /** The battery's level when the charger went in; null while there is nothing to draw. */
    var level by remember { mutableStateOf<Float?>(null) }
    LifecycleResumeEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                val percent = c.getSystemService(BatteryManager::class.java)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: return
                // A plug that wobbles connects several times.
                if (level == null && percent in 0..100) level = percent / 100f
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(Intent.ACTION_POWER_CONNECTED), ContextCompat.RECEIVER_NOT_EXPORTED)
        onPauseOrDispose { context.unregisterReceiver(receiver); level = null }
    }
    val to = level ?: return
    val rise = remember { Animatable(0f) }
    val time = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch { time.animateTo(3.4f, tween(3_400, easing = LinearEasing)) }
        rise.animateTo(1f, tween(1_500, easing = CubicBezierEasing(0.2f, 0.7f, 0.2f, 1f)))
        rise.animateTo(0f, tween(1_500, delayMillis = 350, easing = FastOutSlowInEasing))
        level = null
    }
    val behind = remember { Path() }
    val front = remember { Path() }
    Canvas(Modifier.fillMaxSize()) {
        // The surface of a full battery can still be seen.
        val top = size.height * (1f - rise.value * (0.06f + 0.88f * to)) + 14.dp.toPx() * (1f - rise.value)
        // It is rough while it rises and falls, and calmer in between.
        val swell = 5.dp.toPx() + 13.dp.toPx() * (1f - rise.value)
        water(behind, top - 5.dp.toPx(), swell, time.value * 1.1f + 2f, 0.14f)
        water(front, top, swell, time.value * -1.4f, 0.24f)
        drawPath(front, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.7f), Color.Transparent), top - swell, top + swell + 10.dp.toPx()), style = Stroke(1.6.dp.toPx()))
    }
}

private val Green = Color(0xFF4BE37C)

private fun DrawScope.water(path: Path, top: Float, swell: Float, phase: Float, alpha: Float) {
    path.reset()
    val steps = 28
    for (i in 0..steps) {
        val u = i / steps.toFloat()
        val y = top + swell * (0.65f * sin(2 * PI * (u * 1.1f + phase * 0.5f)).toFloat() + 0.35f * sin(2 * PI * (u * 2.3f - phase * 0.8f)).toFloat())
        if (i == 0) path.moveTo(0f, y) else path.lineTo(size.width * u, y)
    }
    path.lineTo(size.width, size.height + 40.dp.toPx())
    path.lineTo(0f, size.height + 40.dp.toPx())
    path.close()
    drawPath(path, Brush.verticalGradient(0f to Color(0xFFC9FFDC).copy(alpha = alpha * 1.5f), 0.12f to Green.copy(alpha = alpha), 1f to Green.copy(alpha = alpha * 0.45f), startY = top, endY = maxOf(size.height, top + 1f)))
}
