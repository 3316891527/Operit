package com.ai.assistance.operit.ui.features.conversation.chat.modules.sidebar
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.conversation.chat.modules.usage.formatUsagePercent
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.ui.theme.script.text.themeTextStroke
import com.ai.assistance.operit.ui.theme.script.themeScriptTextStyle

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
    val settingsProgress: () -> Float = { 0f },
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
        BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min = 63.dp), contentAlignment = Alignment.Center) {
            // 两侧留出相同宽度。窄屏把百分比放进圆环；分屏或超大字号时分行，不挤掉操作。
            val scale = LocalDensity.current.fontScale
            val gap = state.settingsEndPadding.dp
            val compact = maxWidth < 430.dp + gap * 2 || scale > 1.15f
            val capsule = if (compact) 70.dp else 100.dp
            val side = 72.dp + capsule + gap
            val stacked = maxWidth < side * 2 + 54.dp * scale
            val buttons: @Composable () -> Unit = {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    menu()
                    Spacer(Modifier.weight(1f))
                    UsageCapsule(state, ink, compact, Modifier.width(capsule).previewTarget("layout:BUTTON"))
                    Spacer(Modifier.width(gap))
                    actions()
                }
            }
            if (stacked) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    buttons()
                    CharacterAndModel(state, ink, Modifier.fillMaxWidth())
                }
            } else {
                buttons()
                CharacterAndModel(state, ink, Modifier.padding(horizontal = side))
            }
        }
        HorizontalDivider(color = ink.copy(alpha = .09f), thickness = .5.dp)
    }
}

@Composable
private fun CharacterAndModel(state: ClassicHeader, ink: Color, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = state.onModel)
            .heightIn(min = 48.dp).padding(horizontal = 2.dp, vertical = 4.dp),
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
                Modifier.size(18.dp).graphicsLayer { rotationZ = 90f * state.settingsProgress() }, tint = ink,
            )
        }
    }
}
