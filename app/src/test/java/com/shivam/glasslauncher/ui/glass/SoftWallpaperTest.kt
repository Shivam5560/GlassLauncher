package com.shivam.glasslauncher.ui.glass

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.coroutineContext

class SoftWallpaperTest {
    private fun rgb(c: Int) = listOf(c shr 16 and 255, c shr 8 and 255, c and 255)

    @Test fun blurKeepsAFlatColour() = runBlocking {
        val c = 0xFF0B2517.toInt()
        val px = IntArray(40 * 30) { c }
        blurPixels(px, 40, 30, 13, coroutineContext)
        assertTrue(px.all { it == c })
    }

    @Test fun blurDoesNotDarkenThePicture() = runBlocking {
        val px = IntArray(64 * 64) { if (it % 2 == 0) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        blurPixels(px, 64, 64, 5, coroutineContext)
        assertEquals(127.5, px.map { it and 255 }.average(), 1.0)
    }

    @Test fun gradeIsRicherLiftsBlackAndStaysOpaque() {
        val (r, g, b) = rgb(SoftWallpaper.argb(0xFF6080C0.toInt()))
        assertEquals(1.575f * 0.611f * (0xC0 - 0x60), (b - r).toFloat(), 1f)
        assertEquals(178, rgb(SoftWallpaper.argb(-1))[1])
        assertEquals(23, rgb(SoftWallpaper.argb(0xFF000000.toInt()))[1])
        assertEquals(0xFF, SoftWallpaper.argb(0xFF00FF00.toInt()) ushr 24)
        assertTrue(g in r..b)
    }

    @Test fun hdrValuesFollowTheSrgbCurve() {
        assertEquals(1f, hdrValue(1f), 0.001f)
        assertEquals(1.353f, hdrValue(2f), 0.002f)
    }
}
