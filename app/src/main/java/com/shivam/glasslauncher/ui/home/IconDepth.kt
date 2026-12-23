package com.shivam.glasslauncher.ui.home

import android.graphics.BitmapShader
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Shader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.shivam.glasslauncher.data.AppEntry
import com.shivam.glasslauncher.icons.IconRenderer
import com.shivam.glasslauncher.ui.glass.rememberDeviceTilt
import kotlin.math.hypot
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/**
 * Icons that are not flat: as the phone is tilted light runs across them, and an app's own icon, which has two layers,
 * lets the front one slide over the back one. Held still, they come back to how they always look.
 */
internal object IconDepth {
    /** -1..1 on both axes, 0 at rest. Read it while drawing only. */
    var tilt by mutableStateOf(Offset.Zero)
        private set

    /** Follows the phone while Home is in front, but not while [busy]: the frames are needed for something else then. */
    @Composable
    fun Follow(enabled: Boolean, busy: () -> Boolean) {
        val raw = rememberDeviceTilt(enabled)
        val isBusy by rememberUpdatedState(busy)
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(enabled, lifecycle) {
            tilt = Offset.Zero
            if (enabled) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                tilt = Offset.Zero
                // The sensor's filter starts at zero and needs this long to be where the phone really is.
                delay(1_500)
                val at = Animatable(Offset.Zero, Offset.VectorConverter)
                var middle = raw.value
                var last = middle
                var back: Job? = null
                // A hand is never still; less than about a degree and a half is not a tilt.
                snapshotFlow { raw.value }.filter { (it - last).getDistance() > 0.025f }.collect { now ->
                    last = now
                    // Launched, not awaited: the next value takes over the speed of this one.
                    if (!isBusy()) launch { at.animateTo(leaning(now - middle), spring(dampingRatio = 1f, stiffness = 110f)) { tilt = value } }
                    back?.cancel()
                    back = launch {
                        delay(1_400)
                        middle = now
                        at.animateTo(Offset.Zero, spring(dampingRatio = 1f, stiffness = 16f)) { tilt = value }
                    }
                }
            }
        }
    }
}

/** From the sensor's sine of an angle to -1..1: a third of it is as far as icons go. */
internal fun leaning(by: Offset) = Offset((by.x / 0.33f).coerceIn(-1f, 1f), (by.y / 0.33f).coerceIn(-1f, 1f))

/** How far a layer moves at most, as a part of the icon's size; the layers have [IconRenderer.LAYER_ROOM] for it. */
internal const val BackShift = -0.022f
internal const val FrontShift = 0.05f

/** [flat] as always, and the light and the layers of [entry]'s icon once the phone is tilted. */
@Composable
internal fun DeepIcon(entry: AppEntry, flat: ImageBitmap, px: Int, name: String?, modifier: Modifier) {
    val renderer = LocalIconRenderer.current
    val generation = LocalIconGeneration.current
    val layers by produceState<IconRenderer.Layers?>(null, entry.key, px, generation) { value = renderer.layers(entry, px) }
    val pen = remember(flat, layers) { DepthPen(renderer, flat, layers, px) }
    Canvas(modifier.semantics { if (name != null) contentDescription = name; role = Role.Image }) {
        val tilt = IconDepth.tilt
        drawIntoCanvas { pen.draw(it.nativeCanvas, tilt) }
    }
}

private class DepthPen(renderer: IconRenderer, flat: ImageBitmap, layers: IconRenderer.Layers?, private val px: Int) {
    private val picture = flat.asAndroidBitmap()
    private val plain = Paint(Paint.FILTER_BITMAP_FLAG)
    private val room = (px * (IconRenderer.LAYER_ROOM - 1f) / 2f).toInt()
    private val move = Matrix()
    private val outline = layers?.let { renderer.outline(px) }
    private val rim = layers?.let { renderer.glassFinish(px) }
    private val back = layers?.let { l -> Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { shader = l.back?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) } ?: renderer.darkTile(px.toFloat()) } }
    private val front = layers?.let { l -> Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { shader = BitmapShader(l.front, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) } }
    private val mask by lazy { BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG)

    fun draw(canvas: android.graphics.Canvas, tilt: Offset) {
        val amount = hypot(tilt.x, tilt.y).coerceAtMost(1f)
        if (amount < 0.01f) { canvas.drawBitmap(picture, 0f, 0f, plain); return }
        if (outline != null && back != null && front != null) {
            for ((paint, by) in arrayOf(back to BackShift, front to FrontShift)) {
                (paint.shader as? BitmapShader)?.setLocalMatrix(move.apply { setTranslate(tilt.x * by * px - room, tilt.y * by * px - room) })
                canvas.drawPath(outline, paint)
            }
            rim?.let { (path, paint) -> canvas.drawPath(path, paint) }
        } else canvas.drawBitmap(picture, 0f, 0f, plain)
        // A soft band from edge to edge along the diagonal, only where the icon is.
        val s = px.toFloat()
        val at = 0.5f + 0.75f * (tilt.x + tilt.y).coerceIn(-1f, 1f)
        val x = s * at
        val w = s * 0.42f
        val white = ((0.30f * (amount * 2f).coerceAtMost(1f)) * 255).toInt() shl 24 or 0xFFFFFF
        val band = LinearGradient(x - w, x - w, x + w, x + w, intArrayOf(0x00FFFFFF, white, 0x00FFFFFF), null, Shader.TileMode.CLAMP)
        shine.shader = ComposeShader(mask, band, PorterDuff.Mode.SRC_IN)
        canvas.drawRect(0f, 0f, s, s, shine)
    }
}
