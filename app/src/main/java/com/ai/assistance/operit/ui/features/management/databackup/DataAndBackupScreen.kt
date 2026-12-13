package com.ai.assistance.operit.ui.features.management.databackup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.management.databackup.components.DataBackupCard
import com.ai.assistance.operit.ui.features.management.databackup.components.WorkspaceLink
import com.ai.assistance.operit.ui.features.management.databackup.logcat.LogcatScreen
import com.ai.assistance.operit.ui.features.management.settings.components.ChatTransferState
import com.ai.assistance.operit.ui.features.management.settings.components.ChatTransferStatus
import com.ai.assistance.operit.ui.features.management.settings.screens.ChatBackupSettingsScreen
import com.ai.assistance.operit.ui.features.management.settings.screens.ChatHistorySettingsScreen
import com.ai.assistance.operit.ui.main.LocalTopBarActions
import com.ai.assistance.operit.ui.main.LocalTopBarTitleContent
import com.ai.assistance.operit.ui.main.TopBarTitleContent
import com.ai.assistance.operit.ui.main.components.LocalAppBarContentColor
import com.ai.assistance.operit.ui.main.components.LocalIsCurrentScreen
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

internal data class DataBackupOverview(
    val chats: Int = 0,
    val characters: Int = 0,
    val memories: Int = 0,
    val links: Int = 0,
    val profileName: String = "",
)

internal enum class BackupPage { HOME, CHATS, LOGS, DATABASE, FILES, DATABASE_FILES }

/** 保留三个原生入口及其组合，切换页面不打断导出、批量处理或文件选择回调。 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun DataAndBackupScreen(onNavigateToTokenStatistics: () -> Unit, initialTab: Int = 0) {
    val entry = BackupPage.values()[initialTab]
    var page by rememberSaveable(initialTab) { mutableStateOf(entry) }
    val pager = rememberPagerState(initialPage = initialTab, pageCount = { 3 })
    val tab = when (page) {
        BackupPage.CHATS -> 1
        BackupPage.LOGS -> 2
        else -> 0
    }
    LaunchedEffect(tab) { pager.scrollToPage(tab) }
    var refresh by remember { mutableIntStateOf(0) }
    val transfer = remember { ChatTransferState() }
    var exportRequest by remember { mutableIntStateOf(0) }
    var showOverview by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var messages by remember { mutableStateOf<Int?>(null) }
    var recording by remember { mutableStateOf<Boolean?>(null) }
    val parent = when (page) {
        entry -> null
        BackupPage.DATABASE_FILES -> BackupPage.DATABASE
        else -> BackupPage.HOME
    }
    val current = LocalIsCurrentScreen.current
    val setTitle = LocalTopBarTitleContent.current
    val setActions = LocalTopBarActions.current
    val color = LocalAppBarContentColor.current
    val up by rememberUpdatedState<() -> Unit>({ if (parent != null) page = parent })
    BackHandler(enabled = current && parent != null, onBack = up)
    val crumb = stringResource(when (parent) {
        null -> R.string.settings
        BackupPage.DATABASE -> R.string.bw_db_title
        else -> R.string.data_backup_title
    })
    LaunchedEffect(current, page, color, crumb) {
        if (!current) return@LaunchedEffect
        menu = false
        setTitle(TopBarTitleContent {
            Text(crumb, color = color, maxLines = 1, style = MaterialTheme.typography.bodyMedium)
        }.apply { onNavigateUp = if (parent != null) ({ up() }) else null })
        setActions {
            if (page == BackupPage.FILES || page == BackupPage.DATABASE_FILES) {
                IconButton(onClick = { refresh++ }) {
                    Icon(Icons.Default.Refresh, stringResource(R.string.bw_refresh), tint = color)
                }
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Default.MoreHoriz, stringResource(R.string.model_workspace_more_actions), tint = color)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.data_backup_overview)) },
                        onClick = { menu = false; showOverview = true })
                    if (page == BackupPage.HOME || page == BackupPage.DATABASE) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.bw_refresh)) },
                            onClick = { menu = false; refresh++ })
                    }
                }
            }
        }
    }
    // 页面背景可透明，仍要为三个常驻页面及其子页提供随主题变化的默认前景色。
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Box(Modifier.fillMaxSize().background(com.ai.assistance.operit.ui.theme.script.themePageContainerColor(
            MaterialTheme.colorScheme.background)), contentAlignment = Alignment.TopCenter) {
            HorizontalPager(state = pager, beyondViewportPageCount = 2, userScrollEnabled = false,
                modifier = Modifier.widthIn(max = 600.dp).fillMaxSize()) { position ->
                when (position) {
                    0 -> ChatBackupSettingsScreen(
                        page = page, navigate = { page = it }, refresh = refresh,
                        showOverview = showOverview, dismissOverview = { showOverview = false },
                        exportRequest = exportRequest, transfer = transfer, messages = messages, recording = recording,
                        onNavigateToTokens = onNavigateToTokenStatistics,
                    )
                    1 -> ChatHistorySettingsScreen(
                        onMessageTotal = { messages = it },
                        onExportChats = { exportRequest++ },
                        exportEnabled = !transfer.busy,
                        header = { ChatTransferStatus(transfer) },
                    )
                    2 -> LogcatScreen(onRecording = { recording = it })
                }
            }
        }
    }
}

@Composable
internal fun DataOverviewCard(overview: DataBackupOverview, onNavigateToTokens: () -> Unit) {
    DataBackupCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.data_backup_overview),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    stringResource(R.string.data_backup_current_profile, overview.profileName),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val stats =
                    listOf(
                        overview.chats to R.string.data_backup_count_chats,
                        overview.characters to R.string.data_backup_count_characters,
                        overview.memories to R.string.data_backup_count_memories,
                        overview.links to R.string.data_backup_count_links,
                    )
                stats.forEachIndexed { index, (count, label) ->
                    if (index > 0)
                        VerticalDivider(
                            Modifier.height(44.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            count.toString(),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            stringResource(label),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        HorizontalDivider(
            Modifier.padding(horizontal = 16.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
        )
        Box(Modifier.padding(horizontal = 14.dp)) {
            WorkspaceLink(stringResource(R.string.settings_token_usage_stats), Icons.Default.Analytics,
                subtitle = stringResource(R.string.data_backup_token_entry_desc), onClick = onNavigateToTokens)
        }
    }
}
