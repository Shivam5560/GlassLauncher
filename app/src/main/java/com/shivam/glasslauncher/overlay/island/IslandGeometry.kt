package com.shivam.glasslauncher.overlay.island

import com.shivam.glasslauncher.overlay.notifications.rest
import kotlin.math.max

/** Camera exclusion geometry in dp, independent of rendering and safe to regression-test. */
object IslandGeometry {
    /** Where the text of an open card starts: right under the hole. */
    fun textTop(cameraBottom: Float?, pillTop: Float): Float = max(16f, cameraBottom?.let { it - pillTop + 4f } ?: 16f)

    /** Above what stands beside the camera, and below everything. */
    const val EDGE = 16f
    const val BOTTOM = 18f

    /** The picture on the left: as tall as the text beside it. */
    fun face(rows: Int): Float = if (rows > 1) 64f else 52f

    /** First row of an open card with [rows] lines under the camera. */
    fun rowHeight(textTop: Float, fontScale: Float, rows: Int): Float =
        max(EDGE + face(rows), textTop + 21f * rows * fontScale.coerceAtLeast(1f)) + BOTTOM

    /** Letters that fit between the picture and the camera. */
    fun beside(fontScale: Float): Int = (11f / fontScale.coerceAtLeast(1f)).toInt()

    /** Height of an open card in dp; [buttonRow]: its buttons are words and need a row of their own. */
    fun openHeight(content: IslandContent, textTop: Float, fontScale: Float, buttonRow: Boolean = false): Float {
        val scale = fontScale.coerceAtLeast(1f)
        fun row(rows: Int) = rowHeight(textTop, scale, rows)
        fun job(card: com.shivam.glasslauncher.overlay.notifications.JobCard, text: String) = row(if (IslandText.clean(card.rest(text)).isEmpty()) 1 else 2)
        fun facts(card: com.shivam.glasslauncher.overlay.notifications.JobCard) = if (card.facts.isEmpty()) 0f else 10f + max(42f * scale, 44f) + 16f
        return when (content) {
            is IslandContent.Music -> 234f
            is IslandContent.Ringer -> 64f
            is IslandContent.Code -> textTop + 58f + (if (content.purpose.isEmpty()) 0f else 18f * scale) + 16f
            is IslandContent.Navigation -> row(turnRows(content, scale)) + if (content.rest.isBlank()) 0f else 9f + 18f * scale + 14f
            is IslandContent.Trip -> job(content.card, content.text) + if (content.card.facts.isNotEmpty()) facts(content.card) else if (content.card.job == com.shivam.glasslauncher.overlay.notifications.Job.Grocery) 0f else TRACK
            is IslandContent.Live -> job(content.card, content.text) + if (content.card.facts.isNotEmpty()) facts(content.card) else if (content.fraction != null && content.steps.isNotEmpty()) TRACK else 0f
            is IslandContent.Peek -> content.card?.let { job(it, content.text) + facts(it) } ?: row(messageRows(content, scale) + if (nameBeside(content, scale) == null) 1 else 0)
            is IslandContent.Clock, is IslandContent.Progress -> row(2) + if (buttonRow) 48f * scale + 16f else 0f
            else -> row(1) + if (buttonRow) 48f * scale + 16f else 0f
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
        // ponytail: ~42 characters per line at 1x; measure the text if a last line is ever cut too early.
        val perLine = (42f / fontScale.coerceAtLeast(1f)).toInt()
        val length = message.length + if (c.chat.isEmpty()) 0 else minOf(c.chat.length, 24) + 2
        return ((length + perLine - 1) / perLine).coerceIn(1, peekMessageLines(fontScale))
    }

    /** What of the sender's name fits beside the camera; null when nothing does. */
    fun nameBeside(c: IslandContent.Peek, fontScale: Float): String? = if (c.person) IslandText.shortName(c.title, beside(fontScale)) else null

    /** "200 m" is large and still fits there; "Head north" isn't a distance. */
    fun distanceBeside(c: IslandContent.Navigation, fontScale: Float): String? =
        IslandText.clean(c.primary).takeIf { it.length in 1..7 && it[0].isDigit() }

    fun turnRows(c: IslandContent.Navigation, fontScale: Float): Int =
        if (distanceBeside(c, fontScale) == null || IslandText.clean(c.secondary).length * fontScale.coerceAtLeast(1f) > 38f) 2 else 1
}
