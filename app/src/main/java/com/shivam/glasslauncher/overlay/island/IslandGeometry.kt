package com.shivam.glasslauncher.overlay.island

import kotlin.math.max

/** Camera exclusion geometry in dp, independent of rendering and safe to regression-test. */
object IslandGeometry {
    /** Where the text of an open card starts: right under the hole. */
    fun textTop(cameraBottom: Float?, pillTop: Float): Float = max(16f, cameraBottom?.let { it - pillTop + 4f } ?: 16f)

    /** The row every open card begins with: a round button's height with air, or two lines of text under the camera. */
    fun rowHeight(textTop: Float, fontScale: Float): Float = max(98f, textTop + 44f * fontScale.coerceAtLeast(1f) + 14f)

    /** Height of an open card in dp; [buttonRow]: its buttons are words and need a row of their own. */
    fun openHeight(content: IslandContent, textTop: Float, fontScale: Float, buttonRow: Boolean = false): Float {
        val scale = fontScale.coerceAtLeast(1f)
        val row = rowHeight(textTop, scale)
        fun facts(card: com.shivam.glasslauncher.overlay.notifications.JobCard) = if (card.facts.isEmpty()) 0f else 10f + max(42f * scale, 44f) + 16f
        return when (content) {
            is IslandContent.Music -> 234f
            is IslandContent.Ringer -> 64f
            is IslandContent.Code -> textTop + 58f + (if (content.purpose.isEmpty()) 0f else 18f * scale) + 16f
            is IslandContent.Navigation -> max(row, textTop + 50f * scale + 12f) + if (content.rest.isBlank()) 0f else 9f + 18f * scale + 14f
            is IslandContent.Trip -> row + if (content.card.facts.isNotEmpty()) facts(content.card) else if (content.card.job == com.shivam.glasslauncher.overlay.notifications.Job.Grocery) 0f else TRACK
            is IslandContent.Live -> row + if (content.card.facts.isNotEmpty()) facts(content.card) else if (content.fraction != null && content.steps.isNotEmpty()) TRACK else 0f
            is IslandContent.Peek -> content.card?.let { row + facts(it) } ?: peekHeight(textTop, scale, IslandText.clean(content.text))
            else -> row + if (buttonRow) 48f * scale + 16f else 0f
        }
    }

    private const val TRACK = 34f + 16f

    fun trailingStart(cameraRight: Float?, pillLeft: Float, width: Float, glyphLane: Float): Float =
        max(glyphLane, cameraRight?.let { it - pillLeft + 10f } ?: glyphLane).coerceIn(0f, width)

    fun peekMessageLines(fontScale: Float): Int = if (fontScale > 1.2f) 3 else 2

    /** Name (one line) and message beside the picture. */
    fun peekHeight(textTop: Float, fontScale: Float, message: String): Float {
        val scale = fontScale.coerceAtLeast(1f)
        // ponytail: ~32 characters per line at 1x beside the picture; measure the text if previews still pad oddly.
        val perLine = (32f / scale).toInt().coerceAtLeast(8)
        val lines = if (message.isEmpty()) 0 else ((message.length + perLine - 1) / perLine).coerceIn(1, peekMessageLines(scale))
        return max(98f, textTop + (22f + 20f * lines) * scale + 18f)
    }
}
