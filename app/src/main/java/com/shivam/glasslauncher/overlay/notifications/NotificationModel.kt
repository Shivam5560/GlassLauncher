package com.shivam.glasslauncher.overlay.notifications

/**
 * Plain snapshot of one active notification (no Android types, so grouping, stacking and the
 * island classifier are unit-testable). Built by [NotificationHub] from a StatusBarNotification.
 */
data class NotifEntry(
    val key: String,
    val packageName: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val postTime: Long,
    val subText: String = "",
    /** Android 16: the few characters an app wants on a live chip ("5 min"). */
    val critical: String = "",
    /** StatusBarNotification.groupKey; entries sharing it belong to one app-defined group. */
    val groupKey: String? = null,
    val isGroupSummary: Boolean = false,
    val isOngoing: Boolean = false,
    val isClearable: Boolean = true,
    /** Belongs to a running foreground service: a ride, a timer, a download in progress. */
    val isService: Boolean = false,
    val category: String? = null,
    val progress: Int = 0,
    val progressMax: Int = 0,
    val progressIndeterminate: Boolean = false,
    val usesChronometer: Boolean = false,
    val chronometerCountDown: Boolean = false,
    /** Notification.when: the chronometer base for timers, stopwatches and calls. */
    val whenTime: Long = 0L,
    /** Simple name of the template style, e.g. "CallStyle", "MediaStyle", "MessagingStyle". */
    val template: String? = null,
    /** Notification.EXTRA_CALL_TYPE: 1 incoming, 2 ongoing, 3 screening, 0 unknown. */
    val callType: Int = 0,
    val hasFullScreenIntent: Boolean = false,
    /** Carries a media session (music players); shown as the pinned live card instead. */
    val isMedia: Boolean = false,
    /** NotificationManager importance from the ranking (3 = default). */
    val importance: Int = 3,
    val channelId: String? = null,
    val actions: List<NotifAction> = emptyList(),
    val visibility: Int = 0, // Notification.VISIBILITY_PRIVATE; -1 is secret
    /** Posted by a preinstalled system app (Android System, System UI, HyperOS services). */
    val isSystem: Boolean = false,
    /** Notification.publicVersion: the app's own safe lock-screen text ("2 new messages"). */
    val publicTitle: String = "",
    val publicText: String = "",
    /** The chat or group a message belongs to, under the sender's name. */
    val subtitle: String = "",
    /** Set for messages: each chat is its own card on iOS instead of joining the app's pile. */
    val conversation: String? = null,
    val artwork: NotifArtwork = NotifArtwork.None,
    /** Android 16: the app asked for a live update, so it has a place on the island whatever it is about. */
    val isLiveUpdate: Boolean = false,
    /** Where the stops of a live update's track are, 0..1. */
    val steps: List<Float> = emptyList(),
    /** Notification.color, 0 for none. */
    val accent: Int = 0,
    /** The newest message of the chat is the user's own. */
    val fromMe: Boolean = false,
) {
    /** What it stacks with: its chat, or everything else from the app. */
    val stackId: String get() = conversation?.let { "$packageName|$it" } ?: packageName

    /**
     * Sticky system status (USB debugging, charging, "running in background") that Android won't let
     * anyone cancel. Listed like the system shade, but Glass can hide it. Calls, timers, progress and
     * navigation are live activities and are never treated as status.
     */
    val isSystemStatus: Boolean get() = isSystem && !isClearable && !usesChronometer &&
        progressMax == 0 && !progressIndeterminate && category != "call" && category != "navigation" && template != "CallStyle"

    /**
     * An app's offer or reminder marked "ongoing" so it can't be cleared (Rapido, Swiggy). Android's own shade
     * lets go of these since version 14, so Glass does too; anything really running stays.
     */
    val isStickyNote: Boolean get() = !isSystem && !isClearable && !isService && !isMedia && progressMax == 0 && !progressIndeterminate &&
        category != "call" && category != "navigation" && template != "CallStyle" && liveTrip(this) == null

    /** Swipe and Clear All remove it: cancelled if Android allows, else hidden until reposted. */
    val canDismiss: Boolean get() = isClearable || isSystemStatus || isStickyNote
}

