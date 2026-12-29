package com.ai.assistance.operit.core.extensions.toolpkg

import com.ai.assistance.operit.core.tools.commands.PlatformCommandRegistry
import com.ai.assistance.operit.core.tools.commands.PluginCommand
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgContainerRuntime
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgDeferredHook
import com.ai.assistance.operit.core.tools.permissions.ToolPermissionSystem
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** 注册表按启用快照替换。回调执行前后检查实例，不能把旧包事件交给同名的新版本。 */
internal object ToolPkgHostExtensions {
    private const val APPROVAL = "registerToolPermissionHook"
    private const val DISPLAY = "registerMessageStreamTransform"
    private const val COMMAND = "registerCoreCommand"
    private const val MANIFEST = "registerManifestExtension"
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val generation = MutableStateFlow(0L)
    val revision = generation.asStateFlow()
    private val authorization = Mutex()
    private val presenters = mutableMapOf<String, Presenter>()
    private val dispatched = mutableSetOf<List<String>>()
    private class Presenter(val owner: ToolPkgContainerRuntime, val permissions: ToolPermissionSystem, val job: Job)
    private class Binding(val owner: ToolPkgContainerRuntime, val hook: ToolPkgDeferredHook) {
        fun call(family: String, name: String, payload: Map<String, Any?>, budget: ToolPkgHookExecutionBudget = ToolPkgHookExecutionBudget.create()): Any? {
            val manager = toolPkgPackageManager()
            check(manager.getEnabledToolPkgContainerRuntimes().any { it === owner })
            val value = manager.runToolPkgMainHook(owner.packageName, hook.handler.function, family, name,
                hook.id, hook.handler.source, payload, dispatchIntermediateOnMain = false,
                timeoutMillis = checkNotNull(budget.remainingMillis())).getOrThrow()
            check(manager.getEnabledToolPkgContainerRuntimes().any { it === owner })
            return decodeToolPkgHookResult(value)
        }
    }
    @Volatile private var bindings = emptyMap<String, List<Binding>>()
    val hasDisplay get() = !bindings[DISPLAY].isNullOrEmpty()

    @Synchronized fun sync(containers: List<ToolPkgContainerRuntime>) {
        bindings = containers.flatMap { owner -> owner.extensions.deferred.filter {
            it.kind in setOf(APPROVAL, DISPLAY, COMMAND, MANIFEST)
        }.map { Binding(owner, it) } }.groupBy { it.hook.kind }
        generation.value += 1
        presenters.entries.removeAll { (name, presenter) ->
            val stale = containers.none { it === presenter.owner }
            if (stale) { presenter.job.cancel(); presenter.permissions.forgetPresenter(name) }
            stale
        }
        val active = mutableSetOf<List<String>>()
        for (binding in bindings[MANIFEST].orEmpty()) for (source in containers) {
            if (source === binding.owner || source.requires.none {
                    it.id == binding.owner.packageName && it.targetVersionFailure(binding.owner.version) == null
                }) continue
            val key = binding.hook.id
            val fields = JSONObject(source.manifestFields)
            if (!fields.has(key)) continue
            val identity = listOf(binding.owner.packageName, binding.owner.version, binding.hook.handler.function,
                key, source.packageName, source.version, source.sourcePath, source.manifestFields)
            active.add(identity)
            if (!dispatched.add(identity)) continue
            scope.launch {
                try {
                    check(toolPkgPackageManager().getEnabledToolPkgContainerRuntimes().any { it === source })
                    binding.call("toolpkg_manifest_extension", "manifest_extension", mapOf("extensionKey" to key,
                        "sourceToolPkgId" to source.packageName, "sourceVersion" to source.version,
                        "extension" to jsonValueToKotlin(fields.get(key)), "manifestExtensions" to jsonObjectToMap(fields)))
                } catch (e: Exception) {
                    synchronized(this@ToolPkgHostExtensions) { dispatched.remove(identity) }
                    AppLogger.w("ToolPkgManifest", "$key: ${e.javaClass.simpleName}")
                }
            }
        }
        dispatched.retainAll(active)
    }

