package com.ai.assistance.operit.ui.features.extensions.packages.market

import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import com.ai.assistance.operit.ui.features.extensions.packages.management.*
import com.ai.assistance.operit.ui.features.extensions.packages.components.ExtensionTitleLogo
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Store
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Surface
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.extensions.packages.market.transfer.MarketInstallProgressCard
import com.ai.assistance.operit.ui.common.icons.rememberRemoteLogoPainter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class MarketBrowseCardModel(
    val title: String,
    val description: String,
    val logoUrl: String? = null,
    val toolPkgApiVersion: String? = null,
    val ownerUsername: String = "",
    val thumbsUpCount: Int = 0,
    val heartCount: Int = 0,
    val downloads: Int = 0,
    val showAction: Boolean = true,
    val actionState: MarketBrowseActionState = MarketBrowseActionState.Available,
    val installProgress: MarketInstallProgress? = null,
    val showStats: Boolean = true,
    val versionLabel: String? = null,
    val featured: Boolean = false,
    val type: String = "",

)

sealed interface MarketBrowseActionState {
    data object Available : MarketBrowseActionState
    data object Updatable : MarketBrowseActionState
    data object Installed : MarketBrowseActionState
    data class Installing(val progress: Float? = null) : MarketBrowseActionState
    class Unavailable : MarketBrowseActionState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> MarketBrowseList(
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
    @StringRes emptySearchTitleRes: Int,
    @StringRes emptyDefaultTitleRes: Int,
    itemKey: (T) -> Any,
    updatedAtSelector: (T) -> String,
    itemContent: @Composable (T) -> Unit,
    initialFirstVisibleItemIndex: Int = 0,
    initialFirstVisibleItemScrollOffset: Int = 0,
    onScrollPositionChanged: (Int, Int) -> Unit = { _, _ -> },
    api2Only: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState(initialFirstVisibleItemIndex, initialFirstVisibleItemScrollOffset)
    val latestLoadMore by rememberUpdatedState(onLoadMore)
    val latestPosition by rememberUpdatedState(onScrollPositionChanged)
    var previousQuery by rememberSaveable { mutableStateOf(searchQuery) }
    var previousSort by rememberSaveable { mutableStateOf(sortOption) }
    var previousFeatured by rememberSaveable { mutableStateOf(featuredOnly) }
    var previousApi2 by rememberSaveable { mutableStateOf(api2Only) }
    LaunchedEffect(searchQuery, sortOption, featuredOnly, api2Only) {
        if (previousQuery != searchQuery || previousSort != sortOption || previousFeatured != featuredOnly || previousApi2 != api2Only) {
            listState.scrollToItem(0)
            previousQuery = searchQuery
            previousSort = sortOption
            previousFeatured = featuredOnly
            previousApi2 = api2Only
        }
    }
    // 分页结果尚未耗尽时，API 过滤可能让整页消失。先寻找首个匹配，已有结果后仍按需加载。
    LaunchedEffect(api2Only, hasMore, isLoading, isLoadingMore, items.isEmpty()) {
        if (api2Only && hasMore && !isLoading && !isLoadingMore && items.isEmpty()) latestLoadMore()
    }
    LaunchedEffect(listState, items, hasMore, isLoading, isLoadingMore, searchQuery, featuredOnly) {
        if (!hasMore || isLoading || isLoadingMore || searchQuery.isNotBlank() || featuredOnly || items.isEmpty()) return@LaunchedEffect
        val tail = items.takeLast(3).map(itemKey).toSet()
        snapshotFlow { marketNearEnd(tail, listState.layoutInfo.visibleItemsInfo.map { it.key }) }
            .collect { if (it) latestLoadMore() }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { (index, offset) -> latestPosition(index, offset) }
    }
    val groups = remember(items, sortOption) {
        if (sortOption == MarketSortOption.UPDATED) items.groupBy { resolveMarketUpdatedDateLabel(updatedAtSelector(it)) }
        else emptyMap()
    }
    PullToRefreshBox(isRefreshing = isLoading && items.isNotEmpty(), onRefresh = onRefresh, modifier = modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = listState,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            item(key = "market-header") { Column(Modifier.fillMaxWidth()) { header() } }
            if (sortOption == MarketSortOption.UPDATED) {
                groupedMarketItems(groups, itemKey, itemContent)
            } else {
                items(items, key = itemKey) { entry -> itemContent(entry) }
            }
            if (isLoadingMore || (isLoading && items.isEmpty())) {
                item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(24.dp))
                    }
                }
            } else {
                if (items.isEmpty() && !isLoading && !hasMore) item(key = "empty") {
                    Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(if (searchQuery.isNotBlank()) Icons.Default.SearchOff else Icons.Default.Store, null, Modifier.size(38.dp))
                        Text(stringResource(if (searchQuery.isNotBlank()) emptySearchTitleRes else emptyDefaultTitleRes))
                        Text(stringResource(if (searchQuery.isNotBlank()) R.string.try_changing_keywords else R.string.refresh_or_try_again_later),
                            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                }
                // 本地过滤可能令整页都不可见，保留手动翻页，不连续请求直到耗尽整个市场。
                if (hasMore && !isLoading && (featuredOnly || searchQuery.isNotBlank() || items.isEmpty())) {
                    item(key = "more") {
                        TextButton(onClick = onLoadMore, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.hub_load_more)) }
                    }
                }
            }
        }
    }
}