/** The notification's own picture: a sender's photo in place of the app icon, or a thumbnail on the right. */
enum class NotifArtwork { None, Avatar, Thumbnail }

/** [semantic]: what the app says the button does (Notification.Action.SEMANTIC_ACTION_…), whatever its language; 0 for nothing. */
data class NotifAction(val index: Int, val title: String, val hasRemoteInput: Boolean, val semantic: Int = 0)

/** One app's (or one chat's) notifications, shown as an iOS-style pile (collapsed) or a list (expanded). */
data class NotifStack(
    val packageName: String,
    val appLabel: String,
    /** Newest first. */
    val items: List<NotifEntry>,
    val expanded: Boolean,
) {
    val id: String get() = latest.stackId
    val latest: NotifEntry get() = items.first()
    val count: Int get() = items.size
    /** Cards drawn: every card when expanded, otherwise the front card plus up to two slivers. */
    val visibleLayers: Int get() = if (expanded) items.size else minOf(items.size, NotificationGrouping.MAX_PILE_LAYERS)
    /** Notifications hidden behind the front card while collapsed. */
    val hiddenCount: Int get() = if (expanded) 0 else items.size - 1
    val clearableKeys: List<String> get() = items.filter { it.canDismiss }.map { it.key }
}

object NotificationGrouping {

    const val MAX_PILE_LAYERS = 3

    /**
     * What the Notification Center lists: media notifications are dropped (the session is pinned
     * as a live card), and a group summary is dropped whenever any child of its group is present
     * (a lone summary is kept, since some apps post only the summary). One that says nothing is Android's own,
     * made for four or more notifications of an app; it was a card with only the app's name on it.
     */
    fun visible(entries: List<NotifEntry>): List<NotifEntry> {
        val groupsWithChildren = entries.filter { !it.isGroupSummary && it.groupKey != null }.mapTo(HashSet()) { it.groupKey }
        return entries.filter { e ->
            !e.isMedia && !(e.isGroupSummary && (e.groupKey in groupsWithChildren || e.title.isBlank() && e.text.isBlank()))
        }
    }

    /**
     * Groups [entries] into one stack per app, and one per chat. Items inside a stack are newest first, and stacks are
     * ordered by their newest notification. Stacks whose id is in [expanded] are expanded.
     */
    fun stacks(entries: List<NotifEntry>, expanded: Set<String> = emptySet()): List<NotifStack> =
        visible(entries)
            .groupBy { it.stackId }
            .map { (id, items) ->
                val sorted = items.sortedWith(compareByDescending<NotifEntry> { it.postTime }.thenBy { it.key })
                NotifStack(sorted.first().packageName, sorted.first().appLabel, sorted, expanded = id in expanded && sorted.size > 1)
            }
            .sortedWith(compareByDescending<NotifStack> { it.latest.postTime }.thenBy { it.id })

    /**
     * What clearing [stack] removes: its cards, plus the summary of any group that would be left empty and
     * otherwise come back as a card of its own.
     */
    fun dismissKeys(stack: NotifStack, entries: List<NotifEntry>): List<String> {
        val mine = stack.items.mapTo(HashSet()) { it.key }
        val groups = stack.items.mapNotNullTo(HashSet()) { it.groupKey }
        val shared = entries.filter { !it.isGroupSummary && it.key !in mine }.mapTo(HashSet()) { it.groupKey }
        return stack.clearableKeys + entries.filter { it.isGroupSummary && it.canDismiss && it.key !in mine && it.groupKey in groups && it.groupKey !in shared }.map { it.key }
    }

    /** Keys removed by "Clear All": every clearable notification that is listed. */
    fun clearAllKeys(entries: List<NotifEntry>): List<String> = visible(entries).filter { it.canDismiss }.map { it.key }
}

/** Android's lock-screen rules: a phone without a PIN has nothing to hide; "sensitive content" decides the rest. */
data class LockPrivacy(val deviceSecure: Boolean, val allowPrivate: Boolean, val lockedPackages: Set<String> = emptySet())

const val LOCK_REDACTED_TEXT = "Unlock to view notification"

/**
 * What a locked phone may show, as SystemUI does: secret notifications are dropped on a secure lock,
 * private ones show when "sensitive content" is allowed, else the app's public version, else a
 * redacted card. One-time codes, PINs, actions and replies always wait for unlock.
 */
