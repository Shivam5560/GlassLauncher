package com.shivam.glasslauncher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutOpsTest {
    private val apps = (1..30).map { "a$it" }

    @Test fun initialFillsPagesAndDock() {
        val l = LayoutOps.initial(apps, listOf("a1", "a2"), emptySet())
        assertEquals(AppItem("a1"), l.dock[0])
        assertEquals(2, l.pages.size)
        assertEquals(AppItem("a3"), l.pages[0][0])
        assertEquals(28, l.placedKeys().size - 2)
    }

    @Test fun mergeCreatesFolderAndCollapses() {
        val l = LayoutOps.initial(apps.take(5), emptyList(), emptySet())
        val merged = LayoutOps.move(l, Slot.Page(0, 1), DropTarget.Cell(0, 0, merge = true), "Social")
        val folder = merged.pages[0][0] as FolderItem
        assertEquals(listOf("a1", "a2"), folder.apps)
        assertEquals("Social", folder.name)
        assertNull(merged.pages[0][1])
        val out = LayoutOps.removeFromHome(merged, Slot.InFolder(folder.id, 0))
        assertEquals(AppItem("a2"), out.pages[0][0])
    }

    @Test fun dragInFromDrawerPlacesApp() {
        val l = LayoutOps.initial(apps.take(3), emptyList(), emptySet())
        val out = LayoutOps.move(l, Slot.Outside("new"), DropTarget.Cell(0, 5, merge = false))
        assertEquals(AppItem("new"), out.pages[0][5])
        assertTrue("new" in out.known)
    }

    @Test fun dragInMovesExistingCopy() {
        val l = LayoutOps.initial(apps.take(3), emptyList(), emptySet())
        val out = LayoutOps.move(l, Slot.Outside("a1"), DropTarget.DockCell(0, merge = false))
        assertEquals(AppItem("a1"), out.dock[0])
        assertEquals(1, (out.pages.flatten() + out.dock).count { it == AppItem("a1") })
        assertNull(out.pages[0][0])
    }

    @Test fun dragInOntoAppMakesFolder() {
        val l = LayoutOps.initial(apps.take(2), emptyList(), emptySet())
        val out = LayoutOps.move(l, Slot.Outside("new"), DropTarget.Cell(0, 0, merge = true), "Folder")
        assertEquals(listOf("a1", "new"), (out.pages[0][0] as FolderItem).apps)
    }

    @Test fun insertShiftsRight() {
        val l = LayoutOps.initial(apps.take(4), emptyList(), emptySet())
        val moved = LayoutOps.move(l, Slot.Page(0, 3), DropTarget.Cell(0, 0, merge = false))
        assertEquals(listOf("a4", "a1", "a2", "a3"), moved.pages[0].take(4).map { (it as AppItem).appKey })
    }

    @Test fun fullPageOverflowsToNext() {
        val l = LayoutOps.initial(apps.take(PAGE_SIZE + 1), emptyList(), emptySet())
        val moved = LayoutOps.move(l, Slot.Page(1, 0), DropTarget.Cell(0, 0, merge = false))
        assertEquals(AppItem("a25"), moved.pages[0][0])
        assertEquals(AppItem("a24"), moved.pages[1][0])
    }

    @Test fun reconcileAddsNewRemovesUninstalledKeepsRemoved() {
        val l = LayoutOps.initial(listOf("a1", "a2", "a3"), emptyList(), emptySet())
        val removed = LayoutOps.removeFromHome(l, Slot.Page(0, 0))
        val r = LayoutOps.reconcile(removed, listOf("a1", "a3", "a9"), emptySet())
        val keys = r.placedKeys()
        assertTrue("a9" in keys)
        assertTrue("a2" !in keys)
        assertTrue("a1" !in keys) // removed by the user, not re-added
    }

    @Test fun dockSwapWhenFull() {
        val l = LayoutOps.initial(apps.take(8), apps.take(4), emptySet())
        val moved = LayoutOps.move(l, Slot.Page(0, 0), DropTarget.DockCell(1, merge = false))
        assertEquals(AppItem("a5"), moved.dock[1])
        assertEquals(AppItem("a2"), moved.pages[0][0])
    }

    @Test fun arrangeKeepsOnlyPicksPerPage() {
        val l = LayoutOps.initial(apps, emptyList(), emptySet())
        val r = LayoutOps.arrange(l, listOf("a9"), listOf(listOf("a1", "a2"), listOf("a3")))
        assertEquals(setOf("a1", "a2", "a3", "a9"), r.placedKeys())
        assertEquals(AppItem("a3"), r.pages[1][0])
        assertEquals(AppItem("a9"), r.dock[0])
        assertEquals(2, HomeLayout.fromJson(r.toJson()).version)
        assertTrue("b1" !in LayoutOps.reconcile(r, apps + "b1", emptySet(), autoAdd = false).placedKeys())
    }

    /** What the icons show while one is held over them is what they do when it is dropped. */
    @Test fun makingWayIsWhatTheDropDoes() {
        val gaps = LayoutOps.initial(apps.take(14), listOf("a13", "a14"), emptySet()).let { l -> l.copy(pages = listOf(l.pages[0].mapIndexed { i, it -> it.takeUnless { i == 6 } })) }
        for (layout in listOf(gaps, LayoutOps.initial(apps.take(PAGE_SIZE + 1), emptyList(), emptySet())))
            for (from in listOf(Slot.Page(0, 1), Slot.Page(0, 9))) for (to in 0 until PAGE_SIZE) {
                val target = DropTarget.Cell(0, to, merge = false)
                val way = LayoutOps.makeWay(layout, from, target)
                val after = LayoutOps.move(layout, from, target).pages[0]
                layout.pages[0].forEachIndexed { i, item ->
                    if (item == null || i == from.index) return@forEachIndexed
                    assertEquals(item, after.getOrNull(way[item.id]?.second ?: i))
                }
            }
        assertTrue(LayoutOps.makeWay(gaps, Slot.Page(0, 0), DropTarget.Cell(0, 6, merge = false)).isEmpty())
        assertEquals(Slot.Dock(0) to 1, LayoutOps.makeWay(gaps, Slot.Page(0, 0), DropTarget.DockCell(0, merge = false))["app:a13"])
    }

    @Test fun fullPageFillsTheGapTheIconLeft() {
        val l = LayoutOps.initial(apps.take(PAGE_SIZE), emptyList(), emptySet())
        val moved = LayoutOps.move(l, Slot.Page(0, 0), DropTarget.Cell(0, 3, merge = false))
        assertEquals(listOf("a2", "a3", "a4", "a1", "a5"), moved.pages[0].take(5).map { (it as AppItem).appKey })
        assertEquals(1, moved.pages.size)
    }
}
