package com.ai.assistance.operit.core.chat.runtime

import com.ai.assistance.operit.util.logging.AppLogger
import com.ai.assistance.operit.util.markdown.SmartString
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** 只允许当前轮被流转发器修订；换轮后释放旧的可变缓冲区。 */
class ConversationRoundManager {
    companion object {
        private const val TAG = "ConversationRoundManager"
        private const val ROUND_SEPARATOR_FORMAT = "--- Round %d ---\n"
    }

    private val currentResponseRound = AtomicInteger(0)
    private val completed = mutableListOf<String>()
    // 每个已结束的轮次后恰好有一个与实时流相同的换行，包括空轮。
    private var prefixLength = 0
    private var current: SmartString? = null

    fun initializeNewConversation() {
        currentResponseRound.set(0)
        clearContent()
    }

    fun updateContent(content: String) {
        currentRoundBuffer().replace(content)
    }

    /** 转发器在当次收集期间独占写入这一轮；工具输出在收集结束后才追加。 */
    internal fun currentRoundBuffer(): SmartString =
        current ?: SmartString().also { current = it }

    fun appendChunk(content: String): SmartString = currentRoundBuffer().append(content)

    fun startNewRound(): String {
        val previous = current
        if (previous != null) {
            completed.add(previous.toString())
            prefixLength += previous.length + 1
        }
        current = SmartString()
        val newRound = currentResponseRound.incrementAndGet()
        AppLogger.d(TAG, "Starting new round: $newRound")
        return if (previous == null) "" else "\n"
    }

    /** 仅在消费快照时拼接，预留确切容量以避免大数组在末轮扩容。 */
    fun getDisplayContent(): String {
        val active = current ?: return ""
        if (completed.isEmpty()) return active.toString()
        return buildString(prefixLength + active.length) {
            completed.forEach { append(it).append('\n') }
            append(active.toString())
        }
    }

    fun getCurrentRoundContent(): String = current?.toString().orEmpty()

    fun getRawContent(): String {
        val active = current ?: return ""
        val round = currentResponseRound.get()
        return buildString {
            completed.forEachIndexed { index, content ->
                append(String.format(ROUND_SEPARATOR_FORMAT, round - completed.size + index))
                append(content).append('\n')
            }
            append(String.format(ROUND_SEPARATOR_FORMAT, round))
            append(active.toString())
        }
    }

    fun getCurrentRound(): Int = currentResponseRound.get()

    fun clearContent() {
        completed.clear()
        prefixLength = 0
        current = null
    }
}

/** 每次调用只消费一个已采样的响应。先退出上一轮的挂起帧，再处理新响应。 */
internal suspend fun runResponseRounds(processRound: suspend () -> Boolean) {
    while (true) {
        currentCoroutineContext().ensureActive()
        if (!processRound()) return
    }
}
