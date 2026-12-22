package com.shivam.glasslauncher.polish

import android.content.Context
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.googlefonts.GoogleFont
import androidx.compose.ui.text.googlefonts.Font as GoogleFontFont
import com.shivam.glasslauncher.R
import com.shivam.glasslauncher.ui.glass.Inter
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import com.shivam.glasslauncher.ui.glass.GlassWeights
import com.shivam.glasslauncher.ui.glass.InterDisplay
import com.shivam.glasslauncher.ui.glass.fileFonts
import com.shivam.glasslauncher.ui.glass.systemFonts
import com.shivam.glasslauncher.ui.glass.variableFonts
import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * The font picker's catalogue.
 *
 * Bundled fonts are SIL OFL fonts shipped in `res/font` (licences in the repo root). Downloadable
 * fonts come from Google Fonts through the Play Services font provider; every downloadable family
 * lists bundled Inter after it, so text renders in Inter while a font downloads and stays in Inter
 * if Play Services is missing or the download fails (docs/CONSTRAINTS.md, "Font picker"). The user can also add
 * font files of their own.
 */
object Fonts {

    /** The closest open font to iOS's San Francisco, whose licence doesn't allow it on Android. */
    const val DEFAULT_ID = "inter"
    private const val PROVIDER_AUTHORITY = "com.google.android.gms.fonts"
    private const val PROVIDER_PACKAGE = "com.google.android.gms"

    data class Entry(val id: String, val name: String, val bundled: Boolean, val licence: String)

    val bundled = listOf(
        Entry("system", "System font", true, "The font your phone uses (MiSans on HyperOS)"),
        Entry("inter", "Inter", true, "© The Inter Project Authors · OFL 1.1"),
        Entry("manrope", "Manrope", true, "© The Manrope Project Authors · OFL 1.1"),
        Entry("nunito", "Nunito", true, "© The Nunito Project Authors · OFL 1.1"),
        Entry("space_grotesk", "Space Grotesk", true, "© The Space Grotesk Project Authors · OFL 1.1"),
        Entry("lora", "Lora", true, "© The Lora Project Authors · OFL 1.1"),
    )

    /** Google Fonts families offered for download (all open-licensed, served by Play Services). */
    val downloadable = listOf(
        "IBM Plex Sans", "Poppins", "Outfit", "Figtree", "Plus Jakarta Sans", "Sora", "Urbanist", "Lexend", "Rubik",
        "Work Sans", "Quicksand", "DM Sans", "Playfair Display", "JetBrains Mono", "Comfortaa",
    ).map { Entry("gf:$it", it, false, "Google Fonts · downloaded by Play Services") }

    val all get() = bundled + downloadable

    fun entry(id: String): Entry = all.firstOrNull { it.id == id }
        ?: if (id.startsWith(OWN)) Entry(id, ownName(id), false, "Your font file") else bundled.first { it.id == DEFAULT_ID }

    // ---- The user's own font files, in files/fonts as "<millis>-<name>.ttf".

    private const val OWN = "file:"
    const val OWN_DIR = "fonts"
    private const val MAX_BYTES = 30L * 1024 * 1024
    fun isOwn(id: String) = id.startsWith(OWN)
    fun ownId(fileName: String) = OWN + fileName
    private fun ownName(id: String) = id.removePrefix(OWN).substringAfter('-').substringBeforeLast('.')
    fun ownFile(context: Context, id: String) = File(File(context.filesDir, OWN_DIR).apply { mkdirs() }, File(id.removePrefix(OWN)).name)

    fun own(context: Context): List<Entry> = File(context.filesDir, OWN_DIR).listFiles().orEmpty().filter { it.name.endsWith(".ttf") }.sortedBy { it.name }.map { entry(ownId(it.name)) }

