package com.ai.assistance.operit.ui.common.a2ui

import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R

// 只统一宿主控件外观，显式 Panel 的圆角、背景和布局继续由卡片作者决定。
internal val CardControlShape = RoundedCornerShape(12.dp)
internal val CardContainerShape = RoundedCornerShape(16.dp)

/** 选项行保留整行点击和原有读屏角色，底色与描边跟随当前卡片的局部色板。 */
@Composable
internal fun Modifier.cardChoiceSurface(selected: Boolean): Modifier {
    val scheme = MaterialTheme.colorScheme
    return clip(CardControlShape)
        .background(if (selected) scheme.primary.copy(alpha = .10f) else scheme.surfaceContainerHigh)
        .border(
            BorderStroke(1.dp, if (selected) scheme.primary.copy(alpha = .55f) else scheme.outlineVariant.copy(alpha = .55f)),
            CardControlShape,
        )
}

/** 功能控件的边界保留至少 3:1 对比度，不能为淡化外框牺牲可辨识性。 */
@Composable
private fun cardControlOutline(): Color {
    val scheme = MaterialTheme.colorScheme
    val backdrop = LocalA2uiBackdrop.current
    val ground = if (backdrop.isSpecified) backdrop else scheme.surface
    val quiet = scheme.outline.copy(alpha = .55f).compositeOver(ground)
    return ensureReadableOn(quiet, ground, 3.0)
}

/** 输入背景与选项行共用轻底色，焦点和错误继续使用 Material 原生状态颜色。 */
@Composable
internal fun cardFieldColors(): TextFieldColors {
    val scheme = MaterialTheme.colorScheme
    return OutlinedTextFieldDefaults.colors(
        focusedContainerColor = scheme.surfaceContainerHigh,
        unfocusedContainerColor = Color.Transparent,
        disabledContainerColor = scheme.surfaceContainerHigh,
        errorContainerColor = scheme.surfaceContainerHigh,
        unfocusedBorderColor = cardControlOutline(),
        disabledBorderColor = scheme.outlineVariant.copy(alpha = .5f),
    )
}

/** 可编辑时由输入节点读出标题，避免把外置标题重复读两次。 */
@Composable
internal fun CardFieldLabel(title: String, isError: Boolean = false) {
    if (title.isNotBlank()) Text(
        title, Modifier.clearAndSetSemantics { }, style = MaterialTheme.typography.labelLarge,
        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

internal fun Modifier.cardFieldName(title: String): Modifier =
    if (title.isBlank()) this else semantics { contentDescription = title }

internal enum class CardEntry { Select, Calendar, Disclosure }

/** 选择值与展开标题共用读屏和整行触摸区，但只有选择值需要轻底色。 */
@Composable
internal fun CardSelectorButton(
    text: String,
    kind: CardEntry = CardEntry.Select,
    expanded: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(160),
        label = "card-selector-arrow",
    )
    val state = stringResource(if (expanded) R.string.expanded else R.string.collapsed)
    val heading = kind == CardEntry.Disclosure
    val colors = MaterialTheme.colorScheme
    val ink = colors.onSurface.copy(alpha = if (enabled) 1f else .38f)
    Surface(modifier.fillMaxWidth(), shape = CardControlShape,
        color = if (heading) Color.Transparent else colors.surfaceContainerHigh) {
        Row(
            Modifier
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .semantics { stateDescription = state }
                .heightIn(min = 48.dp)
                .padding(horizontal = if (heading) 0.dp else 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (kind == CardEntry.Calendar) Icon(
                Icons.Outlined.CalendarToday, contentDescription = null, tint = ink, modifier = Modifier.size(18.dp),
            )
            Text(text, Modifier.weight(1f), color = ink, textAlign = TextAlign.Start,
                style = if (heading) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium)
            Icon(Icons.Outlined.ExpandMore, contentDescription = null, tint = ink,
                modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = rotation })
        }
    }
}
