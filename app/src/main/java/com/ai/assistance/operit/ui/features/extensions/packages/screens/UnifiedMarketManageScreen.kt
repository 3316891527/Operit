package com.ai.assistance.operit.ui.features.extensions.packages.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.api.MarketV2Entry
import com.ai.assistance.operit.data.api.MarketV2PublisherEntrySummary
import com.ai.assistance.operit.data.preferences.GitHubAuthPreferences
import com.ai.assistance.operit.ui.features.extensions.github.GitHubLoginDialog
import com.ai.assistance.operit.ui.features.extensions.packages.components.*
import com.ai.assistance.operit.ui.features.extensions.packages.management.HubChoice
import com.ai.assistance.operit.ui.features.extensions.packages.management.HubDialog
import com.ai.assistance.operit.ui.features.extensions.packages.management.hubIcon
import com.ai.assistance.operit.ui.features.extensions.packages.market.*
import com.ai.assistance.operit.ui.features.extensions.packages.screens.market.viewmodel.UnifiedMarketManageKind
import com.ai.assistance.operit.ui.features.extensions.packages.screens.market.viewmodel.UnifiedMarketManageViewModel
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.ui.main.components.LocalIsCurrentScreen
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Composable
fun UnifiedMarketManageScreen(
    onNavigateToGitHubAccount: () -> Unit,
    onNavigateToEditArtifact: (MarketV2Entry) -> Unit,
    onNavigateToEditRepo: (MarketStatsType, MarketV2Entry) -> Unit,
    onNavigateToPublishArtifactVersion: (MarketV2Entry, Boolean) -> Unit,
    onNavigateToPublishRepoVersion: (MarketStatsType, MarketV2Entry, Boolean) -> Unit,
    onNavigateToPublishArtifact: () -> Unit,
    onNavigateToPublishRepo: (MarketStatsType) -> Unit,
    onNavigateToDetail: (MarketV2Entry) -> Unit,
    onNavigateToNotifications: () -> Unit = {},
    embedded: Boolean = false,
) {
    val context = LocalContext.current
    val githubAuth = remember { GitHubAuthPreferences.getInstance(context) }
    val coroutineScope = rememberCoroutineScope()
    val viewModel: UnifiedMarketManageViewModel =
        viewModel(
            key = "market-manage-all",
            factory =
                UnifiedMarketManageViewModel.Factory(
                    context.applicationContext,
                    UnifiedMarketManageKind.ALL
                )
        )
    val inbox = rememberMarketNotificationInbox()
    val inboxState by inbox.state.collectAsStateWithLifecycle()
    if (!embedded) RefreshMarketNotificationBadge(inbox, inboxState.accountId)

    val workspace by viewModel.workspace.collectAsStateWithLifecycle()
    val state = workspace ?: return
    val user = state.user
    val accountId = user?.id
    val accountReady = accountId != null
    val hasLoaded = state.entries != null
    val entries = state.entries.orEmpty()
    val isLoading = state.isLoading
    val isRefreshing = state.isRefreshing
    val errorMessage = state.errorMessage
    val active = LocalIsCurrentScreen.current
    val currentScreen = rememberUpdatedState(active)
    fun canNavigate() = currentScreen.value && coroutineScope.isActive

    var showDeleteDialog by remember(accountId) { mutableStateOf<MarketV2PublisherEntrySummary?>(null) }
    var showReviewDialog by remember(accountId) { mutableStateOf<MarketV2PublisherEntrySummary?>(null) }
    var showGitHubLogin by remember(accountId) { mutableStateOf(false) }
    val list = key(accountId) { rememberLazyListState() }
    var selectedTab by key(accountId) { rememberSaveable { mutableStateOf(CreatorType.ALL) } }
    var status by key(accountId) { rememberSaveable { mutableStateOf(CreatorStatus.ALL) } }
    var query by key(accountId) { rememberSaveable { mutableStateOf("") } }
    var showFilter by remember(accountId) { mutableStateOf(false) }
    var showLogout by remember(accountId) { mutableStateOf(false) }
    val searching = query.isNotBlank()
    val catalog = remember(entries) { CreatorCatalog(entries.map(::CreatorPublication)) }
    val config = LocalConfiguration.current
    val matched = remember(catalog, status, query, config) {
        catalog.matches(status, query) { marketCategoryLabel(context, it) }
    }
    val types = remember(catalog, matched) {
        catalog.types.associateWith { type -> matched.count { type.accepts(it.entry.type) } }
    }
    val filtered = remember(matched, selectedTab) { matched.filter { selectedTab.accepts(it.entry.type) } }
    val refresh: () -> Unit = {
        if (accountId != null && !isLoading && !isRefreshing) {
            viewModel.loadEntries(refresh = true)
            if (inboxState.accountId == accountId) coroutineScope.launch { inbox.refreshUnread(accountId) }
        }
    }
    BindMarketSearchToTopBar(
        enabled = accountReady, searchQuery = query,
        onSearchQueryChanged = {
            query = it
            list.requestScrollToItem(0)
        },
        searchPlaceholderRes = R.string.creator_search,
        additionalActions = {
            IconButton(enabled = !isLoading && !isRefreshing, onClick = refresh) {
                Icon(hubIcon("refresh-cw"), stringResource(R.string.refresh), Modifier.size(18.dp))
            }
        },
    )
    // 同一账号从发布或详情返回时刷新数据，不清空搜索、筛选和滚动位置。
    LaunchedEffect(accountId, active) {
        if (active && accountReady) viewModel.loadEntries(refresh = hasLoaded)
    }
    if (accountReady && hasLoaded && selectedTab !in types) {
        LaunchedEffect(selectedTab, types) { selectedTab = CreatorType.ALL }
    }

    fun chooseStatus(next: CreatorStatus) {
        status = next
        showFilter = false
        // 搜索时只展示发布列表；普通浏览时前两项固定为账户和发布入口。
        list.requestScrollToItem(if (searching) 0 else 2)
    }

    if (accountReady && showFilter) {
        HubDialog(stringResource(R.string.market_review_status_label), { showFilter = false }) {
            CreatorStatus.entries.forEach { option ->
                val count = catalog.statusCounts.getOrDefault(option, 0)
                if (option in listOf(CreatorStatus.SCHEDULED, CreatorStatus.REJECTED, CreatorStatus.WITHDRAWN) &&
                    count == 0 && option != status) return@forEach
                HubChoice("${stringResource(option.label)} · $count", hubIcon(option.icon), checked = status == option) {
                    chooseStatus(option)
                }
            }
        }
    }
    if (accountReady && showLogout) {
        AlertDialog(
            onDismissRequest = { showLogout = false },
            title = { Text(stringResource(R.string.creator_logout)) },
            confirmButton = {
                TextButton(onClick = {
                    showLogout = false
                    coroutineScope.launch { githubAuth.logout() }
                }) { Text(stringResource(R.string.logout), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showLogout = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    fun publishVersion(publication: CreatorPublication, fullEntry: MarketV2Entry) {
        if (!canNavigate()) return
        when (val type = fullEntry.marketStatsType()) {
            MarketStatsType.SCRIPT, MarketStatsType.PACKAGE -> onNavigateToPublishArtifactVersion(fullEntry, publication.owner)
            MarketStatsType.SKILL, MarketStatsType.MCP -> onNavigateToPublishRepoVersion(type, fullEntry, publication.owner)
            null -> Unit
        }
    }

    fun requestRevision(publication: CreatorPublication) {
        showReviewDialog = null
        viewModel.openEntryForRevision(publication.entry) { publishVersion(publication, it) }
    }

    MarketManageScaffold(state = list, isRefreshing = accountReady && isRefreshing, onRefresh = refresh, embedded = embedded) {
        if (!searching || !accountReady) {
            item(key = "account") {
                CreatorAccountHeader(
                    user = user, counts = catalog.statusCounts.takeIf { hasLoaded }, selectedStatus = status,
                    unreadCount = inboxState.unreadFor(accountId),
                    onLogin = { showGitHubLogin = true }, onOpenAccount = onNavigateToGitHubAccount,
                    onLogout = { showLogout = true }, onNotifications = onNavigateToNotifications,
                    onFilter = { value ->
                        selectedTab = CreatorType.ALL
                        chooseStatus(if (status == value) CreatorStatus.ALL else value)
                    },
                )
            }
            if (accountReady) item(key = "publish") {
                CreatorPublishSection(
                    onArtifact = onNavigateToPublishArtifact,
                    onSkill = { onNavigateToPublishRepo(MarketStatsType.SKILL) },
                    onMcp = { onNavigateToPublishRepo(MarketStatsType.MCP) },
                )
            }
        }
        if (accountReady) {
            if (hasLoaded) item(key = "publications-header") {
                CreatorPublicationFilters(
                    status = status, type = selectedTab, counts = types,
                    onChooseStatus = { showFilter = true }, onType = { selectedTab = it },
                )
            }
            errorMessage?.let { message ->
                item(key = "error") { MarketManageErrorCard(message) }
            }
            when {
                !hasLoaded && errorMessage == null -> item(key = "loading") {
                    MarketManageLoadingState(stringResource(R.string.loading_your_artifacts))
                }
                hasLoaded && errorMessage == null && filtered.isEmpty() -> item(key = "empty") {
                    CreatorPanel {
                        MarketManageEmptyState(title = stringResource(R.string.market_creator_filter_empty))
                        if (searching || selectedTab != CreatorType.ALL || status != CreatorStatus.ALL) {
                            TextButton(modifier = Modifier.align(Alignment.CenterHorizontally), onClick = {
                                query = ""
                                selectedTab = CreatorType.ALL
                                status = CreatorStatus.ALL
                                list.requestScrollToItem(0)
                            }) { Text(stringResource(R.string.creator_retry_filter)) }
                        }
                    }
                }
                else -> items(filtered, key = { "entry-${it.entry.id}" }) { publication ->
                    val entry = publication.entry
                    MarketManageItemCard(
                        publication = publication,
                        description = entry.manageSummaryText(),
                        icon = when (entry.type.lowercase()) {
                            "script" -> "code-xml"
                            "skill" -> "sparkles"
                            "mcp" -> "waypoints"
                            else -> "puzzle"
                        },
                        onOpen = {
                            if (publication.published) {
                                viewModel.openEntryDetail(entry) { if (canNavigate()) onNavigateToDetail(it) }
                            } else showReviewDialog = entry
                        },
                        onReview = { showReviewDialog = entry },
                        onEdit = {
                            viewModel.openEntryDetail(entry) { detail ->
                                if (!canNavigate()) return@openEntryDetail
                                when (val type = detail.marketStatsType()) {
                                    MarketStatsType.SCRIPT, MarketStatsType.PACKAGE -> onNavigateToEditArtifact(detail)
                                    MarketStatsType.SKILL, MarketStatsType.MCP -> onNavigateToEditRepo(type, detail)
                                    null -> Unit
                                }
                            }
                        },
                        onVersion = {
                            if (publication.published) {
                                viewModel.openEntryDetail(entry) { publishVersion(publication, it) }
                            } else {
                                viewModel.openOwnedEntryDetail(entry) { publishVersion(publication, it) }
                            }
                        },
                        onRevise = { requestRevision(publication) },
                        onRemove = { showDeleteDialog = entry },
                    )
                }
            }
        }
    }

    showDeleteDialog?.takeIf { it in entries }?.let { entry ->
        MarketManageDeleteDialog(
            text = stringResource(R.string.confirm_remove_artifact_from_market, entry.title),
            titleText = stringResource(R.string.remove), confirmText = stringResource(R.string.remove),
            onConfirm = {
                viewModel.withdrawEntry(entry)
                showDeleteDialog = null
            },
            onDismiss = { showDeleteDialog = null },
        )
    }
    if (showGitHubLogin) GitHubLoginDialog(onDismissRequest = { showGitHubLogin = false })
    if (accountReady && hasLoaded && isLoading) MarketManageRequestLoadingDialog()
    showReviewDialog?.takeIf { it in entries }?.let { entry ->
        val publication = remember(entry) { CreatorPublication(entry) }
        MarketManageReviewDialog(publication, onDismiss = { showReviewDialog = null },
            onRevise = { requestRevision(publication) })
    }
}

@Composable
private fun MarketManageRequestLoadingDialog() {
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.market_manage_loading_request_title)) },
        text = {
            Row(
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.dp
                )
                Text(stringResource(R.string.market_manage_loading_request_message))
            }
        },
        confirmButton = {}
    )
}

