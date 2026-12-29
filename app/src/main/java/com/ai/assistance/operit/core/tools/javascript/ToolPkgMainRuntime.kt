package com.ai.assistance.operit.core.tools.javascript

import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgApiContract
import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgApiVersion
import com.ai.assistance.operit.core.tools.packTool.runtime.ToolPkgRuntimeOwner
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob

/**
 * 一个引擎至多持有一个二代主模块。定时器不属于首次触发它的 IPC 或生命周期回调，
 * 不能保留该次请求的对话、参与者或回执，也不能借用之后执行的子包调用。
 */
internal class ToolPkgMainRuntime {
    internal class Binding(
        val owner: ToolPkgRuntimeOwner,
        val version: ToolPkgApiVersion,
        parent: Job,
    ) {
        val id = "toolpkg_main_${UUID.randomUUID()}"
        val job = SupervisorJob(parent)
    }

    @Volatile private var current: Binding? = null

    @Synchronized
    fun bind(owner: ToolPkgRuntimeOwner, version: ToolPkgApiVersion, parent: Job): Binding {
        check(owner.active && parent.isActive && ToolPkgApiContract.identify(version).isV2)
        current?.let {
            check(it.owner === owner && it.version == version && it.job.isActive)
            return it
        }
        return Binding(owner, version, parent).also { current = it }
    }

    fun resolve(id: String): Binding? = current?.takeIf {
        it.id == id && it.owner.active && it.job.isActive
    }

    fun clear() {
        val previous = synchronized(this) { current.also { current = null } }
        previous?.job?.cancel()
    }
}
