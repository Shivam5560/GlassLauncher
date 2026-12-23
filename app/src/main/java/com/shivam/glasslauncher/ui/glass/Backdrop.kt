package com.shivam.glasslauncher.ui.glass

import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.ComposeShader
import android.graphics.Matrix
import android.graphics.Shader
import android.os.Build
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

/**
 * What a [GlassSurface] refracts: an ordered stack of recorded [GraphicsLayer]s in window
 * coordinates (typically the wallpaper copy and the home screen content), plus a luminance
 * sampler for the adaptive tint. Everything here is drawn by this app - nothing is captured
 * from the screen.
 *
 * A surface must never use a backdrop that records the surface itself (that would recurse), so
 * screens provide nested backdrops: e.g. the dock refracts "wallpaper + pages", while folders and
 * Spotlight refract "wallpaper + pages + dock".
 */
@Stable
class Backdrop(
    private val layers: List<GraphicsLayer>,
    private val wallpaper: WallpaperSource.Snapshot,
    /** Layers are already blurred stills (as Smart Launcher 6 does): panels skip their own live blur. */
    val preBlurred: Boolean = false,
    /** One brightness for every panel instead of the one behind each: cards of a moving list must not change colour. */
    private val even: Float? = null,
    /** The same picture as [layers], for glass that paints it itself. */
    val still: Still? = null,
    /** [still] was made with [SoftWallpaper], so its brightness is not quite the wallpaper's. */
    private val soft: Boolean = false,
    /** Window position of the node the layers were recorded in (full-screen roots: zero). */
    private val origin: () -> Offset = { Offset.Zero },
) {
    /** Draws the backdrop so that it lines up with a panel located at [panelInWindow]. */
    fun DrawScope.drawBackdrop(panelInWindow: Offset) {
        val o = origin()
        translate(o.x - panelInWindow.x, o.y - panelInWindow.y) {
            for (l in layers) drawLayer(l)
        }
    }

    fun luminance(rect: Rect): Float = even ?: wallpaper.luminance(rect.left, rect.top, rect.right, rect.bottom).let { if (soft) SoftWallpaper.luminance(it) else it }

    /** A backdrop that additionally includes [layer] on top. */
    fun plus(layer: GraphicsLayer) = Backdrop(layers + layer, wallpaper, preBlurred, even, null, soft, origin)

    companion object {
        fun empty(wallpaper: WallpaperSource.Snapshot) = Backdrop(emptyList(), wallpaper)
    }
}

/**
 * A still picture that glass looks through: the lens samples it wherever the panel is. Drawn as a recorded layer,
 * every panel first needed an offscreen picture of its own, made anew in each frame of a swipe.
 * [over] lies on [image]; [dim] is black over both. [place] maps [image] to the window, else it fills it.
 */
@Stable
class Still(private val image: ImageBitmap, private val over: ImageBitmap? = null, val dim: () -> Float = { 0f }, private val place: ((Matrix, View) -> Unit)? = null) {
    private val matrix = Matrix()
    private val under by lazy { shaderOf(image) }
    private val top by lazy { over?.let(::shaderOf) }
    private val both by lazy { top?.let { ComposeShader(under, it, BlendMode.SRC_OVER) } }

    private fun shaderOf(b: ImageBitmap) = BitmapShader(b.asAndroidBitmap(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) filterMode = BitmapShader.FILTER_MODE_LINEAR
    }

    /** The picture as seen from a panel at [panel] in the window of [view], shown at [scale] of its size. */
    fun shader(view: View, panel: Offset, scale: Float): Shader {
        fun put(s: BitmapShader, b: ImageBitmap, at: ((Matrix, View) -> Unit)?) {
            if (at != null) at(matrix, view) else matrix.setScale(view.width.toFloat() / b.width, view.height.toFloat() / b.height)
            matrix.postTranslate(-panel.x, -panel.y)
            matrix.postScale(1f / scale, 1f / scale)
            s.setLocalMatrix(matrix)
        }
        put(under, image, place)
        top?.let { put(it, over!!, null) }
        return both ?: under
    }
}

/**
 * Records this node's drawing into [layer] so glass surfaces can refract it. With
 * [drawToScreen] false the content is only recorded (used for the wallpaper copy, which the system
 * already draws behind the transparent window).
 */
