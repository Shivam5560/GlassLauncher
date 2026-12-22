package com.shivam.glasslauncher.search

/** Something typed in Spotlight that Glass can do itself. */
sealed interface Command {
    data class Timer(val seconds: Int) : Command
    data class Alarm(val hour: Int, val minute: Int) : Command
    /** [number] is null until the name has been looked up in Contacts. */
    data class Call(val who: String, val number: String?) : Command
    data class Torch(val on: Boolean) : Command
}

/** A fixed list of English phrases, read on the phone: "timer 10 min", "alarm 6:30", "call Mum", "torch on". */
object Commands {
    private val TIMER = Regex("(?:(?:set|start) )?(?:an? )?(?:timer (?:for )?(.+)|(.+) timer)")
    private val ALARM = Regex("(?:set )?(?:an? )?(?:alarm (?:for |at )?(.+)|(.+) alarm)|wake me(?: up)? at (.+)")
    private val CALL = Regex("(?:call|ring|dial) (.+)")
    private val TORCH = Regex("(?:turn |switch )?(on|off)? ?(?:the )?(?:torch|flashlight|flash light) ?(on|off)?")
    private val PART = Regex("(\\d+(?:\\.\\d+)?) ?(hours?|hrs?|h|minutes?|mins?|m|seconds?|secs?|s)? ?(?:and )?")
    private val TIME = Regex("(\\d{1,2})(?:[:. ]?(\\d{2}))? ?(?:([ap])\\.? ?m\\.?)?(?: o'?clock)?")

    fun parse(query: String): Command? {
        val q = query.trim().lowercase().replace(Regex("\\s+"), " ")
        TIMER.matchEntire(q)?.let { m -> seconds(m.first())?.let { return Command.Timer(it) } }
        ALARM.matchEntire(q)?.let { m -> time(m.first())?.let { return Command.Alarm(it.first, it.second) } }
        TORCH.matchEntire(q)?.let { m -> m.groupValues.drop(1).filter { it.isNotEmpty() }.distinct().singleOrNull()?.let { return Command.Torch(it == "on") } }
        CALL.matchEntire(q)?.let { m ->
            val who = m.groupValues[1]
            return Command.Call(who, who.filter { it.isDigit() || it == '+' }.takeIf { n -> n.length >= 3 && who.all { it.isDigit() || it in "+-() " } })
        }
        return null
    }

    private fun MatchResult.first() = groupValues.drop(1).first { it.isNotEmpty() }

    /** "10", "10 min", "1h 30", "1 hour 20 minutes", "90s"; a bare number means minutes. Up to a day, as in Clock. */
    private fun seconds(text: String): Int? {
        var at = 0
        var total = 0.0
        while (at < text.length) {
            val m = PART.matchAt(text, at) ?: return null
            total += m.groupValues[1].toDouble() * when (m.groupValues[2].firstOrNull()) { 'h' -> 3600; 's' -> 1; else -> 60 }
            at = m.range.last + 1
        }
        return total.toInt().takeIf { it in 1..86_400 }
    }

    /** "6:30", "6.30 pm", "18:00", "7am", "630"; without am or pm it is read as on a 24-hour clock. */
    private fun time(text: String): Pair<Int, Int>? {
        val (h, m, half) = TIME.matchEntire(text)?.destructured ?: return null
        val hour = h.toInt()
        val minute = m.ifEmpty { "0" }.toInt()
        if (minute > 59 || if (half.isEmpty()) hour > 23 else hour !in 1..12) return null
        return (if (half.isEmpty()) hour else hour % 12 + if (half == "p") 12 else 0) to minute
    }

    /** Who "call [who]" means: the one whose name has every word typed, or the only one found. */
    fun pick(who: String, found: List<ContactResult>): ContactResult? {
        val words = who.lowercase().split(' ').filter { it.isNotEmpty() }
        val callable = found.filter { it.number != null }
        return callable.filter { c -> c.name.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).containsAll(words) }.minByOrNull { it.name.length } ?: callable.singleOrNull()
    }
}
