package com.shivam.glasslauncher.search

import org.junit.Assert.assertEquals
import org.junit.Test

class SpotlightSearchTest {
    private val day = 86_400_000L
    private val now = 1_000 * day

    private fun rank(q: String, vararg files: Pair<String, Long>) =
        FileSearch.rank(q, files.toList(), now, { it.first }, { it.second }).map { it.first }

    @Test fun fileRanking() {
        // Name start beats a mid-word hit even when the mid-word file is newer.
        assertEquals(listOf("Invoice_March.pdf", "ReInvoiced.txt"), rank("invoice", "ReInvoiced.txt" to now, "Invoice_March.pdf" to now - 90 * day))
        // Equal matches: newest first.
        assertEquals(listOf("tax 2024.pdf", "tax 2023.pdf"), rank("tax", "tax 2023.pdf" to now - 400 * day, "tax 2024.pdf" to now - 40 * day))
        // Every word must match; the weakest word decides.
        assertEquals("passport_scan.jpg", rank("pass scan", "scan_old.jpg" to now, "passport_scan.jpg" to now - 200 * day).first())
        // Extensions are searchable.
        assertEquals(listOf("notes.pdf"), rank("pdf", "notes.pdf" to now))
    }

    @Test fun recentSearches() {
        val list = SearchHistory.add("Maps", listOf("whatsapp", "maps", "calc"))
        assertEquals(listOf("Maps", "whatsapp", "calc"), list) // case-insensitive de-dupe, newest first
        val full = (1..SearchHistory.MAX).fold(emptyList<String>()) { acc, i -> SearchHistory.add("q$i", acc) }
        assertEquals(SearchHistory.MAX, SearchHistory.add("new", full).size)
        assertEquals("new", SearchHistory.add("new", full).first())
    }

    @Test fun questionsGoToTheAssistantFirst() {
        listOf("how far is the moon", "what is AQI", "best pizza near the train station", "is it raining?").forEach { assertEquals(it, true, SearchEngine.isQuestion(it)) }
        listOf("whatsapp", "wifi", "how", "google maps", "tax 2024.pdf", "whatsapp new chat").forEach { assertEquals(it, false, SearchEngine.isQuestion(it)) }
    }

    @Test fun fieldFinishesTheTopHitsName() {
        assertEquals("tsApp", SearchEngine.completion("wha", "WhatsApp"))
        assertEquals("", SearchEngine.completion("whatsapp", "WhatsApp"))
        assertEquals(null, SearchEngine.completion("app", "WhatsApp")) // found inside the name: nothing to finish
        assertEquals(null, SearchEngine.completion("", "WhatsApp"))
        assertEquals(null, SearchEngine.completion("a", "A name far too long for the field"))
    }
}
