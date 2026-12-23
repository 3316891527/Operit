package com.ai.assistance.operit.ui.features.management.settings.screens.theme.layout
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.studio.previewClassicHeader

import com.ai.assistance.operit.ui.features.conversation.chat.modules.sidebar.MainChatControlsContent
import com.ai.assistance.operit.ui.features.conversation.workspace.hub.WorkspaceHubPage
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.workbench.ReadOnlySample
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.data.preferences.layout.ChatLayoutSettings
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.workbench.ThemePreviewInput
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.workbench.ThemePreviewMessage

/** 与对话页一致：设置胶囊使用顶栏布局，预览保留原有间距定位键。 */
@Composable
internal fun ThemeLayoutPreviewContent(settings: ChatLayoutSettings) {
    Column(Modifier.fillMaxWidth()) {
        val title = stringResource(R.string.new_chat)
        val classic = previewClassicHeader(title, settings.chatSettingsButtonEndPadding)
        val targets = if (classic == null) emptyList() else listOf("layout:BUTTON" to stringResource(R.string.settings_options))
        ReadOnlySample("navigation_drawer_water_glass", title, actions = targets) {
            MainChatControlsContent(
                classic = classic, title = title, runningTaskCount = 0, isFloatingMode = false, isWorkspacePreparing = false,
                workspacePage = WorkspaceHubPage.CHAT, hasWorkspace = false,
                onOpenSidebar = {}, onLaunchFloatingWindow = {}, onOpenWorkspace = {},
            )
        }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = settings.chatAreaHorizontalPadding.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ThemePreviewMessage(user = true)
            ThemePreviewMessage(user = false, markdown = true)
        }
        ThemePreviewInput()
    }
}