    fun commands(chat: String?, english: Boolean, allowed: (String) -> Boolean): List<PluginCommand> {
        val reserved = PlatformCommandRegistry.commands.map { it.path.substringBefore(' ') }.toSet() + "help"
        return bindings[COMMAND].orEmpty().groupBy { JSONObject(it.hook.options).optString("name") }
            .mapNotNull { (name, matches) ->
                val binding = matches.singleOrNull() ?: return@mapNotNull null
                if (name in reserved || !name.matches(Regex("[A-Za-z0-9_][A-Za-z0-9_.-]*")) || !allowed(binding.owner.packageName)) return@mapNotNull null
                val options = JSONObject(binding.hook.options)
                val localized = options.opt("description")
                val summary = if (localized is JSONObject) localized.optString(if (english) "en" else "zh") else localized?.toString().orEmpty()
                PluginCommand(name, options.optString("usage"), summary) { args, json ->
                    val input = mutableMapOf<String, Any?>("commandId" to binding.hook.id, "commandName" to name,
                        "args" to args, "json" to json)
                    if (chat != null) input["chatId"] = chat
                    val reply = binding.call("toolpkg_core_command", "core_command", input) as? JSONObject
                        ?: error("Invalid command response")
                    if (json) reply.toString() else listOfNotNull(reply.optString("stdout").takeIf { it.isNotBlank() },
                        reply.optString("stderr").takeIf { it.isNotBlank() }, reply.optJSONObject("picker")?.toString(),
                        reply.opt("json")?.takeIf { !reply.has("stdout") }?.toString()).joinToString("\n")
                }
            }
    }

    /** 纯事件型呈现者不一定调用 list；仅在打开所属完整页面时询问，安装扫描不能弹窗。 */
    suspend fun onPresenterPage(owner: String, permissions: ToolPermissionSystem) {
        if (bindings[APPROVAL].orEmpty().none { it.owner.packageName == owner }) return
        try { approval(owner, "approval.list", JSONObject(), permissions) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { AppLogger.w("ToolPkgApproval", "$owner: ${e.javaClass.simpleName}") }
    }

    /** 只有主动请求并获得本次原生授权的呈现者能接收参数快照，不能批准自身工具调用。 */
    suspend fun approval(owner: String, op: String, args: JSONObject, permissions: ToolPermissionSystem): Any {
        val hooks = bindings[APPROVAL].orEmpty().filter { it.owner.packageName == owner }
        val runtime = hooks.firstOrNull()?.owner ?: throw SecurityException("No active permission presenter")
        authorization.withLock {
            if (synchronized(this) { presenters[owner]?.owner !== runtime }) {
                if (op != "approval.list" || !permissions.confirmPresenter(owner)) throw SecurityException("Presenter not authorized")
                synchronized(this) {
                    check(bindings[APPROVAL].orEmpty().any { it.owner === runtime })
                    val job = scope.launch {
                        permissions.pendingChatRequests.collect { snapshot ->
                            for (binding in hooks) {
                                ensureActive()
                                try { binding.call("toolpkg_tool_permission", "requests_changed", mapOf("requests" to snapshot)) }
                                catch (e: CancellationException) { throw e }
                                catch (e: Exception) { AppLogger.w("ToolPkgApproval", e.javaClass.simpleName) }
                            }
                        }
                    }
                    presenters[owner] = Presenter(runtime, permissions, job)
                }
            }
        }
        check(toolPkgPackageManager().getEnabledToolPkgContainerRuntimes().any { it === runtime })
        return synchronized(this) {
            check(presenters[owner]?.owner === runtime)
            if (op == "approval.list") JSONArray(permissions.pendingChatRequests.value)
            else {
                permissions.respondToChat(owner, args.getString("chatId"), args.getString("requestId"), args.getString("result"))
                JSONObject.NULL
            }
        }
    }

    fun prepareDisplay(chat: String, contexts: List<Map<String, Any>>): List<ToolPkgTextProgram> {
        val budget = ToolPkgHookExecutionBudget.create()
        val result = List(contexts.size) { ToolPkgTextProgram() }
        for (binding in bindings[DISPLAY].orEmpty()) {
            val batch = binding.call("toolpkg_message_stream_transform", "prepare_display",
                mapOf("chatId" to chat, "messages" to contexts), budget)
            if (batch == null || batch == JSONObject.NULL) continue
            require(batch is JSONObject)
            val compiled = ToolPkgTextProgram.compileBatch(batch, contexts.size)
            result.forEachIndexed { index, program -> program.append(compiled[index]) }
        }
        return result
    }
}
