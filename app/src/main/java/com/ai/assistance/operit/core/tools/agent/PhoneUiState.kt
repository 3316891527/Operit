package com.ai.assistance.operit.core.tools.agent


internal open class PhoneUiException(message: String) : IllegalStateException(message)

internal data class PhoneBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val isUsable: Boolean get() = left >= 0 && top >= 0 && right > left && bottom > top
    val centerX: Int get() = left + (right - left) / 2
    val centerY: Int get() = top + (bottom - top) / 2

    fun selector(): String = "[$left,$top][$right,$bottom]"

    fun intersect(other: PhoneBounds): PhoneBounds? = PhoneBounds(
        maxOf(left, other.left), maxOf(top, other.top), minOf(right, other.right), minOf(bottom, other.bottom),
    ).takeIf { it.isUsable }

    companion object {
        private val pattern = Regex("""\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]""")

        fun parse(value: String): PhoneBounds? = pattern.matchEntire(value)
            ?.groupValues?.drop(1)?.map(String::toInt)?.let { PhoneBounds(it[0], it[1], it[2], it[3]) }
    }
}

internal data class PhoneUiNode(
    val packageName: String,
    val resourceId: String = "",
    val className: String = "",
    val text: String = "",
    val description: String = "",
    val bounds: PhoneBounds? = null,
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val focused: Boolean = false,
    val enabled: Boolean = true,
    val password: Boolean = false,
    val selected: Boolean = false,
    val checked: Boolean = false,
    val ref: Int = 0,
    val parentRef: Int? = null,
    val visibleToUser: Boolean? = null,
    val hint: String = "",
    val scrollable: Boolean = false,
    val modelLabel: String = "",
    val checkable: Boolean = false,
) {
    // Re-resolve coordinates, but reject a changed label, type, focus or selection state.
    fun sameTargetAs(other: PhoneUiNode): Boolean = identity() == other.identity()

    private fun identity() = copy(bounds = null, ref = 0, parentRef = null, visibleToUser = null, modelLabel = "")
}

internal data class PhoneUiSnapshot(
    val revision: Long,
    val packageName: String,
    val nodes: List<PhoneUiNode>,
    val screenBounds: PhoneBounds? = null,
    val capturedAtMs: Long = System.nanoTime() / 1_000_000,
    val activity: String? = null,
    val windowId: String? = null,
) {
    private val byRef by lazy { nodes.mapIndexed { index, node -> (index + 1) to node }.toMap() }

    fun isAncestor(ancestor: PhoneUiNode, node: PhoneUiNode): Boolean {
        var parent = node.parentRef
        var depth = 0
        while (parent != null && depth++ < nodes.size) {
            if (parent == ancestor.ref) return true
            parent = byRef[parent]?.parentRef
        }
        return false
    }

    fun isVisible(node: PhoneUiNode): Boolean {
        if (node.visibleToUser == false) return false
        var parent = node.parentRef
        var depth = 0
        while (parent != null && depth++ < nodes.size) {
            val ancestor = byRef[parent] ?: break
            if (ancestor.visibleToUser == false) return false
            parent = ancestor.parentRef
        }
        val bounds = node.bounds ?: return false
        return if (screenBounds != null) bounds.intersect(screenBounds) != null else bounds.isUsable
    }

    fun summary(task: String = ""): PhoneUiSummary = PhoneUiSummary.build(this, task)
}

internal interface PhoneUiDriver {
    suspend fun read(): PhoneUiSnapshot
    suspend fun tap(node: PhoneUiNode): Boolean
    suspend fun type(node: PhoneUiNode, text: String): Boolean
}
