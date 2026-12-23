package com.shivam.glasslauncher.polish

import android.app.WallpaperManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.util.AtomicFile
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.content.FileProvider
import androidx.core.graphics.drawable.toBitmap
import androidx.datastore.preferences.core.edit
import com.shivam.glasslauncher.GlassApp
import com.shivam.glasslauncher.backup.BackupCodec
import com.shivam.glasslauncher.backup.BackupData
import com.shivam.glasslauncher.backup.BackupFormatException
import com.shivam.glasslauncher.backup.BackupManager
import com.shivam.glasslauncher.backup.PrefEntry
import com.shivam.glasslauncher.backup.entries
import com.shivam.glasslauncher.backup.put
import com.shivam.glasslauncher.data.AppItem
import com.shivam.glasslauncher.data.settingsStore
import com.shivam.glasslauncher.icons.IconOverride
import com.shivam.glasslauncher.icons.IconOverrideStore
import com.shivam.glasslauncher.overlay.overlayStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File

/** Icons, glass, clock, fonts, colours and wallpaper kept under one name. The name is part of the file's. */
data class Look(val id: String) {
    val name get() = id.substringAfter('-').ifBlank { "Look" }

    companion object {
        fun of(name: String, millis: Long) = Look("$millis-${clean(name)}")
        fun clean(name: String) = name.filter { it.isLetterOrDigit() || it == ' ' }.trim().replace(Regex(" +"), " ").take(30).ifEmpty { "Look" }
    }
}

/** The settings a look holds. A look can come from someone else, so nothing outside this list is ever written, nor a value of the wrong kind. */
internal object LookKeys {
    private val floats = mapOf(
        "glass_blur" to 0f..80f, "glass_tint_opacity" to 0f..1f, "glass_edge" to 0f..2f, "glass_refraction" to 0f..2f, "glass_rim" to 0f..80f,
        "glass_chroma" to 0f..2f, "glass_widget_radius" to 0f..80f, "glass_app_widget_opacity" to 0f..1f,
        "ap_icon_scale" to 0.5f..1.6f, "ap_dock_scale" to 0.5f..1.6f, "ap_label_size" to 6f..24f, "clock_weight" to 1f..60f, "home_clock_weight" to 1f..60f,
    )
    private val kinds = mapOf(
        "settings" to mapOf(
            "f" to "glass_blur glass_tint_opacity glass_edge glass_refraction glass_rim glass_chroma glass_widget_radius glass_app_widget_opacity ap_icon_scale ap_dock_scale ap_label_size",
            "i" to "glass_tint",
            "b" to "glass_wallpaper_backdrop glass_tilt glass_liquid show_labels ap_dock_glass ap_two_line ap_drawer_labels ap_folder_labels ap_immersive_folders wallpaper_parallax home_blur darker_pages greyscale_icons",
            "s" to "glass_variant glass_tone glass_roles glass_preset icon_pack ap_icon_shape",
        ),
        "polish" to mapOf("i" to "tinted_icon_color manual_accent manual_tint font_shift number_font_shift", "s" to "icon_style theme_source font_id number_font_id"),
        "overlays" to mapOf("f" to "clock_weight home_clock_weight", "s" to "clock_shape clock_color home_clock_shape home_clock_color"),
    ).mapValues { (_, byType) -> byType.flatMap { (type, names) -> names.split(' ').map { it to type } }.toMap() }

    val stores get() = kinds.keys
    fun names(store: String): Set<String> = kinds[store].orEmpty().keys
    fun only(store: String, entries: List<PrefEntry>): List<PrefEntry> = entries.filter { e ->
        kinds[store]?.get(e.name) == e.type && (e.value !is Float || e.value in floats.getValue(e.name))
    }
}

/** Saves how Glass looks, and puts it on again: `files/looks/<id>.json` in the backup's format, with a small picture next to it. */
class Looks(private val app: GlassApp) {
    private val dir get() = File(app.filesDir, "looks").apply { mkdirs() }
    private val last get() = File(dir, "last")
    private fun file(look: Look) = File(dir, look.id + JSON)
    private fun picture(look: Look) = File(dir, look.id + ".webp")
    private val turn = Mutex()

    private val _all = MutableStateFlow<List<Look>>(emptyList())
    /** Oldest first; filled by [load]. */
    val all: StateFlow<List<Look>> = _all.asStateFlow()
    private val _canUndo = MutableStateFlow(false)
    /** What Glass looked like before the last look can come back. */
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    fun load() { app.scope.launch(Dispatchers.IO) { refresh() } }

    private fun refresh() {
        _all.value = dir.list().orEmpty().filter { it.endsWith(JSON) }.sorted().map { Look(it.removeSuffix(JSON)) }
        _canUndo.value = last.exists()
    }

    private suspend fun <T> io(block: suspend () -> T): T = turn.withLock { withContext(Dispatchers.IO + NonCancellable) { block().also { refresh() } } }

    fun thumbnail(look: Look): Bitmap? = android.graphics.BitmapFactory.decodeFile(picture(look).path)

