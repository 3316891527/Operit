package com.ai.assistance.operit.core.tools.packTool.business

import com.ai.assistance.operit.core.tools.packTool.runtime.ToolPkgRuntimeOwner
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.ai.assistance.operit.core.tools.builtin.chat.StandardChatManagerTool
import com.ai.assistance.operit.core.tools.protocol.AITool
import com.ai.assistance.operit.core.tools.runtime.AIToolHandler
import com.ai.assistance.operit.core.tools.skill.SkillManager
import com.ai.assistance.operit.data.repository.ChatHistoryManager
import com.ai.assistance.operit.util.files.OperitPaths
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** 仅提供二代宿主需要的内部服务，不注册新的全局工具或接受脚本指定的所有者。 */
internal class ToolPkgBusinessHost(
    private val context: Context,
    private val handler: AIToolHandler,
    owner: String,
    scope: CoroutineScope,
    private val windowOwner: ToolPkgRuntimeOwner?,
) {
    private companion object {
        // 现有权限系统同一时刻只能持有一个询问回调，避免并发插件互相覆盖。
        val permissionQueue = Mutex()
        val unscopedTerminalTools = setOf(
            "create_terminal_session", "execute_in_terminal_session", "execute_in_terminal_session_streaming",
            "execute_hidden_terminal_command", "close_terminal_session", "input_in_terminal_session",
            "get_terminal_session_screen", "start_terminal_task", "poll_terminal_task", "cancel_terminal_task"
        )
    }
    private val paths by lazy { toolPkgBusinessPaths(context, owner) }

    private val instances = ToolPkgWasmInstances()
    fun wasm(raw: String): String {
        check(!closed)
        return instances.request(raw) { id ->
            val manager = handler.getOrCreatePackageManager()
            val runtime = manager.getEnabledToolPkgContainerRuntimes().single { it.packageName == paths.owner }
            val module = runtime.wasmModules.single { it.id == id }
            ToolPkgWasmInstances.Source(runtime, module.exports) {
                checkNotNull(manager.readToolPkgResourceBytes(runtime, module.path))
            }
        }
    }
    val requests = ToolPkgChatRequests()
    private val conversations by lazy { ToolPkgConversations(context, paths.owner, requests, scope, ::permit) }
    private val models = ToolPkgModelStreams(scope)
    private val sockets = ToolPkgBusinessSocket()
    private val terminal = ToolPkgTerminal(ToolPkgLocalTerminal(context, ::checkPermission), scope)
    @Volatile private var closed = false
    fun close() {
        closed = true
        instances.close()
        models.close()
        sockets.close()
        terminal.close()
        conversations.close()
        requests.close()
    }
    private val configs by lazy { ToolPkgConfigFiles(paths) }
    private val store by lazy { ToolPkgBusinessStore(paths) }
    private val speech by lazy { ToolPkgBusinessSpeech(context, scope) }
    private val history by lazy { ChatHistoryManager.getInstance(context) }

    private suspend fun permit(name: String) = permit(AITool(name = name))
    suspend fun permit(tool: AITool) {
        check(!closed)
        if (tool.name in unscopedTerminalTools) throw UnsupportedOperationException("UNSUPPORTED_CAPABILITY: ${tool.name}")
        checkPermission(tool)
    }
    private suspend fun checkPermission(tool: AITool) {
        val verdict = permissionQueue.withLock {
            check(!closed)
            handler.getToolPermissionSystem().checkToolPermission(tool)
        }
        handler.notifyToolPermissionChecked(tool, verdict.isGranted)
        if (!verdict.isGranted) throw SecurityException("PERMISSION_DENIED: ${tool.name}")
        check(!closed && windowOwner?.active != false)
    }

    suspend fun dispatch(op: String, args: JSONObject): Any = when (op) {
        "approval.list", "approval.respond" -> com.ai.assistance.operit.core.extensions.toolpkg.ToolPkgHostExtensions.approval(
            paths.owner, op, args, handler.getToolPermissionSystem())
        "config.read", "config.write" -> configs.request(op, args)
        "resolvePaths" -> JSONObject().apply {
            for (key in args.keys()) {
                val path = args.getString(key)
                val file = paths.resolve(path)
                put(key, file.absolutePath)
            }
        }
        "resource" -> {
            permit("read_toolpkg_resource")
            val manager = handler.getOrCreatePackageManager()
            val active = manager.getEnabledToolPkgContainerRuntimes()
            val requested = args.getString("packageName")
            val source = active.single { it.packageName == paths.owner }
            val target = active.singleOrNull { runtime ->
                runtime.packageName == requested || runtime.subpackages.any { it.subpackageId == requested }
            } ?: throw UnsupportedOperationException("Unknown or ambiguous package")
            if (source !== target) {
                val declaration = (source.requires + source.optionalRequires).singleOrNull { it.id == target.packageName }
                    ?: throw SecurityException("Undeclared resource dependency")
                require(declaration.targetVersionFailure(target.version) == null)
            }
            val key = args.getString("key")
            require(target.resources.any { it.key == key })
            val name = if (args.isNull("outputFileName")) requireNotNull(manager.getToolPkgResourceOutputFileName(target.packageName, key))
                else args.getString("outputFileName")
            require(name.isNotBlank() && name != "." && name != ".." && '/' !in name && '\\' !in name && name.none { it.isISOControl() })
            val token = java.util.UUID.randomUUID().toString()
            val logical = "/operitapp/toolpkg_resources/${paths.owner}/$token/$name"
            val internal = args.optBoolean("internal", false)
            val file = if (internal) paths.resolve(logical) else File(OperitPaths.cleanOnExitDir(), "toolpkg-v2/$token/$name")
            check(requireNotNull(file.parentFile).mkdirs())
            check(manager.copyToolPkgResourceToFile(target.packageName, key, file))
            if (internal) logical else file.absolutePath
        }
        "wasm.read" -> {
            val manager = handler.getOrCreatePackageManager()
            val runtime = manager.getEnabledToolPkgContainerRuntimes().single { it.packageName == paths.owner }
            val module = runtime.wasmModules.single { it.id == args.getString("moduleId") }
            val data = checkNotNull(manager.readToolPkgResourceBytes(runtime, module.path))
            require(data.size in 1..2_000_000)
            JSONArray(data.map { it.toInt() and 255 })
        }
        "dependency" -> callToolPkgDependency(
            handler.getOrCreatePackageManager(),
            windowOwner ?: throw SecurityException("Inactive caller"),
            args,
            ::permit,
        )
        "terminal" -> terminal.request(args)
        "model.open" -> {
            permit("call_chat_model")
            models.open { receive -> StandardChatManagerTool(context).streamPluginModel(args, receive) }
        }
        "model.next" -> models.next(args.getString("handle"))
        "model.close" -> models.dispose(args.getString("handle"))
        "storage" -> store.request(args)
        "storage.observe" -> try {
            store.observe(args)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            store.releaseObserver(args)
            throw cancelled
        }
        "webSocket" -> {
            if (args.getString("op") in setOf("open", "open_binary")) permit("web_socket")
            sockets.execute(args)
        }
        "media" -> ToolPkgBusinessMedia.register(args)
        "window.list", "window.focus" -> {
            permit(if (op == "window.list") "list_windows" else "focus_window")
            val caller = checkNotNull(windowOwner)
            check(caller.active)
            com.ai.assistance.operit.core.tools.packTool.uidsl.ScriptUiHost.current.windows(caller, op, args)
        }
        "page.save" -> com.ai.assistance.operit.core.tools.packTool.uidsl.ScriptUiHost.current.saveFile(args)
        "display" -> context.resources.displayMetrics.let { JSONObject().put("width", it.widthPixels).put("height", it.heightPixels) }
        "frame" -> {
            permit("capture_screenshot")
            ToolPkgBusinessMedia.frame(context, args.getBoolean("includeImage"))
        }
        "clipboard" -> {
            permit("set_clipboard_text")
            withContext(Dispatchers.Main) {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("ToolPkg", args.getString("text")))
            }
            "OK"
        }
        "catalog" -> { permit("read_tool_sources"); catalog() }
        "env.read", "env.write" -> environment(op, args)
        "chat.revision", "chat.reorder", "chat.promote", "chat.deliver", "chat.schedule", "chat.scheduled",
        "chat.unschedule", "chat.observe.open", "chat.observe.next", "chat.observe.close",
        "chat.stream.open", "chat.stream.next", "chat.stream.close" -> conversations.run(op, args)
        "chat.cancel", "chat.pinned", "chat.locked", "chat.group", "chat.read", "chat.write", "chat.delete" -> chat(op, args)
        "tts.list", "tts.current", "tts.select", "tts.speak", "tts.synthesize", "tts.cancel", "stt.transcribe" -> {
            if (op != "tts.cancel") permit(op.replace('.', '_'))
            speech.execute(op, args)
        }
        else -> throw UnsupportedOperationException(op)
    }

    /** 目录只含已经注册的可执行项，不把未启用的包或源码当成可用工具。 */
    fun toolCatalog(): JSONObject {
        check(!closed)
        val names = handler.getAllToolNames().toSet()
        val result = JSONArray()
        val seen = mutableSetOf<String>()
        fun parameter(name: String, type: String, description: String, required: Boolean, default: String?) =
            JSONObject().put("name", name).put("type", type).put("description", description)
                .put("required", required).put("default", default ?: JSONObject.NULL)
        fun entry(name: String, category: String, description: String, packageName: String?, schema: List<JSONObject>) {
            if (name !in names || !seen.add(name)) return
            result.put(JSONObject().put("name", name).put("description", description).put("category", category)
                .put("parameters", JSONArray(schema)).put("source", if (packageName == null) "builtin" else "plugin")
                .apply { if (packageName != null) put("packageName", packageName) })
        }
        for (category in com.ai.assistance.operit.core.config.SystemToolPrompts.getAllCategoriesEn()) {
            for (tool in category.tools) entry(tool.name, category.categoryName, tool.description, null,
                tool.parametersStructured.orEmpty().map { parameter(it.name, it.type, it.description, it.required, it.default) })
        }
        for (pkg in handler.getOrCreatePackageManager().getAvailablePackages().values) {
            for (tool in pkg.tools) entry("${pkg.name}:${tool.name}", pkg.category, tool.description.resolve(context), pkg.name,
                tool.parameters.map { parameter(it.name, it.type, it.description.resolve(context), it.required, null) })
        }
        return JSONObject().put("tools", result)
    }

    private fun catalog(): JSONObject {
        fun source(name: String, title: String, description: String) = JSONObject()
            .put("name", name).put("displayName", title).put("description", description)
        val packages = handler.getOrCreatePackageManager()
        val builtin = handler.getAllToolNames().filter { ':' !in it }.map { source(it, it, handler.getToolDescription(it)) }
        val available = packages.getAvailablePackages().values.map {
            source(it.name, it.displayName.resolve(context).ifBlank { it.name }, it.description.resolve(context))
        }
        val skills = SkillManager.getInstance(context).getAvailableSkills().values.map { source(it.name, it.name, it.description) }
        val servers = packages.getAvailableServerPackages().map { (name, config) -> source(name, config.name, config.description) }
        return JSONObject().put("builtinTools", JSONArray(builtin)).put("packages", JSONArray(available))
            .put("skills", JSONArray(skills)).put("mcpServers", JSONArray(servers))
    }

    /** 一代环境变量是全局表。二代按包隔离，绝不从全局表或进程环境补值。 */
    private suspend fun environment(op: String, args: JSONObject): JSONObject {
        require(args.getString("name") == paths.owner) { "Foreign environment" }
        val key = args.getString("key").also { require(it.isNotBlank()) }
        val write = op == "env.write"
        permit(if (write) "write_environment_variable" else "read_environment_variable")
        val prefs = context.getSharedPreferences("toolpkg-v2-env-${paths.owner}", Context.MODE_PRIVATE)
        val result = JSONObject().put("key", key)
        if (write) {
            val value = args.getString("value")
            val editor = prefs.edit()
            if (value.isEmpty()) editor.remove(key) else editor.putString(key, value)
            check(editor.commit()) { "Environment update failed" }
            result.put("requestedValue", value).put("cleared", value.isEmpty())
        }
        val stored = prefs.getString(key, null)
        return result.put("exists", stored != null).put("value", stored ?: JSONObject.NULL)
    }

    private suspend fun chat(op: String, args: JSONObject): Any {
        val target = args.optJSONObject("target")
        if (target != null && target.getString("kind") != "chat") throw UnsupportedOperationException("Message revisions")
        val ids = if (op == "chat.group") {
            val list = args.getJSONArray("chatIds")
            require(list.length() in 1..500)
            List(list.length()) { list.getString(it) }.distinct()
        } else listOf((target ?: args).getString("chatId"))
        permit(op.replace('.', '_'))
        for (id in ids) require(id.isNotBlank() && history.chatExistsOrThrow(id)) { "Chat unavailable" }
        val id = ids.first()
        when (op) {
            "chat.pinned" -> history.updateChatPinned(id, args.getBoolean("pinned"))
            "chat.locked" -> history.updateChatLocked(id, args.getBoolean("locked"))
            "chat.group" -> {
                require(args.has("groupName"))
                val group = if (args.isNull("groupName")) null else args.getString("groupName")
                for (item in ids) history.updateChatGroup(item, group)
            }
            "chat.cancel" -> {
                val requested = withContext(Dispatchers.Main) { requests.cancel(id) }
                return JSONObject().put("chatId", id).put("cancelRequested", requested)
            }
            else -> {
                require(target != null)
                val prefs = context.getSharedPreferences("toolpkg-v2-chat-${paths.owner}", Context.MODE_PRIVATE)
                return synchronized(prefs) {
                    when (op) {
                        "chat.read" -> JSONObject().put("extension", prefs.getString(id, null)?.let { JSONObject(it) } ?: JSONObject.NULL)
                        "chat.write" -> {
                            val value = args.getJSONObject("value")
                            check(prefs.edit().putString(id, value.toString()).commit())
                            JSONObject().put("extension", value)
                        }
                        "chat.delete" -> {
                            val exists = prefs.contains(id)
                            if (exists) check(prefs.edit().remove(id).commit())
                            JSONObject().put("deleted", exists)
                        }
                        else -> throw UnsupportedOperationException(op)
                    }
                }
            }
        }
        return "OK"
    }
}
