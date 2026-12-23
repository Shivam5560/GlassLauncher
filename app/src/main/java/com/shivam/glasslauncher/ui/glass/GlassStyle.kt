package com.shivam.glasslauncher.ui.glass

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.json.JSONObject

/** iOS 26-style material variants. Regular is frosted, Clear is transparent with stronger lensing. */
enum class GlassVariant { Regular, Clear }

/**
 * Glass tone. Auto is dark-tinted glass (lightened only over light backdrops in light mode); the
 * text colour always follows the measured contrast ([Contrast]), whatever the tone.
 */
enum class GlassTone { Auto, Light, Dark }

/**
 * What a glass surface is, for the Global appearance editor's per-role overrides
 * (Settings → Appearance → Edit theme). A [GlassSurface] without an explicit kind is [Panel]
 * when Regular and [Cards] when Clear.
 */
enum class SurfaceKind(val title: String) {
    /** Full-screen backgrounds: the dim behind Settings and the app drawer. */
    Background("Background"),
    /** Buttons, chips, switches, list cards and small controls. */
    Cards("Cards & buttons"),
    Widget("Widget"),
    /** Dock, folders, menus, sheets, the drawer tab bar and other large panels. */
    Panel("Panel"),
}

/** Launcher theme presets (Settings → Appearance). */
enum class ThemePreset(val title: String) { Solid("Solid"), Frosted("Frosted"), Liquid("Liquid Glass"), Amoled("AMOLED"), Custom("Custom") }

/** Per-role overrides; null means "use the global glass value". */
@Immutable
data class RoleStyle(
    /** Tint colour (ARGB, alpha ignored). */
    val color: Int? = null,
    /** Tint opacity 0..1. */
    val opacity: Float? = null,
    /** Text and icon colour; null picks white or black by measured contrast. */
    val contentColor: Int? = null,
    /** Blur radius in dp. */
    val blur: Float? = null,
    /** Outline width in dp; 0 = none. */
    val stroke: Float = 0f,
    /** Drop shadow elevation in dp; 0 = none. */
    val shadow: Float = 0f,
    /** Accent for switches, sliders, prominent buttons inside this role. */
    val accent: Int? = null,
) {
    val isDefault: Boolean get() = this == RoleStyle()

    fun toJson(): JSONObject = JSONObject().apply {
        color?.let { put("color", it) }
        opacity?.let { put("opacity", it.toDouble()) }
        contentColor?.let { put("content", it) }
        blur?.let { put("blur", it.toDouble()) }
        put("stroke", stroke.toDouble())
        if (shadow > 0f) put("shadow", shadow.toDouble())
        accent?.let { put("accent", it) }
    }

    companion object {
        fun fromJson(o: JSONObject) = RoleStyle(
            color = if (o.has("color")) o.getInt("color") else null,
            opacity = if (o.has("opacity")) o.getDouble("opacity").toFloat() else null,
            contentColor = if (o.has("content")) o.getInt("content") else null,
            blur = if (o.has("blur")) o.getDouble("blur").toFloat() else null,
            stroke = o.optDouble("stroke", 0.0).toFloat(),
            shadow = o.optDouble("shadow", 0.0).toFloat(),
            accent = if (o.has("accent")) o.getInt("accent") else null,
        )

        /** Map of role overrides to a compact JSON string (default roles are left out). */
        fun encode(roles: Map<SurfaceKind, RoleStyle>): String {
            val root = JSONObject()
            roles.filterValues { !it.isDefault }.forEach { (k, v) -> root.put(k.name, v.toJson()) }
            return root.toString()
        }

        fun decode(text: String?): Map<SurfaceKind, RoleStyle> {
            if (text.isNullOrBlank()) return emptyMap()
            return try {
                val root = JSONObject(text)
                SurfaceKind.entries.mapNotNull { k -> root.optJSONObject(k.name)?.let { k to fromJson(it) } }.toMap()
            } catch (e: Exception) {
                emptyMap()
            }
        }
    }
}

/**
 * User-tunable parameters shared by every [GlassSurface]. Persisted by the settings repository and
 * provided through [LocalGlassStyle]. All lengths are in dp.
 *
 * The defaults are iOS 27's own; text colour is picked by contrast in [GlassSurface].
 */
