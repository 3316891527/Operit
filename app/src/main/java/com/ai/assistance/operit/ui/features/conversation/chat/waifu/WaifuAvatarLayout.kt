package com.ai.assistance.operit.ui.features.conversation.chat.waifu

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp

/** 侧排时续行仍与首行对齐；关闭头像时整组都不留空列，标题与正文仍按原顺序显示。 */
@Composable
internal fun WaifuAvatarLayout(
    avatarSize: Dp,
    showAvatar: Boolean,
    avatar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    avatarColumn: Dp = avatarSize,
    reserveAvatarColumn: Boolean = true,
    processOnly: Boolean = false,
    header: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    if (!reserveAvatarColumn) {
        Column(modifier.fillMaxWidth()) {
            if (showAvatar) {
                // 右侧短标题在头像高度内居中，展开长思考时头像留在顶部，不跟着内容下移。
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    avatar()
                    Column(
                        modifier = Modifier.weight(1f).heightIn(min = avatarSize),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        header()
                        if (processOnly) content()
                    }
                }
                if (!processOnly) Spacer(Modifier.height(6.dp))
            } else {
                header()
            }
            if (!showAvatar || !processOnly) content()
        }
        return
    }
    Layout(
        modifier = modifier.fillMaxWidth(),
        content = {
            Row(Modifier.fillMaxWidth()) {
                Spacer(Modifier.width(avatarColumn + 8.dp))
                Box(Modifier.weight(1f)) {
                    Column {
                        header()
                        content()
                    }
                }
            }
            if (showAvatar) Box(contentAlignment = androidx.compose.ui.Alignment.TopCenter) { avatar() }
        },
    ) { measurables, constraints ->
        val body = measurables.first().measure(constraints.copy(minHeight = 0))
        val columnWidth = minOf(constraints.maxWidth, avatarColumn.roundToPx())
        val avatar = measurables.getOrNull(1)?.measure(Constraints(minWidth = columnWidth, maxWidth = columnWidth))
        val avatarTop = 2.dp.roundToPx()
        // 小表情可能只有几像素高，列表必须计入头像底边，避免下一条消息覆盖头像。
        val occupiedHeight = maxOf(body.height, avatar?.let { avatarTop + it.height } ?: 0)
        layout(body.width, constraints.constrainHeight(occupiedHeight)) {
            body.placeRelative(0, 0)
            avatar?.placeRelative(0, avatarTop)
        }
    }
}