private fun <T> LazyListScope.groupedMarketItems(
    groupedItems: Map<String, List<T>>,
    itemKey: (T) -> Any,
    itemContent: @Composable (T) -> Unit,
) {
    groupedItems.forEach { (dateLabel, groupItems) ->
        item(key = "date-header-$dateLabel") {
            MarketBrowseDateHeader(dateLabel = dateLabel)
        }
        items(groupItems, key = itemKey) { item ->
            itemContent(item)
        }
    }
}

@Composable
private fun MarketBrowseDateHeader(dateLabel: String) {
    val today = LocalDate.now()
    val label = when (dateLabel) {
        today.toString() -> stringResource(R.string.token_insights_today)
        today.minusDays(1).toString() -> stringResource(R.string.token_insights_yesterday)
        "" -> stringResource(R.string.hub_earlier)
        else -> dateLabel
    }
    Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HubDivider(Modifier.weight(1f).padding(start = 10.dp))
    }
}

private fun resolveMarketUpdatedDateLabel(rawUpdatedAt: String): String {
    val trimmed = rawUpdatedAt.trim()
    if (trimmed.isBlank()) {
        return ""
    }

    parseMarketUpdatedDate(trimmed)?.let { date ->
        return MARKET_UPDATED_DATE_FORMATTER.format(date)
    }

    return trimmed.take(10)
}

private fun parseMarketUpdatedDate(value: String): LocalDate? {
    return runCatching {
        Instant.parse(value).atZone(ZoneId.systemDefault()).toLocalDate()
    }.recoverCatching {
        LocalDate.parse(value.take(10))
    }.getOrNull()
}

private val MARKET_UPDATED_DATE_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd")

