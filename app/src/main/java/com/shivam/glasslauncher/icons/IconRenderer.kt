package com.shivam.glasslauncher.icons

import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.shivam.glasslauncher.data.AppEntry
import com.shivam.glasslauncher.ui.glass.GlassShape
import com.shivam.glasslauncher.ui.glass.superellipseRectPath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CompletableDeferred

/**
 * Renders app icons: icon-pack drawable if mapped; otherwise the app's own icon masked to an
 * iOS-style squircle (superellipse n=5), themed with the pack's iconback/mask/upon when present.
 * Results are cached; [generation] changes when the pack changes so UI reloads.
 */
class IconRenderer(private val context: Context, private val scope: CoroutineScope) {

    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val cache = object : LruCache<String, ImageBitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    private val _generation = MutableStateFlow(0)
    val generation: StateFlow<Int> = _generation.asStateFlow()
    @Volatile private var currentPackName = ""

    /**
     * What has to be known before the first icon is drawn. Settings load one by one after a cold start (HyperOS
     * ends Glass on every "Clear all"), and drawing early showed plain icons that then changed one after another.
     */
    private val waitingFor = hashSetOf("pack", "style", "greyscale", "shape", "overrides")
    private val ready = CompletableDeferred<Unit>()

    private fun known(what: String) = synchronized(waitingFor) {
        waitingFor -= what
        if (waitingFor.isEmpty()) ready.complete(Unit)
    }

    fun setIconPack(packageName: String) {
        val same = packageName == currentPackName
        currentPackName = packageName
        known("pack")
        if (same) return
        cache.evictAll()
        _generation.value++
    }

    @Volatile private var variant = IconVariant.Light
    @Volatile private var tintColor = Color.WHITE
    @Volatile private var overrides: Map<String, IconOverride> = emptyMap()
    @Volatile var customDir: java.io.File? = null
    private val packs = HashMap<String, IconPack?>()

    /** Icon style (Phase 4): which variant of pack artwork to use, and the tinted glyph colour. */
    fun setStyle(variant: IconVariant, tintColor: Int) {
        // The colour only shows on tinted icons; the accent settling after a start must not redraw the others.
        val tint = if (variant == IconVariant.Tinted) tintColor else Color.WHITE
        val same = variant == this.variant && tint == this.tintColor
        this.variant = variant
        this.tintColor = tint
        known("style")
        if (same) return
        cache.evictAll()
        _generation.value++
    }

    @Volatile private var greyscale = false

    fun setGreyscale(on: Boolean) {
        val same = on == greyscale
        greyscale = on
        known("greyscale")
        if (same) return
        cache.evictAll()
        _generation.value++
    }

    @Volatile private var shape = IconShape.Squircle

    /** Adaptive icon shape (Phase 5, Settings → Appearance → Icons). */
    fun setShape(shape: IconShape) {
        val same = shape == this.shape
        this.shape = shape
        known("shape")
        if (same) return
        cache.evictAll()
        _generation.value++
    }

    /** The Clock app's icon tells the time, unless another picture was picked for it or the icons are one-coloured. */
    fun isLiveClock(entry: AppEntry): Boolean =
        entry.component.packageName in com.shivam.glasslauncher.overlay.island.IslandClassifier.CLOCK_PACKAGES &&
            overrides[entry.key] == null && !greyscale && shape == IconShape.Squircle && (variant == IconVariant.Light || variant == IconVariant.Dark)

    /** Outline of the current [IconShape] for a [size]-px icon. */
    private fun shapePath(size: Float): android.graphics.Path = when (shape) {
        IconShape.Squircle -> superellipseRectPath(size, size, size * GlassShape.ICON_CORNER, GlassShape.ICON_EXPONENT)
        IconShape.Circle -> android.graphics.Path().apply { addCircle(size / 2f, size / 2f, size / 2f, android.graphics.Path.Direction.CW) }
        IconShape.RoundedSquare -> superellipseRectPath(size, size, size * 0.22f, 2f)
        IconShape.Teardrop -> android.graphics.Path().apply {
            val r = size / 2f
            val small = size * 0.16f
            addRoundRect(0f, 0f, size, size, floatArrayOf(r, r, r, r, small, small, r, r), android.graphics.Path.Direction.CW)
        }
    }

    /** Per-app icons chosen with long-press → Edit Icon. */
    fun setOverrides(map: Map<String, IconOverride>) {
        val same = map == overrides
        overrides = map
        known("overrides")
        if (same) return
        cache.evictAll()
        _generation.value++
    }

