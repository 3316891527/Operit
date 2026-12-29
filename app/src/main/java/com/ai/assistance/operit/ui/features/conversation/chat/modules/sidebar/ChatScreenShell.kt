package com.ai.assistance.operit.ui.features.conversation.chat.modules.sidebar

import com.ai.assistance.operit.ui.common.composedsl.LocalToolPkgMenuPresenter
import com.ai.assistance.operit.ui.common.composedsl.LocalToolPkgMessageChat
import com.ai.assistance.operit.ui.common.composedsl.ToolPkgDialogRequest
import com.ai.assistance.operit.ui.common.composedsl.ToolPkgPresentationDialog
import com.ai.assistance.operit.ui.common.composedsl.LocalToolPkgHosts
import com.ai.assistance.operit.ui.common.composedsl.ToolPkgHostCatalog
import com.ai.assistance.operit.ui.theme.LocalIsThemePagePreview

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.conversation.chat.viewmodel.ChatViewModel
import com.ai.assistance.operit.ui.main.components.rememberNavigationDrawerAppearance
import com.ai.assistance.operit.ui.theme.script.*
import kotlinx.coroutines.launch

/** 嵌入式聊天自行持有当前侧栏与控件行，不再进入旧顶栏和旧历史面板分支。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatScreenShell(
    embedded: Boolean,
    viewModel: ChatViewModel,
    sidebarState: ChatSidebarState,
    onOpenCharacterSettings: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    val body: @Composable BoxScope.() -> Unit = {
        if (LocalIsThemePagePreview.current) {
            CompositionLocalProvider(LocalToolPkgHosts provides remember { ToolPkgHostCatalog(emptyList()) }) { content() }
        } else {
            val chatId = viewModel.currentChatId.collectAsState().value
            val loadedId = viewModel.loadedChatId.collectAsState().value
            var dialog by remember(viewModel, chatId) { mutableStateOf<ToolPkgDialogRequest?>(null) }
            val present: (ToolPkgDialogRequest) -> Unit = { request ->
                if (dialog == null && request.chatId == chatId && request.item.active()) dialog = request
            }
            CompositionLocalProvider(
                LocalToolPkgMenuPresenter provides present,
                LocalToolPkgMessageChat provides loadedId.takeIf { it == chatId },
            ) { content() }
            dialog?.let { request ->
                ToolPkgPresentationDialog(request, onDismiss = { dialog = null }) { value ->
                    val result = value as? Map<*, *>
                    val target = result?.get("chatId") as? String
                    if (result?.size == 2 && result["type"] == "toolpkg.chat.activate" && !target.isNullOrBlank() &&
                        target != chatId && viewModel.currentChatId.value == chatId && viewModel.chatHistories.value.any { it.id == target }) {
                        viewModel.switchChat(target)
                    }
                }
            }
        }
    }
    if (!embedded) {
        Box(Modifier.fillMaxSize(), content = body)
        return
    }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val appearance = rememberNavigationDrawerAppearance()
    val runChatAction: (() -> Unit) -> Unit = { action -> scope.launch { drawer.close(); action() } }
    CompositionLocalProvider(
        LocalMainChatViewModel provides viewModel,
        LocalMainChatSidebarState provides sidebarState,
        LocalOpenMainChatSidebar provides { scope.launch { drawer.open() } },
        LocalRunMainChatAction provides runChatAction,
    ) {
        ModalNavigationDrawer(
            drawerState = drawer,
            drawerContent = {
                ModalDrawerSheet(
                    modifier = Modifier.widthIn(max = 360.dp).fillMaxHeight(),
                    drawerShape = themeScriptShape("navigation", RoundedCornerShape(0.dp)),
                    drawerContainerColor = themeScriptFill("navigation", appearance.containerColor),
                    drawerContentColor = themeScriptContentColor("navigation", appearance.itemColor),
                ) {
                    ThemeScriptSurface("navigation", drawFill = false) {
                        ChatSidebarContent(
                            brandName = stringResource(R.string.app_name),
                            appearance = appearance,
                            pluginEntries = emptyList(),
                            selectedItem = null,
                            selectedRouteId = "embedded-chat",
                            permissionBadgeText = "",
                            onNavItemClick = {},
                            onNavigationEntryClick = {},
                            onOpenCharacterSettings = onOpenCharacterSettings,
                            onCloseSidebar = { scope.launch { drawer.close() } },
                            onRunChatAction = runChatAction,
                            onCreateChat = runChatAction,
                            onSelectCharacter = viewModel::switchActiveCharacterTarget,
                            bottomContent = {},
                            // 嵌入宿主只展示对话与角色管理，应用级导航仍由外层宿主持有。
                            showNavigationShortcuts = false,
                        )
                    }
                }
            },
        ) {
            Box(Modifier.fillMaxSize()) {
                body()
                MainChatControls(Modifier.align(Alignment.TopStart).padding(horizontal = 6.dp, vertical = 4.dp))
            }
        }
    }
}
