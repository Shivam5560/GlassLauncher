package com.shivam.glasslauncher.polish

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Moving3dTest {
    private val dir = listOf(File("src/main/assets/wallpapers3d"), File("app/src/main/assets/wallpapers3d")).first { it.isDirectory }
    private val all = Moving3d.parse(File(dir, "index.json").readText())

    @Test fun sixScenesAndSixStillsInTheirColours() {
        assertEquals(34, all.map { it.id }.toSet().size)
        assertTrue(all.all { it.id.matches(Regex("[a-z0-9]+")) && it.category == (if (it.design!!.moves) Moving3d.CATEGORY else Moving3d.STILL_CATEGORY) })
        assertEquals(listOf("bloomblue", "tilesgraphite", "ribbonsblue", "marblessage", "isleblue", "koiown"), all.filter { it.design!!.preferred && it.design!!.moves }.map { it.id })
        assertEquals(listOf("petalsblue", "silkgraphite", "dropsgraphite", "reedsage", "dunesblue", "planetblue"), all.filter { it.design!!.preferred && !it.design!!.moves }.map { it.id })
        // The pond has the colours of a pond; the others come in all three.
        assertEquals(listOf("Own"), all.first { it.id == "koiown" }.design!!.tints)
        assertTrue(all.filter { it.id != "koiown" }.all { it.design!!.tints == Moving3d.TINTS })
        val others = File(dir, "../wallpapers/index.json").readText()
        assertTrue(all.none { "\"${it.id}\"" in others })
    }

    @Test fun everyPictureIsThereAndSmall() {
        for (w in all) for (suffix in listOf("", "_thumb")) {
            val file = File(dir, "${w.id}_dark$suffix.webp")
            assertTrue("Missing $file", file.length() > 20)
            assertTrue("Asset budget exceeded: $file", file.length() < 400_000)
            assertEquals("WEBP", String(file.inputStream().use { it.readNBytes(12) }, 8, 4))
        }
        assertTrue(dir.listFiles()!!.sumOf { it.length() } < 4_000_000)
    }

    @Test fun thePageHasEverythingItAsksFor() {
        val page = File(dir, "index.html").readText()
        val scripts = Regex("src=\"([^\"]+)\"").findAll(page).map { it.groupValues[1] }.toList()
        assertEquals(listOf("three.min.js", "scenes.js", "stage.js", "player.js"), scripts)
        assertTrue(scripts.all { File(dir, it).isFile })
        val scenes = File(dir, "scenes.js").readText()
        assertTrue(all.filter { it.design!!.moves }.all { "id:'${it.design!!.scene}'" in scenes })
        assertTrue("http" !in page && listOf("scenes.js", "stage.js", "player.js").none { "http" in File(dir, it).readText() })
    }

    @Test fun showsThePartOfTheSceneThatTheWallpaperShows() {
        // The Turbo 5 shows the whole width and a strip less at the top and bottom.
        assertArrayEquals(floatArrayOf(0f, 0.0109f, 1f, 0.9782f), shownPart(WallpaperEdit(), 1440, 3200, 1268, 2756, 1268, 2756), 0.001f)
        // Cut for a window without the navigation bar: the system enlarges that cut to fill the screen.
        val twice = shownPart(WallpaperEdit(), 1440, 3200, 1268, 2600, 1268, 2756)
        assertEquals(1268f / 2756f, twice[2] * 1440 / (twice[3] * 3200), 0.001f)
        assertEquals(0.5f, twice[0] + twice[2] / 2, 0.001f)
        assertEquals(0.5f, twice[1] + twice[3] / 2, 0.001f)
        val zoomed = shownPart(WallpaperEdit(zoom = 2f, focusX = 1f, focusY = 0f), 1440, 3200, 1440, 3200, 1440, 3200)
        assertArrayEquals(floatArrayOf(0.5f, 0f, 0.5f, 0.5f), zoomed, 0.001f)
    }
}
