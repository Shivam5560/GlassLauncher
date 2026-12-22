package com.shivam.glasslauncher.polish

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer

class FontsTest {
    @Test fun findsTheWeightAxisOfAVariableFont() {
        listOf("inter", "manrope", "lora").forEach { assertTrue(it, Fonts.hasWeightAxis(ByteBuffer.wrap(File("src/main/res/font/$it.ttf").readBytes()))) }
    }

    @Test fun aFontWithoutVariationsHasNone() {
        val font = File("src/main/res/font/inter.ttf").readBytes()
        // The same file with its "fvar" entry renamed: what is left is a font of one thickness.
        val at = (0 until 40).map { 12 + it * 16 }.first { String(font, it, 4, Charsets.ISO_8859_1) == "fvar" }
        font[at] = 'x'.code.toByte()
        assertFalse(Fonts.hasWeightAxis(ByteBuffer.wrap(font)))
    }

    @Test fun ownFontsKeepTheirName() {
        assertEquals("SF Rounded 2", Fonts.entry(Fonts.ownId("1766430000000-SF Rounded 2.ttf")).name)
        assertEquals("inter", Fonts.entry("gone").id)
    }
}
