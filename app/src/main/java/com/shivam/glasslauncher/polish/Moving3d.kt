package com.shivam.glasslauncher.polish

import org.json.JSONObject

/**
 * One three.js design in one colour: a "Moving 3D" scene that Home plays, or a "Quiet light" one that only ever is a
 * picture. The wallpaper itself is an ordinary picture, for a scene the frame it rests on. All come from `tools/wallpapers/render_3d.py`, see `assets/wallpapers3d`.
 */
data class Moving3d(
    val scene: String,
    val tint: String,
    /** What it does, in a sentence. */
    val say: String,
    /** The colour shown first. */
    val preferred: Boolean,
    /** False: a still picture, nothing plays. */
    val moves: Boolean = true,
    /** The colours it comes in: those of [TINTS], or one of its own. */
    val tints: List<String> = TINTS,
) {
    val id = idOf(scene, tint)

    companion object {
        const val CATEGORY = "Moving 3D"
        const val STILL_CATEGORY = "Quiet light"
        const val DIR = "wallpapers3d"
        val TINTS = listOf("Blue", "Sage", "Graphite")

        fun idOf(scene: String, tint: String) = scene + tint.lowercase()

        /** Every design in every colour, from index.json. */
        fun parse(json: String): List<GlassWallpaper> {
            val designs = JSONObject(json).getJSONArray("designs")
            return (0 until designs.length()).map { designs.getJSONObject(it) }.flatMap { d ->
                val tints = TINTS.filter { d.getJSONObject("exposure").has(it) }.ifEmpty { listOf(d.getString("tint")) }
                tints.map { tint ->
                    val m = Moving3d(d.getString("scene"), tint, d.getString("say"), tint == d.getString("tint"), !d.optBoolean("still"), tints)
                    GlassWallpaper(m.id, d.getString("name"), if (m.moves) CATEGORY else STILL_CATEGORY, design = m)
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
