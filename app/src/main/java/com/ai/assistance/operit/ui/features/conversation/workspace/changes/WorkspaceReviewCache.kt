package com.ai.assistance.operit.ui.features.conversation.workspace.changes

import com.ai.assistance.operit.core.workspace.changes.ReviewContent
import com.ai.assistance.operit.core.workspace.changes.ReviewDiffLoad
import com.ai.assistance.operit.core.workspace.changes.ReviewFile
import com.ai.assistance.operit.core.workspace.changes.WorkspaceDiff
import com.ai.assistance.operit.core.workspace.changes.WorkspaceDiffPolicy
import com.ai.assistance.operit.core.workspace.changes.reviewSnapshotKey

import com.ai.assistance.operit.core.workspace.changes.FileChangeRecord

/** 来源和快照版本共同确定缓存，文件切换不重新读取或分词。 */
internal data class ReviewCacheKey(val file: ReviewFile, val recordId: String?)

internal data class LoadedFileReview(
    val content: ReviewContent, val diff: PreparedReviewDiff?, val load: ReviewDiffLoad = WorkspaceDiffPolicy.classify(content),
    val snapshotKey: String? = if (content.isText) diff?.document?.snapshotKey
        ?: reviewSnapshotKey(checkNotNull(content.before), checkNotNull(content.after)) else null,
    val highlightComplete: Boolean = false,
) {
    init { require(diff == null || content.isText) }
    val characters: Int get() = (content.before?.length ?: 0) + (content.after?.length ?: 0)
}

/** 页面释放即释放缓存；限制条目数和文本总量，避免长对话无限持有高亮快照。 */
internal class WorkspaceReviewCache(private val maximumEntries: Int = 12, private val maximumCharacters: Int = 4 * 1024 * 1024) {
    private val entries = LinkedHashMap<ReviewCacheKey, LoadedFileReview>(16, 0.75f, true)
    private var characters = 0

    operator fun get(key: ReviewCacheKey): LoadedFileReview? = entries[key]

    fun put(key: ReviewCacheKey, value: LoadedFileReview) {
        characters -= entries.remove(key)?.characters ?: 0
        if (value.characters > maximumCharacters) return
        entries[key] = value
        characters += value.characters
        while (entries.size > maximumEntries || characters > maximumCharacters) {
            val oldest = entries.entries.iterator()
            val removed = oldest.next()
            characters -= removed.value.characters
            oldest.remove()
        }
    }
}

/** 行差异可直接显示，高亮使用同一个行模型，避免等候 Markdown 等语法的初始化。 */
internal fun prepareReviewLines(content: ReviewContent): PreparedReviewDiff {
    val document = WorkspaceDiff.compare(checkNotNull(content.before), checkNotNull(content.after))
    val columns = document.rows.maxOfOrNull { line ->
        line.text.sumOf { ch: Char -> if (ch == '\t') 4L else if (ch.code > 127) 2L else 1L }.toInt()
    } ?: 0
    return PreparedReviewDiff(document, null, null, columns)
}
