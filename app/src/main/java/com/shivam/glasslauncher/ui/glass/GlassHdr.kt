package com.shivam.glasslauncher.ui.glass

import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.View
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import java.util.function.Consumer
import kotlin.math.pow

/**
 * Lets some things be brighter than white, as on an iPhone: the lock screen's clock, the light under a finger and photos
 * that carry HDR data. iOS's Home is ordinary white at rest, so it is here: an HDR window costs battery, and
 * screenshots of it come out grey.
 */
internal object GlassHdr {
    /** Twice white: Android's advice for a scene that is mostly ordinary content. */
    private const val PEAK = 2f
    private const val HOLD_MS = 4000L

    /** iOS's lock-screen clock, measured in an HDR recording of an iPhone 15: 127 nits where white is 100. */
    const val CLOCK = 1.27f

    /**
     * The largest colour value the HDR window can show right now, white being 1. It grows slowly: the Redmi Turbo 5
     * needs 6 s to make room for twice white.
     */
    var peak by mutableFloatStateOf(1f)
        private set

    private val main = Handler(Looper.getMainLooper())
    private var root: View? = null
    private var display: Display? = null
    private class Kept(val window: View, val times: Float)
    private val kept = mutableListOf<Kept>()
    private val ratio = Consumer<Display> { if (Build.VERSION.SDK_INT >= 34) peak = hdrValue(it.hdrSdrRatio.coerceIn(1f, PEAK)) }
    private val settle = Runnable { if (Build.VERSION.SDK_INT >= 35) kept.lastOrNull().let { show(it?.window, it?.times ?: PEAK) } }

    fun touched(view: View) {
        if (!GlassRuntimeTheme.hdr || Build.VERSION.SDK_INT < 35) return
        show(view.rootView, PEAK)
        settleLater()
    }

    /** Call where [photo] is drawn. */
    @Composable
    fun Photo(photo: Bitmap?) = Keep(Build.VERSION.SDK_INT >= 34 && photo?.hasGainmap() == true, PEAK)

    /** While [on], this window can show things up to [times] as bright as white. */
    @Composable
    fun Keep(on: Boolean, times: Float) {
        if (Build.VERSION.SDK_INT < 35 || !GlassRuntimeTheme.hdr || !on) return
        val view = LocalView.current
        DisposableEffect(view, times) {
            val own = Kept(view.rootView, times)
            kept += own
            show(own.window, times)
            onDispose { kept -= own; settleLater() }
        }
    }

    private fun settleLater() {
        main.removeCallbacks(settle)
        main.postDelayed(settle, HOLD_MS)
    }

    /** Makes [window] the HDR one instead of the one before. */
    @RequiresApi(35)
    private fun show(window: View?, times: Float) {
        if (root === window) return
        root?.let { mode(it, null) }
        display?.unregisterHdrSdrRatioChangedListener(ratio)
        root = null
        display = null
        peak = 1f
        val d = window?.display?.takeIf { it.isHdrSdrRatioAvailable } ?: return
        if (!mode(window, times)) return
        root = window
        display = d
        d.registerHdrSdrRatioChangedListener(window.context.mainExecutor, ratio)
    }

    @RequiresApi(35)
    private fun mode(window: View, times: Float?): Boolean = runCatching {
        val params = window.layoutParams as WindowManager.LayoutParams
        params.colorMode = if (times != null) ActivityInfo.COLOR_MODE_HDR else ActivityInfo.COLOR_MODE_DEFAULT
        params.desiredHdrHeadroom = times ?: 0f
        window.context.getSystemService(WindowManager::class.java).updateViewLayout(window, params)
    }.isSuccess
}

/** The colour value of light [times] as bright as white: values follow the sRGB curve, brightness doesn't. */
internal fun hdrValue(times: Float): Float = 1.055f * times.pow(1 / 2.4f) - 0.055f
