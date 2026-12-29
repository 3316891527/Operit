package com.ai.assistance.operit.ui.features.conversation.chat.modules.attachments

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.theme.script.ATTACHMENT_CHIP_ID
import com.ai.assistance.operit.data.theme.script.ATTACHMENT_FILE_ICON_ID
import com.ai.assistance.operit.ui.theme.script.LocalThemeHandledOpacity
import com.ai.assistance.operit.ui.theme.script.LocalThemeScriptState
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIcon
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptState
import com.ai.assistance.operit.ui.theme.script.text.ThemeText
import com.ai.assistance.operit.ui.theme.script.text.ThemeTextStrokeScope
import com.ai.assistance.operit.ui.theme.script.themeScriptBorder
import com.ai.assistance.operit.ui.theme.script.themeScriptContentColor
import com.ai.assistance.operit.ui.theme.script.themeScriptDecoration
import com.ai.assistance.operit.ui.theme.script.themeScriptFill
import com.ai.assistance.operit.ui.theme.script.themeScriptShape
import com.ai.assistance.operit.ui.theme.script.themeScriptTextStyle
import com.ai.assistance.operit.ui.theme.script.themeSurface

/** 只处理文件标签外观；原始名称和移除操作始终留在原生组件中。 */
@Composable
internal fun FileAttachmentChip(fileName: String, onRemove: () -> Unit) {
    val id = ATTACHMENT_CHIP_ID
    val style = themeSurface(id)
    val colors = MaterialTheme.colorScheme
    val shape = themeScriptShape(id, RoundedCornerShape(13.dp))
    val assets = (LocalThemeScriptState.current as? ThemeScriptState.Ready)?.appearance?.icons
    val iconSize = assets?.get(ATTACHMENT_FILE_ICON_ID)?.size ?: 14f
    // 素材作底时不再透出原生卡片边缘；显式填充与描边仍由主题控制。
    val imageBacked = style?.layers?.any { it.type == "image" || it.type == "nineSlice" } == true
    val nativeFill = if (imageBacked) Color.Transparent else colors.surfaceVariant.copy(alpha = 0.7f)
    val nativeBorder = if (imageBacked) null else BorderStroke(1.dp, colors.outline.copy(alpha = 0.5f))
    CompositionLocalProvider(LocalThemeHandledOpacity provides (LocalThemeHandledOpacity.current + id)) {
        Surface(
            modifier = Modifier.alpha(style?.opacity ?: 1f),
            shape = shape,
            color = themeScriptFill(id, nativeFill),
            border = themeScriptBorder(id, nativeBorder),
        ) {
            Row(
                modifier = Modifier.heightIn(min = 26.dp)
                    .themeScriptDecoration(id, drawFill = false, drawStroke = false, originalShape = shape)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ThemeScriptIcon(
                    id = ATTACHMENT_FILE_ICON_ID,
                    imageVector = Icons.Default.Description,
                    contentDescription = null,
                    modifier = Modifier.size(iconSize.dp),
                    tint = colors.primary,
                )
                Spacer(Modifier.width(4.dp))
                ThemeTextStrokeScope(id) {
                    ThemeText(
                        text = fileName,
                        style = themeScriptTextStyle(id, MaterialTheme.typography.bodySmall),
                        color = themeScriptContentColor(id, colors.onSurface),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = (style?.chip?.labelMaxWidth ?: 80f).dp),
                    )
                }
                Spacer(Modifier.width(2.dp))
                ThemeScriptIconButton(onClick = onRemove, modifier = Modifier.size(14.dp)) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.remove_attachment),
                        modifier = Modifier.size(10.dp),
                        tint = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
