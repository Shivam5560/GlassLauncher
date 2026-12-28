package com.shivam.glasslauncher.overlay

import com.shivam.glasslauncher.overlay.notifications.Fact
import com.shivam.glasslauncher.overlay.notifications.Job
import com.shivam.glasslauncher.overlay.notifications.JobCard
import com.shivam.glasslauncher.overlay.notifications.NotifEntry
import com.shivam.glasslauncher.overlay.notifications.oneTimeCode
import com.shivam.glasslauncher.overlay.notifications.readJob
import com.shivam.glasslauncher.overlay.notifications.rest
import com.shivam.glasslauncher.overlay.notifications.senderName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JobReaderTest {
    private fun e(pkg: String, title: String, text: String = "", ongoing: Boolean = false) = NotifEntry(
        key = "k", packageName = pkg, appLabel = "App", title = title, text = text, postTime = 1000, isOngoing = ongoing, isClearable = !ongoing,
    )
    private fun code(text: String) = oneTimeCode(text)?.code

    @Test fun codesAreFound() {
        mapOf(
            "482913 is your OTP for login. Do not share it with anyone." to "482913",
            "Your OTP is 482913. Valid for 10 minutes. Never share your OTP." to "482913",
            "Dear Customer, OTP for Rs. 1,240.00 at Paper Shop on card ending 4321 is 709112. Do not disclose." to "709112",
            "G-582914 is your Google verification code." to "582914",
            "Your WhatsApp code: 123-456" to "123456",
            "Use 5512 as your one-time password to log in" to "5512",
            "<#> 8021 is your code to sign in. xYz12AbCdEf" to "8021",
            "Your Steam guard security code is: 5G7KQ" to "5G7KQ",
            "Transaction of INR 5000 on a/c XX1234. OTP: 447120" to "447120",
            "One time password 20262026 for your request" to "20262026",
            "Your OTP for net banking on 28-12-2026 at 10:22 is 331908" to "331908",
            "Share OTP 4821 with the delivery agent" to "4821",
            "Passcode 77 is not it. Your passcode is 771204" to "771204",
            "OTP is 2026 for your login" to "2026",
        ).forEach { (text, want) -> assertEquals(text, want, code(text)) }
    }

    @Test fun otherNumbersAreNotCodes() {
        listOf(
            "Never share your OTP with anyone. Call 18001234 for help.",
            "Your order 482913 has been shipped",
            "Rs 5000 debited from a/c XX1234 on 28-12-2026",
            "Use coupon code SAVE50 for 50% off on orders above 1999",
            "Deliver to PIN code 800001, Patna",
            "Code review at 1630 today?",
            "Scan the QR code at gate 1204",
            "Your electricity bill of ₹1240 is due",
            "Let's meet at 1830",
            "Bank never asks for PIN or OTP. Report fraud: 9876543210",
            "PNR 4821337711 confirmed",
            "Your OTP request was cancelled",
            "Card ending 4821 was used. If not you, never tell your PIN",
        ).forEach { assertNull(it, code(it)) }
    }

    @Test fun codeSaysWhatItIsForAndReadsInHalves() {
        val c = oneTimeCode("OTP for Rs. 1,240.00 at Paper Shop on card ending 4321 is 709112")!!
        assertEquals("₹1,240 at Paper Shop", c.purpose)
        assertEquals("709 112", c.spaced)
        assertEquals("", oneTimeCode("Your OTP is 4829")!!.purpose)
        assertEquals("4829", oneTimeCode("Your OTP is 4829")!!.spaced)
    }

    @Test fun rideAppsKeepTheirPinOnTheirOwnCard() {
        val ride = e("com.rapido.passenger", "Captain has arrived", "White hatchback BR01AB1234. Share PIN 7304 to start")
        assertNull(oneTimeCode(ride))
        assertEquals(listOf(Fact("Plate", "BR 01 AB 1234"), Fact("PIN", "7304", secret = true)), readJob(ride)!!.facts)
        assertEquals(listOf("Plate"), readJob(ride)!!.withoutSecrets().facts.map { it.label })
        assertEquals("7304", readJob(e("com.ubercab", "Ravi is here", "7304 is your ride PIN"))!!.facts.single().value)
        assertEquals("4821", oneTimeCode(e("com.google.android.apps.messaging", "VM-RAPIDO-S", "Share OTP 4821 with the captain"))!!.code)
    }

    @Test fun parcels() {
        val withCode = readJob(e("com.flipkart.android", "Out for delivery", "Running shoes. Delivery code: 4821"))!!
        assertEquals("4821", withCode.hero)
        assertEquals("", withCode.withoutSecrets().hero)
        assertEquals("7 pm", readJob(e("in.amazon.mShop.android.shopping", "Out for delivery", "Arriving by 7 pm"))!!.hero)
        assertEquals(true, readJob(e("com.myntra.android", "Delivered", "Your parcel was delivered"))!!.good)
        assertNull(readJob(e("com.myntra.android", "Big sale", "Up to 70% off, order now by 9 pm")))
    }

    @Test fun trains() {
        val t = readJob(e("com.ixigo.train.ixitrain", "Lake Express in 18 min", "Platform no. 4, Coach B2, Seat 31 Lower. 6 min late"))!!
        assertEquals("18", t.hero)
        assertEquals(listOf("Platform" to "4", "Coach" to "B2", "Seat" to "31", "Berth" to "Lower", "Late" to "6 min"), t.facts.map { it.label to it.value })
        assertEquals(listOf("B2", "31"), readJob(e("cris.org.in.prs.ima", "Chart prepared", "Your berth: B2/31"))!!.facts.map { it.value })
        assertNull(readJob(e("com.ixigo.train.ixitrain", "Plan your trip", "Trains for the long weekend")))
    }

    @Test fun payments() {
        fun pay(t: String, x: String = "") = readJob(e("com.phonepe.app", t, x))
        assertEquals("+₹250" to true, pay("Received ₹250 from Asha")!!.let { it.hero to it.good })
        assertEquals("₹40" to true, pay("Payment successful", "₹40.00 paid to Tea Stall")!!.let { it.hero to it.good })
        assertEquals("₹40" to false, pay("Payment failed", "₹40 to Tea Stall")!!.let { it.hero to it.good })
        assertNull(pay("Electricity bill", "₹1,240 due on 3 January"))
        assertNull(pay("You got ₹50 cashback"))
    }

    @Test fun scoresShowsMeetingsAnswersMachines() {
        val s = readJob(e("in.cricketexchange.app.cricketexchange", "BLU 182/4 (17.0 ov)", "23 needed from 18 balls", ongoing = true))!!
        assertEquals("182/4", s.hero)
        assertEquals("2-1", readJob(e("in.startv.hotstar", "Reds 2 - 1 Blues"))!!.hero)
        val show = readJob(e("com.bt.bms", "The Paper Moon starts in 40 mins", "Screen 3, Seats H11, H12, Gate B"))!!
        assertEquals("40", show.hero)
        assertEquals(listOf("3", "H11, H12", "B"), show.facts.map { it.value })
        assertEquals("10", readJob(e("com.google.android.calendar", "Design review", "in 10 minutes"))!!.hero)
        assertEquals(true, readJob(e("com.google.android.calendar", "Design review", "Starting now"))!!.good)
        assertEquals(true, readJob(e("com.openai.chatgpt", "Your answer is ready", "Plan for the hills"))!!.good)
        assertNull(readJob(e("com.openai.chatgpt", "Thinking", "I'll tell you when it is ready")))
        assertEquals("38", readJob(e("com.lgeha.nuts", "Washing", "38 min left"))!!.hero)
        assertTrue(readJob(e("com.lgeha.nuts", "Washing is complete"))!!.good!!)
    }

    @Test fun appsGlassDoesNotKnowGetThePlainCard() {
        assertNull(readJob(e("com.whatsapp", "Asha", "See you in the evening")))
        assertFalse(readJob(e("some.new.cabs", "Driver is here", "KA 05 MN 4321"))!!.facts.isEmpty())
    }

    @Test fun bankSenders() {
        assertEquals("HDFCBK", senderName("VM-HDFCBK-S"))
        assertEquals("Asha", senderName("Asha"))
    }

    @Test fun theSmallLineLeavesOutWhatIsShownLarge() {
        fun rest(text: String, vararg f: Fact, hero: String = "") = JobCard(Job.Other, hero = hero, facts = f.toList(), secretHero = hero.isNotEmpty()).rest(text)
        assertEquals("White hatchback", rest("White hatchback BR01AB1234. PIN 7304", Fact("Plate", "BR 01 AB 1234"), Fact("PIN", "7304", true)))
        assertEquals("", rest("Platform no. 4, Coach B2, Seat 31 Lower", Fact("Platform", "4"), Fact("Coach", "B2"), Fact("Seat", "31"), Fact("Berth", "Lower")))
        assertEquals("Running shoes", rest("Running shoes. Delivery code: 4821", hero = "4821"))
        assertEquals("Leaves 21:35", rest("Leaves 21:35, Platform 4", Fact("Platform", "4")))
        assertEquals("4 min away · White hatchback", rest("4 min away · White hatchback"))
    }
}
