package com.ai.assistance.operit.ui.features.extensions.packages.screens

import androidx.compose.foundation.layout.widthIn
import com.ai.assistance.operit.ui.features.extensions.packages.market.marketTypeLabel
import com.ai.assistance.operit.ui.features.extensions.packages.management.*
import com.ai.assistance.operit.ui.features.extensions.packages.components.ExtensionTitleLogo
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.rememberAsyncImagePainter
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.api.MarketV2Entry
import com.ai.assistance.operit.data.api.MarketV2PublisherEntrySummary
import com.ai.assistance.operit.data.preferences.GitHubAuthPreferences
import com.ai.assistance.operit.data.preferences.GitHubUser
import com.ai.assistance.operit.ui.features.extensions.github.GitHubLoginDialog
import com.ai.assistance.operit.ui.features.extensions.packages.components.MarketManageDangerActionButton
import com.ai.assistance.operit.ui.features.extensions.packages.components.MarketManageDeleteDialog
import com.ai.assistance.operit.ui.features.extensions.packages.components.MarketManageItemCard
import com.ai.assistance.operit.ui.features.extensions.packages.components.MarketManageLabelChip
import com.ai.assistance.operit.ui.features.extensions.packages.components.MarketManagePrimaryActionButton
import com.ai.assistance.operit.ui.features.extensions.packages.components.MarketManageVersionActionButton
import com.ai.assistance.operit.ui.features.extensions.packages.components.MarketManageErrorCard
import com.ai.assistance.operit.ui.features.extensions.packages.components.MarketManageLoadingState
import com.ai.assistance.operit.ui.features.extensions.packages.components.MarketManageEmptyState
import com.ai.assistance.operit.ui.features.extensions.packages.components.MarketManageReviewReasonChip
import com.ai.assistance.operit.ui.features.extensions.packages.components.MarketManageReviewFlow
import com.ai.assistance.operit.ui.features.extensions.packages.components.MarketManageScaffold
import com.ai.assistance.operit.ui.features.extensions.packages.components.MarketManageSecondaryActionButton
import com.ai.assistance.operit.ui.features.extensions.packages.market.BindMarketSearchToTopBar
import com.ai.assistance.operit.ui.features.extensions.packages.market.UnifiedMarketBrowseConfig
import com.ai.assistance.operit.ui.features.extensions.packages.market.MarketReviewState
import com.ai.assistance.operit.ui.features.extensions.packages.market.MarketStatsType
import com.ai.assistance.operit.ui.features.extensions.packages.market.PublishArtifactType
import com.ai.assistance.operit.ui.features.extensions.packages.market.labelResId
import com.ai.assistance.operit.ui.features.extensions.packages.market.resolveMarketReviewSnapshot
import com.ai.assistance.operit.ui.features.extensions.packages.market.RefreshMarketNotificationBadge
import com.ai.assistance.operit.ui.features.extensions.packages.market.rememberMarketNotificationInbox
import com.ai.assistance.operit.ui.features.extensions.packages.screens.market.viewmodel.UnifiedMarketManageKind
import com.ai.assistance.operit.ui.features.extensions.packages.screens.market.viewmodel.UnifiedMarketManageViewModel
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private enum class ManageTypeTab(val labelRes: Int, val wire: String) {
    ALL(R.string.market_tab_all, ""),
    PLUGIN(R.string.market_category_type_package, "package"),
    SCRIPT(R.string.market_category_type_script, "script"),
    SKILL(R.string.market_category_type_skill, "skill"),
    MCP(R.string.hub_mcp_short, "mcp");

    fun matches(type: String): Boolean = this == ALL || wire.equals(type, ignoreCase = true)
}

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
    var selectedTab by rememberSaveable { mutableStateOf(ManageTypeTab.ALL) }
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

    val isLoggedIn by viewModel.isLoggedIn.collectAsState()
    val currentUser by githubAuth.userInfoFlow.collectAsState(initial = null)
    val isLoading by viewModel.isLoading.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()
    val entries by viewModel.entries.collectAsState()
    val hasLoaded by viewModel.hasLoaded.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()

    var showDeleteDialog by remember { mutableStateOf<MarketV2PublisherEntrySummary?>(null) }
    var showReviewDialog by remember { mutableStateOf<MarketV2PublisherEntrySummary?>(null) }
    var showGitHubLogin by remember { mutableStateOf(false) }

    var query by rememberSaveable { mutableStateOf("") }
    var showPublish by remember { mutableStateOf(false) }
    var showFilter by remember { mutableStateOf(false) }
    BindMarketSearchToTopBar(
        enabled = true, searchQuery = query, onSearchQueryChanged = { query = it },
        searchPlaceholderRes = UnifiedMarketBrowseConfig.searchPlaceholderRes,
        additionalActions = { MarketBell(inboxState.unreadCount, onNavigateToNotifications) },
    )
    // 账号切换时清除旧账号的发布列表和弹窗。
    LaunchedEffect(isLoggedIn, currentUser?.id) {
        viewModel.reset()
        selectedTab = ManageTypeTab.ALL
        showPublish = false
        showFilter = false
        query = ""
        showDeleteDialog = null
        showReviewDialog = null
        if (isLoggedIn && currentUser != null) {
            viewModel.loadEntries()
        }
    }

    val accountReady = isLoggedIn && currentUser != null
    val showManageLoading = accountReady && !hasLoaded && errorMessage == null
    val showRequestLoading = accountReady && hasLoaded && isLoading
    val filteredEntries = remember(entries, selectedTab, query) {
        entries.filter { selectedTab.matches(it.type) && it.title.contains(query.trim(), ignoreCase = true) }
    }
    val refresh: () -> Unit = {
        if (accountReady && !isRefreshing) {
            viewModel.loadEntries(refresh = true)
            val id = inboxState.accountId
            if (id != null && id == currentUser?.id) coroutineScope.launch { inbox.refreshUnread(id) }
        }
    }
    if (accountReady && showPublish) HubDialog(stringResource(R.string.hub_publish), { showPublish = false }) {
        HubChoice(stringResource(R.string.market_publish_artifact), hubIcon("puzzle"),
            detail = stringResource(R.string.market_creator_publish_artifact_hint)) {
            showPublish = false
            onNavigateToPublishArtifact()
        }
        HubChoice(stringResource(R.string.market_publish_skill), hubIcon("sparkles")) {
            showPublish = false
            onNavigateToPublishRepo(MarketStatsType.SKILL)
        }
        HubChoice(stringResource(R.string.market_publish_mcp), hubIcon("cable")) {
            showPublish = false
            onNavigateToPublishRepo(MarketStatsType.MCP)
        }
    }
    if (accountReady && showFilter) HubDialog(stringResource(R.string.plugin_filter_action), { showFilter = false }) {
        ManageTypeTab.entries.forEach { tab ->
            val count = entries.count { tab.matches(it.type) && it.title.contains(query.trim(), ignoreCase = true) }
            HubChoice("${stringResource(tab.labelRes)} · $count", hubIcon("list-filter"), selectedTab == tab) {
                selectedTab = tab
                showFilter = false
            }
        }
        HubDivider()
        Row(Modifier.fillMaxWidth()) {
            CreatorStatCell(entries.count { it.isOpen() && it.listingState != "pending_listing" },
                stringResource(R.string.published), Modifier.weight(1f))
            CreatorStatCell(entries.count { it.resolveMarketReviewSnapshot().state == MarketReviewState.PENDING },
                stringResource(R.string.market_review_pending), Modifier.weight(1f))
            CreatorStatCell(entries.count { it.resolveMarketReviewSnapshot().state == MarketReviewState.CHANGES_REQUESTED },
                stringResource(R.string.market_creator_needs_changes), Modifier.weight(1f))
        }
    }
    MarketManageScaffold(isRefreshing = accountReady && isRefreshing, onRefresh = refresh, embedded = embedded) {
        item(key = "account") {
            CreatorAccountHeader(isLoggedIn = accountReady, currentUser = currentUser,
                onLogin = { showGitHubLogin = true }, onOpenAccount = onNavigateToGitHubAccount,
                onLogout = { coroutineScope.launch { githubAuth.logout() } })
            HubDivider()
        }
        item(key = "publish") {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.market_creator_my_publications), Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                HubButton(stringResource(R.string.hub_publish), "plus", Modifier.widthIn(max = 165.dp), filled = true) {
                    if (accountReady) showPublish = true else showGitHubLogin = true
                }
            }
        }
        if (accountReady) {
            item(key = "publications-header") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    HubButton(stringResource(selectedTab.labelRes), "list-filter", dropdown = true) { showFilter = true }
                    TextButton(onClick = refresh, enabled = !isLoading && !isRefreshing) {
                        Icon(hubIcon("refresh-cw"), null, Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(stringResource(R.string.refresh))
                    }
                }
                HubDivider()
            }
            errorMessage?.let { message ->
                item(key = "error") { MarketManageErrorCard(message) }
            }
            when {
                showManageLoading -> item(key = "loading") {
                    MarketManageLoadingState(stringResource(R.string.loading_your_artifacts))
                }
                hasLoaded && errorMessage == null && filteredEntries.isEmpty() -> item(key = "empty") {
                    MarketManageEmptyState(
                        title = stringResource(R.string.market_creator_filter_empty),
                    )
                }
                else -> items(filteredEntries, key = { "entry-${it.id}" }) { entry ->
                    ManagedEntryCard(
                        entry = entry,
                        canManageEntry = entry.isOwnerRelation(),
                        viewModel = viewModel,
                        onNavigateToDetail = onNavigateToDetail,
                        onNavigateToEditArtifact = onNavigateToEditArtifact,
                        onNavigateToEditRepo = onNavigateToEditRepo,
                        onNavigateToPublishArtifactVersion = onNavigateToPublishArtifactVersion,
                        onNavigateToPublishRepoVersion = onNavigateToPublishRepoVersion,
                        onRequestRevision = { target ->
                            viewModel.openEntryForRevision(target) { fullEntry ->
                                when (val type = fullEntry.marketStatsType()) {
                                    MarketStatsType.SCRIPT,
                                    MarketStatsType.PACKAGE -> onNavigateToPublishArtifactVersion(fullEntry, target.relation == "owner")
                                    MarketStatsType.SKILL,
                                    MarketStatsType.MCP -> onNavigateToPublishRepoVersion(type, fullEntry, target.relation == "owner")
                                    null -> Unit
                                }
                            }
                        },
                        onShowReview = { showReviewDialog = it },
                        onDelete = { showDeleteDialog = it }
                    )
                }
            }
        }
    }

    showDeleteDialog?.let { entry ->
        MarketManageDeleteDialog(
            text = stringResource(R.string.confirm_remove_artifact_from_market, entry.title),
            onConfirm = {
                viewModel.withdrawEntry(entry)
                showDeleteDialog = null
            },
            onDismiss = { showDeleteDialog = null }
        )
    }

    if (showGitHubLogin) {
        GitHubLoginDialog(
            onDismissRequest = { showGitHubLogin = false }
        )
    }

    if (showRequestLoading) {
        MarketManageRequestLoadingDialog()
    }

    showReviewDialog?.let { entry ->
        MarketManageReviewDialog(
            entry = entry,
            onDismiss = { showReviewDialog = null }
        )
    }

}

