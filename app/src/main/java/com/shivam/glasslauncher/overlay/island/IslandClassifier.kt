package com.shivam.glasslauncher.overlay.island

import com.shivam.glasslauncher.overlay.notifications.Job
import com.shivam.glasslauncher.overlay.notifications.JobCard
import com.shivam.glasslauncher.overlay.notifications.NotifArtwork
import com.shivam.glasslauncher.overlay.notifications.NotifEntry
import com.shivam.glasslauncher.overlay.notifications.jobOf
import com.shivam.glasslauncher.overlay.notifications.oneTimeCode
import com.shivam.glasslauncher.overlay.notifications.readJob
import com.shivam.glasslauncher.overlay.notifications.senderName

/**
 * Turns notifications into island activities (docs/CONSTRAINTS.md: island content only exists if
 * the app posts an ongoing or progress notification). Pure, so it is unit-tested.
 */
object IslandClassifier {

    val CLOCK_PACKAGES = setOf(
        "com.android.deskclock", // AOSP and HyperOS / MIUI Clock
        "com.google.android.deskclock",
        "com.sec.android.app.clockpackage",
        "com.oneplus.deskclock",
        "com.coloros.alarmclock",
    )
    val MAPS_PACKAGES = setOf("com.google.android.apps.maps")

    private const val CATEGORY_CALL = "call"
    private const val CATEGORY_EMAIL = "email"
    private const val CATEGORY_MESSAGE = "msg"
    private const val CATEGORY_NAVIGATION = "navigation"
    private const val CATEGORY_STOPWATCH = "stopwatch"
    private const val CATEGORY_PROGRESS = "progress"
    private const val CATEGORY_TRANSPORT = "transport"
    private const val CATEGORY_SERVICE = "service"
    private const val CATEGORY_SYSTEM = "sys"
    private val UPLOAD_WORDS = listOf("upload", "sending", "backing up", "backup", "syncing")

    /** The ongoing activity a notification represents, or null if it is just a message. */
    fun classify(e: NotifEntry): IslandActivity? {
        if (e.isGroupSummary || e.isMedia) return null
        val isCall = e.category == CATEGORY_CALL || e.template == "CallStyle"
        if (isCall) {
            val incoming = e.callType == 1 || e.callType == 3 ||
                (e.callType == 0 && e.hasFullScreenIntent && !e.usesChronometer)
            val ongoing = !incoming && (e.callType == 2 || e.usesChronometer || e.isOngoing)
            if (!incoming && !ongoing) return null
            val name = e.title.ifBlank { e.text }.ifBlank { "Call" }
            return IslandActivity(
                id = "call:${e.key}",
                kind = if (incoming) IslandKind.IncomingCall else IslandKind.OngoingCall,
                since = e.postTime,
                // Dialers repost with a fresh `when` once answered and only then turn on the chronometer; 0 = still ringing.
                content = IslandContent.Call(name, incoming, if (e.usesChronometer && e.whenTime > 0) e.whenTime else 0L, e.key),
                sourcePackage = e.packageName,
                notificationKey = e.key,
            )
        }
        if ((e.packageName in MAPS_PACKAGES && e.isOngoing) || e.category == CATEGORY_NAVIGATION) {
            return IslandActivity(
                id = "nav:${e.key}",
                kind = IslandKind.Navigation,
                since = e.postTime,
                content = IslandContent.Navigation(e.title.ifBlank { e.text }, if (e.title.isBlank()) "" else e.text, e.subText),
                sourcePackage = e.packageName,
                notificationKey = e.key,
            )
        }
        if ((e.packageName in CLOCK_PACKAGES || e.category == CATEGORY_STOPWATCH) && e.isOngoing) {
            val kind = clockKind(e)
            if (kind != null) {
                return IslandActivity(
                    id = "${kind.name.lowercase()}:${e.key}",
                    kind = kind,
                    since = e.postTime,
                    content = IslandContent.Clock(
                        label = e.title.ifBlank { if (kind == IslandKind.Timer) "Timer" else "Stopwatch" },
                        base = e.whenTime,
                        countDown = kind == IslandKind.Timer,
                        hasChronometer = e.usesChronometer && e.whenTime > 0,
                        text = e.text,
                    ),
                    sourcePackage = e.packageName,
                    notificationKey = e.key,
                )
            }
        }
        val trip = if (e.isClearable && e.progressMax <= 0) null else com.shivam.glasslauncher.overlay.notifications.liveTrip(e)
        if (trip != null) {
            return IslandActivity(
                id = "trip:${e.key}",
                kind = IslandKind.Trip,
                since = e.postTime,
                content = IslandContent.Trip(e.title.ifBlank { e.appLabel }, e.text, trip.minutes, com.shivam.glasslauncher.overlay.notifications.TripTrack.fraction(e, trip), readJob(e) ?: JobCard(jobOf(e.packageName) ?: Job.Other)),
                sourcePackage = e.packageName,
                notificationKey = e.key,
                part = "${trip.stage}" + if (trip.minutes != null && trip.minutes <= 1) ":now" else "",
            )
        }
        oneTimeCode(e)?.let { c ->
            return IslandActivity(
                id = "code:${e.key}:${c.code}",
                kind = IslandKind.Code,
                since = e.postTime,
                content = IslandContent.Code(c.code, c.spaced, senderName(e.title.ifBlank { e.appLabel }), c.purpose),
                sourcePackage = e.packageName,
                notificationKey = e.key,
            )
        }
        live(e)?.let { return it }
        if (e.progressMax > 0 || e.progressIndeterminate) {
            val haystack = (e.title + " " + e.text + " " + (e.channelId ?: "")).lowercase()
            return IslandActivity(
                id = "progress:${e.key}",
                kind = IslandKind.Progress,
                since = e.postTime,
                content = IslandContent.Progress(
                    title = e.title.ifBlank { e.appLabel },
                    progress = e.progress,
                    max = e.progressMax,
                    indeterminate = e.progressIndeterminate || e.progressMax <= 0,
                    upload = UPLOAD_WORDS.any { it in haystack },
                ),
                sourcePackage = e.packageName,
                notificationKey = e.key,
            )
        }
        return null
    }

