package com.shivam.glasslauncher.overlay.island

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import com.shivam.glasslauncher.overlay.notifications.Job

/** The island's own pictures, from its design page: a coloured tile for each job, and solid signs that are tinted where they are drawn. */
internal object IslandIcons {
    private fun ImageVector.Builder.path(d: String, fill: Color? = null, stroke: Color? = null, width: Float = 1.7f, alpha: Float = 1f) = addPath(
        addPathNodes(d), fill = fill?.let(::SolidColor), stroke = stroke?.let(::SolidColor), strokeAlpha = alpha,
        strokeLineWidth = width, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
    )

    private fun picture(name: String, draw: ImageVector.Builder.() -> Unit) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply(draw).build()

    private fun circle(x: Float, y: Float, r: Float) = "M${x - r},${y}a$r,$r 0 1 0 ${2 * r},0a$r,$r 0 1 0 ${-2 * r},0z"

    /** White lines on the job's colour; [solid] is filled as well. */
    private fun tile(name: String, colour: Long, lines: String = "", solid: String = "", more: ImageVector.Builder.() -> Unit = {}) = picture(name) {
        path("M0,0h24v24H0z", Color(colour))
        if (lines.isNotEmpty()) path(lines, stroke = Color.White)
        if (solid.isNotEmpty()) path(solid, Color.White, Color.White, 1.6f)
        more()
    }

    private fun solid(name: String, d: String) = picture(name) { path(d, Color.White) }

    val Car = tile("car", 0xFF3B3F4A, "M4.5,16v-4l2,-4.5h11l2,4.5v4zM4.5,12h15", circle(8f, 16.5f, 1.6f) + circle(16f, 16.5f, 1.6f))
    val Food = tile("food", 0xFFF0542D, "M8,5v5M12,4v6M16,5v5", "M4,13h16a8,6.5 0 0 1 -16,0z")
    val Bag = tile("bag", 0xFF1F9D55, "M5.5,9h13l-1.2,10H6.7zM9,9V7.5a3,3 0 0 1 6,0V9")
    val Parcel = tile("parcel", 0xFFB9772F, "M5,8l7,-3.5L19,8v8l-7,3.5L5,16zM5,8l7,3.5L19,8M12,11.5v8")
    val Train = tile("train", 0xFF1F5FAE, "M9.5,4.5h5a3,3 0 0 1 3,3v6a3,3 0 0 1 -3,3h-5a3,3 0 0 1 -3,-3v-6a3,3 0 0 1 3,-3zM6.5,11h11M9,20l1.5,-3M15,20l-1.5,-3")
    val Pay = tile("pay", 0xFF6A3FD0, "M8,5.5h8M8,9.5h8M8,5.5c6,0 6,7 0,7l6,6.5")
    val Show = tile("show", 0xFFD13A5C, "M4,8h16v2.5a1.7,1.7 0 0 0 0,3.4V16H4v-2.1a1.7,1.7 0 0 0 0,-3.4zM14,8.5v7.5")
    val Meeting = tile("meeting", 0xFF1A73D9, "M6,7.5h6.5a2,2 0 0 1 2,2v5a2,2 0 0 1 -2,2H6a2,2 0 0 1 -2,-2v-5a2,2 0 0 1 2,-2zM14.5,11l5,-3v8l-5,-3z")
    val Answer = tile("answer", 0xFFD97548, "M12,4.5v15M4.5,12h15M7,7l10,10M17,7L7,17")
    val Machine = tile("machine", 0xFFA50F3C, "M7,4h10a2,2 0 0 1 2,2v12a2,2 0 0 1 -2,2H7a2,2 0 0 1 -2,-2V6a2,2 0 0 1 2,-2zM8,7h1" + circle(12f, 13f, 4f))
    val Mic = tile("mic", 0xFFD8402F, "M12,4a2.5,2.5 0 0 1 2.5,2.5v4a2.5,2.5 0 0 1 -5,0v-4a2.5,2.5 0 0 1 2.5,-2.5zM6.5,11.5a5.5,5.5 0 0 0 11,0M12,17v3")
    val Buds = tile("buds", 0xFF4A4E58, "M9.5,6a3,3 0 0 0 -4,4l1.5,1v7M14.5,6a3,3 0 0 1 4,4L17,11v7")
    val Key = tile("key", 0xFF2563C9, circle(8.5f, 14.5f, 3.5f) + "M11,12l7,-7M15,8l2.5,2.5")
    val File = tile("file", 0xFF2F7CF6) { path("M4,7h6l2,2h8v9H4z", Color.White) }
    val Sport = tile("sport", 0xFF153B8A) {
        path(circle(12f, 12f, 6.5f), Color(0xFFE8431F))
        path("M8,7.5c2.5,2.5 2.5,6.5 0,9M16,7.5c-2.5,2.5 -2.5,6.5 0,9", stroke = Color.White, width = 1f)
    }

