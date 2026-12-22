package com.shivam.glasslauncher.icons

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class IconPackTest {
    @Test fun calendarIconNamesTheWeekdayFirst() =
        assertEquals(listOf("cal_tue_22", "cal_22"), IconPack.dayNames("cal_", LocalDate.of(2026, 12, 22)))

    @Test fun calendarIconDaysHaveNoLeadingZero() =
        assertEquals(listOf("cal_fri_1", "cal_1"), IconPack.dayNames("cal_", LocalDate.of(2027, 1, 1)))
}
