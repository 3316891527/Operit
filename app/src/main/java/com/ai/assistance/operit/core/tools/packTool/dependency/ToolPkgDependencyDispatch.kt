package com.ai.assistance.operit.core.tools.packTool.dependency

import com.ai.assistance.operit.core.tools.packTool.loader.ToolPkgLoadOrderResult
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgExtensionHandler
import com.ai.assistance.operit.core.tools.packTool.parser.resolveDependencyHandler
import com.ai.assistance.operit.core.tools.packTool.runtime.ToolPkgRuntimeOwner
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** 同时固定调用方和目标的这一代身份；挂起后再恢复不能让旧权限请求继续运行。 */
internal suspend fun dispatchToolPkgDependency(
    sourceOwner: ToolPkgRuntimeOwner,
    targetOwner: ToolPkgRuntimeOwner,
    method: String,
    payload: Any,
    native: ToolPkgNativeDependencies,
    current: () -> ToolPkgLoadOrderResult,
    permit: suspend (String) -> Unit,
    script: (ToolPkgExtensionHandler) -> Any,
): Any {
    val owner = sourceOwner.packageName
    // 宿主调用不走插件依赖入口；脚本容器即使使用同名 ID 也不具备宿主资格。
    if (owner.equals("host", ignoreCase = true)) throw SecurityException("Reserved caller identity")
    val target = targetOwner.packageName
    val initial = current()
    val source = initial.active[owner] ?: throw SecurityException("Inactive caller")
    val runtime = initial.active[target]
    val isNative = native[target] != null
    fun active(): Boolean {
        if (!sourceOwner.active || !targetOwner.active) return false
        val now = current()
        return now.active[owner] === source && target !in now.suspensions &&
            (if (isNative) now.active[target] == null else runtime != null && now.active[target] === runtime)
    }
    suspend fun checkActive() {
        currentCoroutineContext().ensureActive()
        if (!active()) throw SecurityException("Inactive dependency or caller")
    }
    if (isNative) {
        return native.invoke(source, target, method, payload, ::active) { permission ->
            permit("toolpkg_dependency")
            checkActive()
            permit(permission)
        }
    }
    if (runtime == null || native.reserves(target)) throw UnsupportedOperationException("Inactive dependency")
    val handler = resolveDependencyHandler(owner, source.requires + source.optionalRequires, target,
        runtime.version, runtime.extensions, method)
    checkActive()
    permit("toolpkg_dependency")
    checkActive()
    val result = script(handler)
    checkActive()
    return result
}
