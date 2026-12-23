package com.shivam.glasslauncher.ui.glass

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.Executors
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * True Tone for the whole phone: moves the panel's own white point, in every app, to follow the light in the room.
 * The panel setting is only open to apps built for old Android versions, so the small companion app in tools/tone
 * writes it for us; without that app this does nothing. The panel fades between white points by itself.
 *
 * The phone has no colour sensor, but its light sensor counts visible and infrared light apart. That tells a light
 * bulb (mostly infrared) and daylight from LED light. It can't tell a warm LED from a cool one: LEDs get a mild,
 * fixed warmth, and the strength setting is the knob for the rest.
 */
object TrueTone {
    /** The white point on the panel now, in kelvin; null while True Tone is off or the companion app is missing. */
    val kelvin = MutableStateFlow<Int?>(null)

    private const val RAW_LIGHT = 33171111 // xiaomi.sensor.ambientlight.raw: visible, infrared
    private const val MIN_GAP_MS = 500L
    private const val SNAP_MS = 1500L
    private val COMPANION = Uri.parse("content://com.shivam.glasstone")

    private val main = Handler(Looper.getMainLooper())
    private val writer = Executors.newSingleThreadExecutor()
    private val publishLater = Runnable { publish() }

    private var enabled = false
    private var strength = 1f
    private var lux = 0f
    private var warmth = LED
    private var registered = false
    private var registeredAt = 0L
    private var readAt = 0L
    private var screenOn = true
    private var sent = 0
    private var sentAt = 0L
    private var appContext: Context? = null
    private var receiver: BroadcastReceiver? = null

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type == Sensor.TYPE_LIGHT) {
                lux = event.values[0]
                return
            }
            val now = SystemClock.uptimeMillis()
            val level = appContext?.let { Settings.System.getInt(it.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 0) } ?: 0
            val target = warmthFor(lux, event.values[0], event.values[1], level)
            // Right at once when the screen comes on, slowly while someone is looking at it, as iOS does.
            val step = if (now - registeredAt < SNAP_MS) 1f else fadeStep((now - readAt) / 1000f, dark = target == DARK)
            readAt = now
            warmth += (target - warmth) * step
            publish()
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    fun configure(context: Context, on: Boolean, strength: Float) {
        appContext = context.applicationContext
        this.strength = strength.coerceIn(0f, 1f)
        val want = on && context.packageManager.resolveContentProvider(COMPANION.authority!!, 0) != null
        if (want != enabled) {
            enabled = want
            if (want) listenForScreen() else stopListeningForScreen()
            if (!want) send(NEUTRAL_LEVEL)
        }
        sync()
        publish()
    }

    private fun publish() {
        if (!enabled) return
        val target = kelvinFor(warmth, strength)
        kelvin.value = target
        val level = levelFor(target)
        if (level == sent) return
        main.removeCallbacks(publishLater)
        val wait = sentAt + MIN_GAP_MS - SystemClock.uptimeMillis()
        if (wait > 0) {
            main.postDelayed(publishLater, wait)
            return
        }
        send(level)
    }

    private fun send(level: Int) {
        val resolver = appContext?.contentResolver ?: return
        sent = level
        sentAt = SystemClock.uptimeMillis()
        if (!enabled) kelvin.value = null
        writer.execute {
            runCatching { resolver.call(COMPANION, "white", level.toString(), null) }
                .onFailure { Log.w("TrueTone", "white point not set", it) }
        }
    }

    private fun sync() {
        val sm = appContext?.getSystemService(SensorManager::class.java) ?: return
        val want = enabled && screenOn
        if (want && !registered) {
            // Once a second is plenty for something that follows the room.
            sm.getDefaultSensor(Sensor.TYPE_LIGHT)?.let { sm.registerListener(listener, it, 1_000_000) }
            sm.getDefaultSensor(RAW_LIGHT)?.let { sm.registerListener(listener, it, 1_000_000) }
            registered = true
            registeredAt = SystemClock.uptimeMillis()
        } else if (!want && registered) {
            sm.unregisterListener(listener)
            registered = false
        }
    }

    private fun listenForScreen() {
        val context = appContext ?: return
        screenOn = context.getSystemService(PowerManager::class.java)?.isInteractive != false
        receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                screenOn = i.action == Intent.ACTION_SCREEN_ON
                sync()
            }
        }
        context.registerReceiver(receiver, IntentFilter().apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF) })
    }

    private fun stopListeningForScreen() {
        receiver?.let { r -> appContext?.unregisterReceiver(r) }
        receiver = null
    }
}

