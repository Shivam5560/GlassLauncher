package com.shivam.glasslauncher.ui.glass

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.DisposableEffectResult
import androidx.compose.runtime.DisposableEffectScope
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.abs
import kotlin.math.sqrt

/** Default light: from the top-left, like iOS. */
val DefaultLight = Offset(-0.5f, -0.866f)

/**
 * Light direction for the specular highlights that follows how the phone is tilted. Uses the
 * game rotation vector (gyro + accelerometer, no magnetometer) with a low-pass filter, falling
 * back to gravity / accelerometer. Listening only happens while the lifecycle is RESUMED, so it
 * stops when the screen turns off or another app is in front.
 */
@Composable
fun rememberGlassLight(enabled: Boolean): State<Offset> {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = LocalView.current
    val state = remember { mutableStateOf(DefaultLight) }
    val on = enabled && !GlassRuntimeTheme.still
    DisposableEffect(on, lifecycle) {
        if (!on) {
            state.value = DefaultLight
            return@DisposableEffect onDispose { }
        }
        val tracker = TiltTracker(context, onLight = { state.value = it })
        listen(tracker, lifecycle, view)
    }
    return state
}

/**
 * Filtered device tilt for wallpaper parallax: about (-1..1, -1..1), (0, 0) when the phone is held
 * upright at a normal reading angle. Same sensors and lifecycle rules as [rememberGlassLight].
 */
@Composable
fun rememberDeviceTilt(enabled: Boolean): State<Offset> {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = LocalView.current
    val state = remember { mutableStateOf(Offset.Zero) }
    DisposableEffect(enabled, lifecycle) {
        if (!enabled) {
            state.value = Offset.Zero
            return@DisposableEffect onDispose { }
        }
        val tracker = TiltTracker(context, onLight = { }, onTilt = { state.value = it })
        listen(tracker, lifecycle, view)
    }
    return state
}

/** While resumed, except under a panel that took the focus: Home drew all its icons and glass along behind the open Notification Center. */
private fun DisposableEffectScope.listen(tracker: TiltTracker, lifecycle: Lifecycle, view: View): DisposableEffectResult {
    val observer = LifecycleEventObserver { _, event ->
        when (event) {
            Lifecycle.Event.ON_RESUME -> tracker.start()
            Lifecycle.Event.ON_PAUSE -> tracker.stop()
            else -> Unit
        }
    }
    // Windows that never have the focus (the island, lock screen cards) get no such call.
    val focus = ViewTreeObserver.OnWindowFocusChangeListener { on -> if (on && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) tracker.start() else tracker.stop() }
    lifecycle.addObserver(observer)
    view.viewTreeObserver.addOnWindowFocusChangeListener(focus)
    if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) tracker.start()
    return onDispose {
        lifecycle.removeObserver(observer)
        view.viewTreeObserver.removeOnWindowFocusChangeListener(focus)
        tracker.stop()
    }
}

/** One press on glass: the light under the finger. All glass of the same window can see it ([GlassSurface]). */
@Stable
internal class GlassTouch private constructor(val view: View, val source: InteractionSource, val at: Offset) {
    /** 0..1; read it while drawing only. */
    val glow = Animatable(0f)

    companion object {
        /** How far the light gets: a third of its strength is left there. */
        val Reach = 62.dp
        var current by mutableStateOf<GlassTouch?>(null)
            private set

        /** Lights up at every press on [source]; [inWindow] turns its position into one in the window. */
        suspend fun follow(source: InteractionSource, view: View, inWindow: (Offset) -> Offset) {
            var mine: GlassTouch? = null
            try {
                // One after the other: a quick tap is seen, too.
                source.interactions.collect {
                    when (it) {
                        is PressInteraction.Press -> {
                            mine = GlassTouch(view, source, inWindow(it.pressPosition)).also { t -> current = t }
                            GlassHdr.touched(view)
                            mine?.glow?.animateTo(1f, tween(110, easing = LinearOutSlowInEasing))
                        }
                        is PressInteraction.Release, is PressInteraction.Cancel -> {
                            mine?.glow?.animateTo(0f, spring(dampingRatio = 0.75f, stiffness = 260f, visibilityThreshold = 0.01f))
                            if (current === mine) current = null
                        }
                    }
                }
            } finally { if (mine != null && current === mine) current = null }
        }
    }
}

private class TiltTracker(
    context: Context,
    private val onLight: (Offset) -> Unit,
    private val onTilt: ((Offset) -> Unit)? = null,
) : SensorEventListener {
    private val sm = context.getSystemService(SensorManager::class.java)
    private val sensor: Sensor? = sm?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        ?: sm?.getDefaultSensor(Sensor.TYPE_GRAVITY)
        ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val rot = FloatArray(9)
    private var fx = 0f
    private var fy = 0f
    private var last = DefaultLight
    private var lastTilt = Offset.Zero
    private var running = false

    fun start() {
        if (running || sensor == null) return
        running = sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
    }

    fun stop() {
        if (!running) return
        sm?.unregisterListener(this)
        running = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        // "up" (world Z) expressed in device coordinates
        val ux: Float
        val uy: Float
        if (event.sensor.type == Sensor.TYPE_GAME_ROTATION_VECTOR) {
            SensorManager.getRotationMatrixFromVector(rot, event.values)
            ux = rot[6]; uy = rot[7]
        } else {
            val g = sqrt(event.values[0] * event.values[0] + event.values[1] * event.values[1] + event.values[2] * event.values[2])
            if (g < 0.1f) return
            ux = event.values[0] / g; uy = event.values[1] / g
        }
        // low-pass filter
        fx += (ux - fx) * 0.12f
        fy += (uy - fy) * 0.12f
        onTilt?.let { cb ->
            val t = Offset(fx.coerceIn(-1f, 1f), (fy - 0.7f).coerceIn(-1f, 1f))
            // ~0.3% of the travel: below what parallax can show, so skip the frame.
            if (abs(t.x - lastTilt.x) + abs(t.y - lastTilt.y) > 0.003f) { lastTilt = t; cb(t) }
            return
        }
        // Tilting the right edge down moves the light to the right; tilting the top towards
        // the user moves it down. Screen y grows downwards, device y grows upwards.
        val lx = DefaultLight.x - fx * 1.1f
        val ly = DefaultLight.y + (fy - 0.7f) * 0.9f
        val len = sqrt(lx * lx + ly * ly).coerceAtLeast(0.001f)
        val next = Offset(lx / len, ly / len)
        if (abs(next.x - last.x) + abs(next.y - last.y) > 0.03f) {
            last = next
            onLight(next)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
