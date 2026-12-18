package com.ai.assistance.operit.core.tools.agent

import org.json.JSONArray
import org.json.JSONObject

/** A display-independent summary; native nodes and complete selectors remain local. */
internal data class PhoneUiSummary(
    val candidates: List<PhoneUiNode>,
    val shown: List<PhoneUiNode>,
    val payload: String,
) {
    companion object {
        private const val CHARACTER_BUDGET = 3000
        private const val LABEL_LIMIT = 60

        // 一行对应一个真实节点。子项文字由父项代理触摸时也必须保留原文，不能拼出树中不存在的选择器。
        private fun candidates(state: PhoneUiSnapshot): List<PhoneUiNode> = state.nodes.mapIndexedNotNull { i, node ->
            if (node.packageName != state.packageName || !state.isVisible(node)) return@mapIndexedNotNull null
            val label = when {
                node.password -> ""
                node.text.isNotBlank() -> node.text
                node.description.isNotBlank() -> node.description
                else -> node.hint
            }
            if (!node.clickable && !node.editable && !node.scrollable && node.resourceId.isBlank() &&
                label.isEmpty() && !node.focused && !node.selected && !node.checked) return@mapIndexedNotNull null
            node.copy(ref = i + 1, modelLabel = label)
        }

        fun build(state: PhoneUiSnapshot, task: String): PhoneUiSummary {
            val candidates = candidates(state)
            // Only the displayed list is deduplicated. Resolution keeps every candidate so two
            // indistinguishable native controls cannot become an apparently unique target.
            val displayCandidates = candidates.distinctBy { it.copy(ref = 0) }
            val goal = task.lowercase()
            val terms = listOf(
                listOf("搜索", "search"), listOf("消息", "message"), listOf("评论", "comment"),
                listOf("输入", "input", "type"), listOf("返回", "back"),
            ).filter { group -> group.any { it in goal } }.flatten()
            fun zone(node: PhoneUiNode): String {
                val frame = state.screenBounds ?: return "content"
                val y = node.bounds?.centerY ?: return "content"
                return when {
                    y < frame.top + (frame.bottom - frame.top) / 5 -> "top"
                    y > frame.top + (frame.bottom - frame.top) * 4 / 5 -> "bottom"
                    else -> "content"
                }
            }
            fun rank(node: PhoneUiNode): Int {
                val label = (node.modelLabel + " " + node.resourceId).lowercase()
                return when {
                    node.focused && node.editable -> 0
                    terms.any { it in label } -> 1
                    node.modelLabel.isNotBlank() && node.modelLabel.lowercase() in goal -> 1
                    node.modelLabel.length == 1 -> 2
                    node.editable -> 2
                    node.clickable && zone(node) != "content" -> 3
                    node.clickable || node.scrollable || node.selected -> 4
                    else -> 5
                }
            }
            // 只传派发需要的字段。短键盘、列表和读数不再被重复类名与包名前缀挤出预算。
            fun item(node: PhoneUiNode): JSONObject = JSONObject().apply {
                put("role", when {
                    node.editable -> "input"
                    node.scrollable -> "list"
                    node.clickable -> "button"
                    else -> "text"
                })
                if (!node.password) {
                    if (node.resourceId.isNotBlank() && node.resourceId.length <= 160) put("id", node.resourceId)
                    if (node.description.isNotBlank()) put("desc", node.description.take(LABEL_LIMIT))
                    if (node.text.isNotBlank()) put("text", node.text.take(LABEL_LIMIT))
                    if (node.modelLabel.isNotBlank() && node.text.isBlank() && node.description.isBlank()) {
                        put("hint", node.hint.take(LABEL_LIMIT))
                    }
                    if (node.modelLabel.length > LABEL_LIMIT || node.description.length > LABEL_LIMIT) put("truncated", true)
                    node.bounds?.let { box ->
                        if (state.screenBounds != null && box.intersect(state.screenBounds) != box) put("partial", true)
                        else put("bounds", box.selector())
                    }
                }
                if (!node.password && node.modelLabel.isBlank() && node.resourceId.isBlank()) {
                    put("class", node.className.substringAfterLast('.').take(LABEL_LIMIT))
                }
                if (node.scrollable) put("scrollable", true)
                if (node.focused) put("focused", true)
                if (node.selected) put("selected", true)
                if (node.checked) put("checked", true)
                if (!node.enabled) put("enabled", false)
                if (node.password) put("password", true)
            }
            // Select by useful role/goal before ordering by position. A long feed cannot consume
            // the entire budget before the search entry, input or navigation is considered.
            val payload = JSONObject().put("package", state.packageName)
                .put("nodes", JSONArray()).put("read_nodes", state.nodes.size).put("candidates", candidates.size)
                .put("shown", 0).put("truncated", true)
                .put("age_ms", (System.nanoTime() / 1_000_000 - state.capturedAtMs).coerceAtLeast(0L))
            // Reserve the exact envelope plus growth from shown=0 to shown=120 and true to false.
            var remaining = CHARACTER_BUDGET - payload.toString().length - 3
            val chosen = mutableListOf<Pair<PhoneUiNode, JSONObject>>()
            for (node in displayCandidates.sortedWith(compareBy<PhoneUiNode>({ rank(it) }, { it.bounds?.top ?: 0 }, { it.bounds?.left ?: 0 }))) {
                val json = item(node)
                val cost = json.toString().length + if (chosen.isEmpty()) 0 else 1
                if (cost > remaining || chosen.size >= 120) continue
                chosen += node to json
                remaining -= cost
            }
            val ordered = chosen.sortedWith(compareBy({ it.first.bounds?.top ?: 0 }, { it.first.bounds?.left ?: 0 }))
            val items = JSONArray()
            ordered.forEach { items.put(it.second) }
            payload.put("nodes", items).put("shown", ordered.size).put("truncated", ordered.size < candidates.size)
            return PhoneUiSummary(candidates, ordered.map { it.first }, payload.toString())
        }
    }
}
