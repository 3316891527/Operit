package com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.adornments

import com.ai.assistance.operit.core.chat.protocol.ThinkingMarkup
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.InputProcessingState
import com.ai.assistance.operit.util.markdown.MarkdownNodeStable
import com.ai.assistance.operit.util.markdown.MarkdownProcessorType

/** 在界面边界把状态降为枚举，不保留运行消息、工具名、进度文本或错误详情。 */
internal enum class AdornmentPhase {
    Idle, Processing, Connecting, Receiving, Tool, Result, Summary, Plan;

    companion object {
        fun from(value: InputProcessingState) = when (value) {
            is InputProcessingState.Processing -> Processing
            is InputProcessingState.Connecting -> Connecting
            is InputProcessingState.Receiving -> Receiving
            is InputProcessingState.ExecutingTool, is InputProcessingState.ToolProgress -> Tool
            is InputProcessingState.ProcessingToolResult -> Result
            is InputProcessingState.Summarizing -> Summary
            is InputProcessingState.ExecutingPlan -> Plan
            is InputProcessingState.Idle, is InputProcessingState.Completed, is InputProcessingState.Error -> Idle
        }
    }
}

internal data class AdornmentInput(
    val phase: AdornmentPhase = AdornmentPhase.Idle,
    val draft: Boolean = false,
    val queued: Boolean = false,
    val request: Long? = null,
)

/** 不从提示语推断状态。接收阶段只识别宿主已经解析的流式末节点。 */
internal fun aiActivity(phase: AdornmentPhase, tail: MarkdownNodeStable?): String = when (phase) {
    AdornmentPhase.Processing -> "processing"
    AdornmentPhase.Connecting -> "connecting"
    AdornmentPhase.Tool -> "executingTool"
    AdornmentPhase.Result -> "processingToolResult"
    AdornmentPhase.Summary -> "summarizing"
    AdornmentPhase.Plan -> "executingPlan"
    AdornmentPhase.Idle -> "idle"
    AdornmentPhase.Receiving -> when {
        tail == null || tail.content.isBlank() -> "processing"
        tail.type != MarkdownProcessorType.XML_BLOCK -> "writing"
        ThinkingMarkup.blockAt(tail.content.trimStart())?.closed == false -> "thinking"
        else -> "processing"
    }
}

/** 请求发出时间只用于同一会话内的关联，不拿相邻两条消息猜测回执。 */
internal data class AdornmentHistory(
    val latestUser: Int,
    val responseRequests: Set<Long>,
    val pendingRequest: Long? = null,
    val ambiguous: Set<Long> = emptySet(),
) {
    companion object {
        fun index(messages: List<ChatMessage>): AdornmentHistory {
            val answered = mutableSetOf<Long>()
            val seen = mutableSetOf<Long>()
            val ambiguous = mutableSetOf<Long>()
            var user = -1
            messages.forEachIndexed { index, item ->
                if (item.isVariantPreview) return@forEachIndexed
                if (item.sender == "user") {
                    user = index
                    if (item.sentAt > 0L && !seen.add(item.sentAt)) ambiguous.add(item.sentAt)
                }
                if (item.sender == "ai" && item.sentAt in seen && item.content.isNotBlank()) answered.add(item.sentAt)
            }
            return AdornmentHistory(user, answered, messages.lastOrNull()?.sentAt, ambiguous)
        }
    }
}

/** 实时展示只属于当前窗口的当前轮；翻看旧窗口时仅按已有记录匹配，不把缺页当成未读。 */
internal data class AdornmentTimeline(
    val history: AdornmentHistory,
    val atTail: Boolean,
    val activeAi: Int,
    val startedRequest: Long?,
    val input: AdornmentInput,
    val ai: String,
) {
    fun status(index: Int, message: ChatMessage): AdornmentStatus {
        if (message.sender == "ai") return AdornmentStatus(ai = if (index == activeAi) ai else "idle")
        val latest = atTail && index == history.latestUser
        val reply = when {
            message.sentAt <= 0L || message.sentAt in history.ambiguous -> null
            message.sentAt == startedRequest || message.sentAt in history.responseRequests -> "read"
            latest && message.sentAt == history.pendingRequest -> "sent"
            else -> null
        }
        val user = when {
            !latest -> "idle"
            reply != "read" && (message.sentAt == input.request || message.sentAt == 0L && history.pendingRequest == 0L) &&
                (input.phase == AdornmentPhase.Processing || input.phase == AdornmentPhase.Connecting) -> "sending"
            input.draft -> "draft"
            input.queued -> "queued"
            else -> "idle"
        }
        return AdornmentStatus(user = user, reply = reply)
    }
}
