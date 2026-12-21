package com.ai.assistance.operit.ui.features.extensions.packages.market

import com.ai.assistance.operit.data.api.MarketV2Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketSpotlightSelectionTest {
    private fun entry(id: String, category: String, day: Int, featured: Boolean = false) =
        MarketV2Entry(id = id, title = id, categoryId = category, featured = featured,
            updatedAt = "2026-01-${day.toString().padStart(2, '0')}T00:00:00Z")

    @Test
    fun differentUsesShareTheFirstRoundAndFeaturedItemsLeadWithinEachRound() {
        val items = listOf(entry("a1", "dev", 4, true), entry("a2", "dev", 7, true),
            entry("b", "docs", 8), entry("c", "draw", 6), entry("a3", "dev", 9))
        assertEquals(listOf("a2", "b", "c", "a1", "a3"), marketSpotlights(items).map { it.id })
    }


    @Test
    fun laterRoundsRankTheirOwnFeaturedAndRecentEntries() {
        val items = listOf(
            entry("dev1", "dev", 9, true), entry("dev2", "dev", 2),
            entry("art1", "art", 8, true), entry("art2", "art", 1, true),
            entry("docs1", "docs", 7), entry("docs2", "docs", 6),
        )
        val expected = listOf("dev1", "art1", "docs1", "art2", "docs2", "dev2")
        assertEquals(expected, marketSpotlights(items.asReversed()).map { it.id })
    }

    @Test
    fun limitsOutputToTwelveUniqueIdsWithoutPaddingShortLists() {
        val items = (1..19).map { entry(it.toString(), "dev", it) }
        val result = marketSpotlights(items + items.asReversed())
        assertEquals((19 downTo 8).map { it.toString() }, result.map { it.id })
        assertEquals(items.take(1), marketSpotlights(listOf(items.first(), items.first(), MarketV2Entry())))
        assertTrue(marketSpotlights(emptyList()).isEmpty())
    }

    @Test
    fun headersAndLoadingRowsNeverCountAsTheLastExtensions() {
        val tail = setOf("entry:a", "entry:b", "entry:c")
        assertFalse(marketNearEnd(tail, listOf("market-header", "date-header-a", "loading")))
        assertFalse(marketNearEnd(tail, listOf("entry:x", "entry:y")))
        assertTrue(marketNearEnd(tail, listOf("entry:a", "date-header-b")))
    }
}
