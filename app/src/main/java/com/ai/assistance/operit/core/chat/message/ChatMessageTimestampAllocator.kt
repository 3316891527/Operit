package com.ai.assistance.operit.core.chat.message

import java.util.TreeSet

/** 历史时间戳同时是消息标识。读取记录只能占用该值，不能代表本进程已经发号到这一刻。 */
object ChatMessageTimestampAllocator {
    // 恢复历史时，早于本进程首个可分配值的时间戳永远无需占位。
    internal val firstCandidate = System.currentTimeMillis()
    private val sequence = MessageTimestampSequence(firstCandidate - 1L)

    fun next(baseTimestamp: Long = System.currentTimeMillis()): Long = sequence.next(baseTimestamp)

    fun observe(timestamp: Long) = sequence.observe(timestamp)
}

/** 发号与占位共用锁，避免检查冲突与实际发号之间插入新的已知标识。 */
internal class MessageTimestampSequence(private var lastIssued: Long) {
    private val reserved = TreeSet<Long>()

    @Synchronized
    fun observe(timestamp: Long) {
        // 已发号区间不可能再被分配，因此加载旧会话时不需要长期保存全部时间戳。
        if (timestamp > lastIssued) reserved.add(timestamp)
    }

    @Synchronized
    fun next(baseTimestamp: Long): Long {
        check(lastIssued < Long.MAX_VALUE) { "消息时间戳已耗尽" }
        var candidate = maxOf(baseTimestamp, lastIssued + 1L)
        // 只跨过实际冲突的连续标识。远处的占位不能推高附近的时间戳。
        while (candidate in reserved) {
            check(candidate < Long.MAX_VALUE) { "消息时间戳已耗尽" }
            candidate++
        }
        // 分配成功后再清理。即使抵达上限失败，也不能提前释放仍可能冲突的标识。
        reserved.headSet(candidate).clear()
        lastIssued = candidate
        return candidate
    }
}
