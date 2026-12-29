package com.ai.assistance.operit.ui.features.conversation.chat.modules.sidebar

import androidx.compose.runtime.saveable.rememberSaveableStateHolder

import com.ai.assistance.operit.ui.common.composedsl.LocalToolPkgHosts
import com.ai.assistance.operit.ui.common.composedsl.ToolPkgHostEntry
import com.ai.assistance.operit.ui.common.composedsl.ToolPkgHostPage
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgNavigationHost
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import java.time.ZoneId

import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton as IconButton

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.rememberAsyncImagePainter
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.character.ActivePrompt
import com.ai.assistance.operit.data.preferences.UserPreferencesManager
import com.ai.assistance.operit.ui.common.NavItem
import com.ai.assistance.operit.ui.features.conversation.chat.modules.characters.CharacterSelectorPanel
import com.ai.assistance.operit.ui.features.conversation.chat.foundation.model.CharacterSelectorTarget
import com.ai.assistance.operit.ui.features.conversation.chat.modules.history.folders.FolderChatHistoryPanel
import com.ai.assistance.operit.ui.main.components.NavigationDrawerAppearance
import com.ai.assistance.operit.ui.main.navigation.NavigationEntrySpec
import com.ai.assistance.operit.ui.main.screens.GestureStateHolder
import com.ai.assistance.operit.ui.theme.getTextColorForBackground
import com.ai.assistance.operit.ui.theme.script.themeScriptContentColor
import kotlinx.coroutines.flow.flowOf

