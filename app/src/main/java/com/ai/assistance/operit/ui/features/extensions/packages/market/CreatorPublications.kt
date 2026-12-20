package com.ai.assistance.operit.ui.features.extensions.packages.market

import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.api.MarketV2PublisherEntrySummary

internal enum class CreatorType(val wire: String, val label: Int) {
    ALL("", R.string.market_tab_all),
    SCRIPT("script", R.string.market_category_type_script),
    PLUGIN("package", R.string.market_category_type_package),
    SKILL("skill", R.string.market_category_type_skill),
    MCP("mcp", R.string.hub_mcp_short);

    fun accepts(type: String) = this == ALL || wire.equals(type, ignoreCase = true)
}

internal enum class CreatorStatus(val label: Int, val icon: String) {
    ALL(R.string.creator_all_status, "list-filter"),
    PUBLISHED(R.string.published, "circle-check"),
    PENDING(R.string.market_review_pending, "clock-3"),
    CHANGES(R.string.market_creator_needs_changes, "message-square-text"),
    SCHEDULED(R.string.market_review_step_scheduled, "calendar-days"),
    REJECTED(R.string.market_review_rejected, "circle-x"),
    WITHDRAWN(R.string.removed, "archive"),
}

/** 审核通过不等于已经上架。统计、筛选、卡片徽标以及公开详情共用同一判定。 */
internal class CreatorPublication(val entry: MarketV2PublisherEntrySummary) {
    val review = entry.resolveMarketReviewSnapshot()
    val status = when (review.state) {
        MarketReviewState.APPROVED -> if (entry.listingState.equals("pending_listing", ignoreCase = true)) {
            CreatorStatus.SCHEDULED
        } else {
            CreatorStatus.PUBLISHED
        }
        MarketReviewState.PENDING -> CreatorStatus.PENDING
        MarketReviewState.CHANGES_REQUESTED -> CreatorStatus.CHANGES
        MarketReviewState.REJECTED -> CreatorStatus.REJECTED
        MarketReviewState.WITHDRAWN -> CreatorStatus.WITHDRAWN
    }
    val published = status == CreatorStatus.PUBLISHED
    val owner = entry.relation.equals("owner", ignoreCase = true)
    val canEdit = owner && published
    val canRemove = owner && review.state == MarketReviewState.APPROVED
    // 仅实际撤回的自有记录可经私有详情继续发版，关闭或已移除的记录不开放该操作。
    val canResume = owner && entry.stateCode.equals("withdrawn", ignoreCase = true)
    val canPublishVersion = published || canResume
    val canRevise = status == CreatorStatus.CHANGES
}

/** 统计始终以整个账号为准；类型计数随搜索和状态变化，但不受当前选中类型影响。 */
internal class CreatorCatalog(val items: List<CreatorPublication>) {
    val statusCounts = items.groupingBy { it.status }.eachCount() + (CreatorStatus.ALL to items.size)
    val types = CreatorType.entries.filter { it == CreatorType.ALL || items.any { row -> it.accepts(row.entry.type) } }

    fun matches(status: CreatorStatus, query: String, categoryLabel: (String) -> String): List<CreatorPublication> {
        val term = query.trim()
        return items.filter { row ->
            val entry = row.entry
            (status == CreatorStatus.ALL || status == row.status) &&
                (term.isEmpty() || entry.title.contains(term, ignoreCase = true) ||
                    entry.categoryId.isNotBlank() && categoryLabel(entry.categoryId).contains(term, ignoreCase = true))
        }
    }
}
