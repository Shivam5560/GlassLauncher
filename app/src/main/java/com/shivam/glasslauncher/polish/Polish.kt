package com.shivam.glasslauncher.polish

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.ComponentCallbacks
import android.content.res.Configuration
import android.util.Log
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import com.shivam.glasslauncher.GlassApp
import com.shivam.glasslauncher.icons.IconOverrideStore
import com.shivam.glasslauncher.icons.IconVariant
import com.shivam.glasslauncher.shortcuts.PinnedShortcutStore
import com.shivam.glasslauncher.ui.glass.GlassRuntimeTheme
import com.shivam.glasslauncher.ui.glass.WallpaperSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Phase 4 polish, wired up once from [GlassApp]: theme (default, from wallpaper, or the theme
 * editor's colours), icon style (light/dark/tinted pack variants), per-app icons, font, pinned
 * shortcuts and the bundled wallpapers with automatic light/dark switching.
 */
class Polish(private val app: GlassApp) {

    val settings = PolishRepository(app, app.scope)
    val iconOverrides = IconOverrideStore(app, app.scope)
    val shortcuts = PinnedShortcutStore(app, app.scope)
    val wallpapers = GlassWallpapers(app)
    val looks by lazy { Looks(app) }

    private val _night = MutableStateFlow(isNight(app.resources.configuration))
    /** System dark mode. */
    val night: StateFlow<Boolean> = _night.asStateFlow()

    private val _wallpaperPalette = MutableStateFlow(PaletteExtractor.DEFAULT)
    /** Colours derived from the current wallpaper (shown in the theme editor). */
    val wallpaperPalette: StateFlow<ThemePalette> = _wallpaperPalette.asStateFlow()

    private val wallpaperLock = Mutex()

    fun start() {
        val overridesLoaded = iconOverrides.load()
        shortcuts.load()
        app.icons.customDir = iconOverrides.customDir
        app.registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) { _night.value = isNight(newConfig) }
            @Deprecated("Deprecated in Java")
            override fun onLowMemory() = Unit
        })

        app.scope.launch { overridesLoaded.join(); iconOverrides.overrides.collect { app.icons.setOverrides(it) } }

        app.scope.launch {
            app.wallpaper.snapshot.collect { snap ->
                _wallpaperPalette.value = withContext(Dispatchers.Default) { paletteOf(snap) }
            }
        }

        // Theme + icon style.
        app.scope.launch {
            combine(settings.state.filterNotNull(), _night, _wallpaperPalette) { s, n, p -> Triple(s, n, p) }.collect { (s, n, palette) ->
                val (accent, tint) = when (s.themeSource) {
                    ThemeSource.Default -> GlassRuntimeTheme.DefaultAccent.toArgb() to null
                    ThemeSource.Wallpaper -> palette.accent to palette.glassTint
                    ThemeSource.Manual -> s.manualAccent to s.manualTint
                }
                GlassRuntimeTheme.accent = Color(accent)
                GlassRuntimeTheme.wallpaperGlassTint = if (s.themeSource == ThemeSource.Manual) null else Color(palette.glassTint)
                if (tint != null) {
                    val glass = app.settings.state.value?.glass
                    // Liquid Glass takes its colour from what is behind it, as on iOS; only a hand-picked tint changes that.
                    val own = glass?.preset == com.shivam.glasslauncher.ui.glass.ThemePreset.Liquid && s.themeSource != ThemeSource.Manual
                    if (glass != null && !own && glass.tintColor != tint) app.settings.setGlass(glass.copy(tintColor = tint, preset = if (glass.preset == com.shivam.glasslauncher.ui.glass.ThemePreset.Liquid) com.shivam.glasslauncher.ui.glass.ThemePreset.Custom else glass.preset))
                }
                val variant = when (s.iconStyle) {
                    IconStyle.Auto -> if (n) IconVariant.Dark else IconVariant.Light
                    IconStyle.Light -> IconVariant.Light
                    IconStyle.Dark -> IconVariant.Dark
                    IconStyle.Clear -> IconVariant.Clear
                    IconStyle.Tinted -> IconVariant.Tinted
                }
                app.icons.setStyle(variant, if (s.tintedIconColor != 0) s.tintedIconColor else accent)
            }
        }

        // Font.
        app.scope.launch {
            settings.state.filterNotNull().distinctUntilChanged { a, b ->
                a.fontId == b.fontId && a.fontShift == b.fontShift && a.numberFontId == b.numberFontId && a.numberShift == b.numberShift
            }.collect { s ->
                val (text, display, numbers) = withContext(Dispatchers.IO) {
                    Triple(
                        Fonts.family(app, s.fontId, s.fontShift), Fonts.family(app, s.fontId, s.fontShift, display = true),
                        s.numberFontId.ifEmpty { null }?.let { Fonts.family(app, it, s.numberShift, display = true) },
                    )
                }
                GlassRuntimeTheme.fontFamily = text
                GlassRuntimeTheme.displayFamily = display
                GlassRuntimeTheme.numberFamily = numbers
            }
        }

        // Bundled wallpaper: follow the system light/dark theme.
        app.scope.launch {
            combine(settings.state.filterNotNull(), _night) { s, n -> s to n }.collect { syncWallpaper() }
        }
    }

    private suspend fun syncWallpaper() = wallpaperLock.withLock {
        // Read inside the lock: a user apply may have completed while this emission was queued.
        val s = settings.flow.first()
        val id = s.wallpaperId ?: return@withLock
        if (!s.wallpaperAutoDark) return@withLock
        val want = if (_night.value) "dark" else "light"
        val current = withContext(Dispatchers.IO) { app.wallpaper.currentWallpaperId() }
        if (current != null && s.wallpaperSystemId > 0 && current != s.wallpaperSystemId) {
            settings.setWallpaperApplied(null, null, 0, false)
        } else if (shouldSwitchWallpaper(s.wallpaperSystemId, current, s.wallpaperApplied, want)) {
            applyWallpaperLocked(id, want, s.wallpaperLockToo, true, s.wallpaperEdit)
        }
    }

    /** Serialized application; preferences commit only after WallpaperManager succeeds. */
    suspend fun applyWallpaper(id: String, mode: String, lockToo: Boolean,
        auto: Boolean = false, adjustment: WallpaperEdit = WallpaperEdit()): Result<Unit> = wallpaperLock.withLock {
        applyWallpaperLocked(id, mode, lockToo, auto, adjustment)
    }

    private suspend fun applyWallpaperLocked(id: String, mode: String, lockToo: Boolean,
        auto: Boolean, adjustment: WallpaperEdit): Result<Unit> = withContext(Dispatchers.IO + NonCancellable) {
        // Once the system mutation starts, finish the local copy and preference transaction even
        // if the user leaves Settings. This job retains no Activity or UI bitmap.
        try {
            require(mode == "light" || mode == "dark")
            require(wallpapers.byId(id) != null) { "Wallpaper unavailable" }
            val bmp = wallpapers.loadFull(id, mode) ?: error("Wallpaper unavailable")
            val metrics = app.resources.displayMetrics
            val (width, height) = wallpaperOutputSize(metrics.widthPixels, metrics.heightPixels)
            val rendered = try { WallpaperRenderer.render(bmp, width, height, adjustment) } finally { bmp.recycle() }
            val systemId = try { app.wallpaper.setWallpaperBitmap(rendered, lockToo) } finally { rendered.recycle() }
            settings.setWallpaperApplied(id, mode, systemId, lockToo, auto, adjustment)
            Result.success(Unit)
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not set wallpaper $id", e)
            Result.failure(e)
        }
    }

    private fun paletteOf(snap: WallpaperSource.Snapshot): ThemePalette {
        snap.image?.let { img ->
            return try {
                val bmp = img.asAndroidBitmap()
                val px = IntArray(bmp.width * bmp.height)
                bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                PaletteExtractor.fromPixels(px, step = 3)
            } catch (e: Exception) {
                PaletteExtractor.DEFAULT
            }
        }
        val colors: WallpaperColors = try {
            WallpaperManager.getInstance(app).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
        } catch (e: Exception) {
            null
        } ?: return PaletteExtractor.DEFAULT
        return PaletteExtractor.fromWallpaperColors(
            colors.primaryColor.toArgb(),
            colors.secondaryColor?.toArgb(),
            colors.tertiaryColor?.toArgb(),
            colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0,
        )
    }

    companion object {
        private const val TAG = "GlassPolish"
        fun isNight(c: Configuration) = (c.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }
}
