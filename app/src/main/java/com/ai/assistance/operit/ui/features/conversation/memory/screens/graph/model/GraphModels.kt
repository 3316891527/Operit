package com.ai.assistance.operit.ui.features.conversation.memory.screens.graph.model

import com.ai.assistance.operit.data.repository.MemoryGraphData

import androidx.compose.ui.graphics.Color

data class Graph(
    val nodes: List<Node>,
    val edges: List<Edge>
)

data class Node(
    val id: String,
    val label: String,
    val color: Color = Color.LightGray,
    val metadata: Map<String, String> = emptyMap()
)

data class Edge(
    val id: Long,
    val sourceId: String,
    val targetId: String,
    val label: String? = null,
    val weight: Float = 1.0f,
    val metadata: Map<String, String> = emptyMap(),
    val isCrossFolderLink: Boolean = false // 标记是否为跨文件夹连接
)

/** 颜色是图谱的展示约定，不参与备份计数或仓库查询。 */
internal fun MemoryGraphData.toDisplayGraph(): Graph = Graph(
    nodes = nodes.map { node ->
        val color = when {
            node.isDocument -> Color(0xFF9575CD)
            node.firstTag == "Person" -> Color(0xFF81C784)
            node.firstTag == "Concept" -> Color(0xFF64B5F6)
            else -> Color.LightGray
        }
        Node(node.id, node.label, color, node.metadata)
    },
    edges = edges.map { edge ->
        Edge(edge.id, edge.sourceId, edge.targetId, edge.label, edge.weight, edge.metadata, edge.isCrossFolderLink)
    },
)
