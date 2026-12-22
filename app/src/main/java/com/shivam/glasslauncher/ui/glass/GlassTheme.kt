package com.shivam.glasslauncher.ui.glass

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import android.content.Context
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.shivam.glasslauncher.R

val LocalGlassStyle = staticCompositionLocalOf { GlassStyle() }
val LocalBackdrop = compositionLocalOf<Backdrop?> { null }
val LocalGlassLight = staticCompositionLocalOf<State<Offset>> { mutableStateOf(DefaultLight) }
val LocalGlassDarkMode = staticCompositionLocalOf { true }
/** Colour for text and glyphs on the nearest enclosing glass (adapts to the glass tone). */
val LocalGlassContentColor = compositionLocalOf { Color.White }
/** Luminance used when a surface has no backdrop sampler (0 dark .. 1 light). */
val LocalFallbackLuminance = staticCompositionLocalOf { 0.3f }
/**
 * Colour for text drawn straight on a screen background (section titles, large titles), picked
 * by contrast against the dimmed wallpaper by the screen root. White unless the root knows better.
 */
val LocalScreenContentColor = compositionLocalOf { Color.White }
/** Accent override of the enclosing glass role (Appearance → Edit theme); null = theme accent. */
val LocalGlassAccent = compositionLocalOf<Color?> { null }

/** Accent for controls at this point of the tree: the enclosing role's accent, else the theme accent. */
@Composable
fun currentAccent(): Color = LocalGlassAccent.current ?: GlassColors.Accent

/**
 * Runtime theme values the Phase 4 theme engine sets (theme from wallpaper, theme editor, font
 * picker). Snapshot state, so every composable reading [GlassColors.Accent] or [GlassType]
 * recomposes when they change.
 */
object GlassRuntimeTheme {
    val DefaultAccent = Color(0xFF0A84FF)
    var accent by mutableStateOf<Color>(DefaultAccent)
    /** Quiet wallpaper hue for default widget materials; null preserves a manually authored theme. */
    var wallpaperGlassTint by mutableStateOf<Color?>(null)
    var fontFamily by mutableStateOf<FontFamily>(Inter)
}

object GlassColors {
    val Accent: Color get() = GlassRuntimeTheme.accent
    val Green = Color(0xFF30D158)
    val Red = Color(0xFFFF453A)
    val Orange = Color(0xFFFF9F0A)
    val Badge = Color(0xFFFF3B30)
    val SecondaryOnDark = Color(0x99EBEBF5)
    val SecondaryOnLight = Color(0x993C3C43)
}

/**
 * One weight of a bundled variable font, made with the platform's font builder. Compose sets the axes on a Paint
 * instead, which HyperOS (Android 16) ignores: every weight came out as the file's default one.
 */
private data class VariableFont(val res: Int, override val weight: FontWeight, val axes: String) :
    AndroidFont(FontLoadingStrategy.Blocking, Loader, FontVariation.Settings()) {
    override val style get() = FontStyle.Normal

    private object Loader : TypefaceLoader {
        override fun loadBlocking(context: Context, font: AndroidFont): android.graphics.Typeface {
            font as VariableFont
            val built = android.graphics.fonts.Font.Builder(context.resources, font.res)
                .setWeight(font.weight.weight).setFontVariationSettings("'wght' ${font.weight.weight}${font.axes}").build()
            return android.graphics.Typeface.CustomFallbackBuilder(android.graphics.fonts.FontFamily.Builder(built).build())
                .setStyle(built.style).setSystemFallback("sans-serif").build()
        }
        override suspend fun awaitLoad(context: Context, font: AndroidFont) = loadBlocking(context, font)
    }
}

/** The weights Glass uses of the variable font [res]; [axes] adds other settings, such as ", 'opsz' 32". */
fun variableFonts(res: Int, axes: String = ""): List<Font> =
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { VariableFont(res, it, axes) }

/** Inter's optical sizes: 14 is drawn for text, 32 for titles, like SF Pro Text and Display. */
val InterFonts = variableFonts(R.font.inter, ", 'opsz' 14")
val Inter = FontFamily(InterFonts)
private val InterDisplay = FontFamily(variableFonts(R.font.inter, ", 'opsz' 32"))

