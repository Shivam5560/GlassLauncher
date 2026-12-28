package com.shivam.glasslauncher.overlay.island

import com.shivam.glasslauncher.overlay.notifications.Job
import com.shivam.glasslauncher.overlay.notifications.JobCard
import com.shivam.glasslauncher.overlay.notifications.mask

/**
 * Everything the Dynamic Island can show. Higher [priority] wins the main slot. [transient]
 * activities (short feedback) take over the main slot for a moment but never sit in the split slot.
 */
enum class IslandKind(val priority: Int, val transient: Boolean, val title: String, val autoExpand: Boolean = false) {
    IncomingCall(100, false, "Incoming calls", autoExpand = true),
    Ringer(95, true, "Ringer & silent feedback"),
    Peek(85, true, "Notification peek", autoExpand = true),
    /** Under a message, which only passes by: a code waits for up to five minutes. */
    Code(84, false, "One-time codes", autoExpand = true),
    OngoingCall(80, false, "Ongoing calls"),
    Charging(75, true, "Charging"),
    Earbuds(73, true, "Earbuds connected", autoExpand = true),
    Navigation(70, false, "Navigation (Google Maps)"),
    Trip(65, false, "Rides & deliveries"),
    Timer(60, false, "Timer"),
    Stopwatch(55, false, "Stopwatch"),
    Live(52, false, "Other live apps"),
    Progress(50, false, "Downloads & uploads"),
    Music(40, false, "Music"),
    Quick(42, true, "Quick buttons: hold the empty pill", autoExpand = true);

    /**
     * As on iOS, a tap opens the app and a hold opens the card. Charging and the ringer switch have no app: there a tap
     * opens the card, and the settings only from the open card. A code is wanted here, not in the message it came with.
     */
    fun tapOpens(expanded: Boolean): Boolean = expanded || (this != Charging && this != Ringer && this != Code)

    /** As an iOS banner: open, it is a card of its own below the pill, and the pill goes on with what was live. */
    val underPill: Boolean get() = this == Peek || this == Code || this == Quick
}

enum class RingerMode { Normal, Vibrate, Silent }

sealed interface IslandContent {
    data class Music(val title: String, val artist: String, val playing: Boolean) : IslandContent
    data class Charging(val level: Int, val watts: Float?) : IslandContent
    data class Call(val name: String, val incoming: Boolean, val since: Long, val notificationKey: String) : IslandContent
    /** [base] is the chronometer base (Notification.when); [text] is the notification text as a fallback. */
    data class Clock(val label: String, val base: Long, val countDown: Boolean, val hasChronometer: Boolean, val text: String) : IslandContent {
        /** No running clock: a finished timer ("Time's up!" over the original "10 seconds") or a paused one. */
        val stoppedLabel: String get() = if (label.length <= 14) label else text
    }
    data class Navigation(val primary: String, val secondary: String, /** Arrival, time and distance left. */ val rest: String = "") : IslandContent
    data class Progress(val title: String, val progress: Int, val max: Int, val indeterminate: Boolean, val upload: Boolean) : IslandContent {
        val fraction: Float get() = if (indeterminate || max <= 0) 0f else (progress.toFloat() / max).coerceIn(0f, 1f)
    }
    data class Trip(val title: String, val text: String, val minutes: Int?, val fraction: Float, val card: JobCard = JobCard(Job.Other)) : IslandContent
    data class Peek(
        val appLabel: String, val title: String, val text: String, val card: JobCard? = null,
        /** From somebody: their picture stands beside it. */
        val person: Boolean = false,
        /** The group it was written in. */
        val chat: String = "",
        /** Of a mail; [text] is then the mail itself. */
        val subject: String = "",
        /** Messages of this chat since the card came. */
        val count: Int = 1,
        /** A call nobody took, from [title]. */
        val missed: Boolean = false,
    ) : IslandContent
    /** The empty pill, held: torch, timer and recorder. */
    data object Quick : IslandContent
    data class Code(val code: String, val spaced: String, val from: String, val purpose: String, val copied: Boolean = false) : IslandContent
    /** [level] is the one number Bluetooth gives; the earbuds' own app keeps left, right and case to itself. */
    data class Earbuds(val name: String, val level: Int) : IslandContent
    /** Any app that asked for a live update, or whose running notification Glass has a card for. */
    data class Live(
        val title: String,
        val text: String,
        /** The few characters the app wants in the pill. */
        val short: String,
        /** Null without a progress bar. */
        val fraction: Float?,
        val steps: List<Float>,
        val card: JobCard,
        /** Base of a running clock; 0 for none. */
        val clock: Long,
        val countDown: Boolean,
        val accent: Int,
    ) : IslandContent
    data class Ringer(val mode: RingerMode) : IslandContent
}

/**
 * One live activity. [id] is stable for the activity's life ("music:pkg", "progress:<key>") so a
 * swipe-dismissal sticks until the activity ends. [notificationKey] / [sourcePackage] are what a
 * long-press opens.
 */
