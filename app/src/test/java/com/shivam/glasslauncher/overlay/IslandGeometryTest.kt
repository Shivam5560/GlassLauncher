package com.shivam.glasslauncher.overlay

import org.junit.Assert.assertFalse
import com.shivam.glasslauncher.overlay.island.isFlat
import com.shivam.glasslauncher.overlay.island.IslandContent
import com.shivam.glasslauncher.overlay.island.IslandGeometry
import com.shivam.glasslauncher.overlay.island.IslandText
import com.shivam.glasslauncher.overlay.notifications.Fact
import com.shivam.glasslauncher.overlay.notifications.Job
import com.shivam.glasslauncher.overlay.notifications.JobCard
import org.junit.Assert.*
import org.junit.Test

class IslandGeometryTest {
    @Test fun cardTextStartsUnderThePhysicalCameraEvenAfterVisualOffset() {
        assertEquals(64f, IslandGeometry.textTop(cameraBottom = 60f, pillTop = 0f), 0.01f)
        assertEquals(84f, IslandGeometry.textTop(cameraBottom = 60f, pillTop = -20f), 0.01f)
        assertEquals(16f, IslandGeometry.textTop(cameraBottom = null, pillTop = 0f), 0.01f)
    }

    @Test fun compactTextCannotGrowThroughTheCamera() {
        val textStart = IslandGeometry.trailingStart(cameraRight = 190f, pillLeft = 100f, width = 200f, glyphLane = 40f)
        assertTrue(textStart + 100f >= 190f + 10f)
        assertEquals(200f, IslandGeometry.trailingStart(400f, 100f, 200f, 40f), 0.01f)
    }

    @Test fun largerFontsGetMoreRoomRatherThanSmallerText() {
        val card = IslandContent.Trip("Ravi is here", "White hatchback", null, 1f, JobCard(Job.Ride, facts = listOf(Fact("Plate", "BR 01 AB 1234"))))
        listOf(card, IslandContent.Peek("Chat", "Asha", "x".repeat(90)), IslandContent.Charging(68, 33f), IslandContent.Navigation("200 m", "Left", "12 min")).forEach {
            assertTrue("$it", IslandGeometry.openHeight(it, 41f, 1.5f) > IslandGeometry.openHeight(it, 41f, 1f))
            assertEquals(IslandGeometry.openHeight(it, 41f, 1f), IslandGeometry.openHeight(it, 41f, 0.85f), 0.01f)
        }
        assertEquals(2, IslandGeometry.peekMessageLines(1f))
        assertEquals(3, IslandGeometry.peekMessageLines(1.5f))
    }

    @Test fun aMessageGetsTheRoomItNeeds() {
        fun peek(text: String, subject: String = "", title: String = "Asha", person: Boolean = true) = IslandContent.Peek("Chat", title, text, person = person, subject = subject)
        fun height(p: IslandContent.Peek) = IslandGeometry.openHeight(p, IslandGeometry.cardTextTop(1f), 1f)
        assertEquals("one line: a small picture", 16f + 52f + 18f, height(peek("Are we on?")), 0.01f)
        assertEquals("two lines beside a big one", 40f + 42f + 18f, height(peek("x".repeat(200))), 0.01f)
        assertEquals("subject and one line", 40f + 42f + 18f, height(peek("x".repeat(200), "Lunch")), 0.01f)
        assertEquals("a number needs no row of its own", height(peek("x".repeat(200))), height(peek("x".repeat(200), title = "+91 90000 00000")), 0.01f)
        assertEquals("nor does the title of what no person sent", height(peek("Ten paper boats")), height(peek("Ten paper boats", person = false)), 0.01f)
    }

    @Test fun besideTheCameraStandsTheDistanceOrTheApp() {
        assertEquals("200 m", IslandGeometry.distanceBeside(IslandContent.Navigation("200 m", "Left onto Lake Road"), 1f))
        assertNull(IslandGeometry.distanceBeside(IslandContent.Navigation("Head north on Lake Road", ""), 1f))
        assertEquals(2, IslandGeometry.turnRows(IslandContent.Navigation("200 m", "Turn left onto Doctor Rajendra Prasad Road"), 1f))
        assertEquals("Swiggy", IslandText.whose("Swiggy", Job.Food))
        assertEquals("Train", IslandText.whose("Where is my Train", Job.Train))
        assertEquals("Google Play", IslandText.whose("Google Play Store"))
    }

    @Test fun aLetterOnAColourIsNoPhoto() {
        val letter = IntArray(256) { if (it % 5 == 0) 0xFFFFFF else 0xB09FDB }
        assertTrue(isFlat(letter))
        assertFalse(isFlat(IntArray(256) { (it shl 16) or ((it * 7 % 256) shl 8) or (255 - it) }))
    }

    @Test fun namesBesideTheCameraKeepWholeWords() {
        assertEquals("Asha Rao", IslandText.shortName("Asha Rao", 12))
        assertEquals("The Paper", IslandText.shortName("The Paper Company", 12))
        assertEquals("Mum", IslandText.shortName("Mum & Grandfather", 5))
        assertNull(IslandText.shortName("Venkatanarasimha", 12))
        assertNull(IslandText.shortName("+91 90000 00000", 20))
    }

    @Test fun buttonsInWordsGetTheirOwnRow() {
        val call = IslandContent.Call("Meera", true, 0, "k")
        assertTrue(IslandGeometry.openHeight(call, 41f, 1f, buttonRow = true) >= IslandGeometry.openHeight(call, 41f, 1f) + 48f)
    }
}
