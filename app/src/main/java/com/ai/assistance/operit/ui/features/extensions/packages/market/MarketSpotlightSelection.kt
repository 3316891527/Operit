package com.ai.assistance.operit.ui.features.extensions.packages.market

import com.ai.assistance.operit.data.api.MarketV2Entry

/** 在已加载的清单内按用途轮流取一张，同一轮内精选在前，再按更新时间排列。 */
internal fun marketSpotlights(entries: List<MarketV2Entry>): List<MarketV2Entry> {
    val priority = compareByDescending<MarketV2Entry> { it.featured }
        .thenByDescending { it.updatedAt ?: it.publishedAt ?: it.createdAt.orEmpty() }
        .thenBy { it.id }
    val groups = entries.asSequence()
        .filter { it.id.isNotBlank() && it.title.isNotBlank() }
        .sortedWith(priority)
        .distinctBy { it.id }
        .groupBy { it.categoryId }.values

    return buildList {
        for (round in 0 until 12) {
            // 各用途的第二项及后续项不一定与首项同序，逐轮比较本轮候选。
            val candidates = groups.mapNotNull { it.getOrNull(round) }
            if (candidates.isEmpty()) break
            addAll(candidates.sortedWith(priority).take(12 - size))
            if (size == 12) break
        }
    }
}

/** 日期、筛选栏和轮播均不是扩展项，按可见条目的键判定是否接近尾部。 */
internal fun marketNearEnd(tail: Set<Any>, visibleKeys: List<Any>): Boolean =
    visibleKeys.any { it in tail }
