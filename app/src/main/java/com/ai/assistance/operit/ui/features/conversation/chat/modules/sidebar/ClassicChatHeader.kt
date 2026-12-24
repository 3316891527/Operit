package com.ai.assistance.operit.ui.features.conversation.chat.modules.sidebar
import com.ai.assistance.operit.ui.theme.previewTarget

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.conversation.chat.modules.usage.formatUsagePercent
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.ui.theme.script.text.themeTextStroke
import com.ai.assistance.operit.ui.theme.script.themeScriptTextStyle

private val ModelEntryMinSize = 48.dp

internal data class ClassicHeader(
    val character: String,
    val model: String,
    val tokens: Long,
    val capacity: Long,
    val settingsEndPadding: Float,
    val onModel: () -> Unit,
    val onUsage: () -> Unit,
    val onSettings: () -> Unit,
    val settingsEnabled: Boolean = true,
)

@Composable
internal fun ClassicChatHeader(
    state: ClassicHeader,
    ink: Color,
    modifier: Modifier,
    menu: @Composable () -> Unit,
    actions: @Composable RowScope.() -> Unit,
) {
    Column(modifier) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val gap = state.settingsEndPadding.dp
            val compact = maxWidth < 430.dp + gap * 2 || LocalDensity.current.fontScale > 1.15f
            val capsuleWidth = if (compact) 70.dp else 100.dp
            Layout(
                modifier = Modifier.fillMaxWidth().heightIn(min = 63.dp),
                content = {
                    Box(Modifier.testTag("classic.menu")) { menu() }
                    CharacterAndModel(state, ink, Modifier.testTag("classic.identity"))
                    UsageCapsule(state, ink, compact, Modifier.width(capsuleWidth).previewTarget("layout:BUTTON"))
                    Row(verticalAlignment = Alignment.CenterVertically, content = actions)
                },
            ) { measurables, constraints ->
                val (menuSlot, titleSlot, capsuleSlot, actionsSlot) = measurables
                // 先量两端的实际占位，不能把整组操作的宽度也预留在菜单侧。
                val loose = constraints.copy(minWidth = 0, minHeight = 0)
                val start = menuSlot.measure(loose)
                val end = actionsSlot.measure(loose.offset(horizontal = -start.width))
                val middle = loose.offset(horizontal = -start.width - end.width)
                val capsule = capsuleSlot.measure(middle)
                val available = middle.offset(horizontal = -capsule.width)
                // 极窄分屏下先收紧自定义间距，尽量保留模型入口的点击空间，不改保存值。
                val maxGap = (available.maxWidth - ModelEntryMinSize.roundToPx()).coerceAtLeast(0)
                val gapPx = gap.roundToPx().coerceIn(0, maxGap)
                val title = titleSlot.measure(available.offset(horizontal = -gapPx))
                val trailingWidth = capsule.width + gapPx + end.width
                val width = constraints.constrainWidth(start.width + title.width + trailingWidth)
                val height = constraints.constrainHeight(maxOf(start.height, title.height, capsule.height, end.height))
                // 以整条顶栏为中心，只移动与两端重叠的部分；标题过长时在剩余宽度内省略。
                val capsuleX = width - trailingWidth
                val titleX = ((width - title.width) / 2).coerceIn(start.width, capsuleX - title.width)
                layout(width, height) {
                    start.placeRelative(0, (height - start.height) / 2)
                    title.placeRelative(titleX, (height - title.height) / 2)
                    capsule.placeRelative(capsuleX, (height - capsule.height) / 2)
                    end.placeRelative(width - end.width, (height - end.height) / 2)
                }
            }
        }
        HorizontalDivider(color = ink.copy(alpha = .09f), thickness = .5.dp)
    }
}

@Composable
private fun CharacterAndModel(state: ClassicHeader, ink: Color, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = state.onModel)
            .sizeIn(minWidth = ModelEntryMinSize, minHeight = ModelEntryMinSize).padding(horizontal = 2.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            state.character, themeTarget = "chat.title", color = ink, maxLines = 1,
            overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold,
            style = themeScriptTextStyle("appBar", MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp)),
            textStroke = themeTextStroke("appBar"),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                state.model, themeTarget = "chat.modelName", modifier = Modifier.weight(1f, fill = false),
                color = ink.copy(alpha = .7f), fontSize = 12.sp, lineHeight = 17.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.model_selection), Modifier.size(14.dp), tint = ink)
        }
    }
}

@Composable
private fun UsageCapsule(state: ClassicHeader, ink: Color, compact: Boolean, modifier: Modifier) {
    val ratio = if (state.capacity > 0L) state.tokens.toFloat() / state.capacity else 0f
    val percent = formatUsagePercent(state.tokens, state.capacity, 0)
    val description = stringResource(R.string.context_usage_entry_title) + " · " + percent
    val accent = if (ratio >= .9f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Row(
        modifier.height(38.dp).clip(CircleShape).background(ink.copy(alpha = .045f))
            .border(1.dp, ink.copy(alpha = .1f), CircleShape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.testTag("classic.usage").weight(1f).fillMaxHeight().semantics { contentDescription = description }
                .clickable(role = Role.Button, onClick = state.onUsage), contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(
                progress = { ratio.coerceIn(0f, 1f) }, color = accent, trackColor = ink.copy(alpha = .13f),
                modifier = if (compact) Modifier.size(31.dp) else Modifier.align(Alignment.CenterStart).padding(start = 7.dp).size(16.dp),
                strokeWidth = 2.dp,
            )
            Text(
                percent, themeTarget = "chat.tokenCount", color = ink, maxLines = 1, softWrap = false,
                fontSize = if (compact) (9f / LocalDensity.current.fontScale.coerceAtLeast(1f)).sp else 11.sp, lineHeight = 13.sp,
                modifier = if (compact) Modifier else Modifier.padding(start = 22.dp),
            )
        }
        VerticalDivider(Modifier.height(16.dp), color = ink.copy(alpha = .14f))
        Box(Modifier.testTag("classic.settings").width(if (compact) 32.dp else 36.dp).fillMaxHeight()
            .clickable(enabled = state.settingsEnabled, role = Role.Button, onClick = state.onSettings), contentAlignment = Alignment.Center) {
            Icon(
                Icons.Outlined.Tune, stringResource(R.string.settings_options),
                Modifier.size(18.dp), tint = ink,
            )
        }
    }
}
