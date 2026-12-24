package com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.config.model.ModelConfigSummary
import com.ai.assistance.operit.ui.features.management.settings.contextsummary.formatSummaryNumber
import com.ai.assistance.operit.ui.features.management.settings.model.ModelCapabilityIcons
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

// 配置以 k 保存；不足 1k 时按聊天窗口的 1024 换算为实际数量，不再引入更大的单位。
internal fun formatChatModelContext(contextK: Float): String =
    if (contextK < 1f) (contextK * 1024f).toLong().toString() else "${formatSummaryNumber(contextK)}k"

/** 模型行负责点击。先给窗口数字留出空间，图标沿用目录的顺序、路径和无障碍说明。 */
@Composable
internal fun ChatModelHint(config: ModelConfigSummary, model: String) {
    val mask = config.capabilitiesFor(model)
    val contextK = config.contextKFor(model)
    val label = remember(contextK) { formatChatModelContext(contextK) }
    val description = stringResource(R.string.context_window, label)
    Row(
        modifier = Modifier.padding(top = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (mask != 0) {
            ModelCapabilityIcons(mask, Modifier.weight(1f, fill = false), iconSize = 14.dp, spacing = 6.dp)
            Text(
                "·", modifier = Modifier.testTag("chat.context.separator").clearAndSetSemantics {},
                color = MaterialTheme.colorScheme.primary, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1,
            )
        }
        Text(
            label, modifier = Modifier.clearAndSetSemantics { contentDescription = description },
            color = MaterialTheme.colorScheme.primary, fontSize = 11.sp, lineHeight = 15.sp, maxLines = 1,
        )
    }
}
