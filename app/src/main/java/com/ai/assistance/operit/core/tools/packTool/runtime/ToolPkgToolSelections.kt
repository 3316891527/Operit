package com.ai.assistance.operit.core.tools.packTool.runtime

/** 在包管理器初始化锁内维护。只记已用过的子包名，不保存闭包、引擎或旧版本工具。 */
internal class ToolPkgToolSelections {
    private val paused = mutableSetOf<String>()

    fun reconcile(
        registered: Set<String>,
        children: Set<String>,
        requested: Set<String>,
        runnable: Set<String>,
        updating: Set<String>,
        remove: (String) -> Unit,
        restore: (String) -> Unit,
    ) {
        for (name in registered) {
            if (name !in children || name in runnable) continue
            if (name in requested || name in updating) paused.add(name)
            remove(name)
        }
        for (name in paused.toList()) {
            if (name in updating) continue
            if (name !in requested || name !in children) {
                paused.remove(name)
            } else if (name in runnable) {
                if (name !in registered) restore(name)
                paused.remove(name)
            }
        }
    }
}
