package com.ai.assistance.operit.core.tools.packTool.loader

import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgContainerRuntime

/** 只保存直接来源和直接被阻断的依赖。沿依赖可还原路径，无需为菱形图复制整条路径。 */
internal data class ToolPkgSuspension(
    val suspendedBy: Set<String>,
    val blockedBy: Set<String>,
)

/**
 * 对照二代：先冻结忽略挂起时已通过强依赖、版本和环检测的集合，再同时应用全部声明。
 * 因此相互挂起或挂起来源本身被挂起时结果与遍历顺序无关。可选依赖不进入传播图。
 */
internal fun resolveToolPkgSuspensions(
    qualified: List<ToolPkgContainerRuntime>,
    dependents: Map<String, Set<String>>,
    nativeIds: Set<String>,
    installedTargets: Set<String> = emptySet(),
): Map<String, ToolPkgSuspension> {
    if (qualified.none { it.suspends.isNotEmpty() }) return emptyMap()
    val eligible = qualified.mapTo(hashSetOf()) { it.packageName } + nativeIds + installedTargets
    val direct = linkedMapOf<String, MutableSet<String>>()
    val blocked = linkedMapOf<String, MutableSet<String>>()
    for (source in qualified) {
        for (target in source.suspends) {
            if (target in eligible) direct.getOrPut(target) { sortedSetOf() }.add(source.packageName)
        }
    }
    // 队列沿「依赖 -> 使用方」迭代，避免深链递归溢出。每个节点最多入队一次。
    val seen = direct.keys.toMutableSet()
    val pending = ArrayDeque(direct.keys)
    while (pending.isNotEmpty()) {
        val parent = pending.removeFirst()
        for (child in dependents[parent].orEmpty()) {
            if (child !in eligible) continue
            blocked.getOrPut(child) { sortedSetOf() }.add(parent)
            if (seen.add(child)) pending.addLast(child)
        }
    }
    return seen.associateWith { ToolPkgSuspension(direct[it].orEmpty().toSet(), blocked[it].orEmpty().toSet()) }
}
