package com.ai.assistance.operit.ui.features.extensions.packages.market

import com.ai.assistance.operit.data.api.MarketV2Entry
import java.io.Serializable
import java.time.Instant
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

internal enum class MarketTimeRange(val days: Long?) {
    WEEK(7), MONTH(30), ALL(null),
}

/** 只保存筛选面板负责的选项；分类、搜索、精选和内置目录独立于面板草稿。 */
internal data class MarketFilters(
    val sort: MarketSortOption = MarketSortOption.UPDATED,
    val range: MarketTimeRange = MarketTimeRange.ALL,
    val api2Only: Boolean = false,
) : Serializable {
    val restrictsEntries: Boolean get() = api2Only || range != MarketTimeRange.ALL
    val isDefault: Boolean get() = sort == MarketSortOption.UPDATED && !restrictsEntries

    fun withSort(option: MarketSortOption): MarketFilters {
        if (option == sort) return this
        val period = if (option == MarketSortOption.UPDATED) MarketTimeRange.ALL else MarketTimeRange.MONTH
        return copy(sort = option, range = period)
    }

    // 技能和 MCP 无 API 选项，切换回来时保留先前选择。
    fun forScope(supportsApi: Boolean): MarketFilters = if (supportsApi) this else copy(api2Only = false)

    fun applyForScope(selection: MarketFilters, supportsApi: Boolean): MarketFilters =
        if (supportsApi) selection else selection.copy(api2Only = api2Only)

    fun select(entries: List<MarketV2Entry>, now: Instant = Instant.now()): List<MarketV2Entry> {
        if (!restrictsEntries) return entries
        val cutoff = range.days?.let { now.minus(it, ChronoUnit.DAYS) }
        return entries.filter { entry ->
            if (api2Only && !entry.declaresMarketApi2()) return@filter false
            if (cutoff == null) return@filter true
            // 排行基于首次发布的内容，不能把版本更新当成新发布，也不把累计量解释为区间增量。
            val time = when (sort) {
                MarketSortOption.UPDATED -> entry.updatedAt.marketInstant()
                MarketSortOption.LIKES, MarketSortOption.DOWNLOADS ->
                    entry.publishedAt.marketInstant() ?: entry.createdAt.marketInstant()
            }
            time != null && time >= cutoff && time <= now
        }
    }
}

private fun String?.marketInstant(): Instant? {
    if (isNullOrBlank()) return null
    return try {
        Instant.parse(trim())
    } catch (_: DateTimeParseException) {
        null
    }
}