@Immutable
data class GlassStyle(
    /** Variant used by large panels. Small controls always use [GlassVariant.Clear]. */
    val variant: GlassVariant = GlassVariant.Regular,
    val blurRadius: Float = 6f,
    /** ARGB base tint; its alpha is ignored in favour of [tintOpacity]. */
    val tintColor: Int = IOS_TINT,
    /**
     * iOS 27's "Default" Liquid Glass, measured from an iPhone: a 14% white lift over a light blur.
     * Thin glass gets a legibility scrim in GlassSurface (see [Contrast.legibilityScrim]) so text
     * stays AA over bright wallpapers.
     */
    val tintOpacity: Float = 0.14f,
    /** Strength of the rim light, inner glow and sheen (0..1). */
    val specular: Float = 0.6f,
    /** Lens displacement strength (0..1). */
    val refraction: Float = 0.4f,
    /** Width of the curved rim where refraction happens. */
    val rimWidth: Float = 16f,
    /** Colour fringing on the rim (0..1). */
    val chromaticAberration: Float = 0.06f,
    val tone: GlassTone = GlassTone.Dark,
    /** Specular angle follows the device tilt. */
    val tiltLighting: Boolean = false,
    /** Draw a copy of the wallpaper behind in-window panels when it is readable. */
    val wallpaperBackdrop: Boolean = true,
    /** Master switch for the AGSL lens shader; off = blur + tint + edge highlight only. */
    val liquidEffects: Boolean = true,
    /** Per-role overrides from the Global appearance editor. */
    val roles: Map<SurfaceKind, RoleStyle> = emptyMap(),
    /** Corner radius of widgets (dp). */
    val widgetCornerRadius: Float = 24f,
    /** Opacity of third-party widget cards inside their glass frame (1 = the widget's own opaque card). */
    val appWidgetOpacity: Float = 0.8f,
    val preset: ThemePreset = ThemePreset.Liquid,
    /** Reduce transparency and Increase contrast; set for drawing only, never saved. */
    val solid: Boolean = false,
    val strong: Boolean = false,
) {
    /** Nearly closed panels, on dark if Liquid Glass's white lift would close them in white; and edges and quiet text one can see. */
    fun accessible(solid: Boolean, strong: Boolean): GlassStyle = if (!solid && !strong) this
        else copy(solid = solid, strong = strong, tintColor = if (solid && tintColor == IOS_TINT) DARK_TINT else tintColor)

    fun role(kind: SurfaceKind): RoleStyle = roles[kind] ?: RoleStyle()

    /** Blur of a whole screen behind Spotlight, folders and Settings: iOS keeps that heavy however clear its panels are. */
    val sceneBlur: Float get() = if (blurRadius <= 0f) 0f else maxOf(blurRadius, 24f)

    /**
     * Tint opacity a role uses when the user has not set one. The dim behind the drawer is firm;
     * everything else, widgets included, follows the global [tintOpacity] so widgets match the background glass.
     */
    fun defaultOpacity(kind: SurfaceKind): Float = when (kind) {
        SurfaceKind.Background -> 0.5f
        // Liquid Glass is one material everywhere; the denser looks keep widgets thinner than panels.
        SurfaceKind.Widget -> if (preset == ThemePreset.Liquid) tintOpacity else tintOpacity * 0.6f
        else -> tintOpacity
    }

    fun withRole(kind: SurfaceKind, role: RoleStyle): GlassStyle =
        copy(roles = if (role.isDefault) roles - kind else roles + (kind to role), preset = ThemePreset.Custom)

    /** Concrete numbers for one variant. */
    fun resolve(variant: GlassVariant): ResolvedGlass = when (variant) {
        GlassVariant.Regular -> ResolvedGlass(
            blur = blurRadius.dp,
            tintOpacity = tintOpacity,
            refraction = (refraction * 14f).dp,
            rim = rimWidth.dp,
            chroma = chromaticAberration,
            specular = specular,
        )
        GlassVariant.Clear -> ResolvedGlass(
            blur = (blurRadius * 0.22f).dp,
            // Floor keeps small Clear controls visible (rim and lens alone are too faint at very low tint).
            tintOpacity = maxOf(tintOpacity * 0.35f, MIN_CLEAR_TINT),
            refraction = (refraction * 22f).dp,
            rim = rimWidth.dp,
            chroma = (chromaticAberration * 1.4f).coerceAtMost(1f),
            specular = (specular * 1.15f).coerceAtMost(1f),
        )
    }

    companion object {
        /** Liquid Glass brightens what is behind it; the frosted and solid looks sit on a dark tint. */
        const val IOS_TINT: Int = -1
        const val DARK_TINT: Int = 0xFF16171D.toInt()
        /** Tint of a panel with Reduce transparency on. */
        const val SOLID = 0.94f

        /** Applies a preset's material values, keeping colours, roles and other choices. */
        fun applyPreset(base: GlassStyle, preset: ThemePreset): GlassStyle {
            val d = GlassStyle()
            // Leaving AMOLED drops its black overrides so the other looks get their own colours back.
            val unroled = if (base.preset == ThemePreset.Amoled && preset != ThemePreset.Amoled) base.copy(roles = emptyMap(), tintColor = DARK_TINT) else base
            val base = if (unroled.tintColor == IOS_TINT && preset != ThemePreset.Custom) unroled.copy(tintColor = DARK_TINT) else unroled
            return when (preset) {
                // True black for OLED: black panels and dim, no blur or wallpaper behind them, a faint lens for the edges.
                ThemePreset.Amoled -> base.copy(
                    preset = preset, blurRadius = 0f, tintColor = 0xFF000000.toInt(), tintOpacity = 1f, refraction = 0.15f,
                    chromaticAberration = 0f, specular = 0.25f, liquidEffects = true, wallpaperBackdrop = false,
                    roles = SurfaceKind.entries.associateWith { RoleStyle(color = 0xFF000000.toInt(), opacity = 1f) },
                )
                ThemePreset.Solid -> base.copy(
                    preset = preset, blurRadius = 0f, tintOpacity = 0.92f, refraction = 0f, chromaticAberration = 0f,
                    specular = 0.2f, liquidEffects = false, wallpaperBackdrop = false,
                )
                ThemePreset.Frosted -> base.copy(
                    preset = preset, blurRadius = 34f, tintOpacity = 0.5f, refraction = 0f, chromaticAberration = 0f,
                    specular = 0.3f, liquidEffects = false, wallpaperBackdrop = true,
                )
                ThemePreset.Liquid -> base.copy(
                    preset = preset, blurRadius = d.blurRadius, tintColor = d.tintColor, tintOpacity = d.tintOpacity, refraction = d.refraction,
                    chromaticAberration = d.chromaticAberration, specular = d.specular, liquidEffects = true, wallpaperBackdrop = true,
                )
                ThemePreset.Custom -> base.copy(preset = preset)
            }
        }
    }
}

private const val MIN_CLEAR_TINT = 0.03f

@Immutable
data class ResolvedGlass(
    val blur: Dp,
    val tintOpacity: Float,
    val refraction: Dp,
    val rim: Dp,
    val chroma: Float,
    val specular: Float,
)