data class IslandActivity(
    val id: String,
    val kind: IslandKind,
    val since: Long,
    val content: IslandContent,
    val sourcePackage: String? = null,
    val notificationKey: String? = null,
    /** The stage an order is at: swiped away, it comes back at the next one. */
    val part: String = "",
) {
    /** What a swipe puts away: the activity, or only this stage of it. */
    val dismissKey: String get() = if (part.isEmpty()) id else "$id:$part"
}

/** The activity as a locked phone may show it: codes, PINs and numbers to hand over are gone. */
fun IslandActivity.withoutSecrets(): IslandActivity = when (val c = content) {
    is IslandContent.Code -> copy(content = c.copy(code = "", spaced = "", from = "", purpose = ""))
    is IslandContent.Trip -> copy(content = c.copy(title = c.card.mask(c.title), text = c.card.mask(c.text), card = c.card.withoutSecrets()))
    is IslandContent.Live -> copy(content = c.copy(title = c.card.mask(c.title), text = c.card.mask(c.text), short = c.card.mask(c.short), card = c.card.withoutSecrets()))
    else -> this
}

/**
 * [next] and [previous]: what a sideways swipe on the pill brings forward; null when nothing else is live.
 * [third]: what stands beside [secondary] in the pill while [primary] is a card below it.
 */
data class IslandSlots(val primary: IslandActivity?, val secondary: IslandActivity?, val next: String? = null, val previous: String? = null, val third: IslandActivity? = null) {
    val isSplit: Boolean get() = primary != null && secondary != null
    companion object { val EMPTY = IslandSlots(null, null) }
}

object IslandArbiter {

    private val order = compareByDescending<IslandActivity> { it.kind.priority }
        .thenByDescending { it.since }
        .thenBy { it.id }

    /**
     * Picks what the island shows:
     *  - the main slot is the highest-priority enabled, non-dismissed activity (newest first on ties);
     *  - an incoming call takes the whole island (no split);
     *  - [front], the activity the user brought forward, leads the running ones, and the rest follow round;
     *  - the split slot is the next running activity of a different kind or from a different app, so a
     *    short alert (ringer, peek, charging) pushes the running activity aside instead of hiding it.
     */
    fun resolve(
        activities: List<IslandActivity>,
        enabled: (IslandKind) -> Boolean = { true },
        dismissed: Set<String> = emptySet(),
        front: String? = null,
    ): IslandSlots {
        val candidates = activities.filter { enabled(it.kind) && it.dismissKey !in dismissed }.sortedWith(order)
        val primary = candidates.firstOrNull() ?: return IslandSlots.EMPTY
        if (primary.kind == IslandKind.IncomingCall) return IslandSlots(primary, null)
        val running = candidates.filterNot { it.kind.transient }
        val from = running.indexOfFirst { it.id == front }.coerceAtLeast(0)
        val round = running.drop(from) + running.take(from)
        if (primary.kind.transient) return IslandSlots(primary, round.firstOrNull(), third = partner(round))
        val main = round.first()
        val secondary = partner(round)
        val third = secondary?.let { s -> partner(listOf(s) + round.drop(1).filter { it.id != s.id }) }
        return IslandSlots(main, secondary, next = round.getOrNull(1)?.id, previous = round.last().id.takeIf { round.size > 1 }, third = third)
    }

    /** Whether a swipe on the pill that leads to no other activity hides [a]. Sideways looks for the next one, so it must not lose the last. */
    fun putsAway(a: IslandActivity, sideways: Int): Boolean = sideways == 0 || a.kind.transient

    /** What may stand beside the first of [round]: something of another kind or from another app. */
    private fun partner(round: List<IslandActivity>): IslandActivity? =
        round.drop(1).firstOrNull { it.kind != round[0].kind || it.sourcePackage != round[0].sourcePackage }

    /** Dismissals only last while their activity exists; drop ids that are gone. */
    fun pruneDismissed(dismissed: Set<String>, activities: List<IslandActivity>): Set<String> {
        if (dismissed.isEmpty()) return dismissed
        val live = activities.mapTo(HashSet()) { it.dismissKey }
        return dismissed.filterTo(HashSet()) { it in live }
    }
}

/** What the engine knows between recomputes: the live activities and the ids swiped away. */
data class IslandState(val activities: List<IslandActivity> = emptyList(), val dismissed: Set<String> = emptySet())

sealed interface IslandEvent {
    /** The sources (notifications, media, charging, ringer, peeks, demo) report the activities alive now. */
    data class Sync(val activities: List<IslandActivity>) : IslandEvent
    /** The user swiped an activity away. */
    data class Dismiss(val id: String) : IslandEvent
}

object IslandReducer {
    /** Pure state transition. A dismissal only lasts while its activity is still live (see pruneDismissed). */
    fun reduce(state: IslandState, event: IslandEvent): IslandState = when (event) {
        is IslandEvent.Sync -> IslandState(
            activities = event.activities,
            dismissed = IslandArbiter.pruneDismissed(state.dismissed, event.activities),
        )
        is IslandEvent.Dismiss -> state.copy(dismissed = state.dismissed + event.id)
    }
}
