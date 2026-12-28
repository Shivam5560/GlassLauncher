package com.shivam.glasslauncher.overlay.notifications

/** How far a ride or an order is; [start] is where on the track that stage begins. */
enum class TripStage(val start: Float) { Placed(0.06f), Preparing(0.28f), OnTheWay(0.55f), Here(1f) }

/** A ride or a delivery in progress: the minutes left and the stage, as far as the app says. */
data class LiveTrip(val minutes: Int?, val stage: TripStage?)

private val TRIP_JOBS = setOf(Job.Ride, Job.Food, Job.Grocery)
private val ABOUT = Regex("captain|driver|rider|valet|courier|delivery|order|ride|cab|bike|auto|food|parcel")
/** Offers borrow the same words ("your ride is 5 min away, 50% off"). */
private val OFFER = Regex("""%\s?off|\boffers?\b|coupon|cashback|discount|\bdeals?\b|\bsale\b|(book|order|ride) now|free delivery""")
internal fun isOffer(text: String): Boolean = OFFER.containsMatchIn(text.lowercase())

private val STAGES = listOf(
    TripStage.Here to Regex("has arrived|have arrived|\\barrived\\b|is here|has reached|at your (door|location|pickup|gate)|waiting for you|(?<!be )delivered"),
    // "Will be picked up shortly" is still in the kitchen.
    TripStage.Preparing to Regex("(?:to|will) be picked"),
    TripStage.OnTheWay to Regex("on (the|its|his|her|their) way|picked up|out for delivery|\\baway\\b|en route|heading|(ride|trip) (has )?started"),
    TripStage.Preparing to Regex("prepar|cooking|being packed|\\bpacking\\b|kitchen|accepted|assigned|is confirmed"),
    TripStage.Placed to Regex("placed|confirm|received|booked|searching|looking for|finding"),
    // "Being prepared, arriving in 25 min" isn't on its way yet: this only counts when nothing else is said.
    TripStage.OnTheWay to Regex("arriv|reaching"),
)
private val MAKING = Regex("prepar|cooking|pack|kitchen|be picked|assigned")
private val MINUTES = Regex("""(?:(\d)\s*(?:h|hrs?|hours?)\s*)?(\d{1,3})(?:\s*[-\u2013]\s*(\d{1,3}))?\s*min(?:s|utes?)?\b""")

/**
 * The trip [e] is about, or null. Apps rarely mark these in a way Android can tell, so it is read from the text:
 * an ongoing notification (or a fresh one from a known ride or food app) that says where the order is. Whatever
 * the app doesn't say isn't guessed.
 */
fun liveTrip(e: NotifEntry, now: Long = e.postTime): LiveTrip? {
    val progress = e.progressMax > 0 || e.progressIndeterminate
    if (e.isSystem || e.isMedia || e.isGroupSummary || e.category == "call" || e.category == "navigation" || e.template == "CallStyle") return null
    val known = jobOf(e.packageName) in TRIP_JOBS
    val live = !e.isClearable || progress
    if (!live && !(known && now - e.postTime < 45 * 60_000L)) return null
    val words = listOf(e.title, e.text, e.subText, e.critical).joinToString(" . ").lowercase()
    if (!known && !ABOUT.containsMatchIn(words)) return null
    if (!e.isService && !progress && OFFER.containsMatchIn(words)) return null
    val stage = STAGES.firstOrNull { it.second.containsMatchIn(words) }?.first
        // A driver who accepted is coming; a kitchen that accepted has not begun.
        ?.let { if (it == TripStage.Preparing && jobOf(e.packageName) != Job.Ride && !MAKING.containsMatchIn(words)) TripStage.Placed else it }
    val minutes = MINUTES.find(words)?.let { m ->
        val (hours, from, to) = m.destructured
        (hours.toIntOrNull() ?: 0) * 60 + maxOf(from.toInt(), to.toIntOrNull() ?: 0)
    }
    return when {
        stage == TripStage.Here -> LiveTrip(null, stage)
        // One word alone ("order confirmed") is enough only from an app that does nothing else.
        stage != null && (known || minutes != null || progress) -> LiveTrip(minutes, stage)
        known && live && minutes != null -> LiveTrip(minutes, null)
        else -> null
    }
}

/** How far along the track a trip is. Minutes are measured against the longest wait seen for that stage. */
object TripTrack {
    private val longest = HashMap<String, Int>()

    fun fraction(e: NotifEntry, trip: LiveTrip): Float {
        if (e.progressMax > 0) return (e.progress.toFloat() / e.progressMax).coerceIn(0f, 1f)
        val from = (trip.stage ?: TripStage.OnTheWay).start
        val to = TripStage.entries.firstOrNull { it.start > from }?.start ?: 1f
        val left = trip.minutes ?: return from
        if (longest.size > 60) longest.clear()
        val most = maxOf(longest["${e.key}|${trip.stage}"] ?: left, left, 1)
        longest["${e.key}|${trip.stage}"] = most
        return from + (to - from) * (1f - left.toFloat() / most)
    }
}
