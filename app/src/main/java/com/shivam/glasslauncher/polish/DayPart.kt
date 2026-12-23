package com.shivam.glasslauncher.polish

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The part of the day a wallpaper is coloured for ("Follow the day"): less colour, then light that is multiplied and
 * light that is added, each from the top of the picture to its bottom.
 */
enum class DayPart(val title: String, private val saturation: Float = 1f, private val multiply: LongArray? = null, private val add: LongArray? = null) {
    Dawn("Dawn", 0.9f, longArrayOf(0xFFB9B4E0, 0xFFF2C4CF, 0xFFFFD9BD), longArrayOf(0xFF120A20, 0xFF2A1420, 0xFF3A2014)),
    Day("Day"),
    Dusk("Sunset", 1f, longArrayOf(0xFF6A5A9C, 0xFFD08A94, 0xFFFFB07A), longArrayOf(0xFF100818, 0xFF2A1018, 0xFF301408)),
    Night("Night", 0.65f, longArrayOf(0xFF1F2E66, 0xFF34488A, 0xFF4A5C9C), longArrayOf(0xFF03050E, 0xFF050A18, 0xFF070C1C));

    /** As kept in the settings, next to "light" and "dark". */
    val key get() = name.lowercase()

    /** Colours [picture], which has to be mutable. */
    fun paint(picture: Bitmap) {
        val canvas = Canvas(picture)
        // Grey has no saturation: laid over in this mode it takes the picture's away and leaves its brightness.
        if (saturation < 1f) canvas.drawPaint(Paint().apply { blendMode = BlendMode.SATURATION; color = Color.GRAY; alpha = ((1f - saturation) * 255).roundToInt() })
        fun light(colors: LongArray?, mode: BlendMode) {
            if (colors == null) return
            canvas.drawPaint(Paint(Paint.DITHER_FLAG).apply {
                blendMode = mode
                shader = LinearGradient(0f, 0f, 0f, picture.height.toFloat(), IntArray(colors.size) { colors[it].toInt() }, null, Shader.TileMode.CLAMP)
            })
        }
        light(multiply, BlendMode.MULTIPLY)
        light(add, BlendMode.SCREEN)
    }

    companion object {
        fun of(key: String?): DayPart? = entries.firstOrNull { it.key == key }

        private fun starts(sun: Pair<Int, Int>) = listOf(sun.first - 40 to Dawn, sun.first + 70 to Day, sun.second - 50 to Dusk, sun.second + 40 to Night)

        /** The part at [minute] of a day whose [sun] rises and sets at these minutes. */
        fun at(minute: Int, sun: Pair<Int, Int>): DayPart = starts(sun).lastOrNull { minute >= it.first }?.second ?: Night

        /** Minutes from [minute] until the next part begins. */
        fun untilNext(minute: Int, sun: Pair<Int, Int>): Int = starts(sun).minOf { Math.floorMod(it.first - minute - 1, 1440) + 1 }

        /** Sunrise and sunset in minutes of the local day, good to a few minutes; typical ones if the place isn't known. */
        fun sun(dayOfYear: Int, latitude: Double?, longitude: Double?, utcOffsetMinutes: Int): Pair<Int, Int> {
            if (latitude == null || longitude == null) return 390 to 1110
            val lat = Math.toRadians(latitude)
            val tilt = Math.toRadians(-23.44) * cos(2 * PI * (dayOfYear + 10) / 365)
            val b = 2 * PI * (dayOfYear - 81) / 364
            val noon = 720 + utcOffsetMinutes - 4 * longitude - (9.87 * sin(2 * b) - 7.53 * cos(b) - 1.5 * sin(b))
            // Where the sun doesn't rise or set, the day has no light or no end.
            val half = Math.toDegrees(acos(((sin(Math.toRadians(-0.83)) - sin(lat) * sin(tilt)) / (cos(lat) * cos(tilt))).coerceIn(-1.0, 1.0))) * 4
            return (noon - half).roundToInt() to (noon + half).roundToInt()
        }
    }
}
