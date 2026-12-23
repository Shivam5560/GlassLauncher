package com.shivam.glasslauncher.ui.home

import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.unit.dp
import kotlin.math.hypot

/** After an unlock everything on Home glides in from the edge it is nearest to and settles, as on iOS. */
internal object HomeArrival {
    /** 0: just unlocked, 1: everything is in its place. Read it while drawing only. */
    var progress by mutableFloatStateOf(1f)
        private set
    private var unlockedAt = 0L

    /** Home left the screen: if that was because the phone locks, it comes back empty. */
    fun left(context: Context) {
        val locked = context.getSystemService(PowerManager::class.java)?.isInteractive == false ||
            context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        progress = if (locked) 0f else 1f
        unlockedAt = 0
    }

    /** The phone was unlocked, maybe into another app: coming Home from there later is no arrival. */
    fun unlocked() { unlockedAt = SystemClock.elapsedRealtime() }

    suspend fun back(still: Boolean) {
        if (progress >= 1f) return
        if (still || (unlockedAt > 0 && SystemClock.elapsedRealtime() - unlockedAt > 1_500)) { progress = 1f; return }
        try {
            Animatable(0f).animateTo(1f, tween(ArrivalMs, easing = LinearEasing)) { progress = value }
        } finally { progress = 1f }
    }
}

private const val ArrivalMs = 480

/** How far something has come at [t], both 0..1. What is further from the middle (0..1) sets off a little later. */
internal fun arrived(t: Float, distance: Float): Float {
    val wait = 0.25f * distance.coerceIn(0f, 1f)
    val left = 1f - ((t - wait) / (1f - wait)).coerceIn(0f, 1f)
    return 1f - left * left * left
}

/** Call it last in the layer of something that stands at [x], [y]: 0 is the middle of the screen, -1 and 1 are its edges. */
internal fun GraphicsLayerScope.arrive(x: Float, y: Float) {
    val t = HomeArrival.progress
    if (t >= 1f) return
    val here = arrived(t, hypot(x, y) / 1.4f)
    val away = 1f - here
    translationX += x * away * 130.dp.toPx()
    translationY += y * away * 200.dp.toPx()
    scaleX *= 1f + 0.22f * away
    scaleY *= 1f + 0.22f * away
    alpha *= (here * 2f).coerceAtMost(1f)
    compositingStrategy = CompositingStrategy.ModulateAlpha
}