    /** Any installed pack, parsed once and cached. Call off the main thread. */
    fun loadPack(packageName: String): IconPack? = synchronized(packs) {
        packs.getOrPut(packageName) { IconPack.load(context, packageName) }
    }

    /** A pack drawable rendered the way the home screen would show it (current variant). */
    fun renderPackIcon(packageName: String, drawable: String, size: Int): ImageBitmap? {
        val pd = loadPack(packageName)?.named(drawable, context.resources.displayMetrics.densityDpi, variant) ?: return null
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        drawPack(Canvas(out), pd, size)
        return out.asImageBitmap()
    }

    @Volatile private var today = java.time.LocalDate.now()

    /** Calendar icons show the date, so they are drawn again when it changes. */
    fun checkDay() {
        val now = java.time.LocalDate.now()
        if (now == today) return
        today = now
        _generation.value++
    }

    fun invalidatePackage(pkg: String?) {
        synchronized(packs) { if (pkg == null) packs.clear() else packs.remove(pkg) }
        if (pkg == null) installs.clear() else installs.remove(pkg)
        if (pkg == null) cache.evictAll() else {
            cache.snapshot().keys.filter { it.contains(pkg) }.forEach { cache.remove(it) }
        }
        _generation.value++
    }

    /** Called when the UI is hidden: keeps about a quarter of the LRU (the recent, on-screen icons). */
    fun trimCache() = cache.trimToSize(cache.maxSize() / 4)

    fun cached(entry: AppEntry, sizePx: Int): ImageBitmap? = cache.get(cacheKey(entry, sizePx))

