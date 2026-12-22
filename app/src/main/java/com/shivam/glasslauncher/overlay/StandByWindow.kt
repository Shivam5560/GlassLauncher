package com.shivam.glasslauncher.overlay

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.view.OrientationEventListener
import android.view.WindowManager
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Quarter turns the picture needs on a phone held at [degrees]: the lock screen stays upright even on a phone lying on
 * its side. In between, and flat on the table (-1), it keeps [now].
 */
internal fun quarterTurn(degrees: Int, now: Int): Int = when (degrees) {
    in 60..120 -> -90
    in 240..300 -> 90
    in 0..30, in 330..359 -> 0
    else -> now
}

/**
 * iOS's StandBy, over a locked phone that charges on its side. Glass shows it itself: it would be a screen saver,
 * but HyperOS has those switched off in the system (`mDreamsSupportedConfig=false`), whatever its settings page says.
 */
internal class StandByWindow(private val service: Context, private val windowType: Int) {
    private var window: ComposeOverlayWindow? = null
    private var armed = false
    private var preview = false
    /** Tapped away: it stays away until the phone is picked up, unplugged or wakes again. */
    private var left = false
    private val turn = mutableIntStateOf(0)
    private val dark = mutableStateOf(false)
    private val main = Handler(Looper.getMainLooper())
    private val sensors = service.getSystemService(SensorManager::class.java)

    /** Half a second on its side, not just passing through. */
    private val settle = Runnable {
        if (turn.intValue == 0) { left = false; if (!preview) close() } else if (armed && !left) open()
    }

    private val orientation = object : OrientationEventListener(service) {
        override fun onOrientationChanged(degrees: Int) {
            val t = quarterTurn(degrees, turn.intValue)
            if (t == turn.intValue) return
            turn.intValue = t
            main.removeCallbacks(settle)
            main.postDelayed(settle, 500)
        }
    }

    private val light = object : SensorEventListener {
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        override fun onSensorChanged(e: SensorEvent) {
            // Two limits, so a flickering lamp doesn't switch it back and forth.
            val now = e.values[0] < if (dark.value) 8f else 2f
            if (now == dark.value) return
            dark.value = now
            window?.apply { params.screenBrightness = if (now) 0.02f else -1f; update() }
        }
    }

    /** [on] while the phone is locked, lit and charging, and StandBy is switched on. */
    fun arm(on: Boolean) {
        if (on == armed) return
        armed = on
        left = false
        if (on) watch() else if (!preview) close()
    }

    fun preview() {
        preview = true
        watch()
        open()
    }

    fun close() {
        preview = false
        if (!armed) {
            orientation.disable()
            main.removeCallbacks(settle)
            turn.intValue = 0
        }
        val w = window ?: return
        window = null
        sensors?.unregisterListener(light)
        showing.value = false
        w.root.animate().alpha(0f).setDuration(250).withEndAction { w.destroy() }
    }

    private fun watch() { if (orientation.canDetectOrientation()) orientation.enable() }

    private fun open() {
        if (window != null) return
        dark.value = false
        val w = ComposeOverlayWindow(
            service,
            ComposeOverlayWindow.params(
                windowType, WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                "GlassStandBy",
            ),
        ) { OverlayTheme(trueTone = false) { StandBy(turn.intValue, dark.value) { left = true; close() } } }
        w.fade(false, now = true)
        if (!w.show()) return
        window = w
        showing.value = true
        sensors?.getDefaultSensor(Sensor.TYPE_LIGHT)?.let { sensors.registerListener(light, it, SensorManager.SENSOR_DELAY_NORMAL) }
        w.fade(true, ms = 400)
    }

    companion object {
        /** Glass's other windows step aside for it. */
        val showing = MutableStateFlow(false)
    }
}
