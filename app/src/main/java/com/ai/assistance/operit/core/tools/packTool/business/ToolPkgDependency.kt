package com.ai.assistance.operit.core.tools.packTool.business

import com.ai.assistance.operit.core.tools.javascript.buildJsIpcResultPayload
import com.ai.assistance.operit.core.tools.packTool.dependency.dispatchToolPkgDependency
import com.ai.assistance.operit.core.tools.packTool.runtime.PackageManager
import com.ai.assistance.operit.core.tools.packTool.runtime.ToolPkgRuntimeOwner
import org.json.JSONObject

/** 只接受绑定到当前引擎的调用身份。脚本路径保留原公开事件及结果信封。 */
internal suspend fun callToolPkgDependency(
    manager: PackageManager,
    caller: ToolPkgRuntimeOwner,
    args: JSONObject,
    permit: suspend (String) -> Unit,
): Any {
    val target = args.getString("packageName")
    val method = args.getString("methodName")
    val payload = args.get("payload")
    if (!caller.active || manager.dependencyOwner(caller.packageName) !== caller) {
        throw SecurityException("Inactive caller")
    }
    val targetOwner = manager.dependencyOwner(target)
    return dispatchToolPkgDependency(
        caller, targetOwner, method, payload, manager.nativeDependencies, manager::toolPkgActivation, permit,
    ) { handler ->
        val event = JSONObject().put("callerPackage", caller.packageName).put("payload", payload)
        val raw = manager.toolPkgFacade.runToolPkgMainHook(
            containerPackageName = target,
            functionName = handler.function,
            event = "__operit_public_api",
            pluginId = method,
            inlineFunctionSource = handler.source,
            eventPayload = mapOf("requestJson" to event.toString()),
            runtimeKind = "main",
            dispatchIntermediateOnMain = false,
            timeoutMillis = 60_000L,
            expectedOwner = targetOwner,
        ).getOrThrow()
        val envelope = JSONObject(buildJsIpcResultPayload(raw))
        check(envelope.getBoolean("success")) { "Dependency execution failed" }
        envelope.getJSONObject("value").get("publicResult")
    }
}
