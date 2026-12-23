package com.shivam.glasslauncher.overlay

import com.shivam.glasslauncher.overlay.notifications.NotifEntry
import com.shivam.glasslauncher.overlay.notifications.NotificationGrouping
import com.shivam.glasslauncher.overlay.notifications.chatName
import com.shivam.glasslauncher.overlay.notifications.notificationTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationGroupingTest {

    private fun n(
        key: String,
        pkg: String,
        time: Long,
        group: String? = null,
        summary: Boolean = false,
        media: Boolean = false,
        clearable: Boolean = true,
    ) = NotifEntry(
        key = key, packageName = pkg, appLabel = pkg.substringAfterLast('.'), title = key, text = "",
        postTime = time, groupKey = group, isGroupSummary = summary, isMedia = media, isClearable = clearable,
    )

    @Test
    fun groupsPerAppNewestFirst() {
        val stacks = NotificationGrouping.stacks(
            listOf(
                n("a1", "com.chat", 100),
                n("b1", "com.mail", 300),
                n("a2", "com.chat", 200),
                n("a3", "com.chat", 50),
            ),
        )
        assertEquals(listOf("com.mail", "com.chat"), stacks.map { it.packageName })
        assertEquals(listOf("a2", "a1", "a3"), stacks[1].items.map { it.key })
        assertEquals("a2", stacks[1].latest.key)
        assertEquals(3, stacks[1].count)
    }

    @Test
    fun stacksOrderedByNewestNotification() {
        val stacks = NotificationGrouping.stacks(
            listOf(n("old", "com.a", 10), n("new", "com.b", 20), n("newer", "com.a", 30)),
        )
        assertEquals(listOf("com.a", "com.b"), stacks.map { it.packageName })
    }

    @Test
    fun collapsedPileShowsAtMostThreeLayers() {
        val items = (1..5).map { n("k$it", "com.chat", it.toLong()) }
        val collapsed = NotificationGrouping.stacks(items).single()
        assertFalse(collapsed.expanded)
        assertEquals(3, collapsed.visibleLayers)
        assertEquals(4, collapsed.hiddenCount)

        val two = NotificationGrouping.stacks(items.take(2)).single()
        assertEquals(2, two.visibleLayers)
        assertEquals(1, two.hiddenCount)
    }

    @Test
    fun expandedStackShowsEveryCard() {
        val items = (1..5).map { n("k$it", "com.chat", it.toLong()) }
        val stack = NotificationGrouping.stacks(items, expanded = setOf("com.chat")).single()
        assertTrue(stack.expanded)
        assertEquals(5, stack.visibleLayers)
        assertEquals(0, stack.hiddenCount)
    }

    @Test
    fun singleNotificationNeverExpands() {
        val stack = NotificationGrouping.stacks(listOf(n("only", "com.chat", 1)), expanded = setOf("com.chat")).single()
        assertFalse(stack.expanded)
        assertEquals(1, stack.visibleLayers)
    }

    @Test
    fun summaryDroppedWhenChildrenPresent() {
        val stacks = NotificationGrouping.stacks(
            listOf(
                n("summary", "com.chat", 300, group = "g", summary = true),
                n("c1", "com.chat", 100, group = "g"),
                n("c2", "com.chat", 200, group = "g"),
            ),
        )
        assertEquals(listOf("c2", "c1"), stacks.single().items.map { it.key })
    }

    @Test
    fun loneSummaryIsKept() {
        val stacks = NotificationGrouping.stacks(listOf(n("summary", "com.chat", 300, group = "g", summary = true)))
        assertEquals(listOf("summary"), stacks.single().items.map { it.key })
    }

    /** Android's own summary for four or more loose notifications; its children don't always carry its group. */
    @Test
    fun summaryThatSaysNothingIsLeftOut() {
        val blank = n("auto", "com.chat", 300, group = "ranker_group", summary = true).copy(title = "", text = "")
        assertEquals(listOf("msg"), NotificationGrouping.visible(listOf(blank, n("msg", "com.chat", 100))).map { it.key })
    }

    @Test
    fun mediaIsPinnedNotStacked() {
        val stacks = NotificationGrouping.stacks(
            listOf(n("player", "com.music", 500, media = true), n("msg", "com.chat", 100)),
        )
        assertEquals(listOf("com.chat"), stacks.map { it.packageName })
    }

    @Test
    fun clearAllSkipsOngoingAndMedia() {
        val entries = listOf(
            n("msg", "com.chat", 100),
            n("upload", "com.drive", 200, clearable = false).copy(progressMax = 100),
            n("player", "com.music", 300, media = true, clearable = true),
        )
        assertEquals(listOf("msg"), NotificationGrouping.clearAllKeys(entries))
        val stack = NotificationGrouping.stacks(entries).first { it.packageName == "com.drive" }
        assertTrue(stack.clearableKeys.isEmpty())
    }

    @Test
    fun emptyInputGivesNoStacks() {
        assertTrue(NotificationGrouping.stacks(emptyList()).isEmpty())
    }

    @Test
    fun stickySystemStatusIsListedAndDismissibleButLiveActivitiesAreNot() {
        val usb = n("usb", "android", 1, clearable = false).copy(isSystem = true, isOngoing = true)
        assertTrue(usb.isSystemStatus)
        assertFalse(usb.copy(usesChronometer = true).isSystemStatus)
        assertFalse(usb.copy(category = "call").isSystemStatus)
        assertFalse(usb.copy(isSystem = false).isSystemStatus)
        assertFalse(usb.copy(isClearable = true).isSystemStatus)
        // HyperOS foreground services are NO_CLEAR without ONGOING_EVENT.
        assertTrue(usb.copy(isOngoing = false).isSystemStatus)
        // Listed and clearable from Glass; a sticky call, an upload or a running ride is not.
        val call = usb.copy(key = "call", category = "call")
        val upload = n("upload", "com.drive", 2, clearable = false).copy(progressMax = 100)
        val ride = n("ride", "com.rapido.passenger", 3, clearable = false).copy(isOngoing = true, isService = true)
        assertEquals(listOf("usb"), NotificationGrouping.clearAllKeys(listOf(usb, call, upload, ride)))
        // An offer that an app marks "ongoing" only to stay on screen (Rapido, Swiggy) can go.
        val offer = n("offer", "com.rapido.passenger", 4, clearable = false).copy(isOngoing = true)
        assertEquals(listOf("offer"), NotificationGrouping.clearAllKeys(listOf(offer, ride)))
    }

    @Test
    fun chatsAreTheirOwnCardsAndClearTheirSummaryLast() {
        val family = n("m1", "com.chat", 10, group = "g").copy(conversation = "family")
        val work = n("m2", "com.chat", 20, group = "g").copy(conversation = "work")
        val summary = n("sum", "com.chat", 20, group = "g", summary = true)
        val all = listOf(family, work, summary, n("promo", "com.chat", 5))
        val stacks = NotificationGrouping.stacks(all)
        assertEquals(listOf("m2", "m1", "promo"), stacks.map { it.latest.key })
        // Another chat still needs the group's summary; the last one takes it along.
        assertEquals(listOf("m2"), NotificationGrouping.dismissKeys(stacks[0], all))
        val rest = all - work
        assertEquals(listOf("m1", "sum"), NotificationGrouping.dismissKeys(NotificationGrouping.stacks(rest).first(), rest))
    }

    @Test
    fun chatNameDropsTheUnreadCount() {
        assertEquals("Family", chatName("Family (3 messages)"))
        assertEquals("Family", chatName("Family (1 new message)"))
        assertEquals("Trip (3 days)", chatName("Trip (3 days)"))
    }

    @Test
    fun timesReadLikeIos() {
        val zone = java.time.ZoneId.of("UTC")
        fun at(s: String) = java.time.LocalDateTime.parse(s).atZone(zone).toInstant().toEpochMilli()
        val now = at("2026-12-22T20:17:00")
        fun t(s: String) = notificationTime(at(s), now, false, zone, java.util.Locale.US)
        assertEquals("now", t("2026-12-22T20:16:30"))
        assertEquals("25m ago", t("2026-12-22T19:52:00"))
        assertEquals("2h ago", t("2026-12-22T18:10:00"))
        assertEquals("12:09 PM", t("2026-12-22T12:09:00"))
        assertEquals("Yesterday, 2:40 PM", t("2026-12-21T14:40:00"))
        assertEquals("Sun, 10:08 PM", t("2026-12-20T22:08:00"))
        assertEquals("1 Dec", t("2026-12-01T10:00:00"))
    }
}