    val Phone = solid("phone", "M6.6,2.8c0.8,-0.3 1.6,0 2,0.8l1.5,3c0.3,0.7 0.2,1.4 -0.3,2L8.3,10.2c1,2.3 3.2,4.5 5.5,5.5l1.6,-1.5c0.6,-0.5 1.3,-0.6 2,-0.3l3,1.5c0.8,0.4 1.1,1.2 0.8,2c-0.7,2.4 -2.4,3.8 -4.7,3.6C9.7,20.5 3.5,14.3 3,7.5c-0.2,-2.3 1.2,-4 3.6,-4.7z")
    val HangUp = solid("hangUp", "M12,8c-3.8,0 -7,0.9 -9.3,2.7c-0.8,0.7 -1,1.7 -0.6,2.7l0.8,1.9c0.3,0.7 1,1 1.7,0.8l3,-0.9c0.7,-0.2 1.1,-0.8 1.1,-1.5v-1.6c2.1,-0.6 4.5,-0.6 6.6,0v1.6c0,0.7 0.4,1.3 1.1,1.5l3,0.9c0.7,0.2 1.4,-0.1 1.7,-0.8l0.8,-1.9c0.4,-1 0.2,-2 -0.6,-2.7C19,8.9 15.8,8 12,8z")
    val TurnLeft = solid("turnLeft", "M8.5,3L2.5,9l6,6v-4h6.2c1.5,0 2.3,0.8 2.3,2.3V21h4v-7.7C21,9.5 18.5,7 14.7,7H8.5z")
    val Bolt = solid("bolt", "M13.5,2L5,13.5h5.5L9.5,22 19,10h-6z")
    val Pause = solid("pause", "M6.5,4h4v16h-4zM13.5,4h4v16h-4z")
    /** Tinted as a whole: the faint ring is what is over. */
    val Dial = picture("dial") {
        path(circle(12f, 12f, 10f), stroke = Color.White, width = 3f, alpha = 0.28f)
        path("M12,2A10,10 0 1 1 5.2,19.3", stroke = Color.White, width = 3f)
        path("M12,12V7", stroke = Color.White, width = 3f)
    }

    /** Somebody without a photo: no features, only colours. */
    private fun face(back: Long, hair: Long) = picture("face") {
        path("M0,0h24v24H0z", Color(back))
        path("M3,24.5c0,-5.2 4,-7.4 9,-7.4s9,2.2 9,7.4z", Color(0xFFFDFDFD))
        path("M10,14h4v3.4a2,2 0 0 1 -4,0z", Color(0xFFD9A57C))
        path("M8,8h8v5a4,4 0 0 1 -8,0z", Color(0xFFF0C09A))
        path("M7,10c-0.6,-5 2,-7 5,-7s5.6,2 5,7c-1,-2 -2,-3 -5,-3s-4,1 -5,3z", Color(hair))
    }
    private val FACES = listOf(
        face(0xFFF2A7B5, 0xFF3A1F12), face(0xFF7FB7E8, 0xFF2B1A12), face(0xFF9FB7C9, 0xFF1C1512),
        face(0xFF8FCFAE, 0xFF2B1A12), face(0xFFF3C577, 0xFF4A2A16), face(0xFFB3B4F0, 0xFF1C1512),
    )

    fun faceOf(name: String): ImageVector = FACES[Math.floorMod(name.trim().lowercase().hashCode(), FACES.size)]

    /** Null: Glass does not know what the app is for, so its own icon says more. */
    fun of(job: Job?): ImageVector? = when (job) {
        Job.Ride -> Car
        Job.Food -> Food
        Job.Grocery -> Bag
        Job.Parcel -> Parcel
        Job.Train -> Train
        Job.Payment -> Pay
        Job.Score -> Sport
        Job.Show -> Show
        Job.Meeting -> Meeting
        Job.Answer -> Answer
        Job.Machine -> Machine
        Job.Recording -> Mic
        Job.Other, null -> null
    }
}

/** Which way a turn goes, by its words: true for left, null when they don't say. */
internal fun turnsLeft(vararg texts: String): Boolean? = Regex("\\b(left|right)\\b", RegexOption.IGNORE_CASE).find(texts.joinToString(" "))?.let { it.value.lowercase() == "left" }
