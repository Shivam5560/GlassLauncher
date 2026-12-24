package com.shivam.glasslauncher.widgets

import android.appwidget.AppWidgetHostView
import android.content.Context
import android.graphics.BlendMode
import android.graphics.LinearGradient
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import java.util.IdentityHashMap
import kotlin.math.roundToInt

/** Per-instance opt-in: a provider's own card and dark text give way to Glass; its photo melts into it. */
object ProviderGlass {
    fun enabled(inst: WidgetInstance) = inst[WidgetKeys.PROVIDER_GLASS] == "1"
    fun backgroundOpacity(inst: WidgetInstance): Float =
        inst[WidgetKeys.PROVIDER_BACKGROUND]?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.25f

    /** Of the pictures a Claude-made widget is drawn from, the lowest is its card; the rest is its content. */
    internal fun isClaudeCard(piece: String?, parent: String?, index: Int) = index == 0 && piece == "made_widget_box" && parent == "made_widget_picture"

    /** Dark text on dark glass, or light on light. */
    internal fun clashes(text: Int, onGlass: Int): Boolean = (Color(text).luminance() > 0.35f) != (Color(onGlass).luminance() > 0.35f)

    /**
     * Where a backdrop photo fades out, as fractions of its height: solid until the first, gone at the
     * second. The caption is the first text in the lower part; a header over the photo keeps its shadow.
     */
    internal fun photoFade(textTops: List<Float>): Pair<Float, Float> {
        val caption = textTops.filter { it > 0.35f }.minOrNull() ?: 1f
        return (caption - 0.26f).coerceAtLeast(0f) to (caption + 0.08f).coerceAtMost(1f)
    }
}

/**
 * Only full-size layers are blended: card backgrounds and scrims thin out, and a photo behind text
 * (LinkedIn's) stays at full strength but dissolves into the glass where the caption starts.
 * Smaller images, buttons and charts are left alone, and every original is restored before the
 * provider's next update is applied.
 */
class GlassAppWidgetHostView(context: Context) : AppWidgetHostView(context) {
    private data class Paint(val original: Drawable, val blended: Drawable)
    private val paints = IdentityHashMap<View, Paint>()
    private val backdrops = IdentityHashMap<ImageView, Int>()
    private val photos = IdentityHashMap<ImageView, Int>()
    private val texts = IdentityHashMap<TextView, android.content.res.ColorStateList>()
    private class Shadow(val radius: Float, val dx: Float, val dy: Float, val color: Int)
    private val shadows = IdentityHashMap<TextView, Shadow>()
    private var contentColor = android.graphics.Color.WHITE
    private var blend = false
    private var backgroundOpacity = 0.25f
    private val refreshPaint = Runnable { applyBackgrounds(); reportTexts(); reportName() }

    /** Receives the widget's visible texts, in layout order, after every update (see [ClaudeUsage]). */
    var onTexts: ((List<String>) -> Unit)? = null
        set(value) { field = value; reportTexts() }

    /** Receives the name Claude gave to a widget made in its app, after every update. */
    var onName: ((String) -> Unit)? = null
        set(value) { field = value; reportName() }

