package com.ai.assistance.operit.ui.features.conversation.workspace.text

/** 不按文件大小设固定门槛。为解码、字符串和编辑器保留余量，不把部分内容当成全文。 */
internal fun workspaceTextBudget(remainingHeap: Long, shell: Boolean = false): Int =
    (remainingHeap / (if (shell) 10 else 6)).coerceIn(0L, Int.MAX_VALUE - 1L).toInt()

internal fun workspaceAvailableHeap(): Long = Runtime.getRuntime().run {
    maxMemory() - (totalMemory() - freeMemory())
}
