package com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.timeline

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.ui.common.markdown.messageSectionsForRendering
import com.ai.assistance.operit.ui.common.markdown.parseMessageSectionsToNodes
import com.ai.assistance.operit.ui.common.markdown.toStableNode
import com.ai.assistance.operit.util.logging.AppLogger
import com.ai.assistance.operit.util.markdown.MarkdownNodeStable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

// 许可覆盖整个挂起解析过程，限制分页时同时持有的可变树和解析缓冲。
private val staticTimelineParsers = Semaphore(2)

@Composable
internal fun rememberStaticTimelineNodes(
    message: ChatMessage,
    previousStreamingNodes: List<MarkdownNodeStable>,
): List<MarkdownNodeStable> {
    val sections = remember(message.content, message.sections) { messageSectionsForRendering(message) }
    var nodes by remember { mutableStateOf(previousStreamingNodes) }
    LaunchedEffect(sections) {
        try {
            nodes = withContext(Dispatchers.Default) {
                staticTimelineParsers.withPermit {
                    parseMessageSectionsToNodes(sections).map { it.toStableNode() }
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AppLogger.e("ChatTimeline", "解析静态历史消息失败", error)
        }
    }
    return nodes
}
