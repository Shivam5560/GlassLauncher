package com.shivam.glasslauncher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartFolderTest {
    /** A folder of a1 and a2, then a3 to a6. */
    private val base = LayoutOps.initial((1..6).map { "a$it" }, emptyList(), emptySet())
        .let { LayoutOps.move(it, Slot.Page(0, 1), DropTarget.Cell(0, 0, merge = true)) }
    private val id = folder(base).id
    private fun folder(l: HomeLayout) = l.pages[0][0] as FolderItem
    private fun smart(vararg apps: String) = LayoutOps.fillFolders(LayoutOps.setFill(base, id, FolderFill.NEW)) { apps.toList() }

    @Test fun aSmartFolderFillsItself() {
        val l = smart("b1", "a3")
        assertEquals(listOf("b1", "a3"), folder(l).apps)
        assertEquals("a3 stays on Home as well", AppItem("a3"), l.pages[0][2])
        assertEquals("New", folder(l).name)
        assertEquals("one by hand is left alone", base, LayoutOps.fillFolders(base) { listOf("b1") })
        assertEquals("nothing known yet", listOf("a1", "a2"), folder(smart()).apps)
        assertEquals("a name of the user's own stays", "Mine", folder(LayoutOps.setFill(LayoutOps.renameFolder(base, id, "Mine"), id, "GAMES")).name)
    }

    @Test fun byHandAgainBringsBackYourApps() {
        val back = LayoutOps.setFill(smart("b1"), id, null)
        assertEquals(folder(base), folder(back))
        val changed = LayoutOps.setFill(LayoutOps.setFill(smart("b1"), id, "GAMES"), id, null)
        assertEquals("also after a second kind", listOf("a1", "a2"), folder(changed).apps)
        val onHome = LayoutOps.addToHome(smart("b1"), "a1")
        assertEquals("but not one that is on Home by now", AppItem("a2"), LayoutOps.setFill(onHome, id, null).pages[0][0])
    }

    @Test fun itNeverFallsApartOrTakesAnAppFromHome() {
        val l = smart("b1")
        assertEquals("one app is still a folder", listOf("b1"), folder(l).apps)
        assertEquals(emptyList<String>(), folder(LayoutOps.removeKey(l, "b1")).apps)
        assertTrue("its apps can still be added to Home", "b1" in LayoutOps.addToHome(l, "b1").placedKeys())
        assertFalse("b1" in l.placedKeys())
        val dropped = LayoutOps.move(l, Slot.Page(0, 2), DropTarget.Cell(0, 0, merge = true))
        assertTrue("an app dropped on it stays on Home", "a3" in dropped.placedKeys())
        val out = LayoutOps.move(l, Slot.InFolder(id, 0), DropTarget.Cell(0, 10, merge = false))
        assertEquals("dragged out: on Home and in the folder", AppItem("b1") to listOf("b1"), out.pages[0][10] to (out.findFolder(id)!!.apps))
        assertEquals("and once only", 1, LayoutOps.move(out, Slot.InFolder(id, 0), DropTarget.Cell(0, 11, merge = false)).pages[0].count { it == AppItem("b1") })
    }

    @Test fun aNewOneNeedsNoAppsToBeginWith() {
        val l = LayoutOps.fillFolders(LayoutOps.addSmartFolder(base, 0, FolderFill.USED)) { listOf("a3") }
        val f = l.pages[0].filterIsInstance<FolderItem>().single { it.fill != null }
        assertEquals("Most used" to listOf("a3"), f.name to f.apps)
        assertEquals("in the first free place, nothing else moved", f, l.pages[0][base.pages[0].indexOf(null)])
        assertEquals("by hand it keeps what is not on Home", null, LayoutOps.setFill(l, f.id, null).findFolder(f.id))
    }

    @Test fun itIsSaved() {
        val l = smart("b1")
        assertEquals(l, HomeLayout.fromJson(l.toJson()))
        assertNull("unknown to this version", folder(HomeLayout.fromJson(l.toJson().replace("\"new\"", "\"moon\""))).fill)
        assertFalse("folders by hand are written as before", "\"fill\"" in base.toJson())
    }

    @Test fun whatGoesIn() {
        val apps = (1..12).map { FillApp("p$it", AppCategory.entries[it % 2 * 2], installed = it.toLong()) }
        assertEquals((12 downTo 4).map { "p$it" }, FolderFill.pick(FolderFill.NEW, apps, emptyList()))
        assertEquals(listOf("p3", "p1"), FolderFill.pick(FolderFill.USED, apps, listOf("p3", "gone", "p1")))
        assertEquals("the kind, most used first", listOf("p5", "p1", "p3", "p7", "p9", "p11"), FolderFill.pick("GAMES", apps, listOf("p5")))
    }
}
