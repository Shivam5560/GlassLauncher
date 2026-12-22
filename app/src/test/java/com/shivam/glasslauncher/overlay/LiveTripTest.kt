package com.shivam.glasslauncher.overlay

import com.shivam.glasslauncher.overlay.island.IslandClassifier
import com.shivam.glasslauncher.overlay.island.IslandKind
import com.shivam.glasslauncher.overlay.notifications.LiveTrip
import com.shivam.glasslauncher.overlay.notifications.NotifEntry
import com.shivam.glasslauncher.overlay.notifications.NotificationGrouping
import com.shivam.glasslauncher.overlay.notifications.TripStage
import com.shivam.glasslauncher.overlay.notifications.TripTrack
import com.shivam.glasslauncher.overlay.notifications.liveTrip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTripTest {
    private fun n(pkg: String, title: String, text: String = "", clearable: Boolean = false) =
        NotifEntry("k-$title", pkg, "App", title, text, postTime = 1_000, isOngoing = !clearable, isClearable = clearable)

    @Test fun readsMinutesAndStage() {
        assertEquals(LiveTrip(4, TripStage.OnTheWay), liveTrip(n("com.rapido.passenger", "Captain is on the way", "4 mins away")))
        assertEquals(LiveTrip(25, TripStage.Preparing), liveTrip(n("in.swiggy.android", "Your order is being prepared", "Arriving in 20-25 min")))
        assertEquals(LiveTrip(null, TripStage.Here), liveTrip(n("com.ubercab", "Your driver has arrived", "Wait time 2 min")))
        assertEquals(LiveTrip(65, TripStage.OnTheWay), liveTrip(n("some.other.app", "Your parcel is out for delivery", "1 hr 5 min")))
    }

    @Test fun offersAndOtherOngoingNotificationsAreNotTrips() {
        assertNull(liveTrip(n("com.rapido.passenger", "Your ride is 5 min away", "50% off, book now")))
        assertNull(liveTrip(n("com.rapido.passenger", "Rapido", "Thanks for riding with us")))
        assertNull(liveTrip(n("com.vpn.app", "Connected", "Session: 12 min")))
        assertNull(liveTrip(n("com.drive", "Preparing to upload", "3 min left")))
        // An order's news is a trip for a while, then an ordinary notification.
        val order = n("com.application.zomato", "Order picked up", "Arriving in 12 mins", clearable = true)
        assertEquals(12, liveTrip(order)?.minutes)
        assertNull(liveTrip(order, now = 1_000 + 60 * 60_000L))
    }

    @Test fun clearAllKeepsARunningTripAndClearsTheOffer() {
        val trip = n("com.rapido.passenger", "Captain is on the way", "4 mins away")
        val offer = n("com.rapido.passenger", "Flat 50% off", "Book now")
        assertEquals(listOf(offer.key), NotificationGrouping.clearAllKeys(listOf(trip, offer)))
        assertEquals(IslandKind.Trip, IslandClassifier.classify(trip)?.kind)
        assertNull(IslandClassifier.classify(offer))
    }

    @Test fun theTrackOnlyMovesForward() {
        var at = 0f
        for ((title, text) in listOf("Order placed" to "30 min", "Order is being prepared" to "28 min", "Order is being prepared" to "20 min", "Order picked up" to "12 min", "Order picked up" to "3 min", "Order delivered" to "")) {
            val e = n("in.swiggy.android", title, text).copy(key = "order")
            val f = TripTrack.fraction(e, liveTrip(e)!!)
            assertTrue("$title $text: $f after $at", f >= at)
            at = f
        }
        assertEquals(1f, at)
    }
}
