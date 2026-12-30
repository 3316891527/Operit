package com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.adornments

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.theme.script.ThemeMessageAdornments
import com.ai.assistance.operit.ui.theme.script.LocalThemeScriptState
import com.ai.assistance.operit.ui.theme.script.ThemeScriptState
import com.ai.assistance.operit.util.markdown.MarkdownNodeStable

internal val LocalAdornmentInput = compositionLocalOf { AdornmentInput() }
internal val LocalAdornmentStatus = compositionLocalOf<AdornmentStatus?> { null }

@Composable
internal fun messageTemplate(): ThemeMessageAdornments? =
    (LocalThemeScriptState.current as? ThemeScriptState.Ready)?.adornments?.takeIf { it.nodes.isNotEmpty() }

/** 复用现有时间线的首包标记和解析节点，不二次消费消息流。 */
@Composable
internal fun rememberAdornmentTimeline(
    chatId: String,
    messages: List<ChatMessage>,
    atTail: Boolean,
    loading: Boolean,
    started: Boolean,
    lastNodes: List<MarkdownNodeStable>?,
): AdornmentTimeline? {
    val template = messageTemplate() ?: return null
    val live = LocalAdornmentInput.current
    val index = remember(chatId, messages, template.needsReply, template.needsUser) {
        if (template.needsReply || template.needsUser) AdornmentHistory.index(messages)
        else AdornmentHistory(-1, emptySet())
    }
    val last = messages.lastOrNull()
    val active = atTail && loading && last?.sender == "ai" && !last.isVariantPreview &&
        (last.contentStream != null || last.sentAt == live.request)
    val request = last?.sentAt?.takeIf { active && started && it > 0L }
    val activity = if (active && template.needsAi) {
        aiActivity(live.phase, lastNodes?.lastOrNull { it.content.isNotBlank() })
    } else "idle"
    val activeIndex = if (active) messages.lastIndex else -1
    return remember(index, atTail, activeIndex, request, live, activity) {
        AdornmentTimeline(index, atTail, activeIndex, request, live, activity)
    }
}
