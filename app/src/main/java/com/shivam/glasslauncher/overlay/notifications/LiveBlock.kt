package com.shivam.glasslauncher.overlay.notifications

import com.shivam.glasslauncher.overlay.island.IslandClassifier
import com.shivam.glasslauncher.overlay.island.IslandContent
import com.shivam.glasslauncher.overlay.island.IslandText
import kotlin.math.roundToInt

/** What the large block on the lock screen and in Notification Centre says about something that is running. */
data class LiveBlock(
    val line: String,
    val sub: String,
    /** The one big thing on the right ("12", "182/4") and its unit. */
    val hero: String,
    val unit: String,
    val minutes: Int?,
    val card: JobCard,
    /** Null for what has no stages: a score, a download. */
    val stage: TripStage?,
    /** How far along its line it is, 0..1; null without one. */
    val at: Float?,
    val steps: List<Float>,
    /** Over for good: it may leave. A driver at the door is not. */
    val done: Boolean,
    val accent: Int,
)

/** One thing the app said, and when it first did. */
data class LiveUpdate(val at: Long, val text: String, val stage: TripStage?)

/** "Arriving in 12 mins" and nothing else: the big number says it already. */
private val ONLY_MINUTES = Regex("""^(?:arriv\w+|reaching|deliver\w+|eta)?\W*(?:in|by|within)?\W*\d[\d\s–-]*min\w*(?:\s+(?:away|left))?\W*$""", RegexOption.IGNORE_CASE)
private val DELIVERED = Regex("""(?<!be )\bdelivered\b|\brate (?:your|the)\b|\benjoy your\b""", RegexOption.IGNORE_CASE)

/** The block for [e], or null when an ordinary card says as much. Read by the island's own rules, so both always agree. */
fun liveBlock(e: NotifEntry): LiveBlock? {
    val parts = listOf(e.title, e.text).map(IslandText::clean).filter { it.isNotEmpty() }
    val said = parts.filterNot(ONLY_MINUTES::matches).ifEmpty { parts }
    val line = said.firstOrNull() ?: return null
    liveTrip(e)?.let { trip ->
        val card = readJob(e) ?: JobCard(jobOf(e.packageName) ?: Job.Other)
        val stage = trip.stage
        // The app's own number, kept within the stage its words name: Swiggy says "arrived" at 71 of 100.
        val at = when (stage) {
            null -> TripTrack.fraction(e, trip)
            TripStage.Here -> 1f
            else -> TripTrack.fraction(e, trip).coerceIn(stage.ordinal / 3f, (stage.ordinal + 0.85f) / 3f)
        }
        return LiveBlock(
            line, card.rest(said.getOrElse(1) { "" }), trip.minutes?.toString().orEmpty(), if (trip.minutes == null) "" else "min", trip.minutes,
            card, stage, at, emptyList(), DELIVERED.containsMatchIn("${e.title} ${e.text}"), e.accent,
        )
    }
    return when (val c = IslandClassifier.classify(e)?.content) {
        is IslandContent.Live -> {
            val (hero, unit) = when {
                c.card.hero.isNotEmpty() -> c.card.hero to c.card.unit
                c.short.isNotBlank() -> IslandText.clean(c.short) to ""
                c.fraction != null && c.card.good == null -> "${(c.fraction * 100).roundToInt()}" to "%"
                else -> "" to ""
            }
            if (hero.isEmpty() && c.card.facts.isEmpty() && c.card.good == null) return null
            LiveBlock(line, c.card.rest(said.getOrElse(1) { "" }), hero, unit, null, c.card, null, c.fraction, c.steps, c.card.good == true, e.accent)
        }
        is IslandContent.Progress -> {
            if (c.indeterminate || e.isClearable) return null
            val f = (c.progress.toFloat() / c.max).coerceIn(0f, 1f)
            LiveBlock(line, said.getOrElse(1) { "" }, "${(f * 100).roundToInt()}", "%", null, JobCard(jobOf(e.packageName) ?: Job.Other), null, f, emptyList(), false, e.accent)
        }
        else -> null
    }
}

/** What one order is known by. Some apps update one notification; others send a new, clearable one for every stage. */
val NotifEntry.liveId: String get() = if (isClearable) packageName else key

object LiveLog {
    private const val MOST = 20
    private val NUMBERS = Regex("""\d+""")

    /** [log] with what [b] says, if that is new; a changed number alone is not. */
    fun add(log: List<LiveUpdate>, b: LiveBlock, at: Long): List<LiveUpdate> {
        val last = log.lastOrNull()
        // The next order of the same app. A ride goes on after the driver "is here".
        val again = last?.stage != null && b.stage != null && b.stage < last.stage && (b.stage == TripStage.Placed || last.stage == TripStage.Here && b.card.job != Job.Ride)
        if (last != null && !again && last.stage == b.stage && NUMBERS.replace(last.text, "") == NUMBERS.replace(b.line, "")) return log
        return ((if (again) emptyList() else log) + LiveUpdate(at, b.line, b.stage)).takeLast(MOST)
    }

    /** When each stage up to [stage] was first seen; one that Glass never saw has no time. */
    fun times(log: List<LiveUpdate>, stage: TripStage): Map<TripStage, Long> =
        log.filter { it.stage != null && it.stage <= stage }.groupBy { it.stage!! }.mapValues { (_, l) -> l.minOf { it.at } }
}

/** A delivered order's block is one line after the first of these, and an ordinary card after the second. */
const val LIVE_SHRINK_MS = 60_000L
const val LIVE_LEAVE_MS = 5 * 60_000L

/** What gets a block, the one that arrives first on top, and everything else. One block for each order ([liveId]). */
fun splitLive(entries: List<NotifEntry>, now: Long, log: (NotifEntry) -> List<LiveUpdate>): Pair<List<NotifEntry>, List<NotifEntry>> {
    val blocks = entries.filterNot { it.isGroupSummary }.mapNotNull { e -> (if (liveTrip(e, now) == null && liveTrip(e) != null) null else liveBlock(e))?.let { e to it } }
        .filterNot { (e, b) -> b.done && now - (log(e).lastOrNull()?.at ?: e.postTime) >= LIVE_LEAVE_MS }
        .sortedByDescending { it.first.postTime }.distinctBy { it.first.liveId }
        .sortedBy { (_, b) -> if (b.done) Int.MAX_VALUE else if (b.stage == TripStage.Here) 0 else b.minutes ?: (Int.MAX_VALUE - 1) }
        .map { it.first }
    val keys = blocks.mapTo(HashSet()) { it.key }
    return blocks to entries.filterNot { it.key in keys }
}
