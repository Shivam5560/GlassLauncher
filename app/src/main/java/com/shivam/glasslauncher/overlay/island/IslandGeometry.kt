package com.shivam.glasslauncher.overlay.island

import com.shivam.glasslauncher.overlay.notifications.rest
import kotlin.math.max

/** Camera exclusion geometry in dp, independent of rendering and safe to regression-test. */
object IslandGeometry {
    /** Where the text of an open card starts: right under the hole. */
    fun textTop(cameraBottom: Float?, pillTop: Float): Float = max(16f, cameraBottom?.let { it - pillTop + 4f } ?: 16f)

    /** Between the pill and a card below it. */
    const val GAP = 8f

    /** Where the message starts on a card below the pill: under the name, with no camera to clear. */
    fun cardTextTop(fontScale: Float): Float = EDGE + 24f * fontScale.coerceAtLeast(1f)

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
            is IslandContent.Quick -> EDGE + 60f + 6f + 18f * scale + EDGE
            is IslandContent.Code -> textTop + 58f + (if (content.purpose.isEmpty()) 0f else 18f * scale) + 16f
            is IslandContent.Navigation -> row(turnRows(content, scale)) + if (content.rest.isBlank()) 0f else 9f + 18f * scale + 14f
            is IslandContent.Trip -> job(content.card, content.text) + if (content.card.facts.isNotEmpty()) facts(content.card) else if (content.card.job == com.shivam.glasslauncher.overlay.notifications.Job.Grocery) 0f else TRACK
            is IslandContent.Live -> job(content.card, content.text) + if (content.card.facts.isNotEmpty()) facts(content.card) else if (content.fraction != null && content.steps.isNotEmpty()) TRACK else 0f
            is IslandContent.Peek -> content.card?.let { row(if (IslandText.clean(it.rest(content.text)).isEmpty()) 0 else 1) + facts(it) } ?: row(messageRows(content, scale))
            is IslandContent.Clock, is IslandContent.Progress -> row(2) + if (buttonRow) 48f * scale + 16f else 0f
            else -> row(1) + if (buttonRow) 48f * scale + 16f else 0f
        }
    }

    /** The buttons of a pulled card, or the field in their place. */
    const val BUTTONS = 46f
    /** Longer messages scroll. */
    const val MOST_ROWS = 9

    /** Lines of the whole message with its own line breaks. */
    fun wholeRows(c: IslandContent.Peek, fontScale: Float): Int {
        val perLine = (42f / fontScale.coerceAtLeast(1f)).toInt()
        val chat = if (c.chat.isEmpty()) 0 else c.chat.length + 2
        val text = c.text.trim().split('\n').mapIndexed { i, line -> ((line.length + if (i == 0) chat else 0) + perLine - 1) / perLine }.sumOf { it.coerceAtLeast(1) }
        return (if (c.text.isBlank()) 0 else text) + if (c.subject.isEmpty()) 0 else 1
    }

    /** Height of the card under the pill; writing takes the place of the buttons, so the card keeps still. */
    fun cardHeight(content: IslandContent, fontScale: Float, stage: CardStage): Float {
        val scale = fontScale.coerceAtLeast(1f)
        val top = cardTextTop(scale)
        if (stage == CardStage.Short || content !is IslandContent.Peek) return openHeight(content, top, scale)
        if (stage == CardStage.Sent) return rowHeight(top, scale, 2)
        return max(EDGE + face(2), top + 20f * scale * wholeRows(content, scale).coerceAtMost(MOST_ROWS)) + EDGE + BUTTONS * scale + BOTTOM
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

    /** "200 m" is large and still fits there; "Head north" isn't a distance. */
    fun distanceBeside(c: IslandContent.Navigation, fontScale: Float): String? =
        IslandText.clean(c.primary).takeIf { it.length in 1..7 && it[0].isDigit() }

    fun turnRows(c: IslandContent.Navigation, fontScale: Float): Int =
        if (distanceBeside(c, fontScale) == null || IslandText.clean(c.secondary).length * fontScale.coerceAtLeast(1f) > 38f) 2 else 1
}
