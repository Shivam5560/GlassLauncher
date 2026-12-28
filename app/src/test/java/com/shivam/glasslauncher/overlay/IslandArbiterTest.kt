package com.shivam.glasslauncher.overlay

import com.shivam.glasslauncher.overlay.island.IslandActivity
import com.shivam.glasslauncher.overlay.island.IslandArbiter
import com.shivam.glasslauncher.overlay.island.IslandClassifier
import com.shivam.glasslauncher.overlay.island.IslandContent
import com.shivam.glasslauncher.overlay.island.IslandIcons
import com.shivam.glasslauncher.overlay.island.IslandKind
import com.shivam.glasslauncher.overlay.island.ButtonGlyph
import com.shivam.glasslauncher.overlay.island.RingerMode
import com.shivam.glasslauncher.overlay.island.buttonGlyph
import com.shivam.glasslauncher.overlay.island.roundButtons
import com.shivam.glasslauncher.overlay.island.turnsLeft
import com.shivam.glasslauncher.overlay.island.withoutSecrets
import com.shivam.glasslauncher.overlay.notifications.NotifAction
import com.shivam.glasslauncher.overlay.notifications.NotifEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandArbiterTest {

    private fun act(kind: IslandKind, since: Long = 0, id: String = "${kind.name}:$since") =
        IslandActivity(id, kind, since, IslandContent.Ringer(RingerMode.Silent))

    @Test
    fun emptyGivesNothing() {
        val s = IslandArbiter.resolve(emptyList())
        assertNull(s.primary)
        assertNull(s.secondary)
        assertFalse(s.isSplit)
    }

    @Test
    fun singleActivityHasNoSplit() {
        val s = IslandArbiter.resolve(listOf(act(IslandKind.Music)))
        assertEquals(IslandKind.Music, s.primary?.kind)
        assertNull(s.secondary)
    }

    @Test
    fun higherPriorityWinsAndRunnerUpGoesToSplit() {
        val s = IslandArbiter.resolve(listOf(act(IslandKind.Music), act(IslandKind.Timer), act(IslandKind.Progress)))
        assertEquals(IslandKind.Timer, s.primary?.kind)
        assertEquals(IslandKind.Progress, s.secondary?.kind)
        assertTrue(s.isSplit)
    }

    @Test
    fun callBeatsNavigationAndMusic() {
        val s = IslandArbiter.resolve(listOf(act(IslandKind.Music), act(IslandKind.Navigation), act(IslandKind.OngoingCall)))
        assertEquals(IslandKind.OngoingCall, s.primary?.kind)
        assertEquals(IslandKind.Navigation, s.secondary?.kind)
    }

    @Test
    fun incomingCallTakesWholeIsland() {
        val s = IslandArbiter.resolve(listOf(act(IslandKind.Music), act(IslandKind.IncomingCall), act(IslandKind.Ringer)))
        assertEquals(IslandKind.IncomingCall, s.primary?.kind)
        assertNull(s.secondary)
    }

    @Test
    fun transientTakesMainSlotAndPushesRunningActivityToSplit() {
        val s = IslandArbiter.resolve(listOf(act(IslandKind.Music), act(IslandKind.Charging)))
        assertEquals(IslandKind.Charging, s.primary?.kind)
        assertEquals(IslandKind.Music, s.secondary?.kind)
    }

    @Test
    fun transientNeverGoesToSplitSlot() {
        val s = IslandArbiter.resolve(listOf(act(IslandKind.Ringer), act(IslandKind.Peek), act(IslandKind.Charging)))
        assertEquals(IslandKind.Ringer, s.primary?.kind)
        assertNull(s.secondary)
    }

    @Test
    fun splitSlotNeedsADifferentKindOrApp() {
        val s = IslandArbiter.resolve(listOf(act(IslandKind.Progress, 1), act(IslandKind.Progress, 2)))
        assertEquals("Progress:2", s.primary?.id) // newest wins ties
        assertNull(s.secondary)

        val withMusic = IslandArbiter.resolve(listOf(act(IslandKind.Progress, 1), act(IslandKind.Progress, 2), act(IslandKind.Music)))
        assertEquals(IslandKind.Music, withMusic.secondary?.kind)

        val food = act(IslandKind.Trip, 2).copy(sourcePackage = "food")
        val shop = act(IslandKind.Trip, 1).copy(sourcePackage = "shop")
        assertEquals("shop", IslandArbiter.resolve(listOf(shop, food)).secondary?.sourcePackage)
    }

    @Test
    fun sidewaysGoesRoundTheLiveOnesAndEndsWhereItBegan() {
        val live = listOf(act(IslandKind.Timer), act(IslandKind.Trip), act(IslandKind.Music))
        var s = IslandArbiter.resolve(live)
        val seen = mutableListOf(s.primary!!.kind)
        repeat(3) { s = IslandArbiter.resolve(live, front = s.next); seen += s.primary!!.kind }
        assertEquals(listOf(IslandKind.Trip, IslandKind.Timer, IslandKind.Music, IslandKind.Trip), seen)
        assertEquals("the other way", IslandKind.Music, IslandArbiter.resolve(live, front = s.previous).primary?.kind)
        assertNull("alone, a swipe has nowhere to go", IslandArbiter.resolve(listOf(act(IslandKind.Music))).next)
    }

    @Test
    fun aShortAlertStillComesFirstAndACallTakesAll() {
        val live = listOf(act(IslandKind.Timer), act(IslandKind.Music))
        val withPeek = IslandArbiter.resolve(live + act(IslandKind.Peek), front = act(IslandKind.Music).id)
        assertEquals(IslandKind.Peek, withPeek.primary?.kind)
        assertEquals("behind it waits the one brought forward", IslandKind.Music, withPeek.secondary?.kind)
        assertEquals(IslandKind.IncomingCall, IslandArbiter.resolve(live + act(IslandKind.IncomingCall), front = act(IslandKind.Music).id).primary?.kind)
        assertEquals("gone: back to the order", IslandKind.Timer, IslandArbiter.resolve(live, front = "ended").primary?.kind)
    }

    @Test
    fun disabledKindsAreSkipped() {
        val s = IslandArbiter.resolve(
            listOf(act(IslandKind.Music), act(IslandKind.Timer), act(IslandKind.Navigation)),
            enabled = { it != IslandKind.Navigation },
        )
        assertEquals(IslandKind.Timer, s.primary?.kind)
        assertEquals(IslandKind.Music, s.secondary?.kind)
    }

    @Test
    fun dismissedActivityStaysHiddenUntilItEnds() {
        val timer = act(IslandKind.Timer, id = "timer:1")
        val music = act(IslandKind.Music, id = "music:x")
        val s = IslandArbiter.resolve(listOf(timer, music), dismissed = setOf("timer:1"))
        assertEquals(IslandKind.Music, s.primary?.kind)
        assertNull(s.secondary)

        assertEquals(setOf("timer:1"), IslandArbiter.pruneDismissed(setOf("timer:1"), listOf(timer, music)))
        assertTrue(IslandArbiter.pruneDismissed(setOf("timer:1"), listOf(music)).isEmpty())
    }

    @Test
    fun aCardBelowThePillLeavesThePillAsItWas() {
        val message = act(IslandKind.Peek, id = "peek:1")
        val code = act(IslandKind.Code, id = "code:1")
        val timer = act(IslandKind.Timer, id = "timer:1")
        val music = act(IslandKind.Music, id = "music:x")
        val alone = IslandArbiter.resolve(listOf(timer, music))
        for (card in listOf(message, code)) {
            val s = IslandArbiter.resolve(listOf(timer, music, card))
            assertEquals(card.id, s.primary?.id)
            assertEquals(alone.primary?.id, s.secondary?.id)
            assertEquals(alone.secondary?.id, s.third?.id)
        }
        assertNull(IslandArbiter.resolve(listOf(message, timer)).third)
        assertEquals(setOf(IslandKind.Peek, IslandKind.Code, IslandKind.Quick), IslandKind.entries.filter { it.underPill }.toSet())
    }

    @Test
    fun priorityOrderMatchesDesign() {
        val order = IslandKind.entries.sortedByDescending { it.priority }
        assertEquals(IslandKind.IncomingCall, order.first())
        assertEquals(IslandKind.Music, order.last())
        assertTrue(IslandKind.OngoingCall.priority > IslandKind.Navigation.priority)
        assertTrue(IslandKind.Navigation.priority > IslandKind.Timer.priority)
        assertTrue(IslandKind.Timer.priority > IslandKind.Progress.priority)
    }

    // --- classifier feeding the arbiter ---

    private fun e(
        key: String,
        pkg: String = "com.app",
        category: String? = null,
        ongoing: Boolean = false,
        chrono: Boolean = false,
        countDown: Boolean = false,
        callType: Int = 0,
        fullScreen: Boolean = false,
        max: Int = 0,
        progress: Int = 0,
        title: String = "Title",
        text: String = "Text",
        template: String? = null,
    ) = NotifEntry(
        key = key, packageName = pkg, appLabel = "App", title = title, text = text, postTime = 1000,
        category = category, isOngoing = ongoing, isClearable = !ongoing, usesChronometer = chrono,
        chronometerCountDown = countDown, whenTime = 500, callType = callType, hasFullScreenIntent = fullScreen,
        progressMax = max, progress = progress, template = template,
    )

    @Test
    fun classifierRecognisesActivities() {
        assertEquals(IslandKind.IncomingCall, IslandClassifier.classify(e("c", category = "call", fullScreen = true, ongoing = true))?.kind)
        assertEquals(IslandKind.OngoingCall, IslandClassifier.classify(e("c", category = "call", chrono = true, ongoing = true))?.kind)
        assertEquals(IslandKind.IncomingCall, IslandClassifier.classify(e("c", template = "CallStyle", callType = 1))?.kind)
        assertEquals(IslandKind.Timer, IslandClassifier.classify(e("t", pkg = "com.google.android.deskclock", ongoing = true, chrono = true, countDown = true))?.kind)
        assertEquals(IslandKind.Stopwatch, IslandClassifier.classify(e("s", pkg = "com.android.deskclock", ongoing = true, chrono = true))?.kind)
        assertEquals(IslandKind.Navigation, IslandClassifier.classify(e("n", pkg = "com.google.android.apps.maps", ongoing = true, title = "200 m", text = "Turn left"))?.kind)
        assertEquals(IslandKind.Progress, IslandClassifier.classify(e("d", max = 100, progress = 40))?.kind)
        assertNull(IslandClassifier.classify(e("m")))
        assertNull(IslandClassifier.classify(e("alarm", pkg = "com.android.deskclock", ongoing = true, title = "Alarm", text = "7:00")))
    }

    @Test
    fun finishedTimerShowsItsTitleNotTheOriginalLength() {
        assertEquals("Time's up!", IslandContent.Clock("Time's up!", 0, true, false, "10 seconds").stoppedLabel)
        assertEquals("4:52 left", IslandContent.Clock("Timer will stop at 23:20", 0, true, false, "4:52 left").stoppedLabel)
    }

    @Test
    fun callTimerStartsOnlyOnceAnswered() {
        val dialing = IslandClassifier.classify(e("c", category = "call", callType = 2, ongoing = true))?.content as IslandContent.Call
        assertEquals(0L, dialing.since)
        val answered = IslandClassifier.classify(e("c", category = "call", callType = 2, ongoing = true, chrono = true))?.content as IslandContent.Call
        assertEquals(500L, answered.since)
    }

    @Test
    fun uploadsAreTold() {
        val up = IslandClassifier.classify(e("u", max = 10, progress = 5, title = "Uploading 3 photos"))?.content as IslandContent.Progress
        assertTrue(up.upload)
        assertEquals(0.5f, up.fraction, 0.0001f)
        val down = IslandClassifier.classify(e("d", max = 10, progress = 5, title = "song.mp3"))?.content as IslandContent.Progress
        assertFalse(down.upload)
    }

    @Test
    fun peekOnlyForPlainMessages() {
        assertTrue(IslandClassifier.isPeekCandidate(e("m"), "com.shivam.glasslauncher"))
        assertFalse(IslandClassifier.isPeekCandidate(e("m", pkg = "com.shivam.glasslauncher"), "com.shivam.glasslauncher"))
        assertFalse(IslandClassifier.isPeekCandidate(e("o", ongoing = true), "x"))
        assertFalse(IslandClassifier.isPeekCandidate(e("p", max = 100), "x"))
        assertFalse(IslandClassifier.isPeekCandidate(e("q", title = "", text = ""), "x"))
    }

    @Test
    fun codesGetTheirOwnCardAndAreHiddenWhenLocked() {
        val m = e("sms", title = "VM-HDFCBK-S", text = "482913 is your OTP for Rs 1,240 at Paper Shop. Do not share.")
        val a = IslandClassifier.classify(m)!!
        assertEquals(IslandKind.Code, a.kind)
        assertEquals(IslandContent.Code("482913", "482 913", "HDFCBK", "₹1,240 at Paper Shop"), a.content)
        assertEquals(IslandContent.Code("", "", "", ""), a.withoutSecrets().content)
        assertEquals("a new message still passes by", IslandKind.Peek, IslandArbiter.resolve(listOf(a, act(IslandKind.Peek))).primary?.kind)
        assertFalse(IslandClassifier.isPeekCandidate(m, "x"))
        assertTrue("switched off, it is a message again", IslandClassifier.isPeekCandidate(m, "x") { it != IslandKind.Code })
    }

    @Test
    fun aRidesPinIsMaskedWhenLocked() {
        val trip = IslandClassifier.classify(e("r", pkg = "com.rapido.passenger", ongoing = true, title = "Captain has arrived", text = "BR01AB1234. PIN 7304"))!!
        val c = trip.withoutSecrets().content as IslandContent.Trip
        assertEquals("BR01AB1234. PIN ••••", c.text)
        assertEquals(listOf("Plate"), c.card.facts.map { it.label })
    }

    @Test
    fun liveUpdatesGetAPlaceAndBackgroundNotesDoNot() {
        val live = e("l", ongoing = true, max = 4, progress = 2, title = "Parking").copy(isLiveUpdate = true, critical = "12 min", steps = listOf(0.5f))
        val c = IslandClassifier.classify(live)?.content as IslandContent.Live
        assertEquals("12 min", c.short)
        assertEquals(0.5f, c.fraction!!, 0.001f)
        assertEquals(IslandKind.Live, IslandClassifier.classify(e("s", pkg = "in.cricketexchange.app.cricketexchange", ongoing = true, title = "BLU 182/4"))?.kind)
        assertEquals(IslandKind.Live, IslandClassifier.classify(e("rec", pkg = "com.miui.screenrecorder", ongoing = true, chrono = true))?.kind)
        assertNull(IslandClassifier.classify(e("vpn", pkg = "com.tailscale.ipn", ongoing = true, title = "Connected", text = "Running in the background")))
        val bare = IslandClassifier.classify(e("b").copy(isLiveUpdate = true))?.content as IslandContent.Live
        assertNull("no bar, no track", bare.fraction)
    }

    @Test
    fun everyKnownJobHasItsPictureAndTheArrowTurnsTheRightWay() {
        com.shivam.glasslauncher.overlay.notifications.Job.entries.forEach { assertEquals(it.name, it == com.shivam.glasslauncher.overlay.notifications.Job.Other, IslandIcons.of(it) == null) }
        assertEquals(true, turnsLeft("200 m", "Turn left onto Wright Road"))
        assertEquals(false, turnsLeft("200 m · Slight right"))
        assertNull(turnsLeft("200 m", "Continue on Bright Street"))
    }

    @Test
    fun aMailHasItsSubjectApartAndAStrangerKeepsTheirFace() {
        fun peek(category: String?, text: String) = IslandClassifier.peek(NotifEntry("k", "app", "Mail", "Asha Rao", text, 1, category = category), 0).content as IslandContent.Peek
        val mail = peek("email", "Lunch on Friday\nShall we meet at one?\nAsha")
        assertEquals("Lunch on Friday", mail.subject)
        assertEquals("Shall we meet at one?\nAsha", mail.text)
        assertTrue(mail.person)
        assertEquals("" to "Only a subject", peek("email", "Only a subject").let { it.subject to it.text })
        assertEquals("" to "One\ntwo", peek("msg", "One\ntwo").let { it.subject to it.text })
        assertFalse(peek("promo", "Half price").person)
        assertEquals(IslandIcons.faceOf("Asha Rao"), IslandIcons.faceOf(" asha rao"))
    }

    @Test
    fun knownButtonsBecomePictures() {
        fun glyphs(vararg t: String) = roundButtons(t.mapIndexed { i, s -> NotifAction(i, s, false) }).map { it.first }
        assertEquals(listOf(ButtonGlyph.HangUp, ButtonGlyph.Answer), glyphs("Decline", "Answer"))
        assertEquals("the dialer lists it twice", listOf(ButtonGlyph.HangUp), glyphs("Hang up", "Hang Up", "Speaker"))
        assertEquals(listOf(ButtonGlyph.Pause, ButtonGlyph.Stop), glyphs("Pause", "Cancel", "Add 1 min"))
        assertTrue("another language stays words", glyphs("काटें", "उठाएं").isEmpty())
        assertNull(buttonGlyph("Send"))
    }
}