/** 角色和历史优先，插件使用可折叠的大按钮区域，底部保持固定。 */
@Composable
fun ChatSidebarContent(
    modifier: Modifier = Modifier,
    brandName: String,
    appearance: NavigationDrawerAppearance,
    pluginEntries: List<NavigationEntrySpec>,
    selectedItem: NavItem?,
    selectedRouteId: String,
    permissionBadgeText: String,
    onNavItemClick: (NavItem) -> Unit,
    onNavigationEntryClick: (NavigationEntrySpec) -> Unit,
    onOpenCharacterSettings: () -> Unit,
    onCloseSidebar: () -> Unit,
    onRunChatAction: (() -> Unit) -> Unit,
    onCreateChat: (() -> Unit) -> Unit,
    onSelectCharacter: (CharacterSelectorTarget) -> Unit,
    showNavigationShortcuts: Boolean = true,
    bottomContent: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val viewModel = LocalMainChatViewModel.current
    val state = LocalMainChatSidebarState.current
    val currentChatId by viewModel.currentChatId.collectAsState()
    val deletionProgress by viewModel.chatListMotion.deletions.collectAsState()
    val batchProgress by viewModel.chatBatchProgress.collectAsState()
    val streamingIds by viewModel.activeStreamingChatIds.collectAsState()
    val searchQuery by viewModel.chatHistorySearchQuery.collectAsState()
    val userPreferences = remember(context) { UserPreferencesManager.getInstance(context) }
    val cardId = state.activeCharacterCard?.id
    val groupId = state.activeCharacterGroup?.id
    val cardAvatar by remember(cardId) {
        if (cardId == null) flowOf(null) else userPreferences.getAiAvatarForCharacterCardFlow(cardId)
    }.collectAsState(initial = null)
    val groupAvatar by remember(groupId) {
        if (groupId == null) flowOf(null) else userPreferences.getAiAvatarForCharacterGroupFlow(groupId)
    }.collectAsState(initial = null)
    val memberCardId = state.activeCharacterGroup?.members?.minByOrNull { it.orderIndex }?.characterCardId
    val memberAvatar by remember(memberCardId) {
        if (memberCardId == null) flowOf(null) else userPreferences.getAiAvatarForCharacterCardFlow(memberCardId)
    }.collectAsState(initial = null)
    val avatar = when (state.activePrompt) {
        is ActivePrompt.CharacterCard -> cardAvatar
        is ActivePrompt.CharacterGroup -> groupAvatar ?: memberAvatar
    }
    val characterName = when (state.activePrompt) {
        is ActivePrompt.CharacterCard -> state.activeCharacterCard?.name.orEmpty()
        is ActivePrompt.CharacterGroup -> state.activeCharacterGroup?.name.orEmpty()
    }
    val textColor = themeScriptContentColor("navigation", getTextColorForBackground(appearance.containerColor))
    var showCharacterSelector by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        onDispose { GestureStateHolder.isChatScreenGestureConsumed = false }
    }
    val tabs = LocalToolPkgHosts.current[ToolPkgNavigationHost.SIDEBAR_TABS]
    var selected by remember { mutableStateOf<ToolPkgHostEntry?>(null) }
    val tab = tabs.firstOrNull { it == selected }
    LaunchedEffect(tab) { if (tab == null) selected = null }
    ChatSidebarBody(
        modifier = modifier,
        brandName = brandName,
        tabs = tabs, selectedTab = tab, onSelectTab = { selected = it },
        tabContent = {
            if (tab != null) {
                // 只向当前标签提供列表摘要，不传历史正文或角色配置。
                val summaries = remember(state.displayedChatHistories) {
                    state.displayedChatHistories.map { chat ->
                        mapOf("id" to chat.id, "title" to chat.title, "displayOrder" to chat.displayOrder,
                            "updatedAt" to chat.updatedAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
                            "workspaceId" to null, "workspaceName" to chat.workspace?.substringAfterLast('/'),
                            "locked" to chat.locked, "pinned" to chat.pinned, "group" to chat.group,
                            "parentChatId" to chat.parentChatId)
                    }
                }
                ToolPkgHostPage(tab, currentChatId, mapOf(
                    "input" to tab.input,
                    "chatSidebarCapabilities" to mapOf("openInWindow" to false),
                    "chatSidebar" to mapOf("chats" to summaries, "currentChatId" to currentChatId,
                        "activeStreamingChatIds" to streamingIds.toList()),
                )) { result ->
                    val id = result["chatId"] as? String
                    if (result.size == 2 && result["type"] == "toolpkg.chat.activate" && !id.isNullOrBlank() &&
                        selected == tab && state.displayedChatHistories.any { it.id == id }) {
                        onRunChatAction { viewModel.showChatPage(); viewModel.switchChat(id) }
                    }
                }
            }
        },
        appearance = appearance,
        pluginEntries = pluginEntries,
        selectedItem = selectedItem,
        selectedRouteId = selectedRouteId,
        permissionBadgeText = permissionBadgeText,
        characterName = characterName,
        avatar = avatar,
        onNavItemClick = onNavItemClick,
        onNavigationEntryClick = onNavigationEntryClick,
        onOpenCharacterSettings = onOpenCharacterSettings,
        onCloseSidebar = onCloseSidebar,
        bottomContent = bottomContent,
        onOpenCharacterSelector = { showCharacterSelector = true },
        showNavigationShortcuts = showNavigationShortcuts,
        historyContent = {
            FolderChatHistoryPanel(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                onNewChat = { cardName, group, folder -> onCreateChat {
                    viewModel.showChatPage()
                    viewModel.createNewChat(cardName, group, folder, inheritGroupFromCurrent = false)
                } },
                onSelectChat = { id -> onRunChatAction { viewModel.showChatPage(); viewModel.switchChat(id) } },
                onDeleteChat = viewModel::deleteChatHistory,
                onUpdateChatTitle = viewModel::updateChatTitle,
                onSummarizeChatTitle = viewModel::summarizeChatTitle,
                onUpdateChatBinding = viewModel::updateChatCharacterBinding,
                chatHistories = state.displayedChatHistories,
                currentId = currentChatId,
                activeStreamingChatIds = streamingIds,
                lazyListState = null,
                onBack = null,
                searchQuery = searchQuery,
                onSearchQueryChange = viewModel::onChatHistorySearchQueryChange,
                historyDisplayMode = state.historyDisplayMode,
                onDisplayModeChange = state.onDisplayModeChange,
                autoSwitchCharacterCard = state.autoSwitchCharacterCard,
                onAutoSwitchCharacterCardChange = state.onAutoSwitchCharacterCardChange,
                autoSwitchChatOnCharacterSelect = state.autoSwitchChatOnCharacterSelect,
                onAutoSwitchChatOnCharacterSelectChange = state.onAutoSwitchChatOnCharacterSelectChange,
                onQuickScrollInteractionChange = { GestureStateHolder.isChatScreenGestureConsumed = it },
                activePrompt = state.activePrompt,
                embeddedInSidebar = true,
                deletionProgress = deletionProgress,
                batchProgress = batchProgress,
                onRunBatch = viewModel::runChatBatch,
                contentColor = textColor,
                selectedContainerColor = appearance.selectedContainerColor,
                selectedContentColor = getTextColorForBackground(appearance.selectedContainerColor),
            )
        },
    )
    if (showCharacterSelector) {
        Dialog(onDismissRequest = { showCharacterSelector = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            CharacterSelectorPanel(
                isVisible = true,
                onDismiss = { showCharacterSelector = false },
                onSelectCharacter = onSelectCharacter,
                onOpenCharacterSettings = { showCharacterSelector = false; onOpenCharacterSettings() },
            )
        }
    }
}