@Composable
private fun CreatorAccountHeader(
    isLoggedIn: Boolean,
    currentUser: GitHubUser?,
    onLogin: () -> Unit,
    onOpenAccount: () -> Unit,
    onLogout: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        if (isLoggedIn && currentUser != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (currentUser.avatarUrl.isNotBlank()) {
                    Image(
                        painter = rememberAsyncImagePainter(currentUser.avatarUrl),
                        contentDescription = stringResource(R.string.user_avatar),
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.AccountCircle,
                        contentDescription = null,
                        modifier = Modifier.size(42.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = currentUser.name?.takeIf { it.isNotBlank() } ?: currentUser.login,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "@${currentUser.login}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onOpenAccount) {
                    Icon(
                        imageVector = Icons.Default.AccountCircle,
                        contentDescription = stringResource(R.string.github_account),
                    )
                }
                IconButton(onClick = onLogout) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Logout,
                        contentDescription = stringResource(R.string.logout),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.AccountCircle,
                    contentDescription = null,
                    modifier = Modifier.size(48.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.github_account_not_logged_in),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = stringResource(R.string.github_account_not_logged_in_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(onClick = onLogin) {
                    Text(stringResource(R.string.login_github))
                }
            }
        }
    }
}

@Composable
private fun CreatorStatCell(
    value: Int,
    label: String,
    modifier: Modifier = Modifier,
    emphasis: Boolean = false,
) {
    Column(
        modifier = modifier.padding(vertical = 9.dp, horizontal = 4.dp),
        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = value.toString(),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = if (emphasis) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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
private fun MarketManageReviewDialog(
    entry: MarketV2PublisherEntrySummary,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.market_manage_review_dialog_title)) },
        text = { MarketManageReviewDialogContent(entry = entry) },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.confirm))
            }
        }
    )
}