fun Modifier.recordBackdrop(layer: GraphicsLayer, drawToScreen: Boolean = true): Modifier = drawWithContent {
    layer.record { this@drawWithContent.drawContent() }
    if (drawToScreen) drawLayer(layer)
}

/**
 * Full-screen wallpaper copy recorded into [layer] for use in a [Backdrop]. Normally invisible (the
 * system draws the wallpaper behind the window). With [parallax] non-null, the copy is drawn on
 * screen, slightly enlarged and shifted by the tilt, covering the system wallpaper; glass refracts
 * the same shifted copy, so refraction stays aligned.
 */
@Composable
fun WallpaperBackdropLayer(
    snapshot: WallpaperSource.Snapshot,
    layer: GraphicsLayer,
    enabled: Boolean,
    parallax: (() -> Offset)? = null,
    /** Black dim alpha baked into the recorded copy, so glass refracts the dimmed picture, not a brighter one. */
    dim: (() -> Float)? = null,
    /** Records this (e.g. a pre-blurred copy of the wallpaper) instead, never drawn on screen. */
    still: androidx.compose.ui.graphics.ImageBitmap? = null,
) {
    val image = still ?: snapshot.image
    Canvas(Modifier.fillMaxSize().recordBackdrop(layer, drawToScreen = parallax != null && still == null)) {
        if (enabled && image != null) {
            if (parallax == null) {
                drawImage(
                    image = image,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(image.width, image.height),
                    dstOffset = IntOffset.Zero,
                    dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                )
            } else {
                val r = parallaxRect(size.width, size.height, parallax())
                drawImage(
                    image = image,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(image.width, image.height),
                    dstOffset = IntOffset(r.left.toInt(), r.top.toInt()),
                    dstSize = IntSize(r.width.toInt(), r.height.toInt()),
                )
            }
            val a = dim?.invoke() ?: 0f
            if (a > 0.001f) drawRect(Color.Black.copy(alpha = a))
        }
    }
}

/** Extra wallpaper on each side for parallax travel, as a fraction of the screen width. */
private const val PARALLAX_OVERSCAN = 0.05f

/** Where the wallpaper lies on a window of [w] x [h] at tilt [t]. */
private fun parallaxRect(w: Float, h: Float, t: Offset): Rect {
    val over = w * PARALLAX_OVERSCAN
    return Rect(Offset(-over - t.x * over, -over - t.y * over), Size(w + over * 2, h + over * 2))
}

/** [WallpaperBackdropLayer]'s copy [image] as a [Still]. */
fun wallpaperStill(image: ImageBitmap, dim: () -> Float, parallax: (() -> Offset)?) = Still(image, dim = dim, place = parallax?.let { tilt ->
    { m, view ->
        val r = parallaxRect(view.width.toFloat(), view.height.toFloat(), tilt())
        m.setScale(r.width / image.width, r.height / image.height)
        m.postTranslate(r.left, r.top)
    }
})

/**
 * Invisible full-screen layer that replays a still [image] (a snapshot of another layer). Overlays
 * refract this instead of the live home layer: replaying the home re-runs every home glass panel's
 * blur and lens for every overlay panel, every frame (measured on a Redmi Turbo 5: drawer frames
 * 28 ms → 13 ms).
 */
@Composable
fun SnapshotBackdropLayer(image: androidx.compose.ui.graphics.ImageBitmap?, layer: GraphicsLayer) {
    Canvas(Modifier.fillMaxSize().recordBackdrop(layer, drawToScreen = false)) {
        if (image != null) drawImage(image, dstSize = IntSize(size.width.toInt(), size.height.toInt()))
    }
}

/**
 * A small blurred [image] stretched over this node. Dithered: stretched this far, one step of an 8-bit colour is a
 * band many pixels wide, which an OLED shows clearly in skies.
 */