/** 侧栏展示共用标题、快捷入口、角色行和插件布局，历史区域由调用方提供。 */
@Composable
internal fun ChatSidebarBody(
    modifier: Modifier = Modifier,
    brandName: String,
    appearance: NavigationDrawerAppearance,
    pluginEntries: List<NavigationEntrySpec>,
    selectedItem: NavItem?,
    selectedRouteId: String,
    permissionBadgeText: String,
    characterName: String,
    avatar: String?,
    onNavItemClick: (NavItem) -> Unit,
    onNavigationEntryClick: (NavigationEntrySpec) -> Unit,
    onOpenCharacterSettings: () -> Unit,
    onOpenCharacterSelector: () -> Unit,
    onCloseSidebar: () -> Unit,
    bottomContent: @Composable () -> Unit,
    showNavigationShortcuts: Boolean = true,
    tabs: List<ToolPkgHostEntry> = emptyList(),
    selectedTab: ToolPkgHostEntry? = null,
    onSelectTab: (ToolPkgHostEntry?) -> Unit = {},
    tabContent: @Composable () -> Unit = {},
    historyContent: @Composable ColumnScope.() -> Unit,
) {
    val textColor = themeScriptContentColor("navigation", getTextColorForBackground(appearance.containerColor))
    val historyHolder = rememberSaveableStateHolder()
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp).height(44.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (tabs.isEmpty()) {
                Text(brandName, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold, color = appearance.titleColor,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    @Composable fun label(tab: ToolPkgHostEntry?, title: String) {
                        val selected = selectedTab == tab
                        Surface(onClick = { onSelectTab(tab) }, shape = CircleShape,
                            color = if (selected) appearance.selectedContainerColor else Color.Transparent) {
                            Text(title, Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.labelLarge, maxLines = 1,
                                color = if (selected) getTextColorForBackground(appearance.selectedContainerColor) else appearance.titleColor)
                        }
                    }
                    label(null, brandName)
                    tabs.forEach { label(it, it.title) }
                }
            }
            IconButton(onClick = onCloseSidebar, modifier = Modifier.size(32.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.app_content_collapse_sidebar),
                    tint = appearance.itemColor, modifier = Modifier.size(18.dp))
            }
        }
        if (selectedTab != null) {
            Box(Modifier.weight(1f).fillMaxWidth()) { tabContent() }
            Spacer(Modifier.height(4.dp))
            bottomContent()
            return@Column
        }
        if (showNavigationShortcuts) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SidebarNavigationItem(Modifier.weight(1f), Icons.Default.AdminPanelSettings,
                        stringResource(R.string.sidebar_permission_short), appearance,
                        selected = selectedItem == NavItem.ShizukuCommands, detail = permissionBadgeText,
                        onClick = { onNavItemClick(NavItem.ShizukuCommands) })
                    SidebarNavigationItem(Modifier.weight(1f), NavItem.Workflow.icon,
                        stringResource(NavItem.Workflow.titleResId), appearance,
                        selected = selectedItem == NavItem.Workflow, detail = stringResource(R.string.sidebar_workflow_description),
                        onClick = { onNavItemClick(NavItem.Workflow) })
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(44.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button, onClick = onOpenCharacterSelector).padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (avatar.isNullOrBlank()) {
                    Surface(Modifier.size(28.dp), shape = CircleShape, color = appearance.buttonContainerColor) {
                        Icon(Icons.Default.Person, null, tint = textColor, modifier = Modifier.padding(5.dp))
                    }
                } else {
                    Image(rememberAsyncImagePainter(avatar), contentDescription = null,
                        modifier = Modifier.size(28.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                }
                Text(characterName, Modifier.weight(1f).padding(start = 8.dp),
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                    color = textColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Default.KeyboardArrowDown, null, tint = appearance.itemColor, modifier = Modifier.size(16.dp))
            }
            IconButton(onClick = onOpenCharacterSettings, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.Settings, stringResource(R.string.sidebar_character_settings),
                    tint = appearance.itemColor, modifier = Modifier.size(18.dp))
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val pluginListMaxHeight = maxHeight * 0.3f
            Column(Modifier.fillMaxSize()) {
                // 切换的是侧栏内容而不是归档筛选器，返回时恢复原面板的可保存状态。
                historyHolder.SaveableStateProvider("history") { historyContent() }
                SidebarPluginSection(
                    entries = pluginEntries,
                    selectedRouteId = selectedRouteId,
                    appearance = appearance,
                    maxListHeight = pluginListMaxHeight,
                    onEntryClick = onNavigationEntryClick,
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        bottomContent()
    }
}

@Composable
private fun SidebarNavigationItem(
    modifier: Modifier,
    icon: ImageVector,
    label: String,
    appearance: NavigationDrawerAppearance,
    selected: Boolean = false,
    detail: String? = null,
    onClick: () -> Unit,
) {
    val color = if (selected) appearance.selectedContentColor else appearance.itemColor
    SidebarButtonSurface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 56.dp),
        shape = RoundedCornerShape(12.dp),
        appearance = appearance,
        containerColor = if (selected) appearance.selectedContainerColor
            else if (appearance.buttonLiquidGlassEnabled) appearance.buttonContainerColor else Color.Transparent,
        contentColor = color,
        selected = selected,
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, null, tint = LocalContentColor.current, modifier = Modifier.size(18.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = LocalContentColor.current,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (detail != null) Text(detail, style = MaterialTheme.typography.labelSmall,
                    color = LocalContentColor.current.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
