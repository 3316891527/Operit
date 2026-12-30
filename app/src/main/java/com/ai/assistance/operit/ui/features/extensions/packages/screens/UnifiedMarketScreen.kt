package com.ai.assistance.operit.ui.features.extensions.packages.screens

import com.ai.assistance.operit.ui.main.components.LocalIsCurrentScreen
import androidx.compose.runtime.key
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.platform.LocalConfiguration
import com.ai.assistance.operit.ui.features.extensions.packages.market.MarketFilterSheet
import com.ai.assistance.operit.ui.features.extensions.packages.market.MarketFilters
import com.ai.assistance.operit.ui.features.extensions.packages.market.MarketSpotlight
import com.ai.assistance.operit.ui.features.extensions.packages.market.marketSpotlights
import com.ai.assistance.operit.ui.features.extensions.packages.market.MarketBrowseControls
import com.ai.assistance.operit.ui.features.extensions.packages.market.BuiltInMarketPanel
import com.ai.assistance.operit.ui.features.extensions.packages.management.*
import com.ai.assistance.operit.ui.common.oktoast.OKToast
import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Api
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.api.MarketV2Entry
import com.ai.assistance.operit.data.api.MarketV2Notification
import com.ai.assistance.operit.ui.features.extensions.packages.market.BindMarketSearchToTopBar
import com.ai.assistance.operit.ui.features.extensions.packages.market.MarketBrowseSection
import com.ai.assistance.operit.ui.features.extensions.packages.market.UnifiedMarketBrowseConfig
import com.ai.assistance.operit.ui.features.extensions.packages.market.toUnifiedMarketBrowseEntry
import com.ai.assistance.operit.ui.features.extensions.packages.market.MarketNotificationBadge
import com.ai.assistance.operit.ui.features.extensions.packages.market.RefreshMarketNotificationBadge
import com.ai.assistance.operit.ui.features.extensions.packages.market.rememberMarketNotificationInbox
import com.ai.assistance.operit.ui.features.extensions.packages.screens.market.viewmodel.UnifiedMarketBrowseScope
import com.ai.assistance.operit.ui.features.extensions.packages.screens.market.viewmodel.UnifiedMarketBrowseViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

enum class MarketHomeTab(@StringRes val labelRes: Int, val wireType: String) {
    ALL(R.string.market_category_type_all, ""),
    PACKAGE(R.string.market_category_type_package, "package"),
    SCRIPT(R.string.market_category_type_script, "script"),
    SKILL(R.string.market_category_type_skill, "skill"),
    MCP(R.string.hub_mcp_short, "mcp"),
}

private val MarketCategoryNameResById =
    mapOf(
        "search_research" to R.string.market_category_search_research,
        "dev_code" to R.string.market_category_dev_code,
        "automation_workflow" to R.string.market_category_automation_workflow,
        "docs_knowledge" to R.string.market_category_docs_knowledge,
        "media_content" to R.string.market_category_media_content,
        "chat_communication" to R.string.market_category_chat_communication,
        "integration_api" to R.string.market_category_integration_api,
        "system_data" to R.string.market_category_system_data,
        "business_productivity" to R.string.market_category_business_productivity,
        "life_entertainment" to R.string.market_category_life_entertainment,
        "other" to R.string.market_category_other
    )

private val MarketCategoryIconById =
    mapOf(
        "search_research" to Icons.Default.Search,
        "dev_code" to Icons.Default.Code,
        "automation_workflow" to Icons.Default.AutoAwesome,
        "docs_knowledge" to Icons.Default.Description,
        "media_content" to Icons.Default.Image,
        "chat_communication" to Icons.AutoMirrored.Filled.Chat,
        "integration_api" to Icons.Default.Api,
        "system_data" to Icons.Default.Storage,
        "business_productivity" to Icons.Default.Dashboard,
        "life_entertainment" to Icons.Default.Apps,
        "other" to Icons.Default.Folder
    )

@StringRes
private fun marketCategoryNameResOrNull(categoryId: String): Int? {
    return MarketCategoryNameResById[categoryId]
}

