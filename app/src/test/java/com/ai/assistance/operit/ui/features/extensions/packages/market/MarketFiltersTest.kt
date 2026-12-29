package com.ai.assistance.operit.ui.features.extensions.packages.market

import com.ai.assistance.operit.data.api.MarketV2Entry
import com.ai.assistance.operit.data.api.MarketV2Version
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.junit.Assert.*
import org.junit.Test

class MarketFiltersTest {
    private val now = Instant.parse("2026-01-31T12:00:00Z")
    private val recent = MarketV2Entry(type = "package", id = "new", updatedAt = now.toString(),
        publishedAt = now.toString(), latestVersion = MarketV2Version(apiVersion = "2.0.1"))

    @Test fun defaultIncludesUndatedEntriesAndKeepsServerOrder() {
        val entries = listOf(MarketV2Entry(), recent, recent.copy(updatedAt = "bad"))
        assertTrue(MarketFilters().isDefault)
        assertEquals(entries, MarketFilters().select(entries, now))
    }

    @Test fun switchingRankChangesDefaultWindowButReselectingDoesNotOverwriteChoice() {
        val initial = MarketFilters(api2Only = true)
        for (option in listOf(MarketSortOption.LIKES, MarketSortOption.DOWNLOADS)) {
            val ranked = initial.withSort(option)
            assertEquals(MarketTimeRange.MONTH, ranked.range)
            assertTrue(ranked.api2Only)
            val weekly = ranked.copy(range = MarketTimeRange.WEEK)
            assertEquals(weekly, weekly.withSort(option))
            assertEquals(initial, weekly.withSort(MarketSortOption.UPDATED))
        }
    }

    @Test fun windowsIncludeBothEndpointsAndExcludeUnknownAndFutureUpdates() {
        for ((range, days) in listOf(MarketTimeRange.WEEK to 7L, MarketTimeRange.MONTH to 30L)) {
            val start = now.minus(days, ChronoUnit.DAYS)
            val first = recent.copy(updatedAt = start.toString())
            val older = recent.copy(updatedAt = start.minusMillis(1).toString())
            val future = recent.copy(updatedAt = now.plusMillis(1).toString())
            val entries = listOf(older, first, future, recent, recent.copy(updatedAt = "bad"), recent.copy(updatedAt = null))
            assertEquals(listOf(first, recent), MarketFilters(range = range).select(entries, now))
        }
    }

    @Test fun firstPublicationRatherThanLastUpdateDeterminesRankingEligibility() {
        val old = now.minus(90, ChronoUnit.DAYS).toString()
        val updated = recent.copy(publishedAt = old)
        val created = recent.copy(publishedAt = null, createdAt = now.toString(), updatedAt = old)
        val missing = recent.copy(publishedAt = null, createdAt = null)
        val entries = listOf(updated, created, missing)
        val filter = MarketFilters(range = MarketTimeRange.WEEK)
        assertEquals(listOf(updated, missing), filter.select(entries, now))
        for (option in listOf(MarketSortOption.LIKES, MarketSortOption.DOWNLOADS)) {
            assertEquals(listOf(created), filter.withSort(option).select(entries, now))
        }
    }

    @Test fun apiAndTimeIntersectEvenWhenOnlyLaterPagesMatch() {
        val filter = MarketFilters(range = MarketTimeRange.WEEK, api2Only = true)
        val first = listOf(recent.copy(latestVersion = null), recent.copy(updatedAt = "2025-01-01T00:00:00Z"))
        val second = listOf(recent.copy(type = "skill"), recent.copy(type = "script"), recent)
        assertTrue(filter.restrictsEntries)
        assertTrue(filter.select(first, now).isEmpty())
        assertEquals(second.drop(1), filter.select(first + second, now))
    }

    @Test fun nonApiTabsDoNotApplyOrErasePluginApiChoice() {
        val filters = MarketFilters(range = MarketTimeRange.WEEK, api2Only = true)
        assertFalse(filters.forScope(false).api2Only)
        val reset = filters.applyForScope(MarketFilters(), supportsApi = false)
        assertTrue(reset.forScope(false).isDefault)
        assertTrue(reset.forScope(true).api2Only)
        assertTrue(filters.applyForScope(MarketFilters(), supportsApi = true).isDefault)
    }
}
