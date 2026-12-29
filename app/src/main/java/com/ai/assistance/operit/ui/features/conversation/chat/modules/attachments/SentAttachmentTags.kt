package com.ai.assistance.operit.ui.features.conversation.chat.modules.attachments

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenshotMonitor
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.theme.script.ATTACHMENT_CHIP_ID
import com.ai.assistance.operit.data.theme.script.ATTACHMENT_FILE_ICON_ID
import com.ai.assistance.operit.ui.features.conversation.chat.modules.attachments.preview.ChatAttachment
import com.ai.assistance.operit.ui.theme.script.LocalThemeScriptState
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIcon
import com.ai.assistance.operit.ui.theme.script.ThemeScriptState
import com.ai.assistance.operit.ui.theme.script.text.ThemeText
import com.ai.assistance.operit.ui.theme.script.themeSurface

/** 两种消息布局只决定对齐和配色。自定义附件可能更宽，换行避免挤掉后续文件。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SentAttachmentTags(
    attachments: List<ChatAttachment>,
    textColor: Color,
    backgroundColor: Color,
    alignment: Alignment.Horizontal,
    enabled: Boolean,
    onOpen: (ChatAttachment) -> Unit,
) {
    if (attachments.isEmpty()) return
    val themed = themeSurface(ATTACHMENT_CHIP_ID) != null
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, alignment),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        attachments.forEach { file ->
            // 失效提示由宿主独立显示，只有正常标签参与文件样式渲染。
            MediaFileGuard(file.id, file.filename, file.mimeType) { checkFile ->
                val accessible = file.content.isNotEmpty() || file.id.startsWith("/") ||
                    file.id.startsWith("content://") || file.id.startsWith("file://") || file.id.startsWith("media_pool:")
                val open = Modifier.clickable(enabled = enabled && accessible) { checkFile { onOpen(file) } }
                SentAttachmentTag(file, textColor, backgroundColor, themed, open)
            }
        }
    }
}

@Composable
private fun SentAttachmentTag(
    file: ChatAttachment,
    textColor: Color,
    backgroundColor: Color,
    themed: Boolean,
    modifier: Modifier,
) {
    val screen = file.mimeType == "text/json" && file.filename == "screen_content.json"
    val workspace = file.mimeType == "application/vnd.workspace-context+xml"
    val icon = when {
        screen -> Icons.Default.ScreenshotMonitor
        workspace -> Icons.Default.Code
        file.mimeType.startsWith("audio/") -> Icons.AutoMirrored.Filled.VolumeUp
        file.mimeType.startsWith("video/") -> Icons.Default.PlayArrow
        else -> Icons.Default.Description
    }
    // 屏幕内容和工作区是上下文标记，不是用户添加的文件。
    if (themed && !screen && !workspace) {
        FileAttachmentChip(fileName = file.filename, modifier = modifier, icon = icon)
        return
    }
    val label = when {
        screen -> stringResource(R.string.screen_content)
        workspace -> stringResource(R.string.workspace)
        else -> file.filename
    }
    // 仅绑定文件图标时保留原生标签样式，允许大图标撑开原有的固定高度。
    val state = LocalThemeScriptState.current as? ThemeScriptState.Ready
    val fileIcon = if (screen || workspace) null else state?.appearance?.icons?.get(ATTACHMENT_FILE_ICON_ID)
    val bounds = if (fileIcon == null) Modifier.height(24.dp) else Modifier.heightIn(min = 24.dp)
    Surface(
        modifier = bounds.padding(vertical = 2.dp).then(modifier),
        shape = RoundedCornerShape(12.dp),
        color = backgroundColor.copy(alpha = 0.5f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val tint = textColor.copy(alpha = 0.8f)
            if (fileIcon == null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(12.dp), tint = tint)
            } else {
                ThemeScriptIcon(ATTACHMENT_FILE_ICON_ID, icon, null, Modifier.size(fileIcon.size.dp), tint)
            }
            ThemeText(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = textColor,
                modifier = Modifier.widthIn(max = 120.dp),
            )
        }
    }
}