    suspend fun icon(entry: AppEntry, sizePx: Int): ImageBitmap {
        val key = cacheKey(entry, sizePx)
        cache.get(key)?.let { return it }
        loading.update { it + 1 }
        try {
            withTimeoutOrNull(3000) { ready.await() }
            return withContext(Dispatchers.Default) {
                // Kept on the GPU only: a software bitmap stays in RAM and is uploaded as a second copy to be drawn.
                val file = diskFile(entry, sizePx)
                val saved = if (file.exists()) BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.HARDWARE }) else null
                val bmp = (saved ?: render(entry, sizePx).let { soft ->
                    val hard = soft.copy(Bitmap.Config.HARDWARE, false)
                    scope.launch(Dispatchers.IO) { save(soft, file); if (hard != null) soft.recycle() }
                    hard ?: soft
                }).asImageBitmap()
                cache.put(cacheKey(entry, sizePx), bmp)
                bmp
            }
        } finally { loading.update { it - 1 } }
    }

    private val loading = MutableStateFlow(0)

    /** Returns once no icon is being drawn or read. */
    suspend fun settled() { loading.first { it == 0 } }

    // --- finished icons on disk, so a restart shows them at once and doesn't even parse the pack ---

    private val diskDir by lazy {
        java.io.File(context.cacheDir, "icons").apply {
            mkdirs()
            // Old looks and old app versions are never asked for again: keep the newest.
            listFiles()?.takeIf { it.size > 1200 }?.sortedBy { it.lastModified() }?.dropLast(600)?.forEach { it.delete() }
        }
    }
    private val installs = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Android gives every install or update of an app a new folder, so this changes whenever its artwork can. */
    private fun install(pkg: String): String = if (pkg.isEmpty()) "" else installs.getOrPut(pkg) {
        try { context.packageManager.getApplicationInfo(pkg, 0).sourceDir } catch (_: Exception) { "" }
    }

    /** Named after everything that decides how the icon looks, Glass's own version included. */
    private fun diskFile(entry: AppEntry, size: Int): java.io.File {
        val o = overrides[entry.key]
        val look = listOf(
            entry.key, entry.info.applicationInfo.sourceDir, size, context.resources.displayMetrics.densityDpi, currentPackName, install(currentPackName),
            variant, tintColor, greyscale, shape, o, install((o as? IconOverride.Pack)?.packageName.orEmpty()), install(context.packageName),
            // ponytail: by name, so a restart needn't parse the pack; a dated icon for an app not called "calendar" would go stale
            if (entry.key.contains("calendar", ignoreCase = true)) today else null,
        ).joinToString("|")
        return java.io.File(diskDir, java.security.MessageDigest.getInstance("SHA-1").digest(look.toByteArray()).joinToString("") { "%02x".format(it) })
    }

    private fun save(bmp: Bitmap, to: java.io.File) {
        val tmp = java.io.File(to.path + ".tmp")
        try {
            val ok = tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (!ok || !tmp.renameTo(to)) tmp.delete()
        } catch (_: Exception) { tmp.delete() }
    }

    private fun cacheKey(entry: AppEntry, sizePx: Int) = "${entry.key}#$sizePx#${_generation.value}"

    private fun render(entry: AppEntry, size: Int): Bitmap {
        val density = context.resources.displayMetrics.densityDpi
        val p = currentPackName.ifEmpty { null }?.let(::loadPack)
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val overridden = overrides[entry.key]?.let { renderOverride(canvas, it, size, density) } ?: false
        val mapped = if (overridden || p == null) null else fromPack(p, entry, density)
        if (overridden) {
            drawPackRim(canvas, out, size)
        } else if (mapped != null) {
            drawPack(canvas, mapped, size)
            drawPackRim(canvas, out, size)
        } else {
            val raw = try { entry.info.getIcon(density) } catch (e: Exception) { null }
                ?: context.packageManager.defaultActivityIcon
            when {
                // On iOS an app without a themed icon fills the tile like any other; the pack's own backing
                // shrinks it inside a ring. The other shapes keep the pack's look.
                p != null && p.hasBack && shape != IconShape.Squircle -> {
                    renderThemed(canvas, raw, p, entry.component.hashCode(), size, density)
                    maskToSquircle(out)
                }
                variant == IconVariant.Clear -> renderGlyph(canvas, raw, size, Color.WHITE, clear = true)
                variant == IconVariant.Tinted -> renderGlyph(canvas, raw, size, tintColor, clear = false)
                else -> { renderSquircle(canvas, raw, size); drawGlassFinish(canvas, size) }
            }
        }
        if (entry.isWorkProfile) {
            val badged = context.packageManager.getUserBadgedIcon(BitmapDrawable(context.resources, out), entry.user)
            val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            drawDrawable(Canvas(b), badged, 0, 0, size, size)
            return grey(b)
        }
        return grey(out)
    }

    private fun fromPack(p: IconPack, entry: AppEntry, density: Int): PackDrawable? =
        (if (p.packageName == ONEPRO) PREFERRED[entry.component.packageName]?.let { p.named(it, density, variant) } else null)
            ?: p.iconFor(entry.component, density, variant)
            ?: BEST_MATCH[entry.component.packageName]?.let { p.named(it, density, variant) }

    /** An app's own icon as the two layers it is made of, each [LAYER_ROOM] times its size so it can be moved. No [back]: a dark tile. */
    class Layers(val key: String, val back: Bitmap?, val front: Bitmap)

    // Few icons need it: pictures (icon packs, old icons, picked ones) have no layers.
    private val layered = LruCache<String, Any>(24)

    /** The layers of [entry]'s icon, or null if it is one flat picture. */
    suspend fun layers(entry: AppEntry, sizePx: Int): Layers? {
        val key = cacheKey(entry, sizePx)
        layered.get(key)?.let { return it as? Layers }
        ready.await()
        return withContext(Dispatchers.Default) {
            val made = try { makeLayers(key, entry, sizePx) } catch (_: Exception) { null }
            layered.put(key, made ?: Unit)
            made
        }
    }

    private fun makeLayers(key: String, entry: AppEntry, size: Int): Layers? {
        if (shape != IconShape.Squircle || greyscale || entry.isWorkProfile || overrides[entry.key] != null) return null
        if (variant != IconVariant.Light && variant != IconVariant.Dark) return null
        val density = context.resources.displayMetrics.densityDpi
        if (currentPackName.ifEmpty { null }?.let(::loadPack)?.let { fromPack(it, entry, density) } != null) return null
        val icon = entry.info.getIcon(density) as? AdaptiveIconDrawable ?: return null
        val room = (size * (LAYER_ROOM - 1f) / 2f).toInt()
        fun onGpu(b: Bitmap) = b.copy(Bitmap.Config.HARDWARE, false).also { b.recycle() }
        if (variant == IconVariant.Dark) darkLogo(icon, size, room)?.let { return Layers(key, null, onGpu(it)) }
        val front = icon.foreground ?: return null
        val back = icon.background?.let { layer(it, size, room) } ?: Bitmap.createBitmap(size + 2 * room, size + 2 * room, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        return Layers(key, onGpu(back), onGpu(layer(front, size, room)))
    }

    /** A layer of an adaptive icon as a [size]-px icon shows it, with [room] px more on every side. */
    private fun layer(d: Drawable, size: Int, room: Int): Bitmap {
        val inset = (size * 0.25f).toInt()
        return Bitmap.createBitmap(size + 2 * room, size + 2 * room, Bitmap.Config.ARGB_8888).also {
            drawDrawable(Canvas(it), d, room - inset, room - inset, room + size + inset, room + size + inset)
        }
    }

    private fun grey(src: Bitmap): Bitmap {
        if (!greyscale) return src
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src, 0f, 0f, Paint().apply { colorFilter = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setSaturation(0f) }) })
        return out
    }

    private fun renderOverride(canvas: Canvas, o: IconOverride, size: Int, density: Int): Boolean = when (o) {
        is IconOverride.Pack -> {
            val pd = loadPack(o.packageName)?.named(o.drawable, density, variant)
            if (pd != null) drawPack(canvas, pd, size)
            pd != null
        }
        is IconOverride.Custom -> {
            val f = customDir?.let { java.io.File(it, o.file) }
            val bmp = f?.takeIf { it.exists() }?.let { android.graphics.BitmapFactory.decodeFile(it.path) }
            if (bmp != null) {
                canvas.save()
                canvas.clipPath(shapePath(size.toFloat()))
                canvas.drawBitmap(bmp, null, android.graphics.Rect(0, 0, size, size), Paint(Paint.FILTER_BITMAP_FLAG))
                canvas.restore()
            }
            bmp != null
        }
    }

    /** Pack artwork; a tinted glyph goes on our own dark glass tile, coloured with the tint colour. */
    private fun drawPack(canvas: Canvas, pd: PackDrawable, size: Int) {
        if (pd.variant != IconVariant.Tinted) {
            val art = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            drawDrawable(Canvas(art), pd.drawable, 0, 0, size, size)
            canvas.drawBitmap(refitTile(art), 0f, 0f, null)
            return
        }
        val s = size.toFloat()
        canvas.save()
        canvas.clipPath(shapePath(s))
        canvas.drawPaint(Paint().apply {
            shader = android.graphics.LinearGradient(0f, 0f, 0f, s, 0xFF303136.toInt(), 0xFF111113.toInt(), android.graphics.Shader.TileMode.CLAMP)
        })
        canvas.restore()
        val glyph = pd.drawable.mutate()
        glyph.colorFilter = android.graphics.PorterDuffColorFilter(tintColor, PorterDuff.Mode.SRC_IN)
        drawDrawable(canvas, glyph, 0, 0, size, size)
        glyph.colorFilter = null
    }

    /**
     * iOS Clear and Tinted for the app's own icon: its mark as a one-colour glyph on a glass or dark
     * tile. Uses the Android 13 monochrome layer when the app ships one, otherwise the foreground (or
     * the whole legacy icon) with its brightness kept as shading, so logos keep their inner detail.
     */
    private fun renderGlyph(canvas: Canvas, icon: Drawable, size: Int, color: Int, clear: Boolean) {
        val s = size.toFloat()
        val clip = shapePath(s)
        canvas.save()
        canvas.clipPath(clip)
        canvas.drawPaint(Paint().apply {
            shader = if (clear) android.graphics.LinearGradient(0f, 0f, 0f, s, 0x59FFFFFF, 0x26FFFFFF, android.graphics.Shader.TileMode.CLAMP)
            else android.graphics.LinearGradient(0f, 0f, 0f, s, 0xFF2B2B2F.toInt(), 0xFF0F0F11.toInt(), android.graphics.Shader.TileMode.CLAMP)
        })
        val glyph = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val gc = Canvas(glyph)
        val adaptive = icon as? AdaptiveIconDrawable
        val mono = if (adaptive != null && android.os.Build.VERSION.SDK_INT >= 33) adaptive.monochrome else null
        val inset = (size * 0.25f).toInt()
        when {
            mono != null -> drawDrawable(gc, mono, -inset, -inset, size + inset, size + inset)
            adaptive?.foreground != null -> drawDrawable(gc, adaptive.foreground, -inset, -inset, size + inset, size + inset)
            else -> { val pad = (size * 0.16f).toInt(); drawDrawable(gc, icon, pad, pad, size - pad, size - pad) }
        }
        toGlyph(glyph, color, shaded = mono == null)
        canvas.drawBitmap(glyph, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        canvas.restore()
        if (clear) canvas.drawPath(Path(clip), Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = (s * 0.02f).coerceAtLeast(1f); this.color = 0x66FFFFFF
        })
    }

    /** Paints every visible pixel [color]; when [shaded], darker pixels fade so detail survives. */
    private fun toGlyph(bmp: Bitmap, color: Int, shaded: Boolean) {
        val w = bmp.width; val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val rgb = color and 0xFFFFFF
        for (i in px.indices) {
            val c = px[i]
            val a = c ushr 24
            if (a == 0) continue
            val k = if (shaded) 0.3f + 0.7f * (0.2126f * Color.red(c) + 0.7152f * Color.green(c) + 0.0722f * Color.blue(c)) / 255f else 1f
            px[i] = ((a * k).toInt() shl 24) or rgb
        }
        bmp.setPixels(px, 0, w, 0, 0, w, h)
    }

    /** Adaptive icons: background + foreground layers expanded so the 72/108 safe zone fills the squircle. */
    private fun renderSquircle(canvas: Canvas, icon: Drawable, size: Int) {
        val clip = shapePath(size.toFloat())
        canvas.save()
        canvas.clipPath(clip)
        if (icon is AdaptiveIconDrawable && variant == IconVariant.Dark && renderDarkAdaptive(canvas, icon, size)) {
            // drawn in the iOS dark appearance
        } else if (icon is AdaptiveIconDrawable) {
            val inset = (size * 0.25f).toInt()
            icon.background?.let { drawDrawable(canvas, it, -inset, -inset, size + inset, size + inset) }
                ?: canvas.drawColor(Color.WHITE)
            icon.foreground?.let { drawDrawable(canvas, it, -inset, -inset, size + inset, size + inset) }
        } else {
            val art = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            drawDrawable(Canvas(art), icon, 0, 0, size, size)
            val tile = solidTileBounds(art)
            if (tile != null) {
                // Old-style icon that is itself a filled tile (HyperOS Camera, Gallery, Music) inside
                // transparent padding: crop to it and fill the squircle edge to edge, overscanned a
                // little so its own rounded corners fall outside our shape.
                val over = size * 0.04f
                canvas.drawBitmap(art, tile, android.graphics.RectF(-over, -over, size + over, size + over), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            } else {
                // Odd-shaped artwork on a white tile, like iOS does; white artwork needs a dark one to be seen.
                val stats = ColourStats.of(art)
                val white = stats.luminance > 0.85f && stats.saturation < 0.12f
                val ink = stats.luminance < 0.3f && stats.saturation < 0.25f
                canvas.drawColor(if (stats.coverage > 0f && (white || variant == IconVariant.Dark && !ink)) 0xFF1D1D20.toInt() else Color.WHITE)
                val pad = (size * 0.14f).toInt()
                drawDrawable(canvas, icon, pad, pad, size - pad, size - pad)
            }
        }
        canvas.restore()
    }

    /**
     * iOS 26 dark appearance for an app's own adaptive icon, logo shape untouched: the logo moves
     * onto a dark glass tile. A light logo designed for a coloured background is filled with that
     * background (LinkedIn's "in" stays blue, Instagram's glyph keeps its gradient); a colourful logo
     * on a white background goes on as is (Gmail), with dark ink turned white. Icons that are
     * already dark are left alone (returns false).
     */
    private fun renderDarkAdaptive(canvas: Canvas, icon: AdaptiveIconDrawable, size: Int): Boolean {
        val glyph = darkLogo(icon, size, 0) ?: return false
        canvas.drawPaint(Paint().apply { shader = darkTile(size.toFloat()) })
        canvas.drawBitmap(glyph, 0f, 0f, null)
        return true
    }

    fun darkTile(size: Float): android.graphics.Shader =
        android.graphics.LinearGradient(0f, 0f, 0f, size, 0xFF2B2C31.toInt(), 0xFF0B0B0D.toInt(), android.graphics.Shader.TileMode.CLAMP)

    /** The logo for the dark tile, with [room] px around the icon; null if the icon stays as it is. */
    private fun darkLogo(icon: AdaptiveIconDrawable, size: Int, room: Int): Bitmap? {
        val bgLayer = icon.background ?: return null
        val fgLayer = icon.foreground ?: return null
        val bgStats = ColourStats.of(layer(bgLayer, size, 0))
        if (bgStats.luminance < 0.18f) return null
        val fgStats = ColourStats.of(layer(fgLayer, size, 0))
        // A foreground covering most of the icon is a tile of its own (Tumbledry), not a logo.
        if (fgStats.coverage > 0.6f) return null
        val bg = layer(bgLayer, size, room)
        val fg = layer(fgLayer, size, room)
        val glyph = Bitmap.createBitmap(fg.width, fg.height, Bitmap.Config.ARGB_8888)
        val gc = Canvas(glyph)
        gc.drawBitmap(fg, 0f, 0f, null)
        when {
            // White/grey logo on a coloured background: paint the logo with that background.
            fgStats.saturation < 0.18f && fgStats.luminance > 0.6f && bgStats.saturation >= 0.18f ->
                gc.drawBitmap(bg, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN) })
            // Dark ink on a light background would vanish on the dark tile: make it white.
            fgStats.luminance < 0.3f && fgStats.saturation < 0.25f ->
                gc.drawColor(Color.WHITE, PorterDuff.Mode.SRC_IN)
        }
        return glyph
    }

    /** Average saturation and luminance of the visible pixels of a layer, and how much of it they cover (sampled). */
    private class ColourStats(val saturation: Float, val luminance: Float, val coverage: Float) {
        companion object {
            fun of(bmp: Bitmap): ColourStats {
                val step = (bmp.width / 24).coerceAtLeast(1)
                var n = 0; var total = 0; var sat = 0f; var lum = 0f
                val hsv = FloatArray(3)
                for (y in 0 until bmp.height step step) for (x in 0 until bmp.width step step) {
                    val c = bmp.getPixel(x, y)
                    total++
                    if ((c ushr 24) < 128) continue
                    Color.colorToHSV(c, hsv)
                    sat += hsv[1] * hsv[2]
                    lum += (0.2126f * Color.red(c) + 0.7152f * Color.green(c) + 0.0722f * Color.blue(c)) / 255f
                    n++
                }
                return if (n == 0) ColourStats(0f, 0f, 0f) else ColourStats(sat / n, lum / n, n.toFloat() / total)
            }
        }
    }

    /**
     * Bounds of the visible art when it is a filled tile (opaque at the middle of each edge of its
     * bounding box and at its centre), else null for free-form logos. Needs the art to cover at
     * least 60% of the width, so small glyphs are never blown up.
     */
    private fun solidTileBounds(art: Bitmap): android.graphics.Rect? {
        val w = art.width; val h = art.height
        val px = IntArray(w * h)
        art.getPixels(px, 0, w, 0, 0, w, h)
        var l = w; var t = h; var r = -1; var b = -1
        for (y in 0 until h) for (x in 0 until w) {
            if ((px[y * w + x] ushr 24) > 40) { if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > b) b = y }
        }
        if (r < 0 || (r - l + 1) < w * 0.6f || (b - t + 1) < h * 0.6f) return null
        fun opaque(x: Int, y: Int) = (px[y.coerceIn(0, h - 1) * w + x.coerceIn(0, w - 1)] ushr 24) > 200
        val cx = (l + r) / 2; val cy = (t + b) / 2; val inset = 2
        val solid = opaque(cx, cy) && opaque(l + inset, cy) && opaque(r - inset, cy) && opaque(cx, t + inset) && opaque(cx, b - inset)
        return if (solid) android.graphics.Rect(l, t, r + 1, b + 1) else null
    }

    /**
     * Pack tiles are often rounder than iOS icons. With the default shape, the tile is laid over a slightly
     * larger copy of itself, whose edges fill the corners, and cut to the iOS outline. Circles and free-form
     * logos, which that copy can't fill, keep the pack's own shape.
     */
    private fun refitTile(art: Bitmap): Bitmap {
        if (shape != IconShape.Squircle) return art
        val tile = solidTileBounds(art) ?: return art
        val inX = (tile.width() * TILE_CORNER).toInt(); val inY = (tile.height() * TILE_CORNER).toInt()
        val filled = listOf(tile.left + inX, tile.right - 1 - inX).all { x ->
            listOf(tile.top + inY, tile.bottom - 1 - inY).all { y -> (art.getPixel(x, y) ushr 24) > 200 }
        }
        if (!filled) return art
        val s = art.width.toFloat()
        val out = Bitmap.createBitmap(art.width, art.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val full = android.graphics.RectF(0f, 0f, s, s)
        c.drawBitmap(art, tile, android.graphics.RectF(full).apply { inset(-s * TILE_GROW, -s * TILE_GROW) }, p)
        c.drawBitmap(art, tile, full, p)
        maskToSquircle(out)
        return out
    }

    private fun renderThemed(canvas: Canvas, icon: Drawable, pack: IconPack, seed: Int, size: Int, density: Int) {
        pack.backFor(seed, density, variant)?.let { drawDrawable(canvas, it, 0, 0, size, size) }
        // icon scaled by the pack factor, punched out by the mask
        val layer = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val lc = Canvas(layer)
        val s = (size * pack.scale).toInt()
        val o = (size - s) / 2
        if (icon is AdaptiveIconDrawable) {
            val tmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
            renderSquircle(Canvas(tmp), icon, s)
            lc.drawBitmap(tmp, o.toFloat(), o.toFloat(), null)
        } else {
            drawDrawable(lc, icon, o, o, o + s, o + s)
        }
        pack.mask(density)?.let { mask ->
            val maskBmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            drawDrawable(Canvas(maskBmp), mask, 0, 0, size, size)
            lc.drawBitmap(maskBmp, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) })
        }
        canvas.drawBitmap(layer, 0f, 0f, null)
        pack.upon(density)?.let { drawDrawable(canvas, it, 0, 0, size, size) }
    }

    /**
     * iOS 26-style glass over an app's own icon, logo and colours untouched: a sheen across the top,
     * a faint shade at the bottom for depth, and a specular rim lit from the top-left that runs
     * faint along the sides and glints again at the bottom-right.
     */
    /** iOS lights only the top and bottom edges of an icon, with a hairline; its face stays flat. */
    private fun drawGlassFinish(canvas: Canvas, size: Int) = glassFinish(size).let { (rim, paint) -> canvas.drawPath(rim, paint) }

    fun glassFinish(size: Int): Pair<Path, Paint> {
        val s = size.toFloat()
        val w = rimWidth(s)
        return shapePath(s - w).apply { offset(w / 2f, w / 2f) } to Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = w
            shader = rimLight(s)
        }
    }

    fun outline(size: Int): Path = shapePath(size.toFloat())

    private fun rimWidth(s: Float) = (s * 0.0085f).coerceAtLeast(1f)

    private fun rimLight(s: Float) = android.graphics.LinearGradient(0f, 0f, 0f, s,
        intArrayOf(0x80FFFFFF.toInt(), 0x1FFFFFFF, 0x00FFFFFF, 0x00FFFFFF, 0x14FFFFFF, 0x5CFFFFFF),
        floatArrayOf(0f, 0.1f, 0.28f, 0.75f, 0.92f, 1f), android.graphics.Shader.TileMode.CLAMP)

    /**
     * The same specular rim for icon-pack tiles, which come in the pack's own shape: the outline is the
     * artwork minus a slightly smaller copy of itself. Free-form logos without a tile are left alone.
     */
    private fun drawPackRim(canvas: Canvas, art: Bitmap, size: Int) {
        val tile = solidTileBounds(art) ?: return
        val s = size.toFloat()
        val w = rimWidth(s)
        val rim = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(rim)
        c.drawBitmap(art, 0f, 0f, null)
        val inner = android.graphics.RectF(tile).apply { inset(w, w) }
        c.drawBitmap(art, tile, inner, Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) })
        c.drawPaint(Paint().apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            shader = rimLight(s)
        })
        canvas.drawBitmap(rim, 0f, 0f, null)
        rim.recycle()
    }

    private fun maskToSquircle(bmp: Bitmap) {
        val size = bmp.width.toFloat()
        val c = Canvas(bmp)
        val path = shapePath(size)
        path.toggleInverseFillType()
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) })
    }

    private fun drawDrawable(canvas: Canvas, d: Drawable, l: Int, t: Int, r: Int, b: Int) {
        val old = d.copyBounds()
        d.setBounds(l, t, r, b)
        d.draw(canvas)
        d.bounds = old
    }

    /** Renders an arbitrary drawable (e.g. a shortcut icon) into the squircle. */
    fun renderShortcut(drawable: Drawable?, size: Int): ImageBitmap? {
        drawable ?: return null
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        renderSquircle(Canvas(out), drawable, size)
        return out.asImageBitmap()
    }

    /**
     * A shortcut as an iOS action button: its symbol in white, to go on a clear disc. A person, or artwork that
     * isn't a symbol on a plain background, stays a picture cut to a circle.
     */
    fun renderAction(info: android.content.pm.ShortcutInfo, drawable: Drawable?, size: Int): ActionIcon? {
        drawable ?: return null
        val person = !info.categories.isNullOrEmpty() // Chats carry a share category, actions none.
        val inset = size / 4
        val art = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(art)
        if (drawable is AdaptiveIconDrawable) listOfNotNull(drawable.background, drawable.foreground).forEach { drawDrawable(c, it, -inset, -inset, size + inset, size + inset) }
        else drawDrawable(c, drawable, 0, 0, size, size)
        if (!person) symbol(art)?.let { return ActionIcon(it.asImageBitmap(), symbol = true) }
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val o = Canvas(out)
        o.clipPath(Path().apply { addCircle(size / 2f, size / 2f, size / 2f, Path.Direction.CW) })
        o.drawBitmap(art, 0f, 0f, null)
        return ActionIcon(out.asImageBitmap(), symbol = false)
    }

    /** A [symbol] is white with room around it, to be tinted like text; anything else is a round picture. */
    class ActionIcon(val image: ImageBitmap, val symbol: Boolean)

    /** The mark of [art] in white, made from how far each pixel is from the background around it; null if that isn't one colour. */
    private fun symbol(art: Bitmap): Bitmap? {
        val s = art.width
        val px = IntArray(s * s).also { art.getPixels(it, 0, s, 0, 0, s, s) }
        val edge = (0 until 16).map { i ->
            val a = i * Math.PI / 8
            px[(s / 2 + s * 0.4 * Math.sin(a)).toInt() * s + (s / 2 + s * 0.4 * Math.cos(a)).toInt()]
        }
        fun apart(a: Int, b: Int) = maxOf(
            kotlin.math.abs(Color.red(a) - Color.red(b)), kotlin.math.abs(Color.green(a) - Color.green(b)), kotlin.math.abs(Color.blue(a) - Color.blue(b)))
        val solid = edge.filter { it ushr 24 > 200 }
        val ground = if (solid.size >= 8) solid.sortedBy { Color.luminance(it) }[solid.size / 2] else null
        if (ground != null && solid.count { apart(it, ground) < 40 } < 12) return null
        val inside = (s * 0.4f).let { it * it }
        fun strength(i: Int): Float {
            val dx = i % s - s / 2; val dy = i / s - s / 2
            if (dx * dx + dy * dy > inside) return 0f
            return (px[i] ushr 24) / 255f * if (ground == null) 1f else apart(px[i], ground) / 255f
        }
        val most = px.indices.maxOf(::strength)
        if (most < 0.15f) return null
        var marked = 0
        val white = IntArray(px.size) { i ->
            val k = (strength(i) / most * 1.4f).coerceAtMost(1f)
            if (k > 0.5f) marked++
            ((k * 255).toInt() shl 24) or 0xFFFFFF
        }
        if (marked < px.size * 0.01f || marked > px.size * 0.35f) return null
        return Bitmap.createBitmap(white, s, s, Bitmap.Config.ARGB_8888)
    }

    companion object {
        const val LAYER_ROOM = 1.16f
        private const val TILE_GROW = 0.1f
        /** Where the outline's corner (7.3% in, on the diagonal) falls on the tile before it is grown. */
        private const val TILE_CORNER = 0.5f - (0.5f - 0.073f) / (1f + 2 * TILE_GROW)

        /** Apps the selected pack doesn't map, matched by hand to the closest drawable in OnePro Dark. */
        private const val ONEPRO = "com.eatos.onedarkpro"
        /**
         * OnePro Dark ships several recolours per app; these are the ones that read best on liquid glass
         * (silver gear, true-colour Drive, blue Files, orange Calculator, crisp Amazon smile, blue-hand Clock).
         */
        private val PREFERRED = mapOf(
            "com.android.settings" to "settings_alt_07",
            "com.google.android.apps.docs" to "drive_alt_01",
            "com.mi.android.globalFileexplorer" to "my_files_alt_01",
            "com.miui.calculator" to "calculator_alt_04",
            "in.amazon.mShop.android.shopping" to "amazon_alt_01",
            "com.android.deskclock" to "clock_alt_01",
        )
        private val BEST_MATCH = mapOf("in.swiggy.android.toing" to "swiggy")
    }
}
