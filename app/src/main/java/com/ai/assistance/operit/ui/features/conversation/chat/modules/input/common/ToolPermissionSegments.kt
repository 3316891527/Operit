package com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.common.rememberLightTap
import com.ai.assistance.operit.core.tools.permissions.PermissionLevel
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

private val permissionOrder = listOf(PermissionLevel.FORBID, PermissionLevel.ASK, PermissionLevel.ALLOW)

@Composable
internal fun PermissionLevel.chatPermissionLabel(): String = stringResource(
    when (this) {
        PermissionLevel.FORBID -> R.string.agent_menu_permission_disabled
        PermissionLevel.ASK -> R.string.permission_level_ask
        PermissionLevel.ALLOW -> R.string.permission_level_allow
    },
)

/** 只共用三档的外观和点击反馈，开关和授权写入仍由各自菜单处理。 */
@Composable
internal fun ToolPermissionSegments(
    selectedLevel: PermissionLevel,
    onSelectPermissionLevel: (PermissionLevel) -> Unit,
) {
    val tick = rememberLightTap()
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(9.dp)
    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.permission_level), modifier = Modifier.widthIn(max = 84.dp),
            fontSize = 12.sp, lineHeight = 15.sp, color = colors.onSurfaceVariant,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(8.dp))
        Row(
            Modifier.weight(1f).height(IntrinsicSize.Min).selectableGroup()
                .clip(shape).background(colors.surfaceContainer).border(1.dp, colors.outlineVariant, shape),
        ) {
            permissionOrder.forEachIndexed { index, level ->
                if (index > 0) Spacer(Modifier.width(1.dp).fillMaxHeight().background(colors.outlineVariant))
                val selected = selectedLevel == level
                Box(
                    Modifier.weight(1f).fillMaxHeight().heightIn(min = 32.dp)
                        .background(if (selected) colors.primary else Color.Transparent)
                        .selectable(selected = selected, role = Role.RadioButton) {
                            if (!selected) tick()
                            onSelectPermissionLevel(level)
                        }.padding(horizontal = 3.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = level.chatPermissionLabel(), color = if (selected) colors.onPrimary else colors.onSurface,
                        fontSize = 12.sp, lineHeight = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}