@Composable
private fun MarketManageReviewDialog(publication: CreatorPublication, onDismiss: () -> Unit, onRevise: () -> Unit) {
    val entry = publication.entry
    val review = publication.review
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.market_manage_review_dialog_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(entry.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(stringResource(if (publication.owner) R.string.market_manage_relation_owner else R.string.market_manage_relation_contributor),
                    style = MaterialTheme.typography.labelMedium)
                MarketManageReviewFlow(publication)
                if (review.reasons.isNotEmpty()) {
                    val reasons = review.reasons.map { stringResource(it.labelResId()) }.joinToString(" / ")
                    Text(stringResource(R.string.market_manage_resubmit_last_reason, reasons))
                }
                entry.reviewDetail?.trim()?.takeIf { it.isNotEmpty() }?.let { detail ->
                    Text(stringResource(R.string.market_manage_review_detail, detail))
                }
            }
        },
        confirmButton = {
            if (publication.canRevise) {
                FilledTonalButton(onClick = onRevise) { Text(stringResource(R.string.creator_revise)) }
            } else {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.confirm)) }
            }
        },
        dismissButton = {
            if (publication.canRevise) TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun MarketV2PublisherEntrySummary.manageSummaryText(): String {
    val contributor = if (relation.equals("contributor", ignoreCase = true)) {
        stringResource(R.string.market_manage_relation_contributor)
    } else null
    val category = categoryId.takeIf { it.isNotBlank() }?.let { marketCategoryLabel(it) }
    val date = updatedAt.take(10).takeIf { it.isNotBlank() }
    return listOfNotNull(stringResource(marketTypeLabel(type.lowercase())), contributor, category, date).joinToString(" · ")
}

private fun MarketV2Entry.marketStatsType(): MarketStatsType? =
    MarketStatsType.entries.firstOrNull { it.wireValue == type.lowercase() }