    /**
     * Any app that asks Android for a live update, and a running notification of an app Glass has a card for (a score,
     * a train, a recording). A plain "running in the background" note is neither.
     */
    private fun live(e: NotifEntry): IslandActivity? {
        val running = e.isOngoing || !e.isClearable
        val card = readJob(e)
        val recording = jobOf(e.packageName) == Job.Recording && e.usesChronometer
        if (!e.isLiveUpdate && !(running && (card?.job.let { it != null && it != Job.Other } || recording))) return null
        if (e.title.isBlank() && e.text.isBlank()) return null
        return IslandActivity(
            id = "live:${e.key}",
            kind = IslandKind.Live,
            since = e.postTime,
            content = IslandContent.Live(
                title = e.title.ifBlank { e.appLabel },
                text = e.text,
                short = e.critical,
                fraction = if (e.progressMax > 0 && !e.progressIndeterminate) (e.progress.toFloat() / e.progressMax).coerceIn(0f, 1f) else null,
                steps = e.steps,
                card = card ?: JobCard(jobOf(e.packageName) ?: Job.Other),
                clock = if (e.usesChronometer) e.whenTime else 0L,
                countDown = e.chronometerCountDown,
                accent = e.accent,
            ),
            sourcePackage = e.packageName,
            notificationKey = e.key,
        )
    }

    private fun clockKind(e: NotifEntry): IslandKind? {
        if (e.category == CATEGORY_STOPWATCH) return IslandKind.Stopwatch
        val words = (e.title + " " + e.text + " " + (e.channelId ?: "")).lowercase()
        return when {
            e.usesChronometer && e.chronometerCountDown -> IslandKind.Timer
            "stopwatch" in words -> IslandKind.Stopwatch
            "timer" in words -> IslandKind.Timer
            e.usesChronometer -> IslandKind.Stopwatch
            else -> null // alarms, bedtime and other clock notifications are not live activities
        }
    }

    /** Whether a newly posted notification gets a short island peek; [on]: one whose own kind is switched off is a message again. */
    fun isPeekCandidate(e: NotifEntry, ownPackage: String, on: (IslandKind) -> Boolean = { true }): Boolean =
        !e.isOngoing && e.isClearable && !e.isGroupSummary && !e.isMedia &&
            e.packageName != ownPackage &&
            // Many phones keep missed calls silent; the card is wanted all the same.
            e.importance >= (if (Cards.isMissedCall(e)) 2 else 3) &&
            e.category !in setOf(CATEGORY_PROGRESS, CATEGORY_TRANSPORT, CATEGORY_CALL, CATEGORY_SERVICE, CATEGORY_SYSTEM) &&
            (e.title.isNotBlank() || e.text.isNotBlank()) &&
            classify(e)?.takeIf { on(it.kind) } == null

    private fun peekOf(e: NotifEntry): IslandContent.Peek {
        if (Cards.isMissedCall(e)) return IslandContent.Peek(e.appLabel, Cards.missedCaller(e), "Missed call", person = true, missed = true)
        // Mail apps send "subject, new line, the mail".
        val lines = if (e.category == CATEGORY_EMAIL) e.text.trim().split('\n', limit = 2) else emptyList()
        return IslandContent.Peek(
            e.appLabel, e.title.ifBlank { e.appLabel }, lines.getOrNull(1) ?: e.text, readJob(e)?.takeIf { it.job != Job.Other },
            person = e.conversation != null || e.artwork == NotifArtwork.Avatar || e.category == CATEGORY_EMAIL || e.category == CATEGORY_MESSAGE,
            chat = e.subtitle, subject = if (lines.size == 2) lines[0] else "",
        )
    }

    fun peek(e: NotifEntry, now: Long): IslandActivity = IslandActivity(
        id = "peek:${e.key}:${e.postTime}",
        kind = IslandKind.Peek,
        since = now,
        content = peekOf(e),
        sourcePackage = e.packageName,
        notificationKey = e.key,
    )
}
