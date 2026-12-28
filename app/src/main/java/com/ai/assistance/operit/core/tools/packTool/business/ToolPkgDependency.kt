package com.ai.assistance.operit.core.tools.packTool.business

import com.ai.assistance.operit.core.tools.javascript.buildJsIpcResultPayload
import com.ai.assistance.operit.core.tools.packTool.parser.resolveDependencyHandler
import com.ai.assistance.operit.core.tools.packTool.runtime.PackageManager
import org.json.JSONObject

/** 只查询当前启用的容器。公开方法由目标包登记，不执行调用者提交的脚本或函数名。 */
internal fun callToolPkgDependency(manager: PackageManager, owner: String, args: JSONObject): Any {
    val active = manager.getEnabledToolPkgContainerRuntimes()
    val targetName = args.getString("packageName")
    val method = args.getString("methodName")
    val source = active.singleOrNull { it.packageName == owner } ?: throw SecurityException("Inactive caller")
    val target = active.singleOrNull { it.packageName == targetName } ?: throw UnsupportedOperationException("Inactive dependency")
    val handler = resolveDependencyHandler(owner, source.requires + source.optionalRequires, targetName,
        target.version, target.extensions, method)
    val event = JSONObject().put("callerPackage", owner).put("payload", args.get("payload"))
    val raw = manager.runToolPkgMainHook(
        containerPackageName = target.packageName,
        functionName = handler.function,
        event = "__operit_public_api",
        pluginId = method,
        inlineFunctionSource = handler.source,
        eventPayload = mapOf("requestJson" to event.toString()),
        runtimeKind = "main",
        dispatchIntermediateOnMain = false,
        timeoutMillis = 60_000L
    ).getOrThrow()
    val envelope = JSONObject(buildJsIpcResultPayload(raw))
    check(envelope.getBoolean("success")) { "Dependency execution failed" }
    return envelope.getJSONObject("value").get("publicResult")
}
