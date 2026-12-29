package com.ai.assistance.operit.core.extensions.toolpkg

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgEventSpec

/** 进程内时钟。一次性任务保留已触发记录，避免无关包变更重复启动；同一任务不会并发重入。 */
internal class ToolPkgEventClock<T>(private val scope: CoroutineScope, private val now: () -> Long) {
    private val jobs = mutableMapOf<T, Job>()

    @Synchronized
    fun sync(specs: Map<T, ToolPkgEventSpec>, fire: suspend (T, Long, Long) -> Unit) {
        val timers = specs.filterValues { it.enabled && it.duration != null }
        for (key in jobs.keys - timers.keys) jobs.remove(key)?.cancel()
        for ((key, spec) in timers) {
            if (key in jobs) continue
            val period = requireNotNull(spec.duration)
            jobs[key] = scope.launch {
                do {
                    val due = now() + period
                    delay(period)
                    if (!isActive) return@launch
                    fire(key, due, now())
                } while (spec.source == "interval" && isActive)
            }
        }
    }
}