@Composable
private fun MarketManageReviewDialogContent(entry: MarketV2PublisherEntrySummary) {
    val context = LocalContext.current
    val review = remember(entry) { entry.resolveMarketReviewSnapshot() }
    val stateText = remember(review.state) { context.getString(review.state.labelResId()) }
    val reasonText =
        remember(review.reasons) {
            review.reasons.map { reason -> context.getString(reason.labelResId()) }.joinToString(separator = " / ")
        }
    val reviewDetail = remember(entry.reviewDetail) { entry.reviewDetail?.trim().orEmpty() }
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.market_manage_resubmit_last_state, stateText),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (reasonText.isNotBlank()) {
            Text(
                text = stringResource(R.string.market_manage_resubmit_last_reason, reasonText),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (reviewDetail.isNotBlank()) {
            Text(
                text = stringResource(R.string.market_manage_review_detail, reviewDetail),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ManagedEntryCard(
    entry: MarketV2PublisherEntrySummary,
    canManageEntry: Boolean,
    viewModel: UnifiedMarketManageViewModel,
    onNavigateToDetail: (MarketV2Entry) -> Unit,
    onNavigateToEditArtifact: (MarketV2Entry) -> Unit,
    onNavigateToEditRepo: (MarketStatsType, MarketV2Entry) -> Unit,
    onNavigateToPublishArtifactVersion: (MarketV2Entry, Boolean) -> Unit,
    onNavigateToPublishRepoVersion: (MarketStatsType, MarketV2Entry, Boolean) -> Unit,
    onRequestRevision: (MarketV2PublisherEntrySummary) -> Unit,
    onShowReview: (MarketV2PublisherEntrySummary) -> Unit,
    onDelete: (MarketV2PublisherEntrySummary) -> Unit
) {
    val review = remember(entry) { entry.resolveMarketReviewSnapshot() }
    val reviewDetail = entry.reviewDetail?.trim().orEmpty()
    val canSubmitRevision = review.state == MarketReviewState.CHANGES_REQUESTED
    // A pending listing has no public detail shard, so public-detail actions cannot be opened yet.
    val canOpenPublicEntry = entry.isOpen() && entry.listingState != "pending_listing"
    val canPublishNewVersion = canOpenPublicEntry || (canManageEntry && entry.isWithdrawn())
    MarketManageItemCard(
        title = entry.title,
        description = entry.manageSummaryText(),
        summary = {
            val status = when {
                review.state != MarketReviewState.APPROVED -> review.state.labelResId()
                canOpenPublicEntry -> R.string.published
                else -> R.string.market_review_step_scheduled
            }
            Text(stringResource(marketTypeLabel(entry.type.lowercase())), color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium)
            Text(" · ${stringResource(status)}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium,
                color = if (review.state == MarketReviewState.REJECTED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        },
        onClick = {
            if (canOpenPublicEntry) {
                viewModel.openEntryDetail(entry, onNavigateToDetail)
            } else {
                onShowReview(entry)
            }
        },
        leadingContent = {
            CreatorEntryIcon(title = entry.title)
        },
        headerContent = {
            MarketEntryTypeBadge(entry.type)
            MarketManageRelationBadge(entry.relation)
        },
        supportingContent = {
            MarketManageReviewFlow(
                reviewState = review.state,
                isOpen = entry.isOpen(),
                listingState = entry.listingState
            )
            if (review.reasons.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    review.reasons.take(2).forEach { reason ->
                        MarketManageReviewReasonChip(reason = reason)
                    }
                }
            }
            if (reviewDetail.isNotBlank()) {
                Text(
                    text = reviewDetail,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        actions = { close ->
            if (canManageEntry && canOpenPublicEntry) {
                MarketManageSecondaryActionButton(
                    label = stringResource(R.string.edit),
                    icon = Icons.Default.Edit,
                    onClick = {
                        close()
                        viewModel.openEntryDetail(entry) { fullEntry ->
                            when (val type = fullEntry.marketStatsType()) {
                                MarketStatsType.SCRIPT,
                                MarketStatsType.PACKAGE -> onNavigateToEditArtifact(fullEntry)
                                MarketStatsType.SKILL,
                                MarketStatsType.MCP -> onNavigateToEditRepo(type, fullEntry)
                                null -> Unit
                            }
                        }
                    }
                )
            }
            if (canPublishNewVersion) {
                MarketManageVersionActionButton(
                    label = stringResource(R.string.market_publish_new_version),
                    icon = Icons.Default.NewReleases,
                    onClick = {
                        close()
                        val openNewVersionScreen = { fullEntry: MarketV2Entry ->
                            when (val type = fullEntry.marketStatsType()) {
                                MarketStatsType.SCRIPT,
                                MarketStatsType.PACKAGE -> onNavigateToPublishArtifactVersion(fullEntry, canManageEntry)
                                MarketStatsType.SKILL,
                                MarketStatsType.MCP -> onNavigateToPublishRepoVersion(type, fullEntry, canManageEntry)
                                null -> Unit
                            }
                        }
                        if (canOpenPublicEntry) {
                            viewModel.openEntryDetail(entry, openNewVersionScreen)
                        } else {
                            viewModel.openOwnedEntryDetail(entry, openNewVersionScreen)
                        }
                    }
                )
            }
            if (canManageEntry && entry.isOpen()) {
                MarketManageDangerActionButton(
                    label = stringResource(R.string.remove),
                    icon = Icons.Default.Delete,
                    onClick = { close(); onDelete(entry) }
                )
            }
            if (canSubmitRevision) {
                MarketManagePrimaryActionButton(
                    label = stringResource(R.string.market_manage_submit_revision),
                    icon = Icons.Default.NewReleases,
                    onClick = { close(); onRequestRevision(entry) }
                )
            }
        }
    )
}

@Composable
private fun RowScope.CreatorEntryIcon(title: String) {
    ExtensionTitleLogo(title, null, 44.dp, MaterialTheme.typography.titleLarge)
    Spacer(modifier = Modifier.width(10.dp))
}

@Composable
private fun MarketEntryTypeBadge(type: String) {
    val label =
        when (type.lowercase()) {
            MarketStatsType.SCRIPT.wireValue -> stringResource(R.string.artifact_type_script)
            MarketStatsType.PACKAGE.wireValue -> stringResource(R.string.artifact_type_package)
            MarketStatsType.SKILL.wireValue -> stringResource(R.string.market_category_type_skill)
            MarketStatsType.MCP.wireValue -> stringResource(R.string.market_category_type_mcp)
            else -> type.ifBlank { "-" }
        }

    val isArtifact = PublishArtifactType.fromWireValue(type) != null
    MarketManageLabelChip(
        text = label,
        containerColor =
            if (isArtifact) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.secondaryContainer
            },
        contentColor =
            if (isArtifact) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSecondaryContainer
            }
    )
}

@Composable
private fun MarketManageRelationBadge(relation: String) {
    val isContributor = relation.equals("contributor", ignoreCase = true)
    MarketManageLabelChip(
        text =
            stringResource(
                if (isContributor) {
                    R.string.market_manage_relation_contributor
                } else {
                    R.string.market_manage_relation_owner
                }
            ),
        containerColor =
            if (isContributor) {
                MaterialTheme.colorScheme.tertiaryContainer
            } else {
                MaterialTheme.colorScheme.primaryContainer
            },
        contentColor =
            if (isContributor) {
                MaterialTheme.colorScheme.onTertiaryContainer
            } else {
                MaterialTheme.colorScheme.onPrimaryContainer
            }
    )
}

private fun MarketV2PublisherEntrySummary.isOpen(): Boolean {
    return stateCode.equals("approved", ignoreCase = true) || stateCode.equals("open", ignoreCase = true)
}

private fun MarketV2PublisherEntrySummary.isWithdrawn(): Boolean {
    return stateCode.equals("withdrawn", ignoreCase = true)
}

private fun MarketV2PublisherEntrySummary.isOwnerRelation(): Boolean {
    return relation.equals("owner", ignoreCase = true)
}

private fun MarketV2PublisherEntrySummary.isContributorRelation(): Boolean {
    return relation.equals("contributor", ignoreCase = true)
}

@Composable
private fun MarketV2PublisherEntrySummary.manageSummaryText(): String {
    val typeText =
        when (type.lowercase()) {
            MarketStatsType.SCRIPT.wireValue -> stringResource(R.string.artifact_type_script)
            MarketStatsType.PACKAGE.wireValue -> stringResource(R.string.artifact_type_package)
            MarketStatsType.SKILL.wireValue -> stringResource(R.string.market_category_type_skill)
            MarketStatsType.MCP.wireValue -> stringResource(R.string.market_category_type_mcp)
            else -> type
        }
    val categoryText =
        categoryId
            .takeIf { it.isNotBlank() }
            ?.let { marketCategoryLabel(it) }
    val updatedText = updatedAt.take(10).takeIf { it.isNotBlank() }
    return listOfNotNull(typeText, categoryText, updatedText).joinToString(" · ")
}

private fun MarketV2Entry.marketStatsType(): MarketStatsType? {
    return MarketStatsType.entries.firstOrNull { it.wireValue == type.lowercase() }
}

private fun MarketV2PublisherEntrySummary.marketStatsType(): MarketStatsType? {
    return MarketStatsType.entries.firstOrNull { it.wireValue == type.lowercase() }
}