// The colour maths, outside the object so tests can run it without Android.
private const val NEUTRAL_K = 6500
private const val MAX_SHIFT_K = 2000
private const val NEUTRAL_LEVEL = 2 // HyperOS's own neutral white
private const val MIN_K = 5000 // the lowest any phone goes, iPhone included, in DXOMARK's 2700 K test
private const val LED = 0.28f // 5940 K: what an iPhone 15 aimed for beside this phone under a cool white LED
private const val BRIGHT_SCREEN = 150 // of 255, about 350 nits
private const val DARK = 0.6f // Apple's patent US9530362: a warm white below about 8.5 lux

/**
 * How warm the room's light is: 0 daylight, 1 a light bulb. The bounds come from the sensor's datasheet and the
 * spectra of the three kinds of light, seen through an OLED panel, which lets infrared through more easily.
 */
// ponytail: bounds worked out, not measured; a lamp and an LED together can read as daylight. Tune them here.
internal fun warmthFor(lux: Float, visible: Float, infrared: Float, screenLevel: Int = 0): Float {
    // Too dark to tell: the raw counts are then mostly the phone's own screen. Not with a bright screen, though:
    // HyperOS takes the screen's own light off the reading, and too much of it from about 390 nits (level 165) up.
    if ((lux < 8.5f && screenLevel < BRIGHT_SCREEN) || visible <= 0f) return DARK
    if (lux > 1500f) return 0f
    val share = infrared / visible
    return when {
        share < 0.25f -> LED
        share < 0.5f -> LED * (0.5f - share) / 0.25f
        share < 1.4f -> 0f
        else -> (share - 1.4f).coerceAtMost(1f)
    }
}

/**
 * The part of the way to a new white to go in [seconds]. An iPhone 15 logs fades of 15 to 20 seconds in a lit room and
 * 60 in a dark one; this is 95% there by then.
 */
internal fun fadeStep(seconds: Float, dark: Boolean): Float = 1f - exp(-seconds.coerceAtLeast(0f) * 3f / if (dark) 60f else 15f)

internal fun kelvinFor(warmth: Float, strength: Float): Int = (NEUTRAL_K - warmth * strength * MAX_SHIFT_K).roundToInt().coerceAtLeast(MIN_K)

/** White at [kelvin] on the CIE daylight curve, as the 0xFFRRGGBB Display P3 colour the panel wants. */
internal fun levelFor(kelvin: Int): Int {
    if (kelvin >= NEUTRAL_K - 20) return NEUTRAL_LEVEL
    val t = kelvin.toDouble()
    val x = -4.6070e9 / t.pow(3) + 2.9678e6 / t.pow(2) + 0.09911e3 / t + 0.244063
    val y = -3 * x * x + 2.870 * x - 0.275
    val bigX = x / y
    val bigZ = (1 - x - y) / y
    val rgb = doubleArrayOf(
        2.4934969 * bigX - 0.9313836 - 0.4027108 * bigZ,
        -0.8294890 * bigX + 1.7626641 + 0.0236247 * bigZ,
        0.0358458 * bigX - 0.0761724 + 0.9568845 * bigZ,
    )
    val top = rgb.max()
    return rgb.fold(0xFF) { acc, v -> (acc shl 8) or ((1.055 * (v / top).pow(1 / 2.4) - 0.055) * 255).roundToInt() }
}
