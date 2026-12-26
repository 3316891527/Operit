package com.ai.assistance.operit.data.repository

/** 仓库只描述关系和标签，不加载界面颜色或布局状态。 */
internal data class MemoryGraphData(val nodes: List<MemoryGraphNode>, val edges: List<MemoryGraphEdge>)

internal data class MemoryGraphNode(
    val id: String,
    val label: String,
    val metadata: Map<String, String>,
    val isDocument: Boolean,
    val firstTag: String?,
)

internal data class MemoryGraphEdge(
    val id: Long,
    val sourceId: String,
    val targetId: String,
    val label: String?,
    val weight: Float,
    val metadata: Map<String, String>,
    val isCrossFolderLink: Boolean,
)
