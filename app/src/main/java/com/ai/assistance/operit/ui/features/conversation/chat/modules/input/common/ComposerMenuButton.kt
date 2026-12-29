package com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common

import com.ai.assistance.operit.ui.common.rememberLightTap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.theme.script.rotationFor
import com.ai.assistance.operit.ui.theme.script.ComposerMenuMotion
import com.ai.assistance.operit.ui.theme.script.LocalThemeSurfaceStates
import com.ai.assistance.operit.ui.theme.script.baseThemeSurface
import com.ai.assistance.operit.ui.theme.script.themeColor
import com.ai.assistance.operit.ui.theme.script.ThemeScriptActionButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIcon

internal enum class ComposerMenu { Attachment, Settings }

@Composable
internal fun ComposerMenuButton(
    menu: ComposerMenu,
    motion: ComposerMenuMotion,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    classic: Boolean = false,
    otherMenu: ComposerMenuMotion? = null,
) {
    val attachment = menu == ComposerMenu.Attachment
    val actionId = if (attachment) "composer.attachment" else "composer.settings"
    val colors = MaterialTheme.colorScheme
    val tick = rememberLightTap()
    // 工作室只模拟展开外观，不打开真实弹窗，也不改变菜单点击锁和锚点。
    val previewSelected = LocalThemeSurfaceStates.current[actionId] == "selected"
    val expanded = motion.expanded || previewSelected
    val progress = if (previewSelected) 1f else motion.buttonProgress.value
    val indicator = baseThemeSurface(actionId)?.menuIndicator
    val rotation = indicator.rotationFor(actionId)
    val ring = indicator?.ring
    fun canClick() = motion.isSettled && otherMenu?.isSettled != false
    val closedColor = if (classic) colors.surfaceVariant else Color.Transparent
    val openColor = if (classic) lerp(closedColor, colors.primary, 0.18f) else colors.primary.copy(alpha = 0.14f)
    val ringWidth = ring?.width ?: 1f
    val outline = if (progress > 0f && ringWidth > 0f) {
        val (first, last) = remember(ring, colors.primary) {
            val start = ring?.startColor?.let(::themeColor)
            val end = ring?.endColor?.let(::themeColor)
            (start ?: colors.primary.copy(alpha = 0.64f)) to (end ?: start ?: colors.primary.copy(alpha = 0.25f))
        }
        BorderStroke(
            ringWidth.dp,
            Brush.linearGradient(
                listOf(first.copy(alpha = first.alpha * progress), last.copy(alpha = last.alpha * progress)),
            ),
        )
    } else null
    val description = when {
        expanded -> R.string.close
        attachment -> R.string.add_attachment
        else -> R.string.settings_options
    }
    val iconSize = when {
        classic -> 18.dp
        attachment -> 24.dp
        else -> 20.dp
    }

    // 外层间距留在按钮之外，让动画锚点落在实际按钮中心。
    Box(modifier) {
        ThemeScriptActionButton(
            actionId = actionId,
            modifier = Modifier
                .size(if (attachment) 36.dp else 34.dp)
                .onGloballyPositioned { coordinates ->
                    motion.anchorInScreen.value = coordinates.localToScreen(
                        Offset(coordinates.size.width / 2f, coordinates.size.height / 2f),
                    )
                }
                .semantics { selected = expanded },
            onClick = {
                if (canClick()) {
                    val opening = !motion.expanded
                    onClick()
                    if (opening) tick()
                }
            },
            enabled = canClick(),
            selected = expanded,
            keepEnabledAppearance = true,
            color = lerp(closedColor, openColor, progress),
            border = outline,
        ) {
            ThemeScriptIcon(
                id = actionId,
                imageVector = if (attachment) Icons.Default.Add else Icons.Outlined.Tune,
                contentDescription = stringResource(description),
                tint = lerp(colors.onSurfaceVariant, colors.primary, progress),
                modifier = Modifier.size(iconSize).then(
                    if (rotation != 0f) Modifier.graphicsLayer { rotationZ = rotation * progress } else Modifier,
                ),
            )
        }
    }
}
