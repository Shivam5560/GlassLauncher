package com.shivam.glasslauncher.overlay.island

import kotlin.math.max

/** Camera exclusion geometry in dp, independent of rendering and safe to regression-test. */
object IslandGeometry {
    /** Where the text of an open card starts: right under the hole. */
    fun textTop(cameraBottom: Float?, pillTop: Float): Float = max(16f, cameraBottom?.let { it - pillTop + 4f } ?: 16f)

    /** The first row starts this much above the line where text clears the camera: its text is centred and lower still. */
    const val TUCK = 4f
    const val BOTTOM = 18f
    /** Above what stands beside the camera. */
    const val EDGE = 16f

    /** First row of an open card: a picture of [body] dp or two lines of text. */
    fun rowHeight(textTop: Float, fontScale: Float, body: Float = 52f): Float = textTop - TUCK + max(body, 44f * fontScale.coerceAtLeast(1f)) + BOTTOM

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

    /** Lines under the name: a mail's subject and one more, or the message. */
    fun messageRows(c: IslandContent.Peek, fontScale: Float): Int {
        val message = IslandText.clean(c.text)
        if (c.subject.isNotEmpty()) return if (message.isEmpty()) 1 else 2
        if (message.isEmpty()) return 0
        // ponytail: ~38 characters per line at 1x; measure the text if a last line is ever cut too early.
        val perLine = (38f / fontScale.coerceAtLeast(1f)).toInt()
        val length = message.length + if (c.chat.isEmpty()) 0 else minOf(c.chat.length, 24) + 2
        return ((length + perLine - 1) / perLine).coerceIn(1, peekMessageLines(fontScale))
    }

    /** What of the sender's name fits beside the camera; null when nothing does: then it goes under it. */
    fun nameBeside(c: IslandContent.Peek, fontScale: Float): String? =
        if (c.person) IslandText.shortName(c.title, (11f / fontScale.coerceAtLeast(1f)).toInt()) else null

    fun messageHeight(rows: Int, fontScale: Float): Float = max(52f, (22f + 20f * rows) * fontScale.coerceAtLeast(1f))

    /** The sender's photo: as tall as the text beside it. */
    fun face(rows: Int): Float = if (rows > 1) 64f else 48f

    fun peekHeight(textTop: Float, fontScale: Float, c: IslandContent.Peek): Float {
        val rows = messageRows(c, fontScale)
        if (nameBeside(c, fontScale) == null) return rowHeight(textTop, fontScale, messageHeight(rows, fontScale))
        return max(EDGE + face(rows), textTop + 20f * rows * fontScale.coerceAtLeast(1f)) + BOTTOM
    }
}