@Composable
fun SoftImage(image: ImageBitmap, modifier: Modifier) {
    val paint = androidx.compose.runtime.remember(image) {
        android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.DITHER_FLAG).apply {
            shader = BitmapShader(image.asAndroidBitmap(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
    }
    Canvas(modifier) {
        // Fills it like ContentScale.Crop.
        val s = maxOf(size.width / image.width, size.height / image.height)
        paint.shader.setLocalMatrix(Matrix().apply {
            setScale(s, s)
            postTranslate((size.width - image.width * s) / 2f, (size.height - image.height * s) / 2f)
        })
        drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint) }
    }
}

/**
 * The window's share of [img] (any resolution): its px per screen px, and where the window begins in it. The image is
 * center-cropped to cover the *current* screen: over a landscape app the portrait wallpaper used to fill only a
 * portrait-width strip, leaving the video showing through.
 */
private fun share(img: ImageBitmap, view: View): Pair<Float, Offset> {
    val loc = IntArray(2).also(view::getLocationOnScreen)
    val screen = view.context.getSystemService(android.view.WindowManager::class.java).maximumWindowMetrics.bounds
    val s = minOf(img.width.toFloat() / screen.width(), img.height.toFloat() / screen.height())
    return s to Offset((img.width - screen.width() * s) / 2f + loc[0] * s, (img.height - screen.height() * s) / 2f + loc[1] * s)
}

/**
 * Records the wallpaper under an overlay window. Lock cards keep the system background visible;
 * full-screen panels ([drawToScreen]) also draw it sharp on screen. Glass refracts a copy blurred
 * once off the main thread: each card live-blurring the wallpaper cost ~7 ms of render thread per
 * frame while Notification Centre moved (Turbo 5 trace).
 */
@Composable
fun OverlayWallpaperBackdrop(
    snapshot: WallpaperSource.Snapshot,
    drawToScreen: Boolean = false,
    dimAlpha: () -> Float = { 0f },
    /** The least [dimAlpha] cards are shown at, if they are all to get the same glass: that of the picture's brightest part. */
    evenDim: Float? = null,
    content: @Composable () -> Unit,
) {
    val image = snapshot.image
    if (image == null) { content(); return }
    val layer = androidx.compose.ui.graphics.rememberGraphicsLayer()
    val view = androidx.compose.ui.platform.LocalView.current
    val blurred = rememberBlurredCopy(image, LocalGlassStyle.current.blurRadius)
    val dim by androidx.compose.runtime.rememberUpdatedState(dimAlpha)
    val backdrop = androidx.compose.runtime.remember(snapshot, blurred, evenDim) {
        val even = evenDim?.let { snapshot.brightestQuarter() * (1f - it) }
        val still = blurred?.let { img ->
            Still(img, dim = { dim().coerceIn(0f, 1f) }) { m, v ->
                val (s, from) = share(img, v)
                m.setTranslate(-from.x, -from.y)
                m.postScale(1f / s, 1f / s)
            }
        }
        Backdrop(listOf(layer), snapshot, preBlurred = blurred != null, even = even, still = still)
    }
    fun DrawScope.wallpaper(img: ImageBitmap) {
        val (s, from) = share(img, view)
        drawImage(
            image = img,
            srcOffset = IntOffset(from.x.toInt(), from.y.toInt()),
            srcSize = IntSize((size.width * s).toInt().coerceAtLeast(1), (size.height * s).toInt().coerceAtLeast(1)),
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(size.width.toInt(), size.height.toInt()),
        )
        val a = dimAlpha()
        if (a > 0f) drawRect(Color.Black.copy(alpha = a.coerceIn(0f, 1f)))
    }
    // The snapshot is a third of the screen's size: right for blurs, but 11% of the pixels when shown sharp.
    val source = com.shivam.glasslauncher.GlassApp.from(androidx.compose.ui.platform.LocalContext.current).wallpaper
    val sharp by androidx.compose.runtime.produceState<ImageBitmap?>(null, snapshot) { value = if (drawToScreen) source.sharp() else null }
    androidx.compose.foundation.layout.Box {
        if (drawToScreen) Canvas(Modifier.matchParentSize()) { wallpaper(sharp ?: image) }
        Canvas(Modifier.matchParentSize().recordBackdrop(layer, drawToScreen = false)) { wallpaper(blurred ?: image) }
        androidx.compose.runtime.CompositionLocalProvider(LocalBackdrop provides backdrop, content = content)
    }
}
