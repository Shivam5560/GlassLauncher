package com.shivam.glasslauncher.overlay.island

import kotlin.math.max

/** Camera exclusion geometry in dp, independent of rendering and safe to regression-test. */
object IslandGeometry {
    /** Where the text of an open card starts: right under the hole. */
    fun textTop(cameraBottom: Float?, pillTop: Float): Float = max(16f, cameraBottom?.let { it - pillTop + 4f } ?: 16f)

    /** Air between the header beside the camera and what is under it, and below that. */
    const val GAP = 9f
    const val BOTTOM = 19f
    /** The sender's picture. */
    const val FACE = 48f

    /** Header and first row of an open card: a picture of [body] dp or two lines of text. */
    fun rowHeight(textTop: Float, fontScale: Float, body: Float = 52f): Float = textTop + GAP + max(body, 44f * fontScale.coerceAtLeast(1f)) + BOTTOM

    /** Height of an open card in dp; [buttonRow]: its buttons are words and need a row of their own. */
    fun openHeight(content: IslandContent, textTop: Float, fontScale: Float, buttonRow: Boolean = false): Float {
        val scale = fontScale.coerceAtLeast(1f)
        val row = rowHeight(textTop, scale)
        fun facts(card: com.shivam.glasslauncher.overlay.notifications.JobCard) = if (card.facts.isEmpty()) 0f else 10f + max(42f * scale, 44f) + 16f
        return when (content) {
            is IslandContent.Music -> 234f
            is IslandContent.Ringer -> 64f
            is IslandContent.Code -> textTop + 58f + (if (content.purpose.isEmpty()) 0f else 18f * scale) + 16f
            is IslandContent.Navigation -> rowHeight(textTop, scale, max(54f, 50f * scale)) + if (content.rest.isBlank()) 0f else 9f + 18f * scale + 14f
            is IslandContent.Trip -> row + if (content.card.facts.isNotEmpty()) facts(content.card) else if (content.card.job == com.shivam.glasslauncher.overlay.notifications.Job.Grocery) 0f else TRACK
            is IslandContent.Live -> row + if (content.card.facts.isNotEmpty()) facts(content.card) else if (content.fraction != null && content.steps.isNotEmpty()) TRACK else 0f
            is IslandContent.Peek -> content.card?.let { row + facts(it) } ?: peekHeight(textTop, scale, content)
            else -> row + if (buttonRow) 48f * scale + 16f else 0f
        }
    }

    private const val TRACK = 34f + 16f

    fun trailingStart(cameraRight: Float?, pillLeft: Float, width: Float, glyphLane: Float): Float =
        max(glyphLane, cameraRight?.let { it - pillLeft + 10f } ?: glyphLane).coerceIn(0f, width)

    fun peekMessageLines(fontScale: Float): Int = if (fontScale > 1.2f) 3 else 2

    /** Lines of the message itself; a mail has its subject above and keeps to one. */
    fun messageLines(c: IslandContent.Peek, fontScale: Float): Int {
        val message = IslandText.clean(c.text)
        if (message.isEmpty()) return 0
        if (c.subject.isNotEmpty()) return 1
        // ponytail: ~40 characters per line at 1x beside a picture, 46 without; measure the text if a last line is ever cut too early.
        val perLine = ((if (c.person) 40f else 46f) / fontScale.coerceAtLeast(1f)).toInt().coerceAtLeast(8)
        return ((message.length + perLine - 1) / perLine).coerceIn(1, peekMessageLines(fontScale))
    }

    fun peekHeight(textTop: Float, fontScale: Float, c: IslandContent.Peek): Float {
        val text = (22f + 20f * (messageLines(c, fontScale) + if (c.subject.isEmpty()) 0 else 1)) * fontScale.coerceAtLeast(1f)
        return textTop + GAP + max(if (c.person) FACE else 0f, text) + BOTTOM
    }
}