    private fun reportName() {
        val cb = onName ?: return
        fun find(v: View, depth: Int): String? = when {
            v.entryName() == "made_widget_ground" -> v.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            v is ViewGroup && depth < 6 -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it), depth + 1) }
            else -> null
        }
        find(this, 0)?.let(cb)
    }

    private fun View.entryName(): String? = if (id == View.NO_ID) null else try { resources.getResourceEntryName(id) } catch (_: android.content.res.Resources.NotFoundException) { null }

    private fun isClaudeCard(v: ImageView): Boolean {
        val parent = v.parent as? ViewGroup ?: return false
        return ProviderGlass.isClaudeCard(v.entryName(), parent.entryName(), parent.indexOfChild(v))
    }

    private fun reportTexts() {
        val cb = onTexts ?: return
        val out = ArrayList<String>()
        fun visit(v: View, depth: Int) {
            if (depth > 12) return
            if (v is android.widget.TextView) v.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let(out::add)
            if (v is ViewGroup) for (i in 0 until v.childCount.coerceAtMost(64)) visit(v.getChildAt(i), depth + 1)
        }
        visit(this, 0)
        if (out.isNotEmpty()) cb(out)
    }

    /**
     * Presses the provider's own refresh control: the top-most small tappable element that shows
     * no text (u.sage's refresh icon; Glance puts the tap on a box around the image). Returns
     * false when there is none. The provider's PendingIntent does the actual work.
     */
    fun clickRefresh(): Boolean {
        val found = ArrayList<View>()
        fun visit(v: View, depth: Int) {
            if (depth > 14) return
            if (v !== this && v.hasOnClickListeners() && v.width in 1..(width / 3) && v.height in 1..(height / 3) && !hasText(v)) found += v
            if (v is ViewGroup) for (i in 0 until v.childCount) visit(v.getChildAt(i), depth + 1)
        }
        visit(this, 0)
        val loc = IntArray(2)
        val target = found.minByOrNull { v -> v.getLocationInWindow(loc); loc[1] * 4 - loc[0] } ?: return false
        return target.performClick()
    }

    fun setGlassBlend(enabled: Boolean, opacity: Float, onGlass: Int) {
        if (blend == enabled && backgroundOpacity == opacity && contentColor == onGlass) return
        restoreBackgrounds()
        contentColor = onGlass
        if (blend != enabled) {
            // The framework insets every widget; a glass one runs to the edge of its frame.
            val inset = if (enabled) Rect() else appWidgetInfo?.let { getDefaultPaddingForWidget(context, it.provider, null) } ?: Rect()
            setPadding(inset.left, inset.top, inset.right, inset.bottom)
        }
        blend = enabled
        backgroundOpacity = opacity
        applyBackgrounds()
    }

    override fun updateAppWidget(remoteViews: RemoteViews?) {
        restoreBackgrounds()
        super.updateAppWidget(remoteViews)
        applyBackgrounds() // at once too: views that are only updated would show their card for a frame
        removeCallbacks(refreshPaint)
        post(refreshPaint)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        applyBackgrounds()
        // Collection widgets (u.sage's ListView of limits) fill their rows from a RemoteViewsService
        // after updateAppWidget; the rows' arrival relayouts this view, so read the texts again then.
        if (onTexts != null) { removeCallbacks(rescanTexts); post(rescanTexts) }
    }

    private val rescanTexts = Runnable { reportTexts() }

    override fun onDetachedFromWindow() {
        removeCallbacks(refreshPaint)
        removeCallbacks(rescanTexts)
        super.onDetachedFromWindow()
    }

    private fun restoreBackgrounds() {
        paints.forEach { (view, paint) -> if (view.background === paint.blended) view.background = paint.original }
        paints.clear()
        backdrops.forEach { (view, alpha) -> view.imageAlpha = alpha }
        backdrops.clear()
        photos.keys.forEach { it.setRenderEffect(null) }
        photos.clear()
        shadows.forEach { (view, s) -> view.setShadowLayer(s.radius, s.dx, s.dy, s.color) }
        shadows.clear()
        texts.forEach { (view, original) -> if (view.currentTextColor == contentColor) view.setTextColor(original) }
        texts.clear()
    }

    private fun applyBackgrounds() {
        if (!blend || width <= 0 || height <= 0) return
        // A full-size picture is a backdrop only when text sits on it; alone it is the widget's whole content.
        val captioned = hasText(this)
        val labels = ArrayList<TextView>()
        var photo: ImageView? = null
        // Providers commonly wrap one full-size card. Limit traversal; preserve smaller inner cards.
        fun visit(view: View, depth: Int, onOwnPaint: Boolean) {
            if (depth > 12) return
            val bg = view.background
            val fullSize = view.width >= width * 0.8f && view.height >= height * 0.8f
            if (fullSize && bg != null && paints[view]?.blended !== bg) {
                val copy = bg.constantState?.newDrawable(view.resources)?.mutate()
                if (copy != null) {
                    copy.alpha = (bg.alpha * backgroundOpacity).roundToInt().coerceIn(0, 255)
                    paints[view] = Paint(bg, copy)
                    view.background = copy
                }
            }
            val card = fullSize && view is ImageView && isClaudeCard(view)
            if (fullSize && (captioned || card) && view is ImageView) {
                // Bitmaps are photos; shapes, gradients and colours are the provider's card and scrims.
                if (view.drawable is BitmapDrawable && !card) photo = view
                else if (view !in backdrops) {
                    backdrops[view] = view.imageAlpha
                    view.imageAlpha = (view.imageAlpha * backgroundOpacity).roundToInt().coerceIn(0, 255)
                }
            }
            // Text on a button or chip of its own keeps its colour; the rest now sits on the glass.
            val ownPaint = onOwnPaint || (!fullSize && bg != null && paintsSomething(bg))
            if (view is TextView && !ownPaint) {
                if (backgroundOpacity < 0.5f && ProviderGlass.clashes(view.currentTextColor, contentColor)) {
                    texts[view] = view.textColors
                    view.setTextColor(contentColor)
                }
                if (view.isShown && !view.text.isNullOrBlank()) labels += view
            }
            if (view is ViewGroup) for (i in 0 until view.childCount.coerceAtMost(64)) visit(view.getChildAt(i), depth + 1, ownPaint)
        }
        for (i in 0 until childCount) visit(getChildAt(i), 0, false)
        photo?.let { meltPhoto(it, labels) }
    }

    /** Fades [photo] into the glass above its caption and keeps text over the picture readable. */
    private fun meltPhoto(photo: ImageView, labels: List<TextView>) {
        val h = photo.height.toFloat()
        if (h <= 0f) return
        fun top(v: View) = Rect(0, 0, v.width, v.height).also { offsetDescendantRectToMyCoords(v, it) }.top
        val origin = top(photo)
        val (solid, gone) = ProviderGlass.photoFade(labels.map { (top(it) - origin) / h })
        val key = (solid * 1000).toInt() * 10000 + photo.height
        if (photos[photo] != key) {
            photos[photo] = key
            val mask = LinearGradient(0f, 0f, 0f, h, intArrayOf(-1, -1, 0x59FFFFFF, 0x00FFFFFF),
                floatArrayOf(0f, solid, (solid + gone) / 2f, gone), Shader.TileMode.CLAMP)
            photo.setRenderEffect(RenderEffect.createBlendModeEffect(
                RenderEffect.createOffsetEffect(0f, 0f), RenderEffect.createShaderEffect(mask), BlendMode.DST_IN,
            ))
        }
        if (Color(contentColor).luminance() < 0.35f) return
        val d = resources.displayMetrics.density
        labels.forEach { t ->
            if (t !in shadows) {
                shadows[t] = Shadow(t.shadowRadius, t.shadowDx, t.shadowDy, t.shadowColor)
                t.setShadowLayer(5f * d, 0f, 1f * d, 0xB3000000.toInt())
            }
        }
    }

    private fun hasText(v: View): Boolean = when (v) {
        is TextView -> !v.text.isNullOrBlank()
        is ViewGroup -> (0 until v.childCount).any { hasText(v.getChildAt(it)) }
        else -> false
    }

    /** False for touch ripples and clear colours, which show nothing at rest. */
    private fun paintsSomething(bg: Drawable) = when (bg) {
        is RippleDrawable -> (0 until bg.numberOfLayers).any { bg.getId(it) != android.R.id.mask }
        is ColorDrawable -> bg.alpha > 0
        else -> true
    }
}