    /** Copies a font file in; null when it isn't one Android can draw. Blocking. */
    fun import(context: Context, uri: Uri): Entry? {
        val shown = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        val name = shown.orEmpty().substringBeforeLast('.').replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim().take(40).ifEmpty { "My font" }
        // A new file each time: one that is on screen must never change underneath the text renderer.
        val id = ownId("${System.currentTimeMillis()}-$name.ttf")
        val file = ownFile(context, id)
        return try {
            context.contentResolver.openInputStream(uri)!!.use { from ->
                file.outputStream().use { to ->
                    val chunk = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = from.read(chunk)
                        if (n < 0) break
                        total += n
                        require(total <= MAX_BYTES) { "Too large" }
                        to.write(chunk, 0, n)
                    }
                }
            }
            android.graphics.fonts.Font.Builder(file).build() // Throws for anything that isn't a font.
            entry(id)
        } catch (e: Exception) {
            file.delete()
            null
        }
    }

    fun exportOwn(context: Context): Map<String, ByteArray> = own(context).map { ownFile(context, it.id) }.associate { it.name to it.readBytes() }

    /** Adds the files of [exportOwn] back; one that is here already is the same file and may be on screen, so it stays. */
    fun importOwn(context: Context, files: Map<String, ByteArray>) = files.forEach { (name, bytes) ->
        val file = ownFile(context, ownId(name))
        if (name.endsWith(".ttf") && !file.exists()) file.writeBytes(bytes)
    }

    /** Whether [id] can be drawn at any thickness, in four steps, or only as it is. */
    enum class Thickness { Smooth, Steps, Fixed }
    fun thickness(context: Context, id: String): Thickness = when {
        id.startsWith("gf:") -> Thickness.Steps
        isOwn(id) -> if (hasWeightAxis(ownFile(context, id))) Thickness.Smooth else Thickness.Fixed
        else -> Thickness.Smooth
    }

    private fun hasWeightAxis(file: File): Boolean = try {
        java.io.RandomAccessFile(file, "r").use { hasWeightAxis(it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length())) }
    } catch (e: Exception) { false }

    /** Reads the font's "fvar" table, where a variable font lists what can be varied. */
    internal fun hasWeightAxis(font: ByteBuffer): Boolean {
        fun tag(at: Int) = String(CharArray(4) { (font.get(at + it).toInt() and 0xFF).toChar() })
        fun u16(at: Int) = font.getShort(at).toInt() and 0xFFFF
        val fvar = (0 until u16(4)).map { 12 + it * 16 }.firstOrNull { tag(it) == "fvar" }?.let { font.getInt(it + 8) } ?: return false
        return (0 until u16(fvar + 8)).any { tag(fvar + u16(fvar + 4) + it * u16(fvar + 10)) == "wght" }
    }

    private val provider = GoogleFont.Provider(
        providerAuthority = PROVIDER_AUTHORITY,
        providerPackage = PROVIDER_PACKAGE,
        certificates = R.array.com_google_android_gms_fonts_certs,
    )

    /** Whether the Play Services font provider exists on this phone (no network check). */
    fun downloadsAvailable(context: Context): Boolean = try {
        context.packageManager.resolveContentProvider(PROVIDER_AUTHORITY, 0) != null
    } catch (e: Exception) {
        false
    }

    /**
     * Resolves [id] to a family drawn [shift] thicker or thinner; downloadable ones fall back to the bundled fonts.
     * [display]: for titles and numerals, where the font has a drawing of its own for them.
     */
    fun family(context: Context, id: String, shift: Int = 0, display: Boolean = false): FontFamily = when (id) {
        "system" -> if (shift == 0) FontFamily.SansSerif else FontFamily(systemFonts(shift))
        "manrope" -> FontFamily(variableFonts(R.font.manrope, shift = shift))
        "nunito" -> FontFamily(variableFonts(R.font.nunito, shift = shift))
        "space_grotesk" -> FontFamily(variableFonts(R.font.space_grotesk, shift = shift))
        "lora" -> FontFamily(variableFonts(R.font.lora, shift = shift))
        else -> {
            val file = if (isOwn(id)) ownFile(context, id).takeIf { it.exists() } else null
            if (file != null) {
                FontFamily(fileFonts(file.path, hasWeightAxis(file), shift))
            } else if (id.startsWith("gf:") && downloadsAvailable(context)) {
                val google = GoogleFont(id.removePrefix("gf:"))
                FontFamily(GlassWeights.map { w ->
                    val drawn = FontWeight(((w.weight + shift + 50) / 100 * 100).coerceIn(100, 900))
                    Reweighted(GoogleFontFont(googleFont = google, fontProvider = provider, weight = drawn) as AndroidFont, w)
                } + interFonts(shift, display))
            } else if (shift != 0) FontFamily(interFonts(shift, display)) else if (display) InterDisplay else Inter
        }
    }

    private fun interFonts(shift: Int, display: Boolean) = variableFonts(R.font.inter, if (display) ", 'opsz' 32" else ", 'opsz' 14", shift)

    /** [font] answering to another [weight], so a thinner or thicker one takes a weight's place. */
    private data class Reweighted(val font: AndroidFont, override val weight: FontWeight) : AndroidFont(font.loadingStrategy, Loader, FontVariation.Settings()) {
        override val style get() = FontStyle.Normal

        private object Loader : TypefaceLoader {
            override fun loadBlocking(context: Context, font: AndroidFont) = (font as Reweighted).font.let { it.typefaceLoader.loadBlocking(context, it) }
            override suspend fun awaitLoad(context: Context, font: AndroidFont) = (font as Reweighted).font.let { it.typefaceLoader.awaitLoad(context, it) }
        }
    }
}
