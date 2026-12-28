package com.shivam.glasslauncher.overlay

import com.shivam.glasslauncher.overlay.island.CardAct
import com.shivam.glasslauncher.overlay.island.CardStage
import com.shivam.glasslauncher.overlay.island.CardUp
import com.shivam.glasslauncher.overlay.island.Cards
import com.shivam.glasslauncher.overlay.island.IslandClassifier
import com.shivam.glasslauncher.overlay.island.IslandContent
import com.shivam.glasslauncher.overlay.island.IslandGeometry
import com.shivam.glasslauncher.overlay.notifications.NotifAction
import com.shivam.glasslauncher.overlay.notifications.NotifEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class CardsTest {
    private fun msg(text: String, chat: String? = "asha", key: String = "k", at: Long = 1, actions: List<NotifAction> = emptyList(), category: String? = "msg") =
        NotifEntry(key, "com.app", "App", "Asha", text, at, conversation = chat, category = category, actions = actions)
    private fun add(up: List<CardUp>, e: NotifEntry, now: Long, important: Boolean = false) = Cards.add(up, e, now, now, 8, important)
    private val CardUp.peek get() = activity.content as IslandContent.Peek

    // --- busy chats ---

    @Test fun aBusyChatKeepsOneCardAndCounts() {
        val one = add(emptyList(), msg("Hi"), 1_000)
        val two = add(one, msg("Are you there?", at = 2), 3_000)
        assertEquals("the same card, so it does not pop up again", one.single().activity.id, two.single().activity.id)
        assertEquals("Are you there?", two.single().peek.text)
        assertEquals(1 to 2, one.single().peek.count to two.single().peek.count)
        assertEquals("it stays its full time after the last one", 11_000L, two.single().until)
    }

    @Test fun aChatIsOneChatWhateverItsNotificationsAreCalled() {
        val up = add(add(emptyList(), msg("Hi", key = "k1"), 0), msg("Hello", key = "k2", at = 2), 10)
        assertEquals("k2", up.single().activity.notificationKey)
        assertEquals("another chat has its own card", 2, add(up, msg("Lunch?", chat = "ravi", key = "k3"), 20).size)
        assertEquals("two mails are two cards", 2, add(add(emptyList(), msg("a", null, "m1"), 0), msg("b", null, "m2"), 1).size)
    }

    @Test fun afterAWhileItIsNewAgain() {
        val one = add(emptyList(), msg("Hi"), 0)
        val later = add(one, msg("Hi again", at = 2), 9_000)
        assertEquals(1, later.single().peek.count)
        assertFalse(one.single().activity.id == later.single().activity.id)
    }

    @Test fun yourOwnAnswerIsNoNews() {
        assertFalse(PopUps.alerts(msg("Hi"), msg("On my way").copy(fromMe = true), once = false))
    }

    // --- a card in use ---

    @Test fun aCardInUseStaysAndNothingCoversIt() {
        var up = add(emptyList(), msg("Hi"), 0)
        up = Cards.hold(up, up.single().activity.id)
        assertEquals(Long.MAX_VALUE, up.single().until)
        for (i in 1..6) up = add(up, msg("Hey", "chat$i", "k$i"), 200L + i)
        assertEquals("only the one in use", "asha", Cards.shown(up).single().chat.substringAfter('|'))
        up = add(up, msg("One more", at = 9), 300)
        assertEquals("One more", Cards.shown(up).single().peek.text)
        assertEquals("still in use", Long.MAX_VALUE, Cards.shown(up).single().until)
        up = Cards.release(up, 1_000)
        assertTrue(up.all { it.until < Long.MAX_VALUE && !it.held })
    }

    // --- important people ---

    @Test fun importantPeopleStayLonger() {
        assertEquals(30_000L, add(emptyList(), msg("Hi"), 0, important = true).single().until)
        assertTrue(Cards.isImportant(msg("Hi"), setOf(" ASHA ")))
        assertFalse(Cards.isImportant(msg("Hi"), setOf("Ash")))
        assertFalse("a shop's name is no person", Cards.isImportant(msg("Sale", chat = null, category = "promo"), setOf("Asha")))
        assertTrue("a call from them", Cards.isImportant(NotifEntry("k", "com.android.server.telecom", "Phone", "Missed call", "Asha", 1, category = "missed_call"), setOf("asha")))
    }

    // --- the buttons ---

    private fun titles(e: NotifEntry) = Cards.buttons(e).map { it.title to it.act }
    private fun a(i: Int, title: String, input: Boolean = false, semantic: Int = 0) = NotifAction(i, title, input, semantic)

    @Test fun aMessageCanBeReadAndAnswered() {
        assertEquals(listOf("Mark as read" to CardAct.Clear, "Reply" to CardAct.Reply), titles(msg("Hi", actions = listOf(a(0, "Reply", true)))))
        val own = Cards.buttons(msg("Hi", actions = listOf(a(0, "Antworten", true), a(1, "Gelesen", semantic = 2), a(2, "Mute"))))
        assertEquals("the app's own way of marking it, in any language", listOf(CardAct.Run to 1, CardAct.Reply to 0), own.map { it.act to it.index })
        assertEquals("no Reply where the app allows none", listOf("Mark as read" to CardAct.Clear, "Open" to CardAct.Open), titles(msg("Hi")))
    }

    @Test fun otherCardsHaveTheAppsOwnButtons() {
        assertEquals(listOf("Archive" to CardAct.Run, "Reply" to CardAct.Reply), titles(msg("Hi", null, category = "email", actions = listOf(a(0, "Archive"), a(1, "Delete"), a(2, "Reply", true)))))
        assertEquals(listOf("Call" to CardAct.Run, "Track order" to CardAct.Run), titles(msg("Out for delivery", null, category = null, actions = listOf(a(0, "Call"), a(1, "Track order"), a(2, "Help")))))
        assertEquals(listOf("Clear" to CardAct.Clear, "Open" to CardAct.Open), titles(msg("Update", null, category = null)))
    }

    // --- missed calls ---

    private fun missed(title: String, text: String, pkg: String = "com.android.server.telecom", actions: List<NotifAction> = emptyList(), channel: String = "MiuiTelecomMissedCalls", category: String? = "missed_call") =
        NotifEntry("m", pkg, "Phone", title, text, 1, category = category, channelId = channel, actions = actions)

    @Test fun aMissedCallIsToldByWhoCalled() {
        fun who(title: String, text: String) = (IslandClassifier.peek(missed(title, text), 1).content as IslandContent.Peek).let { it.title to it.missed }
        assertEquals("Asha" to true, who("Missed call", "Asha"))
        assertEquals("Asha" to true, who("Asha", "Missed call"))
        assertEquals("+91 90000 00000" to true, who("Missed call from +91 90000 00000", ""))
        assertEquals("nobody's name", "3 missed calls" to true, who("3 missed calls", ""))
        assertTrue("some phones only name the channel", Cards.isMissedCall(missed("Asha", "2 calls", category = null)))
        assertFalse("LinkedIn's news you may have missed", Cards.isMissedCall(missed("News", "x", channel = "UnreadNotificationsChannel", category = null)))
        assertTrue("silent on some phones, still wanted", IslandClassifier.isPeekCandidate(missed("Asha", "Missed call").copy(importance = 2), "glass"))
        assertFalse(IslandClassifier.isPeekCandidate(missed("Asha", "Missed call").copy(importance = 1), "glass"))
    }

    @Test fun aMissedCallCanBeReturned() {
        assertEquals(listOf("Message" to CardAct.Message, "Call back" to CardAct.CallBack), titles(missed("Asha", "Missed call")))
        val own = Cards.buttons(missed("Asha", "Missed call", "com.whatsapp", listOf(a(0, "Call back"), a(1, "Message"))))
        assertEquals(listOf("Message" to 1, "Call back" to 0), own.map { it.title to it.index })
        assertEquals("a meeting has no phone number", listOf("Clear" to CardAct.Clear, "Open" to CardAct.Open), titles(missed("Asha", "Missed call", "com.google.android.apps.tachyon")))
    }

    @Test fun aNameIsLookedUpAndANumberIsNot() {
        val book = listOf("Asha" to "+91 90000 00000", "asha " to "090000 00000", "Asha" to "+91 80000 00000", "Ravi" to "1")
        assertEquals(listOf("+91 90000 00000", "+91 80000 00000"), Contacts.numbers("Asha", book))
        assertEquals(listOf("+91 70000 00000"), Contacts.numbers("+91 70000 00000", book))
        assertEquals(emptyList<String>(), Contacts.numbers("Private number", book))
    }

    // --- remind me ---

    @Test fun tonightIsTomorrowOnceItIsLate() {
        assertEquals("Tonight" to 5 * 3_600_000L, Cards.later(LocalDateTime.of(2026, 12, 28, 15, 0)))
        assertEquals("Tomorrow" to 10 * 3_600_000L, Cards.later(LocalDateTime.of(2026, 12, 28, 22, 0)))
        assertEquals("not in a few minutes", "Tomorrow", Cards.later(LocalDateTime.of(2026, 12, 28, 19, 30)).first)
        assertEquals("after midnight the next evening is far", "Tonight", Cards.later(LocalDateTime.of(2026, 12, 29, 1, 0)).first)
    }

    // --- how tall ---

    @Test fun aPulledCardHasRoomForTheWholeMessageAndItsButtons() {
        fun h(text: String, scale: Float = 1f, stage: CardStage = CardStage.Open) = IslandGeometry.cardHeight(IslandContent.Peek("App", "Asha", text, person = true), scale, stage)
        assertEquals(16f + 64f + 16f + 46f + 18f, h("Hi"), 0.01f)
        assertTrue(h("x".repeat(200)) > h("x".repeat(80)))
        assertEquals("a line of its own for each", h("a\nb\nc\nd"), h("x".repeat(160)), 0.01f)
        assertEquals("a letter scrolls", h("x".repeat(900)), h("x".repeat(5000)), 0.01f)
        assertEquals("writing keeps the size", h("x".repeat(100)), h("x".repeat(100), stage = CardStage.Write), 0.01f)
        assertTrue(h("x".repeat(100), 1.5f) > h("x".repeat(100)))
        assertEquals("sent: small again", 98f, h("x".repeat(100), stage = CardStage.Sent), 3f)
    }
}
