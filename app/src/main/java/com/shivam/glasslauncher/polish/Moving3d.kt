package com.shivam.glasslauncher.polish

import org.json.JSONObject

/**
 * What moves in a "Moving 3D" wallpaper: one three.js scene in one colour. The wallpaper itself is an ordinary picture,
 * the frame the scene rests on. Both come from `tools/wallpapers/render_3d.py`, see `assets/wallpapers3d`.
 */
data class Moving3d(
    val scene: String,
    val tint: String,
    /** What it does, in a sentence. */
    val say: String,
    /** The colour shown first. */
    val preferred: Boolean,
    /** Also there as video: an opening and an endless rest. */
    val clips: Boolean,
) {
    val id = idOf(scene, tint)

    companion object {
        const val CATEGORY = "Moving 3D"
        const val DIR = "wallpapers3d"
        val TINTS = listOf("Blue", "Sage", "Graphite")

        fun idOf(scene: String, tint: String) = scene + tint.lowercase()

        /** Every scene in every colour, from index.json. */
        fun parse(json: String): List<GlassWallpaper> {
            val designs = JSONObject(json).getJSONArray("designs")
            return (0 until designs.length()).map { designs.getJSONObject(it) }.flatMap { d ->
                val clips = d.optJSONArray("clips")?.let { a -> (0 until a.length()).map(a::getString) }.orEmpty()
                TINTS.map { tint ->
                    val m = Moving3d(d.getString("scene"), tint, d.getString("say"), tint == d.getString("tint"), tint in clips)
                    GlassWallpaper(m.id, d.getString("name"), CATEGORY, moving = m)
                }
            }
        }
    }
}

/**
 * The part of a [fullW] x [fullH] picture that Home shows, as shares of it (x, y, width, height): [edit] cut a wallpaper of
 * [wallW] x [wallH] out of it, and the system shows the middle of that which fills a screen of [w] x [h].
 */
internal fun shownPart(edit: WallpaperEdit, fullW: Int, fullH: Int, wallW: Int, wallH: Int, w: Int, h: Int): FloatArray {
    val cut = edit.crop(fullW, fullH, wallW, wallH)
    val seen = WallpaperEdit().crop(wallW, wallH, w, h)
    val sx = (cut.right - cut.left) / wallW / fullW
    val sy = (cut.bottom - cut.top) / wallH / fullH
    return floatArrayOf(cut.left / fullW + seen.left * sx, cut.top / fullH + seen.top * sy, (seen.right - seen.left) * sx, (seen.bottom - seen.top) * sy)
}
