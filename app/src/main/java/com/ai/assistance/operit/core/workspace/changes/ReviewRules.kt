package com.ai.assistance.operit.core.workspace.changes

import java.security.MessageDigest

/** 摘要只关联两侧内容，重新读取和分词不会改变比较身份。 */
internal fun reviewSnapshotKey(before: String, after: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
    for (text in listOf(before, after)) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        digest.update((bytes.size.toString() + ":").toByteArray(Charsets.US_ASCII))
        digest.update(bytes)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

/** 只按真实用户消息划分轮次，选取最近一次包含文件操作的请求。 */
internal fun latestTurnRecords(records: List<FileChangeRecord>, userMessages: List<Long>): List<FileChangeRecord> {
    val latest = records.maxOfOrNull { it.timestamp } ?: return emptyList()
    val starts = userMessages.distinct().sorted()
    val start = starts.lastOrNull { it <= latest } ?: return emptyList()
    val end = starts.firstOrNull { it > start }
    return records.filter { it.timestamp >= start && (end == null || it.timestamp < end) }
}

internal fun reviewDiffSupported(content: ReviewContent): Boolean =
    WorkspaceDiffPolicy.classify(content) != ReviewDiffLoad.BLOCKED

/** 后台统计不提前计算需要用户主动加载的大型差异。 */
internal fun reviewDiffAutomatic(content: ReviewContent): Boolean =
    WorkspaceDiffPolicy.classify(content) == ReviewDiffLoad.AUTOMATIC
