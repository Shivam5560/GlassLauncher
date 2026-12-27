package com.shivam.glasslauncher.ui.glass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.shivam.glasslauncher.ui.glass.LiquidGlassShader.setGlassUniforms
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/**
 * The single design primitive of the app: an iOS 26-style Liquid Glass panel.
 *
 * Layers, bottom to top:
 *  1. Base: the compositor's cross-window blur of the wallpaper (enabled per window by
 *     [rememberCrossWindowBlur]; it shows through wherever this surface is translucent).
 *  2. Backdrop: [backdrop] (recorded wallpaper copy and app content) drawn aligned to this panel,
 *     blurred with a RenderEffect.
 *  3. Lens (API 33+): an AGSL [LiquidGlassShader] that refracts the blurred backdrop inside a
 *     superellipse rim, adds chromatic aberration, tint, a tilt-following rim light and sheen.
 *     Below API 33 or if the shader fails, a blur + tint + gradient + 1px highlight fallback.
 *  4. [content], with [LocalGlassContentColor] set for legible text on this glass.
 *
 * Contrast: glass is dark-tinted by default and the text colour ([LocalGlassContentColor]) is
 * picked from the measured luminance of the backdrop mixed with the tint ([Contrast]), so text
 * meets WCAG AA and is never white on light glass. [kind] selects the per-role overrides of the
 * Global appearance editor (tint, opacity, blur, text colour, stroke, accent).
 *
 * @param variant Regular (frosted) for large panels, Clear (transparent, stronger lensing) for small controls.
 * @param onClick makes the glass pressable: light spreads from the finger, also into the glass around it ([GlassTouch]),
 *   and the glass swells and leans towards it.
 * @param highlighted brightens and swells the glass without a press (drop targets, selection).
 * @param bare iOS's glass under icons (dock, App Library, Search): hardly any white, and never darkened, as no text sits on it
 *   that Home doesn't also show without glass.
 * @param tintOverride replaces the tint colour (e.g. a green "on" switch track).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: GlassShape = GlassShape.Panel,
    variant: GlassVariant = LocalGlassStyle.current.variant,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    highlighted: Boolean = false,
    bare: Boolean = false,
    tintOverride: Color? = null,
    interactionSource: MutableInteractionSource? = null,
    backdrop: Backdrop? = LocalBackdrop.current,
    contentAlignment: Alignment = Alignment.TopStart,
    propagateMinConstraints: Boolean = false,
    role: Role? = Role.Button,
    kind: SurfaceKind? = null,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val style = LocalGlassStyle.current
    val res = style.resolve(variant)
    val roleStyle = style.role(kind ?: if (variant == GlassVariant.Clear) SurfaceKind.Cards else SurfaceKind.Panel)
    val blurDp = roleStyle.blur?.let { if (variant == GlassVariant.Clear) it * 0.22f else it }?.dp ?: res.blur
    val tintOpacity = if (style.solid) GlassStyle.SOLID else if (bare && style.preset == ThemePreset.Liquid && roleStyle.opacity == null) BARE_TINT else roleStyle.opacity?.let { if (variant == GlassVariant.Clear) it * 0.35f else it }
        ?: if (kind == SurfaceKind.Widget && variant == GlassVariant.Regular) style.defaultOpacity(kind) else res.tintOpacity
    val light = LocalGlassLight.current
    val darkMode = LocalGlassDarkMode.current
    val fallbackLum = LocalFallbackLuminance.current
    val density = LocalDensity.current

    val interactions = interactionSource ?: remember { MutableInteractionSource() }
    val lit by animateFloatAsState(
        targetValue = if (highlighted) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 500f),
        label = "glassLit",
    )
    val view = LocalView.current

    val windowPos = remember { mutableStateOf(Offset.Zero) }
    val sizePx = remember { mutableStateOf(IntSize.Zero) }
    /** Size on screen over laid-out size: cards shrink in the notification pile. */
    val windowScale = remember { mutableStateOf(1f) }

    if (onClick != null) LaunchedEffect(interactions) { GlassTouch.follow(interactions, view) { windowPos.value + it * windowScale.value } }
    // The light of a finger on this glass or close to it; only glass it reaches is drawn again.
    val touch = remember(view) {
        derivedStateOf {
            val t = GlassTouch.current?.takeIf { it.view === view } ?: return@derivedStateOf null
            val p = windowPos.value
            val s = sizePx.value
            val dx = maxOf(p.x - t.at.x, t.at.x - p.x - s.width, 0f)
            val dy = maxOf(p.y - t.at.y, t.at.y - p.y - s.height, 0f)
            val far = with(density) { GlassTouch.Reach.toPx() } * 2f
            t.takeIf { dx * dx + dy * dy < far * far }
        }
    }

    // Adaptive tone follows where the panel settles, not every frame of a swipe: measuring while
    // moving recomposed each panel (and its content) almost every frame of paging (Turbo 5 trace).
    val settledPos = remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(Unit) {
        snapshotFlow { windowPos.value }.collectLatest { p ->
            if (settledPos.value != Offset.Zero) delay(120)
            settledPos.value = p
        }
    }
    val luminance by remember(backdrop, fallbackLum) {
        derivedStateOf {
            val s = sizePx.value
            val p = settledPos.value
            val l = backdrop?.luminance(Rect(p.x, p.y, p.x + s.width, p.y + s.height)) ?: fallbackLum
            (l * 20f).roundToInt() / 20f
        }
    }
    // Dark-tinted glass by default. Auto only lightens the glass over light backdrops in light
    // mode; the text colour is picked by measured contrast either way (never white on light).
    val toneTarget = when (style.tone) {
        GlassTone.Light -> 1f
        GlassTone.Dark -> 0f
        GlassTone.Auto -> if (!darkMode && tintOverride == null) ((luminance - 0.72f) / 0.12f).coerceIn(0f, 1f) * 0.8f else 0f
    }
    val tone by animateFloatAsState(toneTarget, spring(stiffness = 120f), label = "glassTone")

    val configuredTint = Color(roleStyle.color ?: style.tintColor).copy(alpha = 1f)
    val wallpaperTint = if (kind == SurfaceKind.Widget && roleStyle.color == null &&
        (style.preset == ThemePreset.Frosted || style.preset == ThemePreset.Custom)
    ) GlassRuntimeTheme.wallpaperGlassTint else null
    val baseTint = tintOverride ?: wallpaperTint?.let { lerp(configuredTint, it, 0.65f) } ?: configuredTint
    val tint = if (tintOverride != null) baseTint else lerp(baseTint, lerp(baseTint, Color.White, 0.85f), tone)
        // Nearly solid buttons need another shade than the panel they sit on.
        .let { if (style.solid && variant == GlassVariant.Clear) lerp(it, Color.White, 0.18f) else it }
    val tintAmount = if (tintOverride != null) (if (style.solid) GlassStyle.SOLID else 0.55f) else (tintOpacity + 0.22f * tone).coerceAtMost(1f)
    // Thin dark glass (Liquid Glass, Clear controls) barely tints the backdrop, so the text must be
    // chosen from the backdrop that is actually visible. It gets a black scrim that rises with
    // backdrop luminance (zero over dark areas), then the text is picked on the scrimmed luminance.
    val thinDarkGlass = tintOverride == null && tone < 0.5f && tintAmount < Contrast.THIN_GLASS_TINT
    val automaticLightText = roleStyle.contentColor == null && (thinDarkGlass ||
        (style.tone == GlassTone.Dark && variant == GlassVariant.Regular && tintOverride == null))
    val scrim = if (automaticLightText && (!bare || style.strong)) Contrast.legibilityScrim(Contrast.glassGamma(luminance, tint.toArgb(), tintAmount), if (style.strong) Contrast.AA else Contrast.IOS) else 0f
    val contentColor = roleStyle.contentColor?.let { Color(it) }
        ?: if (thinDarkGlass) Color(Contrast.LIGHT_TEXT)
        // Regular dark-tone glass is dark by definition (Clear stays thin and follows the measure): the averaged backdrop can read bright while the panel
        // renders dark (purple blur under a menu), so never pick dark text on it.
        else if (style.tone == GlassTone.Dark && variant == GlassVariant.Regular && tintOverride == null) Color(Contrast.LIGHT_TEXT)
        else Color(Contrast.textOnGlass(luminance, tint.toArgb(), tintAmount))
    val strokeDp = if (style.strong) maxOf(roleStyle.stroke, 1f) else roleStyle.stroke

    val blurPx = if (backdrop?.preBlurred == true) 0f else with(density) { blurDp.toPx() }
    val nativeBlur = remember(blurPx) {
        if (blurPx >= 0.5f) RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP) else null
    }
    val fallbackBlur = remember(nativeBlur) { nativeBlur?.asComposeRenderEffect() }

    val shader = if (style.liquidEffects) LiquidGlassShader.effectShader else null

    val clickModifier = if (onClick != null || onLongClick != null) {
        Modifier.combinedClickable(
            interactionSource = interactions,
            indication = null,
            enabled = enabled,
            role = role,
            onLongClick = onLongClick,
            onClick = onClick ?: {},
        )
    } else Modifier

    Box(
        modifier = modifier
            .graphicsLayer {
                val t = first { touch.value }?.takeIf { it.source === interactions && !GlassRuntimeTheme.still }
                val held = t?.glow?.value ?: 0f
                // A button swells by a few dp whatever its size, and leans a little towards the finger.
                val swell = (5.dp.toPx() / maxOf(size.width, size.height, 1f)).coerceAtMost(0.07f)
                val s = 1f + 0.015f * lit + swell * held
                scaleX = s
                scaleY = s
                if (t != null) {
                    val lean = 2.5f.dp.toPx() * held
                    translationX = lean * ((t.at.x - windowPos.value.x) / size.width * 2f - 1f).coerceIn(-1f, 1f)
                    translationY = lean * ((t.at.y - windowPos.value.y) / size.height * 2f - 1f).coerceIn(-1f, 1f)
                }
            }
            .then(if (roleStyle.shadow > 0f) Modifier.shadow(roleStyle.shadow.dp, shape, clip = false) else Modifier)
            .onGloballyPositioned {
                val p = it.positionInWindow()
                // Panels on pages beside the visible one move with every swipe frame; redraw them only once on screen.
                val offScreen = p.x + it.size.width < 0f || p.x > it.findRootCoordinates().size.width
                if (!offScreen || sizePx.value == IntSize.Zero) {
                    windowPos.value = p
                    windowScale.value = if (it.size.width == 0) 1f else (it.localToWindow(Offset(it.size.width.toFloat(), 0f)).x - p.x) / it.size.width
                }
                sizePx.value = it.size
            }
            .then(clickModifier),
        contentAlignment = contentAlignment,
        propagateMinConstraints = propagateMinConstraints,
    ) {
        fun Density.lens(shader: RuntimeShader, size: Size, dim: Float) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
            // Thin surfaces (rows, pills) get a proportionally smaller lens, so flat rows
            // never show streaky refraction along their long edges.
            val minSide = minOf(size.width, size.height)
            val l = light.value
            val c = Color(tint.toArgb())
            val t = touch.value
            shader.setGlassUniforms(
                width = size.width,
                height = size.height,
                radius = shape.radiusPx(size, density),
                exponent = shape.exponentFor(size, density),
                rim = minOf(res.rim.toPx(), minSide * 0.3f),
                // On icons' glass as strong as on iOS: its edges show what lies far inside the panel. Beside text that would distract.
                refraction = if (bare) minOf(BARE_BEND.toPx() * style.refraction, minSide * 0.68f) else minOf(res.refraction.toPx(), minSide * 0.08f),
                chroma = if (minSide < 64.dp.toPx()) res.chroma * 0.5f else res.chroma,
                lightX = l.x,
                lightY = l.y,
                specular = res.specular,
                tintR = c.red,
                tintG = c.green,
                tintB = c.blue,
                tintAmount = tintAmount,
                brighten = lit,
                touch = if (t == null) Offset.Zero else (t.at - windowPos.value) / windowScale.value.coerceAtLeast(0.05f),
                glow = t?.glow?.value ?: 0f,
                // It spreads as it comes on.
                reach = GlassTouch.Reach.toPx() * (0.5f + 0.5f * (t?.glow?.value ?: 0f)),
                scrim = scrim,
                dim = dim,
                peak = if (t == null) 1f else GlassHdr.peak,
            )
        }
        val still = backdrop?.still
        // Unscaled, the picture behind a smaller card ended before the card's right and bottom edges did.
        fun scaleHere() = windowScale.value.let { if (it < 0.05f || abs(it - 1f) < 0.02f) 1f else it }
        // Glass body: blurred, refracted backdrop.
        if (still != null && shader == null) {
            val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.DITHER_FLAG) }
            Box(
                // Filled with the picture, not cut out of it: a clip to the shape is a mask made on the CPU and uploaded
                // for every panel in every frame (five a frame in a swipe, Turbo 5 trace 2026-12-28); a fill is the GPU's.
                Modifier.matchParentSize().graphicsLayer().drawBehind {
                    paint.shader = still.shader(view, windowPos.value, scaleHere())
                    val outline = shape.createOutline(size, layoutDirection, this)
                    drawIntoCanvas {
                        when (outline) {
                            is androidx.compose.ui.graphics.Outline.Generic -> it.nativeCanvas.drawPath(outline.path.asAndroidPath(), paint)
                            else -> outline.bounds.let { b -> val c = shape.radiusPx(size, this); it.nativeCanvas.drawRoundRect(b.left, b.top, b.right, b.bottom, c, c, paint) }
                        }
                    }
                    still.dim().let { if (it > 0f) drawOutline(outline, Color.Black.copy(alpha = it)) }
                },
            )
        } else if (still != null) Box(
            // A layer of its own: as the glass moves over the picture, its text is not drawn again.
            Modifier.matchParentSize().graphicsLayer().drawBehind {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@drawBehind
                val paint = LiquidGlassShader.stillPaint ?: return@drawBehind
                val glass = paint.shader as RuntimeShader
                glass.setInputShader("content", still.shader(view, windowPos.value, scaleHere()))
                lens(glass, size, still.dim())
                drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint) }
            },
        ) else Box(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    first { touch.value }
                    clip = true
                    // The lens cuts its own edge. Clipped to the shape's path as well, every panel's outline was
                    // filled on the CPU and uploaded again in each frame of a swipe (Redmi Turbo 5 trace).
                    this.shape = if (shader != null) RectangleShape else shape
                    if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        lens(shader, size, 0f)
                        val lens = RenderEffect.createRuntimeShaderEffect(shader, "content")
                        renderEffect = if (nativeBlur != null) {
                            RenderEffect.createChainEffect(lens, nativeBlur)
                        } else {
                            lens
                        }.asComposeRenderEffect()
                    } else {
                        renderEffect = fallbackBlur
                    }
                }
                .drawBehind {
                    // Guarantees the effect has pixels to work on even without a backdrop.
                    drawRect(Color(0x03000000))
                    if (backdrop != null) with(backdrop) {
                        scale(1f / scaleHere(), 1f / scaleHere(), Offset.Zero) { drawBackdrop(windowPos.value) }
                    }
                },
        )
        if (shader == null) {
            // Fallback: tint + inner gradient + 1px specular edge.
            Box(
                Modifier
                    .matchParentSize()
                    .drawBehind {
                        val outline = shape.createOutline(size, layoutDirection, this)
                        drawOutline(outline, tint.copy(alpha = (tintAmount + 0.06f).coerceAtMost(0.9f)))
                        drawOutline(outline, Color.White.copy(alpha = 0.08f * maxOf(lit, touch.value?.takeIf { it.source === interactions }?.glow?.value ?: 0f)))
                        val e = res.specular
                        drawOutline(
                            outline,
                            Brush.verticalGradient(
                                0f to Color.White.copy(alpha = 0.12f * e),
                                0.45f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.06f * e),
                            ),
                        )
                        val l = light.value
                        val start = Offset(size.width * (0.5f + l.x * 0.5f), size.height * (0.5f + l.y * 0.5f))
                        val end = Offset(size.width * (0.5f - l.x * 0.5f), size.height * (0.5f - l.y * 0.5f))
                        drawOutline(
                            outline,
                            Brush.linearGradient(
                                0f to Color.White.copy(alpha = 0.6f * e),
                                0.5f to Color.White.copy(alpha = 0.08f * e),
                                1f to Color.White.copy(alpha = 0.3f * e),
                                start = start,
                                end = end,
                            ),
                            style = Stroke(width = 1f.coerceAtLeast(density.density * 0.6f)),
                        )
                    },
            )
        }
        if (strokeDp > 0f) {
            Box(
                Modifier
                    .matchParentSize()
                    .drawBehind {
                        val outline = shape.createOutline(size, layoutDirection, this)
                        drawOutline(outline, contentColor.copy(alpha = if (style.strong) 0.7f else 0.35f), style = Stroke(width = strokeDp.dp.toPx()))
                    },
            )
        }
        // Contrast protection is independent of whether this role overrides its accent. The lens does it itself.
        if (scrim > 0f && shader == null) {
            Box(
                Modifier.matchParentSize()
                    .graphicsLayer { clip = true; this.shape = shape }
                    .drawBehind { drawRect(Color.Black.copy(alpha = scrim)) },
            )
        }
        val accent = roleStyle.accent?.let { Color(it) } ?: LocalGlassAccent.current
        CompositionLocalProvider(
            LocalGlassContentColor provides contentColor,
            LocalGlassAccent provides accent,
        ) { content() }
    }
}

/** White over [GlassSurface]'s bare glass, measured on the iPhone's dock (1 to 3%) and App Library (3 to 6%). */
private const val BARE_TINT = 0.03f
/** How far bare glass bends the picture at its very edge, at full refraction; 92 dp at the usual 0.4. */
private val BARE_BEND = 230.dp
