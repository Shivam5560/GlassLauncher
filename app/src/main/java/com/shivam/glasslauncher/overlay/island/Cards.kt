package com.shivam.glasslauncher.overlay.island

import com.shivam.glasslauncher.overlay.notifications.NotifEntry
import java.time.Duration
import java.time.LocalDateTime

/** What the card under the pill shows: as it came, pulled down with its buttons, when to be reminded, the answer being written, or sent. */
enum class CardStage { Short, Open, Later, Write, Sent }

/** A message on screen: until when (elapsedRealtime), of which chat, and whether the user has it in hand. */
data class CardUp(val activity: IslandActivity, val until: Long, val chat: String, val held: Boolean = false)

enum class CardAct { /** The app's own button. */ Run, Reply, CallBack, Message, /** Takes the notification away. */ Clear, Open }

data class CardButton(val title: String, val act: CardAct, val index: Int = -1)

/** The rules of the card under the pill, without Android, so they can be tested. */
object Cards {
    const val IMPORTANT_MS = 30_000L
    /** How long a card stays once the user lets go of it. */
    private const val AFTER_MS = 4_000L
    private const val READ = 2 // Notification.Action.SEMANTIC_ACTION_MARK_AS_READ

    /** [e] takes the place of its chat's card and is counted there; the id stays, so a card put away stays away until the chat goes quiet. */
    fun add(up: List<CardUp>, e: NotifEntry, now: Long, wall: Long, seconds: Int, important: Boolean): List<CardUp> {
        val live = up.filter { it.until > now }
        val chat = if (e.conversation != null) e.stackId else e.key
        val before = live.firstOrNull { it.chat == chat }
        var next = IslandClassifier.peek(e, wall)
        if (before != null) {
            val count = ((before.activity.content as? IslandContent.Peek)?.count ?: 0) + 1
            next = next.copy(id = before.activity.id, content = (next.content as IslandContent.Peek).copy(count = count))
        }
        val held = before?.held == true
        val until = if (held) Long.MAX_VALUE else now + if (important) maxOf(IMPORTANT_MS, seconds * 1000L) else seconds * 1000L
        val rest = live.filterNot { it.chat == chat || it.activity.notificationKey == e.key }
        return rest.filter { it.held } + rest.filterNot { it.held }.takeLast(3) + CardUp(next, until, chat, held)
    }

    fun hold(up: List<CardUp>, id: String): List<CardUp> = up.map { if (it.activity.id == id) it.copy(until = Long.MAX_VALUE, held = true) else it }

    fun release(up: List<CardUp>, now: Long): List<CardUp> = up.map { if (it.held) it.copy(until = now + AFTER_MS, held = false) else it }

    /** Nothing comes over an answer that is being written: the rest waits in Notification Center. */
    fun shown(up: List<CardUp>): List<CardUp> = up.filter { it.held }.ifEmpty { up }

    // --- calls ---

    private val MISSED = Regex("\\d*\\s*missed\\s+(voice\\s+|video\\s+)?calls?(\\s+from)?:?", RegexOption.IGNORE_CASE)
    private val MISSED_CHANNEL = Regex("missed.?.?calls?", RegexOption.IGNORE_CASE)
    private val PHONE = Regex("telecom|dialer|\\.phone|contacts|incallui")

    fun isMissedCall(e: NotifEntry): Boolean =
        !e.isOngoing && e.template != "CallStyle" && (e.category == "missed_call" || e.channelId?.let { MISSED_CHANNEL.containsMatchIn(it) } == true)

    /** Phones write "Missed call" over the name, under it or around it. */
    fun missedCaller(e: NotifEntry): String =
        listOf(e.title, e.text).map { it.replace(MISSED, "").trim() }.firstOrNull { it.isNotEmpty() } ?: e.title.ifBlank { e.appLabel }

    // --- people ---

    private fun name(s: String) = s.trim().lowercase()

    fun isImportant(e: NotifEntry, people: Set<String>): Boolean {
        val who = when {
            isMissedCall(e) -> missedCaller(e)
            e.conversation != null || e.category == "msg" || e.category == "email" -> e.title
            else -> return false
        }
        return people.any { name(it) == name(who) }
    }

    // --- buttons ---

    /** Two buttons, the one most wanted on the right. */
    fun buttons(e: NotifEntry): List<CardButton> {
        fun run(i: Int) = e.actions[i].let { CardButton(it.title, if (it.hasRemoteInput) CardAct.Reply else CardAct.Run, it.index) }
        fun find(vararg words: String) = e.actions.indexOfFirst { a -> words.any { Regex("\\b$it", RegexOption.IGNORE_CASE).containsMatchIn(a.title) } }.takeIf { it >= 0 }
        val open = CardButton("Open", CardAct.Open)
        val clear = CardButton("Clear", CardAct.Clear)
        if (isMissedCall(e)) {
            val phone = PHONE.containsMatchIn(e.packageName)
            return listOf(
                find("message", "text", "sms", "reply")?.let(::run) ?: if (phone) CardButton("Message", CardAct.Message) else clear,
                find("call")?.let(::run) ?: if (phone) CardButton("Call back", CardAct.CallBack) else open,
            )
        }
        val reply = e.actions.indexOfFirst { it.hasRemoteInput }.takeIf { it >= 0 }?.let(::run)
        if (e.conversation != null || e.category == "msg") {
            val read = e.actions.indexOfFirst { !it.hasRemoteInput && (it.semantic == READ || Regex("\\bread\\b", RegexOption.IGNORE_CASE).containsMatchIn(it.title)) }.takeIf { it >= 0 }
            return listOf(read?.let(::run) ?: CardButton("Mark as read", CardAct.Clear), reply ?: open)
        }
        val own = e.actions.indices.filter { !e.actions[it].hasRemoteInput }.take(if (reply != null) 1 else 2).map(::run)
        return (own + listOfNotNull(reply)).ifEmpty { listOf(clear, open) }
    }

    // --- remind me ---

    const val HOUR_MS = 3_600_000L

    /** Eight this evening, or eight tomorrow morning when that is near or over; with how long until then. */
    fun later(now: LocalDateTime): Pair<String, Long> {
        val evening = now.toLocalDate().atTime(20, 0)
        val tonight = now.isBefore(evening.minusHours(1))
        val at = if (tonight) evening else now.toLocalDate().plusDays(1).atTime(8, 0)
        return (if (tonight) "Tonight" else "Tomorrow") to Duration.between(now, at).toMillis()
    }
}
