package com.ai.assistance.operit.ui.features.extensions.packages.market

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

data class MarketBrowseSectionConfig(
    @StringRes val searchPlaceholderRes: Int,
    @StringRes val emptySearchTitleRes: Int,
    @StringRes val emptyDefaultTitleRes: Int,
    val sortOptions: List<MarketSortOption> = MarketSortOption.entries
)

data class MarketBrowseEntry(
    val model: MarketBrowseCardModel,
    val onViewDetails: () -> Unit,
    val onInstall: () -> Unit
)

@Composable
fun <T> MarketBrowseSection(
    items: List<T>,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    hasMore: Boolean,
    searchQuery: String,
    sortOption: MarketSortOption,
    featuredOnly: Boolean,
    header: @Composable () -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    config: MarketBrowseSectionConfig,
    itemKey: (T) -> Any,
    updatedAtSelector: (T) -> String,
    entryFactory: @Composable (T) -> MarketBrowseEntry,
    initialFirstVisibleItemIndex: Int = 0,
    initialFirstVisibleItemScrollOffset: Int = 0,
    onScrollPositionChanged: (Int, Int) -> Unit = { _, _ -> },
    api2Only: Boolean = false,
    modifier: Modifier = Modifier,
) {
    MarketBrowseList(
        items = items,
        header = header,
        isLoading = isLoading,
        isLoadingMore = isLoadingMore,
        hasMore = hasMore,
        searchQuery = searchQuery,
        sortOption = sortOption,
        featuredOnly = featuredOnly,
        api2Only = api2Only,
        onRefresh = onRefresh,
        onLoadMore = onLoadMore,
        emptySearchTitleRes = config.emptySearchTitleRes,
        emptyDefaultTitleRes = config.emptyDefaultTitleRes,
        itemKey = itemKey,
        updatedAtSelector = updatedAtSelector,
        initialFirstVisibleItemIndex = initialFirstVisibleItemIndex,
        initialFirstVisibleItemScrollOffset = initialFirstVisibleItemScrollOffset,
        onScrollPositionChanged = onScrollPositionChanged,
        itemContent = { item ->
            val entry = entryFactory(item)
            MarketBrowseCard(
                model = entry.model,
                onViewDetails = entry.onViewDetails,
                onInstall = entry.onInstall
            )
        },
        modifier = modifier
    )
}