    /** Keeps the current look with a [picture] of the Home Screen. False: without the wallpaper, which can't be read. */
    suspend fun save(name: String, picture: Bitmap?): Boolean = io {
        val look = Look.of(name, System.currentTimeMillis())
        val small = java.io.ByteArrayOutputStream().also { (picture ?: draw()).compress(Bitmap.CompressFormat.WEBP_LOSSY, 88, it) }.toByteArray()
        val data = capture().let { it.copy(wallpapers = it.wallpapers + (PICTURE to small)) }
        write(file(look), data)
        this.picture(look).writeBytes(small)
        WALLPAPER in data.files
    }

    /** Puts [look] on, keeping the one it replaces for [undo]. Returns what couldn't come along, in words. */
    suspend fun apply(look: Look): String? = io {
        val data = read(file(look))
        write(last, capture())
        wear(data)
    }

    suspend fun undo(): String? = io { wear(read(last)).also { last.delete() } }

    suspend fun delete(look: Look) = io { file(look).delete(); picture(look).delete() }

    suspend fun rename(look: Look, name: String) = io {
        val to = Look(look.id.substringBefore('-') + "-" + Look.clean(name))
        file(look).renameTo(file(to)); picture(look).renameTo(picture(to))
    }

    /** The intent that hands [look] to another app as a file. */
    suspend fun share(look: Look): Intent = withContext(Dispatchers.IO) {
        val out = File(File(app.cacheDir, "share").apply { mkdirs() }, "${look.name}.glasslook.json")
        file(look).copyTo(out, overwrite = true)
        val uri = FileProvider.getUriForFile(app, app.packageName + ".share", out)
        val send = Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = android.content.ClipData.newRawUri(look.name, uri)
        Intent.createChooser(send, "Send ${look.name}").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    suspend fun import(uri: Uri, name: String) = io {
        val data = BackupManager(app).read(uri, BackupCodec.LOOK)
        // Anything unreadable shows now, not when the look is put on.
        try {
            data.files[ICONS]?.let(IconOverrideStore::decode)
            data.files[WALLPAPER]?.let { JSONObject(it).getString("id") }
        } catch (e: Exception) { throw BackupFormatException("This look is damaged") }
        val look = Look.of(name, System.currentTimeMillis())
        write(file(look), data)
        data.wallpapers[PICTURE]?.let { picture(look).writeBytes(it) }
    }

    private val stores get() = mapOf("settings" to app.settingsStore, "polish" to app.polishStore, "overlays" to app.overlayStore)

    private fun write(to: File, data: BackupData) {
        val f = AtomicFile(to)
        val out = f.startWrite()
        try { out.write(BackupCodec.encode(data, BackupCodec.LOOK).toByteArray()); f.finishWrite(out) } catch (e: Exception) { f.failWrite(out); throw e }
    }

    private fun read(from: File) = BackupCodec.decode(String(AtomicFile(from).readFully()), BackupCodec.LOOK)

    private suspend fun capture(): BackupData {
        val wallpaper = wallpaper()
        val p = app.polish.settings.flow.first()
        val icons = app.polish.iconOverrides.overrides.value
        val own = icons.values.filterIsInstance<IconOverride.Custom>().mapTo(HashSet()) { it.file }
        return BackupData(
            createdAt = System.currentTimeMillis(), appVersion = "",
            files = listOfNotNull(ICONS to IconOverrideStore.encode(icons), wallpaper?.let { WALLPAPER to it.toString() }).toMap(),
            prefs = stores.mapValues { (name, store) -> LookKeys.only(name, store.data.first().entries()) },
            customIcons = own.map { File(app.polish.iconOverrides.customDir, it) }.filter { it.exists() }.associate { it.name to it.readBytes() },
            wallpapers = wallpaper?.getString("id")?.let { id -> app.polish.wallpapers.exportUser { it.startsWith(id + "_") } }.orEmpty(),
            fonts = Fonts.exportOwn(app).filterKeys { Fonts.ownId(it) == p.fontId || Fonts.ownId(it) == p.numberFontId },
        )
    }

    /** Which wallpaper is set and how; null if it can't be read. One set outside Glass joins My Wallpapers first, or no look could bring it back. */
    private suspend fun wallpaper(): JSONObject? {
        var p = app.polish.settings.flow.first()
        val current = app.wallpaper.currentWallpaperId() ?: 0
        if (app.polish.wallpapers.byId(p.wallpaperId) == null || (p.wallpaperSystemId > 0 && p.wallpaperSystemId != current)) {
            val wm = WallpaperManager.getInstance(app)
            if (!app.wallpaper.canReadWallpaper() || wm.wallpaperInfo != null) return null
            @Suppress("MissingPermission")
            val picture = try { wm.drawable?.toBitmap() } catch (e: Exception) { Log.w("GlassLooks", "wallpaper", e); null } ?: return null
            val id = app.polish.wallpapers.add(picture)
            app.polish.settings.setWallpaperApplied(id, "light", current, wm.getWallpaperId(WallpaperManager.FLAG_LOCK) < 0, false, WallpaperEdit())
            p = app.polish.settings.flow.first()
        }
        val e = p.wallpaperEdit
        return JSONObject().put("id", p.wallpaperId).put("mode", p.wallpaperApplied ?: "light").put("lock", p.wallpaperLockToo).put("auto", p.wallpaperAutoDark).put("day", p.wallpaperFollowDay)
            .put("zoom", e.zoom.toDouble()).put("x", e.focusX.toDouble()).put("y", e.focusY.toDouble()).put("dim", e.dim.toDouble()).put("warmth", e.warmth.toDouble())
    }

    private suspend fun wear(data: BackupData): String? {
        Fonts.importOwn(app, data.fonts)
        app.polish.wallpapers.importUser(data.wallpapers)
        fun entries(store: String) = LookKeys.only(store, data.prefs[store].orEmpty())
        val pack = entries("settings").firstOrNull { it.name == PACK }?.value as? String
        val noPack = !pack.isNullOrEmpty() && try { app.packageManager.getPackageInfo(pack, 0); false } catch (e: Exception) { true }

        // Glass and icons first: the theme below works from what these say.
        val before = app.settings.state.value
        merge("settings", entries("settings"), if (noPack) setOf(PACK) else emptySet())
        withTimeoutOrNull(500) { app.settings.state.first { it != before } }
        if (!noPack) {
            data.customIcons.forEach { (name, bytes) -> if (BackupCodec.safeName(name) && name.endsWith(".png")) File(app.polish.iconOverrides.customDir, name).writeBytes(bytes) }
            data.files[ICONS]?.let { app.polish.iconOverrides.replace(IconOverrideStore.decode(it)) }
        }
        merge("polish", entries("polish"))
        merge("overlays", entries("overlays"))

        val set = data.files[WALLPAPER]?.let { putUp(JSONObject(it)) } ?: true
        return listOfNotNull(
            "its icon pack isn't on this phone, so your icons stay".takeIf { noPack }, "its wallpaper couldn't be set".takeIf { !set },
        ).joinToString(", and ").takeIf { it.isNotEmpty() }?.replaceFirstChar { it.uppercase() }
    }

    /** Only the settings of a look change; those it doesn't have go back to how Glass comes. */
    private suspend fun merge(store: String, entries: List<PrefEntry>, keep: Set<String> = emptySet()) {
        stores.getValue(store).edit { p ->
            p.asMap().keys.filter { it.name in LookKeys.names(store) && it.name !in keep }.forEach { p.remove(it) }
            entries.filter { it.name !in keep }.forEach { p.put(it) }
        }
    }

    private suspend fun putUp(w: JSONObject): Boolean {
        val id = w.getString("id")
        val auto = w.optBoolean("auto")
        val day = w.optBoolean("day")
        val mode = app.polish.wallpaperVersion(day, auto, w.optString("mode", "light"))
        fun f(key: String, d: Double) = w.optDouble(key, d).toFloat()
        val edit = WallpaperEdit(f("zoom", 1.0), f("x", 0.5), f("y", 0.5), f("dim", 0.0), f("warmth", 0.0)).normalized()
        val now = app.polish.settings.flow.first()
        // Setting it again would only make the screen flash.
        if (now.wallpaperId == id && now.wallpaperApplied == mode && now.wallpaperEdit == edit && now.wallpaperFollowDay == day && now.wallpaperSystemId == app.wallpaper.currentWallpaperId()) return true
        return app.polish.applyWallpaper(id, mode, w.optBoolean("lock", true), auto, edit, day).isSuccess
    }

    /** For a look saved without a picture: the wallpaper and the first apps in their icons. */
    private suspend fun draw(): Bitmap {
        val w = 270
        val h = 585
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
        fun put(image: ImageBitmap, to: Rect) {
            val b = image.asAndroidBitmap()
            // A software canvas can't draw hardware bitmaps.
            canvas.drawBitmap(if (b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b, null, to, smooth)
        }
        app.wallpaper.snapshot.value.image?.let { put(it, Rect(0, 0, w, h)) } ?: canvas.drawColor(0xFF1C2333.toInt())
        val layout = app.layout.layout.value ?: return out
        val apps = app.apps.apps.value.associateBy { it.key }
        fun entries(items: List<Any?>, n: Int) = items.filterIsInstance<AppItem>().mapNotNull { apps[it.appKey] }.take(n)
        val size = 46
        val gap = (w - 4 * size) / 5
        suspend fun row(items: List<com.shivam.glasslauncher.data.AppEntry>, top: Int) = items.forEachIndexed { i, app ->
            val x = gap + (i % 4) * (size + gap)
            val y = top + (i / 4) * (size + 22)
            put(this.app.icons.icon(app, 132), Rect(x, y, x + size, y + size))
        }
        row(entries(layout.pages.sortedByDescending { page -> page.count { it is AppItem } }.firstOrNull().orEmpty(), 16), 70)
        row(entries(layout.dock, 4), h - size - 24)
        return out
    }

    private companion object {
        const val JSON = ".json"
        const val PICTURE = "look.webp"
        const val WALLPAPER = "wallpaper"
        const val ICONS = "icons"
        const val PACK = "icon_pack"
    }
}