@Composable
fun marketCategoryLabel(categoryId: String): String {
    return marketCategoryNameResOrNull(categoryId)?.let { stringResource(it) } ?: categoryId
}

fun marketCategoryLabel(context: Context, categoryId: String): String {
    return marketCategoryNameResOrNull(categoryId)?.let { context.getString(it) } ?: categoryId
}

@Composable
fun UnifiedMarketScreen(
    initialTab: MarketHomeTab = MarketHomeTab.ALL,
    onNavigateToCreator: () -> Unit = {},
    onNavigateToDetail: (MarketV2Entry) -> Unit = {},
    onPickCategory: ((String) -> Unit)? = null,
    onNavigateToNotifications: () -> Unit = {},
    onNavigateToBuiltInDetail: ((String) -> Unit)? = null,
) {
    val inbox = rememberMarketNotificationInbox()
    val inboxState by inbox.state.collectAsStateWithLifecycle()
    RefreshMarketNotificationBadge(inbox, inboxState.accountId)
    MarketTypedListPane(initialTab, onNavigateToDetail, onNavigateToBuiltInDetail, onPickCategory = onPickCategory) {
        MarketBell(inboxState.unreadCount, onNavigateToNotifications)
        val title = stringResource(R.string.market_creator_center)
        TextButton(onClick = onNavigateToCreator, contentPadding = PaddingValues(horizontal = 5.dp)) {
            Icon(hubIcon("user-round-pen"), title, Modifier.size(18.dp))
            if (LocalConfiguration.current.screenWidthDp >= 375) {
                Spacer(Modifier.width(5.dp))
                Text(title, Modifier.widthIn(max = 90.dp), style = MaterialTheme.typography.labelMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun MarketBell(count: Int, open: () -> Unit) {
    IconButton(onClick = open) {
        MarketNotificationBadge(count) {
            Icon(hubIcon("bell"), stringResource(R.string.market_notifications_title), Modifier.size(20.dp))
        }
    }
}

@Composable
fun UnifiedMarketNotificationsScreen() {
    MarketNotificationsPane()
}

@Composable
fun UnifiedMarketCategoryScreen(
    categoryId: String,
    onNavigateToArtifactDetail: (MarketV2Entry) -> Unit = {},
    onNavigateToSkillDetail: (MarketV2Entry) -> Unit = {},
    onNavigateToMcpDetail: (MarketV2Entry) -> Unit = {}
) {
    val openEntry: (MarketV2Entry) -> Unit = { entry ->
        when (entry.type.lowercase()) {
            "skill" -> onNavigateToSkillDetail(entry)
            "mcp" -> onNavigateToMcpDetail(entry)
            "script",
            "package" -> onNavigateToArtifactDetail(entry)
            else -> onNavigateToArtifactDetail(entry)
        }
    }

    MarketTypedListPane(MarketHomeTab.ALL, openEntry, fixedCategory = categoryId)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MarketTypedListPane(
    initialTab: MarketHomeTab,
    onOpenEntry: (MarketV2Entry) -> Unit,
    onOpenBuiltInDetail: ((String) -> Unit)? = null,
    fixedCategory: String? = null,
    onPickCategory: ((String) -> Unit)? = null,
    actions: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    val config = UnifiedMarketBrowseConfig
    var tab by rememberSaveable(initialTab) { mutableStateOf(initialTab) }
    var category by rememberSaveable(fixedCategory) { mutableStateOf(fixedCategory.orEmpty()) }
    var chooseCategory by remember { mutableStateOf(onPickCategory != null) }
    var query by rememberSaveable { mutableStateOf("") }
    var filters by rememberSaveable { mutableStateOf(MarketFilters()) }
    var showFilters by rememberSaveable { mutableStateOf(false) }
    var featured by rememberSaveable { mutableStateOf(false) }
    val supportsApi = tab == MarketHomeTab.ALL || tab == MarketHomeTab.PACKAGE || tab == MarketHomeTab.SCRIPT
    val activeFilters = filters.forScope(supportsApi)
    var builtIn by rememberSaveable { mutableStateOf(false) }
    val tabStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val supportsBuiltIn = onOpenBuiltInDetail != null && tab != MarketHomeTab.MCP
    val scope = when {
        category.isEmpty() && tab == MarketHomeTab.ALL -> UnifiedMarketBrowseScope.All
        category.isEmpty() -> UnifiedMarketBrowseScope.type(tab.wireType)
        tab == MarketHomeTab.ALL -> UnifiedMarketBrowseScope.category(category)
        else -> UnifiedMarketBrowseScope.typeCategory(tab.wireType, category)
    }
    val viewKey = "market:${fixedCategory.orEmpty()}:${tab.name}:$category"
    val vm: UnifiedMarketBrowseViewModel = viewModel(key = viewKey,
        factory = UnifiedMarketBrowseViewModel.Factory(context.applicationContext, scope))
    val entries by key(vm) { vm.entries.collectAsState() }
    val loading by key(vm) { vm.isLoading.collectAsState() }
    val loadingMore by key(vm) { vm.isLoadingMore.collectAsState() }
    val hasMore by key(vm) { vm.hasMore.collectAsState() }
    val error by key(vm) { vm.errorMessage.collectAsState() }
    val installs by vm.installStates.collectAsState()
    val localInstalls by key(vm) { vm.localInstallStates.collectAsState() }
    val categories by key(vm) { vm.categories.collectAsState() }
    val complete by key(vm) { vm.complete.collectAsState() }
    val currentScreen = LocalIsCurrentScreen.current
    val initialPosition = remember(vm, builtIn) { vm.scrollPosition }
    val visibleCount = remember(entries, complete, chooseCategory) {
        if (chooseCategory && complete) entries.groupingBy { it.categoryId }.eachCount() else emptyMap()
    }
    val cards = remember(entries, query, category, featured, builtIn, activeFilters) {
        if (activeFilters.isDefault && query.isBlank() && !featured && !builtIn && category.isEmpty())
            marketSpotlights(entries) else emptyList()
    }
    BindMarketSearchToTopBar(true, query, { query = it }, config.searchPlaceholderRes, additionalActions = actions)
    if (showFilters && !builtIn) {
        MarketFilterSheet(
            filters = activeFilters,
            sortOptions = config.sortOptions,
            supportsApi = supportsApi,
            onDismiss = { showFilters = false },
            onApply = { selected ->
                filters = filters.applyForScope(selected, supportsApi)
                showFilters = false
            },
        )
    }
    LaunchedEffect(vm, builtIn, activeFilters, query, featured) {
        if (!builtIn) vm.browse(filters = activeFilters, query = query, featured = featured)
    }
    LaunchedEffect(vm, builtIn, currentScreen, installs.keys.toSet()) {
        if (currentScreen && !builtIn && installs.isEmpty()) vm.refreshInstalled()
    }
    LaunchedEffect(vm, chooseCategory) {
        if (chooseCategory && categories.isEmpty()) vm.loadManifest()
    }
    LaunchedEffect(vm, currentScreen, error) {
        if (currentScreen) error?.let { OKToast.error(context, it, OKToast.LENGTH_LONG).show(); vm.clearError() }
    }
    if (chooseCategory) {
        HubDialog(stringResource(R.string.hub_browse_categories), { chooseCategory = false }) {
            val ids = categories.map { it.id }.distinct()
            val choices = if (onPickCategory == null) listOf("") + ids else ids
            if (ids.isEmpty() && vm.manifestLoading.collectAsState().value) {
                CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).size(24.dp))
            } else if (ids.isEmpty()) {
                TextButton(onClick = vm::loadManifest) { Text(stringResource(R.string.refresh)) }
            }
            choices.chunked(2).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { id ->
                        val all = id.isEmpty()
                        HubChoice(if (all) stringResource(R.string.hub_all_categories) else marketCategoryLabel(id),
                            if (all) hubIcon("layout-grid") else MarketCategoryIconById[id] ?: Icons.Default.Folder,
                            checked = category == id, modifier = Modifier.weight(1f),
                            count = if (!all && category.isEmpty() && complete) visibleCount.getOrDefault(id, 0) else null) {
                            chooseCategory = false
                            if (onPickCategory != null) onPickCategory(id) else category = id
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tab.ordinal, containerColor = Color.Transparent, divider = { HubDivider() },
            indicator = { TabRowDefaults.PrimaryIndicator(modifier = Modifier.tabIndicatorOffset(tab.ordinal), width = 46.dp, height = 2.dp) }) {
            MarketHomeTab.entries.forEach { type ->
                Tab(selected = tab == type, onClick = {
                    tab = type
                    if (type == MarketHomeTab.MCP) builtIn = false
                }, selectedContentColor = MaterialTheme.colorScheme.primary,
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant) {
                    Box(Modifier.heightIn(min = 46.dp).padding(horizontal = 2.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(type.labelRes), style = MaterialTheme.typography.labelLarge,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        val controls: @Composable () -> Unit = {
            MarketBrowseControls(
                filtersActive = !activeFilters.isDefault,
                onOpenFilters = { showFilters = true },
                featuredOnly = featured,
                onFeaturedOnlyChanged = { featured = it },
                showBuiltIn = supportsBuiltIn,
                builtInSelected = builtIn,
                onBuiltInChanged = { builtIn = it },
                category = category.takeIf { fixedCategory == null },
                count = if (complete && !loading) entries.size else null,
                onChooseCategory = { chooseCategory = true },
                onClearCategory = { category = "" },
                onRefresh = vm::loadEntries,
                loading = loading,
            )
        }
        tabStates.SaveableStateProvider(viewKey) {
            var page by rememberSaveable { mutableStateOf(0) }
            if (builtIn && supportsBuiltIn && onOpenBuiltInDetail != null) {
                val inlineUpdates = tab == MarketHomeTab.PACKAGE || tab == MarketHomeTab.SCRIPT
                if (!inlineUpdates) Box(Modifier.padding(horizontal = 20.dp)) { controls() }
                BuiltInMarketPanel(query, tab.wireType, onOpenBuiltInDetail,
                    onExitBuiltIn = if (inlineUpdates) ({ builtIn = false }) else null)
            } else {
                MarketBrowseSection(
                    items = entries, isLoading = loading, isLoadingMore = loadingMore, hasMore = hasMore,
                    searchQuery = query, filters = activeFilters, featuredOnly = featured,
                    onRefresh = vm::loadEntries, onLoadMore = vm::loadMoreEntries, config = config,
                    itemKey = { "entry:${it.id}" },
                    initialFirstVisibleItemIndex = initialPosition.first,
                    initialFirstVisibleItemScrollOffset = initialPosition.second,
                    onScrollPositionChanged = vm::updateListScrollPosition,
                    updatedAtSelector = { it.updatedAt ?: it.publishedAt ?: it.createdAt.orEmpty() },
                    header = {
                        MarketSpotlight(cards, page, { page = it }, onOpenEntry)
                        controls()
                    },
                    entryFactory = { entry ->
                        entry.toUnifiedMarketBrowseEntry(installs, localInstalls, onOpenEntry, vm::installEntry)
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MarketNotificationsPane() {
    val inbox = rememberMarketNotificationInbox()
    val state by inbox.state.collectAsStateWithLifecycle()
    val accountId = state.accountId
    val history = state.history
    val scope = rememberCoroutineScope()
    val refresh: () -> Unit = {
        if (accountId != null && !state.isRefreshing) scope.launch { inbox.openHistory(accountId) }
    }

    BindMarketSearchToTopBar(
        enabled = false,
        searchQuery = "",
        onSearchQueryChanged = {},
        searchPlaceholderRes = UnifiedMarketBrowseConfig.searchPlaceholderRes,
    )

    LaunchedEffect(inbox, accountId) {
        if (accountId != null) inbox.openHistory(accountId)
    }
    DisposableEffect(inbox, accountId) {
        onDispose { if (accountId != null) inbox.closeHistory(accountId) }
    }

    PullToRefreshBox(
        isRefreshing = state.isRefreshing && history != null,
        onRefresh = refresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.refreshFailed) {
                item(key = "refresh-error") { MarketNotificationRetry(onRetry = refresh) }
            }
            if (accountId != null && history == null && !state.refreshFailed) {
                item(key = "loading") { MarketAccountLoadingCard() }
            } else if (history?.items.isNullOrEmpty() && !state.refreshFailed) {
                item(key = "empty") {
                    MarketEmptyCard(
                        title = stringResource(R.string.market_notifications_empty_title),
                        description = stringResource(R.string.market_notifications_empty_description),
                    )
                }
            }
            if (history != null) {
                items(history.items, key = { "notification:" + it.id }) { notification ->
                    MarketNotificationCard(notification = notification)
                }
                val nextOffset = history.nextOffset
                if (accountId != null && nextOffset != null) {
                    item(key = "next-page") {
                        if (state.loadMoreFailed) {
                            MarketNotificationRetry(onRetry = {
                                scope.launch { inbox.loadMore(accountId, nextOffset) }
                            })
                        } else if (!state.isRefreshing) {
                            LaunchedEffect(inbox, accountId, nextOffset) {
                                if (!state.isLoadingMore) scope.launch { inbox.loadMore(accountId, nextOffset) }
                            }
                            Box(
                                modifier = Modifier.fillMaxWidth().height(40.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (state.isLoadingMore) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MarketNotificationRetry(onRetry: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(R.string.market_notifications_load_failed),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
    }
}

@Composable
private fun MarketNotificationCard(notification: MarketV2Notification) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = notificationKindIcon(notification.kind),
                contentDescription = null,
                tint = notificationKindColor(notification.kind),
                modifier = Modifier.size(24.dp).padding(top = 2.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = notificationKindLabel(notification.kind),
                        style = MaterialTheme.typography.labelMedium,
                        color = notificationKindColor(notification.kind)
                    )
                    Text(
                        text = relativeTime(notification.createdAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    )
                }
                Text(
                    text = notification.title.ifBlank { notificationKindLabel(notification.kind) },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (notification.body.isNotBlank()) {
                    Text(
                        text = notification.body,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private fun notificationKindIcon(kind: String): ImageVector {
    return when (kind) {
        "comment_new", "comment_reply" -> Icons.AutoMirrored.Filled.Comment
        "review_approved", "entry_curated" -> Icons.Default.CheckCircle
        "review_rejected" -> Icons.Default.Cancel
        "review_changes" -> Icons.Default.Refresh
        else -> Icons.Default.Notifications
    }
}

private fun notificationKindLabel(kind: String): String {
    return when (kind) {
        "comment_new" -> "新评论"
        "comment_reply" -> "回复了你的评论"
        "review_approved" -> "已通过审核"
        "review_rejected" -> "未通过审核"
        "review_changes" -> "需要修改"
        "entry_curated" -> "入选精选"
        else -> kind
    }
}

@Composable
private fun notificationKindColor(kind: String): Color {
    return when (kind) {
        "comment_new", "comment_reply" -> MaterialTheme.colorScheme.primary
        "review_approved" -> MaterialTheme.colorScheme.primary
        "entry_curated" -> MaterialTheme.colorScheme.tertiary
        "review_rejected" -> MaterialTheme.colorScheme.error
        "review_changes" -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

private fun relativeTime(isoDate: String): String {
    if (isoDate.isBlank()) return ""
    return try {
        val instant = java.time.Instant.parse(isoDate)
        val now = java.time.Instant.now()
        val duration = java.time.Duration.between(instant, now)
        val seconds = duration.seconds
        when {
            seconds < 60 -> "刚刚"
            seconds < 3600 -> "${seconds / 60} 分钟前"
            seconds < 86400 -> "${seconds / 3600} 小时前"
            seconds < 2592000 -> "${seconds / 86400} 天前"
            seconds < 31104000 -> "${seconds / 2592000} 个月前"
            else -> "${seconds / 31104000} 年前"
        }
    } catch (e: Exception) {
        isoDate.take(16).replace("T", " ")
    }
}

@Composable
private fun MarketAccountLoadingCard() {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
        ),
        shape = RoundedCornerShape(20.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                strokeWidth = 2.dp
            )
            Text(
                text = stringResource(R.string.app_content_loading),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MarketEmptyCard(
    title: String,
    description: String
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
