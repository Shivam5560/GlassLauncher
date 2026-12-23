package com.shivam.glasslauncher.ui.glass

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/**
 * [image] blurred once on a background thread and drawn as a plain texture, instead of a full-screen
 * `Modifier.blur` that the GPU re-runs on every frame the layer is dirty (drawer/Spotlight opening).
 * Null until ready. Blurs a copy at 1/[SCALE] size, which is smooth when stretched back up.
 */
@Composable
fun rememberBlurredCopy(
    image: ImageBitmap?,
    radiusDp: Float,
    /** Size of [image] relative to the screen, e.g. 0.25 for a quarter-size capture. */
    imageScale: Float = 1f,
    /** Graded like iOS as well as blurred: see [SoftWallpaper]. */
    soft: Boolean = false,
): ImageBitmap? {
    val density = LocalDensity.current.density
    // produceState keeps its last value when keys change. A fresh holder prevents a previous
    // wallpaper / frozen home from flashing through the new overlay while its blur is prepared.
    val blurred = remember(image, radiusDp, density, soft) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(image, radiusDp, density, soft) {
        blurred.value = image?.let {
            if (radiusDp <= 0f) it else withContext(Dispatchers.Default) {
                // A smaller input is shrunk less, so the result has the same size and softness.
                val shrink = (SCALE * imageScale).toInt().coerceAtLeast(1)
                blurSmall(it.asAndroidBitmap(), radiusDp * density * imageScale, shrink, soft).asImageBitmap()
            }
        }
    }
    return blurred.value
}

private const val SCALE = 8

/**
 * What iOS 27 does to the wallpaper it blurs behind Home, measured on two lossless screenshots of an iPhone 15: a
 * good deal darker, much richer colour, blacks lifted. That is what makes its icons stand out: their own colours are the
 * same here. (The iPhone Mirroring picture on a Mac is brighter and paler than the phone; do not measure from it.)
 */
internal object SoftWallpaper {
    private const val GAIN = 0.611f
    private const val COLOUR = 1.575f
    private const val LIFT = 22.5f

    fun argb(c: Int): Int {
        val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
        val l = 0.2126f * r + 0.7152f * g + 0.0722f * b
        fun f(v: Int) = (GAIN * (l + COLOUR * (v - l)) + LIFT + 0.5f).toInt().coerceIn(0, 255)
        return (c and 0xFF000000.toInt()) or (f(r) shl 16) or (f(g) shl 8) or f(b)
    }

    /** Luminance (0..1) of a wallpaper part once graded. */
    fun luminance(l: Float): Float = GAIN * l + LIFT / 255f
}

private suspend fun blurSmall(src: Bitmap, radiusPx: Float, shrink: Int, soft: Boolean): Bitmap {
    val context = currentCoroutineContext()
    context.ensureActive()
    val w = (src.width / shrink).coerceAtLeast(2)
    val h = (src.height / shrink).coerceAtLeast(2)
    // Convert hardware inputs explicitly: createScaledBitmap(HARDWARE) itself performs a
    // full software readback and then copies its result back to hardware. Avoid that extra
    // roundtrip, and release our owned temporaries as soon as the pixels have been extracted.
    val readable = if (src.config == Bitmap.Config.ARGB_8888) src
        else checkNotNull(src.copy(Bitmap.Config.ARGB_8888, false))
    val px = try {
        context.ensureActive()
        val small = Bitmap.createScaledBitmap(readable, w, h, true)
        try {
            context.ensureActive()
            IntArray(w * h).also { small.getPixels(it, 0, w, 0, 0, w, h) }
        } finally {
            if (small !== readable && small !== src) small.recycle()
        }
    } finally {
        // The original image belongs to the recorded backdrop and must never be recycled here.
        if (readable !== src) readable.recycle()
    }
    blurPixels(px, w, h, (radiusPx / shrink).toInt().coerceAtLeast(1), context)
    if (soft) for (i in px.indices) px[i] = SoftWallpaper.argb(px[i])
    context.ensureActive()
    return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
}

/** Three box blurs each way, close to a Gaussian whose sigma is [r]. */
internal fun blurPixels(px: IntArray, w: Int, h: Int, r: Int, context: CoroutineContext) {
    // All six passes can share one line buffer; no per-pass allocations.
    val line = IntArray(maxOf(w, h))
    repeat(3) {
        boxPass(px, w, h, r, horizontal = true, line, context)
        boxPass(px, w, h, r, horizontal = false, line, context)
    }
}

/** One sliding-window box blur pass along rows or columns, edges clamped. */
private fun boxPass(
    px: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean,
    line: IntArray, context: CoroutineContext,
) {
    val len = if (horizontal) w else h
    val lines = if (horizontal) h else w
    val step = if (horizontal) 1 else w
    val win = 2 * r + 1
    for (l in 0 until lines) {
        if (l % 32 == 0) context.ensureActive()
        val base = if (horizontal) l * w else l
        for (i in 0 until len) line[i] = px[base + i * step]
        var a = 0; var rr = 0; var g = 0; var b = 0
        for (k in -r..r) {
            val c = line[k.coerceIn(0, len - 1)]
            a += c ushr 24; rr += (c shr 16) and 255; g += (c shr 8) and 255; b += c and 255
        }
        for (i in 0 until len) {
            // Rounded: cut off, six passes made the picture darker and its dark colours drift.
            px[base + i * step] = (((a + r) / win) shl 24) or (((rr + r) / win) shl 16) or (((g + r) / win) shl 8) or ((b + r) / win)
            val out = line[(i - r).coerceIn(0, len - 1)]
            val inn = line[(i + r + 1).coerceIn(0, len - 1)]
            a += (inn ushr 24) - (out ushr 24)
            rr += ((inn shr 16) and 255) - ((out shr 16) and 255)
            g += ((inn shr 8) and 255) - ((out shr 8) and 255)
            b += (inn and 255) - (out and 255)
        }
    }
}
