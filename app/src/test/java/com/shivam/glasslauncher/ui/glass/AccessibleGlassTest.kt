package com.shivam.glasslauncher.ui.glass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibleGlassTest {
    @Test fun defaultGlassStaysAsItIs() {
        val style = GlassStyle()
        assertSame(style, style.accessible(solid = false, strong = false))
    }

    @Test fun nearlySolidGlassCarriesWhiteText() {
        val style = GlassStyle().accessible(solid = true, strong = false)
        assertNotEquals(GlassStyle.IOS_TINT, style.tintColor)
        // Even over a white wallpaper.
        assertEquals(Contrast.LIGHT_TEXT, Contrast.textOnGlass(1f, style.tintColor, GlassStyle.SOLID))
        // Someone's own colour stays.
        assertEquals(0xFF203040.toInt(), GlassStyle(tintColor = 0xFF203040.toInt()).accessible(solid = true, strong = false).tintColor)
    }

    @Test fun contrastAloneKeepsTheMaterial() {
        val style = GlassStyle().accessible(solid = false, strong = true)
        assertEquals(GlassStyle.IOS_TINT, style.tintColor)
        assertTrue(style.strong && !style.solid)
    }
}