/**
 * iOS's type ramp (Inter by default, or the font picked in Settings). The tracking makes Inter as wide as SF Pro
 * is on an iPhone, measured from a recording: small text is spaced out, titles are not.
 */
object GlassType {
    private val text get() = GlassRuntimeTheme.fontFamily
    private val display get() = text.let { if (it === Inter) InterDisplay else it }

    val LargeTitle get() = TextStyle(fontFamily = display, fontWeight = FontWeight.Bold, fontSize = 32.sp, letterSpacing = 0.sp)
    val Title get() = TextStyle(fontFamily = display, fontWeight = FontWeight.Bold, fontSize = 22.sp, letterSpacing = 0.sp)
    val Headline get() = TextStyle(fontFamily = text, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, letterSpacing = 0.005.em)
    val Body get() = TextStyle(fontFamily = text, fontWeight = FontWeight.Normal, fontSize = 17.sp, letterSpacing = 0.005.em)
    val Callout get() = TextStyle(fontFamily = text, fontWeight = FontWeight.Normal, fontSize = 15.sp, letterSpacing = 0.015.em)
    val Subhead get() = TextStyle(fontFamily = text, fontWeight = FontWeight.Medium, fontSize = 13.sp, letterSpacing = 0.02.em)
    val Footnote get() = TextStyle(fontFamily = text, fontWeight = FontWeight.Normal, fontSize = 13.sp, letterSpacing = 0.02.em)
    val Caption get() = TextStyle(fontFamily = text, fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 0.025.em)
    val IconLabel get() = TextStyle(fontFamily = text, fontWeight = FontWeight.Medium, fontSize = 11.5.sp, letterSpacing = 0.03.em)
}

/**
 * [GlassType] is in iPhone points and an iPhone is 393 points wide: this gives text the same share of a wider
 * screen, on top of the phone's own text size. For menus, dialogs and Settings; widgets and Home size their own
 * text. Nesting changes nothing.
 */
@Composable
fun IphoneTextScale(content: @Composable () -> Unit) {
    val config = LocalConfiguration.current
    val scale = (minOf(config.screenWidthDp, config.screenHeightDp) / 393f).coerceIn(1f, 1.25f)
    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, config.fontScale * scale), content = content)
}

/**
 * Root theme for every screen. Provides the glass style, tilt light, dark-mode flag, backdrop and
 * Material typography in Inter (Material is only used for its typography/colour plumbing; every
 * visible surface is a [GlassSurface]).
 */
@Composable
fun GlassTheme(
    style: GlassStyle,
    light: State<Offset>,
    fallbackLuminance: Float,
    backdrop: Backdrop?,
    darkMode: Boolean = isSystemInDarkTheme(),
    /** The True Tone veil paints the whole window; windows whose transparent margin must stay clear turn it off. */
    trueTone: Boolean = true,
    content: @Composable () -> Unit,
) {
    val typography = Typography(
        displayLarge = GlassType.LargeTitle,
        headlineMedium = GlassType.Title,
        titleLarge = GlassType.Title,
        titleMedium = GlassType.Headline,
        bodyLarge = GlassType.Body,
        bodyMedium = GlassType.Callout,
        bodySmall = GlassType.Footnote,
        labelLarge = GlassType.Headline,
        labelMedium = GlassType.Subhead,
        labelSmall = GlassType.Caption,
    )
    val scheme = if (darkMode) {
        darkColorScheme(primary = GlassColors.Accent, background = Color.Transparent, surface = Color.Transparent)
    } else {
        lightColorScheme(primary = GlassColors.Accent, background = Color.Transparent, surface = Color.Transparent)
    }
    MaterialTheme(colorScheme = scheme, typography = typography) {
        CompositionLocalProvider(
            LocalGlassStyle provides style,
            LocalGlassLight provides light,
            LocalGlassDarkMode provides darkMode,
            LocalFallbackLuminance provides fallbackLuminance,
            LocalBackdrop provides backdrop,
            LocalGlassContentColor provides Color.White,
        ) {
            if (trueTone) TrueToneVeil(content) else content()
        }
    }
}