fun lockScreenEntries(entries: List<NotifEntry>, privacy: LockPrivacy = LockPrivacy(deviceSecure = true, allowPrivate = false)): List<NotifEntry> = entries
    .filter { !it.isMedia && !(privacy.deviceSecure && it.visibility == -1) }
    .map { e ->
        val base = e.copy(actions = emptyList())
        when {
            // Apps locked in Glass keep their text behind the unlock, like a hidden-content app.
            !privacy.deviceSecure || (e.packageName !in privacy.lockedPackages && (e.visibility == 1 || privacy.allowPrivate)) -> if (privacy.deviceSecure) withoutCodes(base) else base
            e.publicTitle.isNotBlank() || e.publicText.isNotBlank() ->
                base.copy(title = e.publicTitle.ifBlank { e.appLabel }, text = e.publicText, subText = "", critical = "", subtitle = "", artwork = NotifArtwork.None, progress = 0, progressMax = 0, progressIndeterminate = false)
            else -> base.copy(title = e.appLabel, text = LOCK_REDACTED_TEXT, subText = "", critical = "", subtitle = "", artwork = NotifArtwork.None, progress = 0, progressMax = 0, progressIndeterminate = false)
        }
    }

/** The player names what is playing, so it follows the same rule as a private notification. */
fun showsMedia(packageName: String, privacy: LockPrivacy): Boolean =
    !privacy.deviceSecure || (privacy.allowPrivate && packageName !in privacy.lockedPackages)

/** These are Android channel importance buckets, never an inferred AI priority. */
enum class NotificationFilter(val title: String) {
    ALL("All"), ALERTING("Alerting"), QUIET("Quiet");
    fun select(entries: List<NotifEntry>): List<NotifEntry> = when (this) {
        ALL -> entries
        ALERTING -> entries.filter { it.importance >= 3 }
        QUIET -> entries.filter { it.importance < 3 }
    }
}

/**
 * No lock-screen surface is enabled merely because Android's own notification list is hidden. While a
 * call rings or is live the dialer's own screen owns the lock screen: cards drawn over it covered the
 * caller and slid under Answer/Decline.
 */
fun shouldShowLockCards(optedIn: Boolean, nativeNotificationsShown: Boolean, locked: Boolean, ready: Boolean, callActive: Boolean = false): Boolean =
    optedIn && !nativeNotificationsShown && locked && ready && !callActive

/** Preserve the most private valid setting; VISIBILITY_NO_OVERRIDE is not a visibility value. */
fun effectiveLockScreenVisibility(notification: Int, rankingOverride: Int?, channel: Int?): Int =
    listOfNotNull(notification, rankingOverride, channel).filter { it in -1..1 }.minOrNull() ?: -1

/** WhatsApp puts its unread count in the chat's name: "Family (3 messages)". */
fun chatName(title: String): String = title.replace(Regex("""\s*\(\d+ (new )?messages?\)$""", RegexOption.IGNORE_CASE), "")

/** "now", "25m ago", "2h ago", then the clock time, "Yesterday, 2:40 PM" and "Sun, 10:08 PM", as on iOS. */
fun notificationTime(time: Long, now: Long, is24Hour: Boolean, zone: java.time.ZoneId = java.time.ZoneId.systemDefault(), locale: java.util.Locale = java.util.Locale.getDefault()): String {
    val minutes = (now - time) / 60_000
    if (minutes < 1) return "now"
    if (minutes < 60) return "${minutes}m ago"
    if (minutes < 4 * 60) return "${minutes / 60}h ago"
    val at = java.time.Instant.ofEpochMilli(time).atZone(zone)
    fun text(pattern: String) = at.format(java.time.format.DateTimeFormatter.ofPattern(pattern, locale))
    val clock = text(if (is24Hour) "H:mm" else "h:mm a").uppercase(locale)
    return when (java.time.temporal.ChronoUnit.DAYS.between(at.toLocalDate(), java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate())) {
        0L -> clock
        1L -> "Yesterday, $clock"
        in 2L..6L -> "${text("EEE")}, $clock"
        else -> text("d MMM")
    }
}
