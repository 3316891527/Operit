package com.ai.assistance.operit.ui.features.conversation.workspace.changes

import com.ai.assistance.operit.core.workspace.changes.ChangeLocation
import com.ai.assistance.operit.core.workspace.changes.FileChangeRecord
import com.ai.assistance.operit.core.workspace.changes.SnapshotKind

internal enum class ChangeReviewSource { OPERATIONS, WORKING_TREE, BRANCH, LAST_TURN }

internal data class ReviewFile(
    val id: String,
    val location: ChangeLocation,
    val displayPath: String,
    val status: String,
    val additions: Int = 0,
    val deletions: Int = 0,
    val binary: Boolean = false,
    val records: List<FileChangeRecord> = emptyList(),
    val aggregateRecords: Boolean = false,
    val historyQuery: WorkspaceHistoryQuery? = null,
    val historyCount: Int = 0,
    val statisticsAvailable: Boolean = true,
    val initialContent: ReviewContent? = null,
    val gitRoot: String? = null,
    val gitPath: String? = null,
    val originalPath: String? = null,
    val baseCommit: String? = null,
    val headCommit: String? = null,
    val untracked: Boolean = false,
    val unborn: Boolean = false,
)

internal data class ReviewContent(
    val before: String?,
    val after: String?,
    val beforeKind: SnapshotKind,
    val afterKind: SnapshotKind,
    val detail: String? = null,
    val snapshotsCleared: Boolean = false,
) {
    val isText: Boolean get() = beforeKind in textKinds && afterKind in textKinds
    private val textKinds get() = setOf(SnapshotKind.TEXT, SnapshotKind.ABSENT)
}
