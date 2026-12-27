package com.shivam.glasslauncher.overlay

import com.shivam.glasslauncher.overlay.island.IslandContent
import com.shivam.glasslauncher.overlay.island.IslandGeometry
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

    @Test fun peekFitsShortMessages() {
        assertEquals(20f, IslandGeometry.peekHeight(41f, 1f, "x".repeat(200)) - IslandGeometry.peekHeight(41f, 1f, "Are we on?"), 0.01f)
        assertEquals("never lower than a button with air", 98f, IslandGeometry.peekHeight(16f, 1f, ""), 0.01f)
    }

    @Test fun buttonsInWordsGetTheirOwnRow() {
        val call = IslandContent.Call("Meera", true, 0, "k")
        assertTrue(IslandGeometry.openHeight(call, 41f, 1f, buttonRow = true) >= IslandGeometry.openHeight(call, 41f, 1f) + 48f)
    }
}
