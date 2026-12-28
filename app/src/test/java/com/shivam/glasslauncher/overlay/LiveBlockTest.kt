package com.shivam.glasslauncher.overlay

import com.shivam.glasslauncher.overlay.island.IslandArbiter
import com.shivam.glasslauncher.overlay.island.IslandClassifier
import com.shivam.glasslauncher.overlay.island.IslandEvent
import com.shivam.glasslauncher.overlay.island.IslandReducer
import com.shivam.glasslauncher.overlay.island.IslandState
import com.shivam.glasslauncher.overlay.notifications.LiveLog
import com.shivam.glasslauncher.overlay.notifications.LiveUpdate
import com.shivam.glasslauncher.overlay.notifications.NotifEntry
import com.shivam.glasslauncher.overlay.notifications.TripStage
import com.shivam.glasslauncher.overlay.notifications.liveBlock
import com.shivam.glasslauncher.overlay.notifications.liveId
import com.shivam.glasslauncher.overlay.notifications.liveTrip
import com.shivam.glasslauncher.overlay.notifications.splitLive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveBlockTest {
    private val min = 60_000L

    private fun order(pkg: String, title: String, text: String = "", short: String = "", progress: Int = 0, at: Long = 0, clearable: Boolean = false, key: String = "order") =
        NotifEntry(key, pkg, "App", title, text, postTime = at, critical = short, isOngoing = !clearable, isClearable = clearable,
            progress = progress, progressMax = if (progress > 0) 100 else 0, isLiveUpdate = progress > 0)

    private fun zomato(title: String, text: String, short: String, progress: Int, at: Long = 0) = order("com.application.zomato", title, text, short, progress, at)
    private fun swiggy(title: String, text: String, progress: Int, at: Long = 0) = order("in.swiggy.android", title, text, "", progress, at)

    @Test fun aRealZomatoOrderFromTheKitchenToTheDoor() {
        val kitchen = liveBlock(zomato("Arriving in 12 mins", "Order will be picked shortly", "12 mins", 45))!!
        assertEquals("Order will be picked shortly", kitchen.line)
        assertEquals("12", kitchen.hero)
        assertEquals(TripStage.Preparing, kitchen.stage)
        assertEquals(0.45f, kitchen.at!!, 0.001f)
        val road = liveBlock(zomato("Arriving in 8 mins", "Reaching near you shortly", "8 mins", 85))!!
        assertEquals("Reaching near you shortly", road.line)
        assertEquals("the minutes are the big number already", "", road.sub)
        assertEquals(TripStage.OnTheWay, road.stage)
        val door = liveBlock(zomato("Arriving now", "Coming to your doorstep", "1 min", 95))!!
        assertEquals("Arriving now", door.line)
        assertEquals("Coming to your doorstep", door.sub)
        assertEquals("1", door.hero)
        assertFalse(door.done)
    }

    @Test fun aRealSwiggyOrderGoesByItsWordsNotItsNumber() {
        val here = liveBlock(swiggy("Arrived at location", "Get ready to collect your order", 71))!!
        assertEquals(TripStage.Here, here.stage)
        assertEquals("it said 71 of 100", 1f, here.at!!, 0f)
        assertFalse("the food is not in the hand yet", here.done)
        val done = liveBlock(swiggy("", "Order delivered successfully!", 100))!!
        assertEquals("Order delivered successfully!", done.line)
        assertTrue(done.done)
    }

    @Test fun zomatoAsksForARatingWhenItIsOver() {
        val b = liveBlock(order("com.application.zomato", "Rate your order", "Arrived at 9:33 PM"))!!
        assertTrue(b.done)
        assertEquals(TripStage.Here, b.stage)
    }

    @Test fun whatWillHappenHasNotHappened() {
        assertEquals(TripStage.OnTheWay, liveTrip(order("in.swiggy.android", "On the way", "Your order will be delivered in 12 min"))?.stage)
        assertEquals(12, liveTrip(order("in.swiggy.android", "On the way", "Your order will be delivered in 12 min"))?.minutes)
        assertEquals(TripStage.Preparing, liveTrip(order("in.swiggy.android", "Arriving in 20 min", "Your order will be picked up shortly"))?.stage)
    }

    @Test fun anAcceptedOrderIsNotCookingYetButAnAcceptedRideIsComing() {
        assertEquals(TripStage.Placed, liveTrip(order("com.application.zomato", "Order accepted"))?.stage)
        assertEquals(TripStage.Preparing, liveTrip(order("com.application.zomato", "Order accepted", "Your food is being prepared"))?.stage)
        assertEquals(TripStage.Preparing, liveTrip(order("com.rapido.passenger", "Captain assigned"))?.stage)
    }

    @Test fun eachUpdateIsKeptWithTheTimeItCame() {
        var log = emptyList<LiveUpdate>()
        listOf(
            zomato("Arriving in 12 mins", "Order will be picked shortly", "12 mins", 45, 1 * min),
            zomato("Arriving in 11 mins", "Order will be picked shortly", "11 mins", 45, 2 * min),
            zomato("Arriving in 8 mins", "Reaching near you shortly", "8 mins", 85, 3 * min),
            zomato("Arriving now", "Coming to your doorstep", "1 min", 95, 9 * min),
        ).forEach { log = LiveLog.add(log, liveBlock(it)!!, it.postTime) }
        assertEquals(listOf("Order will be picked shortly", "Reaching near you shortly", "Arriving now"), log.map { it.text })
        assertEquals(listOf(1 * min, 3 * min, 9 * min), log.map { it.at })
        val times = LiveLog.times(log, TripStage.OnTheWay)
        assertEquals(1 * min, times[TripStage.Preparing])
        assertEquals("the first time counts", 3 * min, times[TripStage.OnTheWay])
        assertNull("Glass never saw it", times[TripStage.Placed])
    }

    @Test fun theNextOrderStartsANewList() {
        fun add(log: List<LiveUpdate>, title: String, at: Long) = LiveLog.add(log, liveBlock(order("com.grofers.customerapp", title, at = at))!!, at)
        val first = add(add(emptyList(), "Order placed", 1), "Order delivered", 2)
        assertEquals(listOf("Order placed"), add(first, "Order placed", 3).map { it.text })
    }

    @Test fun everyKindHasABlockAndPlainOnesDoNot() {
        fun b(pkg: String, title: String, text: String = "", progress: Int = 0) = liveBlock(order(pkg, title, text, progress = progress))
        assertEquals("4", b("com.rapido.passenger", "Captain is on the way", "4 mins away")?.hero)
        assertEquals(TripStage.OnTheWay, b("com.zeptoconsumerapp", "Your order is on the way", "Arriving in 6 min")?.stage)
        assertEquals("182/4", b("com.cricbuzz.android", "Blue 182/4", "Need 23 from 18")?.hero)
        assertEquals("4", b("com.whereismytrain.android", "Lake Express", "Platform 4, coach B2, seat 31")?.card?.facts?.first()?.value)
        val load = b("com.files", "Downloading", "410 of 640 MB", progress = 64)!!
        assertEquals("64%", load.hero + load.unit)
        assertNull(b("com.vpn", "Connected", "Session running"))
        assertNull(b("com.application.zomato", "Flat 50% off", "Order now"))
    }

    @Test fun oneBlockForEachOrderSoonestFirst() {
        val food = zomato("Arriving in 12 mins", "Reaching near you shortly", "12 mins", 85).copy(key = "food")
        val ride = order("com.rapido.passenger", "Captain is on the way", "4 mins away", key = "ride")
        val packed = order("com.zeptoconsumerapp", "Order packed", "Being packed", at = 1, clearable = true, key = "z1")
        val sent = order("com.zeptoconsumerapp", "Out for delivery", "Arriving in 6 min", at = 2, clearable = true, key = "z2")
        val chat = NotifEntry("chat", "com.whatsapp", "WhatsApp", "Asha", "Shall I bring dessert?", 3)
        val (live, rest) = splitLive(listOf(food, packed, chat, sent, ride), now = 3) { emptyList() }
        assertEquals(listOf("ride", "z2", "food"), live.map { it.key })
        assertEquals("the app's older note is a plain card", listOf("z1", "chat"), rest.map { it.key })
        assertEquals(packed.liveId, sent.liveId)
    }

    @Test fun aDeliveredOrderLeavesAfterFiveMinutesAndAWaitingRideStays() {
        val done = swiggy("", "Order delivered successfully!", 100, at = min)
        val ride = order("com.ubercab", "Your driver has arrived", key = "ride", at = min)
        fun live(now: Long) = splitLive(listOf(done, ride), now) { LiveLog.add(emptyList(), liveBlock(it)!!, it.postTime) }.first.map { it.key }
        assertEquals(listOf("ride", "order"), live(2 * min))
        assertEquals(listOf("ride"), live(7 * min))
    }

    @Test fun aHiddenOrderComesBackAtItsNextStage() {
        var s = IslandState()
        fun show(e: NotifEntry) = IslandReducer.reduce(s, IslandEvent.Sync(listOf(IslandClassifier.classify(e)!!))).also { s = it }
            .let { IslandArbiter.resolve(it.activities, dismissed = it.dismissed).primary }
        val kitchen = show(zomato("Arriving in 12 mins", "Order will be picked shortly", "12 mins", 45))!!
        s = IslandReducer.reduce(s, IslandEvent.Dismiss(kitchen.dismissKey))
        assertNull(show(zomato("Arriving in 11 mins", "Order will be picked shortly", "11 mins", 45)))
        val road = show(zomato("Arriving in 8 mins", "Reaching near you shortly", "8 mins", 85))
        assertNotNull(road)
        assertEquals("the same order, so the pill does not jump", kitchen.id, road!!.id)
        s = IslandReducer.reduce(s, IslandEvent.Dismiss(road.dismissKey))
        assertNull(show(zomato("Arriving in 3 mins", "Reaching near you shortly", "3 mins", 85)))
        assertNotNull(show(zomato("Arriving now", "Coming to your doorstep", "1 min", 95)))
    }

    @Test fun aSidewaysSwipeOnTheOnlyOrderHidesNothing() {
        val a = IslandClassifier.classify(zomato("Arriving in 8 mins", "Reaching near you shortly", "8 mins", 85))!!
        assertFalse(IslandArbiter.putsAway(a, sideways = -1))
        assertFalse(IslandArbiter.putsAway(a, sideways = 1))
        assertTrue(IslandArbiter.putsAway(a, sideways = 0))
        val peek = IslandClassifier.peek(NotifEntry("chat", "com.whatsapp", "WhatsApp", "Asha", "Hi", 3), 3)
        assertTrue("a message goes either way", IslandArbiter.putsAway(peek, sideways = 1))
    }
}
