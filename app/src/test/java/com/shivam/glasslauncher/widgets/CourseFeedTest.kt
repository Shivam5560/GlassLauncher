package com.shivam.glasslauncher.widgets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CourseFeedTest {
    private val hash = "a".repeat(64)
    private fun feed(vararg paths: String) = """{"start":"","ready":1,"files":{${paths.joinToString(",") { "\"$it\":\"$hash\"" }}}}"""

    @Test fun readsTheFeed() =
        assertEquals(setOf("index.html", "days/day-01.js", "fonts/figtree-latin.woff2"), CourseFeed.parse(feed("index.html", "days/day-01.js", "fonts/figtree-latin.woff2")).keys)

    @Test fun aPathCannotLeaveTheCourseFolder() {
        listOf("../widgets.json", "../shared.js", "/etc/x.js", "days/../../x.js", "..js", "a/b/c.js", "days/x.sh").forEach { p ->
            assertThrows(p, IllegalArgumentException::class.java) { CourseFeed.parse(feed("index.html", p)) }
        }
        assertThrows(IllegalArgumentException::class.java) { CourseFeed.parse(feed("index.html").replace(hash, "short")) }
        assertThrows(IllegalArgumentException::class.java) { CourseFeed.parse(feed("app.js")) }
    }

    @Test fun theListOfDaysIsDownloadedLast() {
        val order = CourseFeed.order(listOf("course.js", "index.html", "days/day-366.js", "app.js"))
        assertEquals("days/day-366.js", order.first())
        assertEquals("course.js", order.last())
    }

    @Test fun theTileFillsAPage() {
        assertEquals(WidgetSize.FULL, WidgetSize.layoutFor(WidgetKind.COURSE, 4, 6))
        assertEquals(WidgetSize.LARGE, WidgetSize.layoutFor(WidgetKind.CALENDAR, 4, 6))
    }

    @Test
    fun aFileIsReadWholeUpToTheLimitAndRefusedAboveIt() {
        val data = ByteArray(20_000) { it.toByte() }
        assertArrayEquals(data, readUpTo(data.inputStream(), 20_000))
        assertNull(readUpTo(data.inputStream(), 19_999))
    }
}
