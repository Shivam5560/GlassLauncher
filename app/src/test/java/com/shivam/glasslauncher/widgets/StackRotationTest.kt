package com.shivam.glasslauncher.widgets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StackRotationTest {
    private val stack = listOf(WidgetKind.CALENDAR, WidgetKind.WEATHER, WidgetKind.MUSIC, WidgetKind.BATTERY)

    @Test fun periods() {
        assertEquals(StackRotation.Period.NIGHT, StackRotation.period(4))
        assertEquals(StackRotation.Period.MORNING, StackRotation.period(5))
        assertEquals(StackRotation.Period.MORNING, StackRotation.period(10))
        assertEquals(StackRotation.Period.DAY, StackRotation.period(11))
        assertEquals(StackRotation.Period.EVENING, StackRotation.period(17))
        assertEquals(StackRotation.Period.EVENING, StackRotation.period(22))
        assertEquals(StackRotation.Period.NIGHT, StackRotation.period(23))
        assertEquals(StackRotation.Period.NIGHT, StackRotation.period(24))
    }

    @Test fun calendarInTheMorningMusicInTheEvening() {
        assertEquals(0, StackRotation.pick(stack, 8))
        assertEquals(1, StackRotation.pick(stack, 13))
        assertEquals(2, StackRotation.pick(stack, 20))
        assertEquals(3, StackRotation.pick(stack, 2))
    }

    @Test fun whatIsAboutToHappenBeatsTheTimeOfDay() {
        fun at(now: StackRotation.Now) = StackRotation.choose(stack, now)?.second
        assertEquals(1, at(StackRotation.Now(13)))
        assertEquals(2, at(StackRotation.Now(13, music = true)))
        assertEquals(3, at(StackRotation.Now(13, music = true, batteryLow = true)))
        assertEquals(0, at(StackRotation.Now(13, eventId = 7, music = true, batteryLow = true)))
        // The next meeting is a new reason to turn, the same one isn't.
        assertEquals("event 7", StackRotation.choose(stack, StackRotation.Now(9, eventId = 7))?.first)
        assertEquals(1, StackRotation.choose(listOf(WidgetKind.MUSIC, WidgetKind.WEATHER), StackRotation.Now(13, eventId = 7))?.second)
    }

    @Test fun fallsBackToNextFavourite() {
        val noCalendar = listOf(WidgetKind.MUSIC, WidgetKind.WEATHER)
        assertEquals(1, StackRotation.pick(noCalendar, 8))
        assertNull(StackRotation.pick(listOf(WidgetKind.NOTES), 8))
    }
}
