package com.shivam.glasslauncher.widgets

/**
 * Smart Stack rotation: which widget a stack should surface now. What is about to happen comes first (a meeting,
 * music, a low battery), then the time of day.
 * Morning favours the calendar (then weather), the middle of the day weather, the evening music,
 * and late night the batteries. Pure, so it is unit-tested.
 */
object StackRotation {

    enum class Period { MORNING, DAY, EVENING, NIGHT }

    fun period(hour: Int): Period = when (((hour % 24) + 24) % 24) {
        in 5..10 -> Period.MORNING
        in 11..16 -> Period.DAY
        in 17..22 -> Period.EVENING
        else -> Period.NIGHT
    }

    fun preferences(period: Period): List<WidgetKind> = when (period) {
        Period.MORNING -> listOf(WidgetKind.CALENDAR, WidgetKind.WEATHER, WidgetKind.CLOCK)
        Period.DAY -> listOf(WidgetKind.WEATHER, WidgetKind.CALENDAR, WidgetKind.PHOTOS)
        Period.EVENING -> listOf(WidgetKind.MUSIC, WidgetKind.PHOTOS, WidgetKind.WEATHER)
        Period.NIGHT -> listOf(WidgetKind.BATTERY, WidgetKind.CLOCK, WidgetKind.MUSIC)
    }

    /** What the phone knows at this moment. */
    data class Now(
        val hour: Int,
        /** The next event starting within half an hour. */
        val eventId: Long? = null,
        /** Something is playing, or headphones were connected a moment ago. */
        val music: Boolean = false,
        val batteryLow: Boolean = false,
    )

    /** Why a widget is on top and which one; the stack only turns when the reason changes, so a swipe is respected. */
    fun choose(kinds: List<WidgetKind>, now: Now): Pair<String, Int>? {
        fun at(kind: WidgetKind) = kinds.indexOf(kind).takeIf { it >= 0 }
        if (now.eventId != null) at(WidgetKind.CALENDAR)?.let { return "event ${now.eventId}" to it }
        if (now.batteryLow) at(WidgetKind.BATTERY)?.let { return "battery" to it }
        if (now.music) at(WidgetKind.MUSIC)?.let { return "music" to it }
        return pick(kinds, now.hour)?.let { period(now.hour).name to it }
    }

    /** Index in [kinds] to show at [hour], or null when none of the period's favourites is in the stack. */
    fun pick(kinds: List<WidgetKind>, hour: Int): Int? {
        for (k in preferences(period(hour))) {
            val i = kinds.indexOf(k)
            if (i >= 0) return i
        }
        return null
    }
}