@Composable
fun MarketBrowseCard(
    model: MarketBrowseCardModel,
    onViewDetails: () -> Unit,
    onInstall: () -> Unit,
    logoPainter: Painter? = null,
    interactive: Boolean = true,
    modifier: Modifier = Modifier
) {
    val cardModifier =
        if (interactive) {
            Modifier.clickable { onViewDetails() }
        } else {
            Modifier
        }
    Column(modifier = modifier.fillMaxWidth().then(cardModifier)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MarketBrowseLeadingIcon(
                title = model.title,
                logoUrl = model.logoUrl,
                logoPainter = logoPainter
            )

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(model.title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (model.featured) Icon(hubIcon("star"), stringResource(R.string.market_filter_featured_only),
                        Modifier.size(13.dp), tint = MaterialTheme.colorScheme.primary)
                }
                model.toolPkgApiVersion?.let { apiVersion ->
                    Text(
                        text = stringResource(R.string.pkg_toolpkg_api_version, apiVersion),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                model.versionLabel?.let { version ->
                    Spacer(Modifier.height(4.dp))
                    Text(version, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (model.description.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = model.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
                if (model.showStats) MarketBrowseMetaRow(
                    ownerUsername = if (model.type.isBlank()) model.ownerUsername else
                        listOf(stringResource(marketTypeLabel(model.type)), model.ownerUsername).filter { it.isNotBlank() }.joinToString(" · "),
                    downloads = model.downloads,
                    thumbsUpCount = model.thumbsUpCount,
                    heartCount = model.heartCount
                )
            }

            if (model.showAction && model.installProgress == null) {
                MarketBrowseInstallButton(
                    state = model.actionState,
                    onClick = onInstall
                )
            }
        }
        model.installProgress?.let { progress ->
            MarketInstallProgressCard(
                state = progress,
                compact = true,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
            )
        }
        if (interactive) HubDivider(Modifier.padding(start = 58.dp))
    }
}
@Composable
private fun MarketBrowseLeadingIcon(
    title: String,
    logoUrl: String?,
    logoPainter: Painter?
) {
    val remoteLogo = rememberRemoteLogoPainter(
        logoUrl = logoUrl.takeIf { logoPainter == null },
        size = 48.dp,
    )
    ExtensionTitleLogo(
        title = title,
        logo = logoPainter ?: remoteLogo,
        size = 48.dp,
        style = MaterialTheme.typography.titleMedium,
        contentDescription = title,
    )
}

@Composable
private fun MarketBrowseMetaRow(
    ownerUsername: String,
    downloads: Int,
    thumbsUpCount: Int,
    heartCount: Int
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (ownerUsername.isNotBlank()) {
            Text(
                text = ownerUsername,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            Spacer(modifier = Modifier.weight(1f))
        }

        MarketStatsSummary(
            downloads = downloads
        )

        if (thumbsUpCount > 0) {
            MarketBrowseMetaCount(
                icon = Icons.Default.ThumbUp,
                count = thumbsUpCount,
                tint = MaterialTheme.colorScheme.primary
            )
        }

        if (heartCount > 0) {
            MarketBrowseMetaCount(
                icon = Icons.Default.Favorite,
                count = heartCount,
                tint = Color(0xFFE91E63)
            )
        }
    }
}

@Composable
private fun MarketBrowseMetaCount(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    count: Int,
    tint: Color
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(12.dp),
            tint = tint
        )
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = tint
        )
    }
}

@Composable
private fun MarketBrowseInstallButton(
    state: MarketBrowseActionState,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val available = state == MarketBrowseActionState.Available || state == MarketBrowseActionState.Updatable
    val label = when (state) {
        MarketBrowseActionState.Available -> R.string.hub_get
        MarketBrowseActionState.Updatable -> R.string.extension_update_now
        MarketBrowseActionState.Installed -> R.string.installed
        is MarketBrowseActionState.Unavailable -> R.string.status_unavailable
        is MarketBrowseActionState.Installing -> null
    }
    val foreground = when {
        available -> colors.primary
        else -> colors.onSurfaceVariant
    }
    Surface(shape = RoundedCornerShape(9.dp), color = if (available) colors.primary.copy(alpha = 0.14f) else Color.Transparent,
        border = if (available) null else BorderStroke(0.6.dp, colors.outlineVariant)) {
        Box(Modifier.widthIn(min = 58.dp, max = 98.dp).heightIn(min = 31.dp)
            .then(if (available) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 8.dp, vertical = 5.dp), contentAlignment = Alignment.Center) {
            if (label != null) Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = foreground)
            else {
                val progress = (state as MarketBrowseActionState.Installing).progress
                if (progress == null) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else CircularProgressIndicator(progress = { progress }, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            }
        }
    }
}
