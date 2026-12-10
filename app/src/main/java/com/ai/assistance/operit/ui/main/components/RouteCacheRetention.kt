package com.ai.assistance.operit.ui.main.components

/** 保留导航栈、显式保活页和本帧仍在绘制的转场，两次快速换页也使用同一组键。 */
internal fun retainedContentKeys(
    stack: Set<String>,
    current: String,
    outgoing: String?,
    keepAlive: Set<String>,
): Set<String> = buildSet {
    addAll(stack)
    addAll(keepAlive)
    add(current)
    if (outgoing != null) add(outgoing)
}
