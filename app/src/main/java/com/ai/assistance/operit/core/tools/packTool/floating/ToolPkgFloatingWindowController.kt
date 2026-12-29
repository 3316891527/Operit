package com.ai.assistance.operit.core.tools.packTool.floating

import com.ai.assistance.operit.core.tools.packTool.runtime.ToolPkgRuntimeOwner

import com.ai.assistance.operit.util.logging.AppLogger
import org.json.JSONArray
import org.json.JSONObject

/**
 * 插件悬浮窗控制器，行为契约逐条对齐 Operit2 的 RuntimeFloatingWindowController：
 *
 * - 属主鉴权：每条命令携带插件包名，窗口 ID 只在插件内命名空间生效
 * - 命令串行化：synchronized 单锁顺序执行
 * - ID 校验：trim 后 1-128 字符；重复 open 抛错；单插件上限 16 个窗口
 * - update：options 补丁合并 + state 浅合并，不重建 UI 会话
 * - show/hide 保留会话；close 释放会话并注销
 * - 容器撤销时按实例关窗；周期审计同时修剪外部移除的窗口
 *
 * 纯逻辑，不依赖 Android UI；窗口操作经 [ToolPkgFloatingWindowSurface] 抽象。
 */
internal class ToolPkgFloatingWindowController(
    private val surfaceFactory: ToolPkgFloatingWindowSurfaceFactory,
    private val capabilitiesProvider: () -> JSONObject,
    private val requestPermissionAction: () -> Boolean,
    private val enabledOwnersProvider: () -> Set<String>,
) {
    private class OwnedWindow(
        val owner: ToolPkgRuntimeOwner,
        val id: String,
        val route: String,
        val surface: ToolPkgFloatingWindowSurface,
        var options: ToolPkgFloatingWindowOptions,
        var state: JSONObject,
        var visible: Boolean,
    )

    private val lock = Any()
    private val windows = LinkedHashMap<Pair<ToolPkgRuntimeOwner, String>, OwnedWindow>()

    /**
     * 命令入口。
     *
     * 返回值：open/update/show/hide/capabilities 返回 [JSONObject]；list 返回
     * [JSONArray]；requestPermission 返回 [Boolean]；close 返回 null。
     * 参数非法抛 [IllegalArgumentException]，状态非法（重复 ID、未知窗口、
     * 超上限）抛 [IllegalStateException]。
     */
    fun command(
        owner: ToolPkgRuntimeOwner,
        operation: String,
        args: JSONObject,
        expectedSurface: ToolPkgFloatingWindowSurface? = null,
    ): Any? {
        if (owner.packageName.isBlank()) {
            throw IllegalArgumentException("Missing authenticated window owner")
        }
        return synchronized(lock) {
            check(owner.active) { "Expired floating window owner" }
            if (expectedSurface != null) {
                check(requireOwnedWindow(owner, requireValidId(args)).surface === expectedSurface) {
                    "Floating window session changed"
                }
            }
            when (operation) {
                "capabilities" -> capabilitiesProvider()
                "requestPermission" -> requestPermissionAction()
                "list" -> listWindows(owner)
                "open" -> openWindow(owner, args)
                "set" -> setWindow(owner, args)
                "update" -> updateWindow(owner, args)
                "show" -> setVisibility(owner, args, visible = true)
                "hide" -> setVisibility(owner, args, visible = false)
                "close" -> {
                    closeWindow(owner, args)
                    null
                }
                else -> throw IllegalArgumentException(
                    "Unknown floating window operation: $operation"
                )
            }
        }
    }

    /** 先从索引中摘除这一代实例，再在窗口队列中释放媒体、视图和引擎。 */
    fun closeRevoked(owner: ToolPkgRuntimeOwner) {
        check(!owner.active)
        val removed = synchronized(lock) {
            val matches = windows.values.filter { it.owner === owner }
            matches.forEach { windows.remove(key(owner, it.id)) }
            matches
        }
        removed.forEach(::closeSurfaceQuietly)
    }

    /**
     * 审计：关闭属主已禁用插件的窗口，修剪宿主已不持有的窗口。
     * 返回被强制关闭的数量。生产环境由周期任务与包目录变更触发，
     * 对齐 Operit2 的 5 秒 reconcile + catalog 监听。
     */
    fun audit(): Int = synchronized(lock) {
        pruneDeadSurfaces()
        val enabled = enabledOwnersProvider()
        var closed = 0
        val iterator = windows.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (!entry.value.owner.active || entry.value.owner.packageName !in enabled) {
                closeSurfaceQuietly(entry.value)
                iterator.remove()
                closed++
            }
        }
        if (closed > 0) {
            AppLogger.i(TAG, "Floating window audit closed $closed window(s) of disabled plugins")
        }
        closed
    }

    fun hasWindows(): Boolean = synchronized(lock) { windows.isNotEmpty() }

    /** 窗口被拖拽后由宿主回报实际坐标，保持 info().options 与真实位置一致。 */
    fun reportGeometry(owner: ToolPkgRuntimeOwner, surface: ToolPkgFloatingWindowSurface, x: Int, y: Int) {
        synchronized(lock) {
            val window = windows[key(owner, surface.id)] ?: return
            if (!owner.active || window.surface !== surface) return
            window.options = window.options.copy(x = x, y = y)
        }
    }

    private fun listWindows(owner: ToolPkgRuntimeOwner): JSONArray {
        pruneDeadSurfaces()
        val result = JSONArray()
        for (window in windows.values) {
            if (window.owner == owner) {
                result.put(windowInfo(window))
            }
        }
        return result
    }

    /** 二代 set 在同一把锁内检查、更新并显示，不把应用内专用窗口变成系统覆盖层。 */
    private fun setWindow(owner: ToolPkgRuntimeOwner, args: JSONObject): String {
        val id = requireValidId(args)
        require(args.has("content"))
        pruneDeadSurfaces()
        val current = windows[key(owner, id)]
        if (args.isNull("content")) {
            if (current != null) closeWindow(owner, args)
            return "closed"
        }
        val content = args.getJSONObject("content")
        if (content.optBoolean("applicationOnly") || content.optBoolean("fill") ||
            content.optJSONObject("options")?.isNull("screenBounds") == false) return "unsupported"
        val route = content.getString("route")
        require(route.isNotBlank())
        if (current != null && current.route != route) return "unsupported"
        val capabilities = capabilitiesProvider()
        if (!capabilities.getBoolean("permissionGranted")) return "permission_required"
        if (!capabilities.getBoolean("supported")) return "unsupported"
        val patch = JSONObject(content.toString()).put("id", id)
        if (current == null) openWindow(owner, patch) else {
            updateWindow(owner, patch)
            if (!current.visible) setVisibility(owner, patch, visible = true)
        }
        return "shown"
    }

    private fun openWindow(owner: ToolPkgRuntimeOwner, args: JSONObject): JSONObject {
        val id = requireValidId(args)
        val route = args.opt("route") as? String
        if (route.isNullOrBlank()) {
            throw IllegalArgumentException("Floating window route must be a non-empty string")
        }
        pruneDeadSurfaces()
        val key = key(owner, id)
        if (windows.containsKey(key)) {
            throw IllegalStateException("Window already exists: $id")
        }
        if (windows.values.count { it.owner == owner } >= MAX_WINDOWS_PER_OWNER) {
            throw IllegalStateException("A plugin may own at most $MAX_WINDOWS_PER_OWNER floating windows")
        }
        val options = ToolPkgFloatingWindowOptions.fromJson(args.optJSONObject("options"))
            .mergedOver(ToolPkgFloatingWindowOptions.DEFAULTS)
        validateGeometry(options)
        val rawState = args.opt("state")
        if (rawState != null && rawState != JSONObject.NULL && rawState !is JSONObject) {
            throw IllegalArgumentException("Window state must be an object")
        }
        val state = args.optJSONObject("state") ?: JSONObject()
        val surface = surfaceFactory.open(owner, id, route, options, state)
        val window = OwnedWindow(
            owner = owner,
            id = id,
            route = route,
            surface = surface,
            options = options,
            state = state,
            visible = true,
        )
        // 打开可能等待 JS 和主线程；期间停用时不得发布已经过期的首帧。
        if (!owner.active) {
            closeSurfaceQuietly(window)
            throw IllegalStateException("Expired floating window owner")
        }
        windows[key] = window
        return windowInfo(window)
    }

    private fun updateWindow(owner: ToolPkgRuntimeOwner, args: JSONObject): JSONObject {
        val id = requireValidId(args)
        val window = requireOwnedWindow(owner, id)
        val options = ToolPkgFloatingWindowOptions.fromJson(args.optJSONObject("options"))
            .mergedOver(window.options)
        validateGeometry(options)
        val rawState = args.opt("state")
        if (rawState != null && rawState != JSONObject.NULL && rawState !is JSONObject) {
            throw IllegalArgumentException("Window state must be an object")
        }
        window.surface.applyOptions(options)
        window.options = options
        if (rawState is JSONObject) {
            val merged = shallowMerge(window.state, rawState)
            window.surface.updateState(merged, rawState)
            window.state = merged
        }
        return windowInfo(window)
    }

    private fun setVisibility(owner: ToolPkgRuntimeOwner, args: JSONObject, visible: Boolean): JSONObject {
        val id = requireValidId(args)
        val window = requireOwnedWindow(owner, id)
        if (visible) window.surface.show() else window.surface.hide()
        window.visible = visible
        return windowInfo(window)
    }

    private fun closeWindow(owner: ToolPkgRuntimeOwner, args: JSONObject) {
        val id = requireValidId(args)
        val window = requireOwnedWindow(owner, id)
        closeSurfaceQuietly(window)
        windows.remove(key(owner, id))
    }

    /** 长时录音不能持有控制器锁，否则停止、隐藏或关窗会永远排在它后面。 */
    internal fun surface(owner: ToolPkgRuntimeOwner, args: JSONObject, visibleOnly: Boolean): ToolPkgFloatingWindowSurface? = synchronized(lock) {
        check(owner.active) { "Expired floating window owner" }
        val window = requireOwnedWindow(owner, requireValidId(args))
        if (visibleOnly && !window.visible) null else window.surface
    }
    private fun requireOwnedWindow(owner: ToolPkgRuntimeOwner, id: String): OwnedWindow {
        return windows[key(owner, id)]
            ?: throw IllegalStateException("Unknown window owned by this plugin: $id")
    }

    private fun windowInfo(window: OwnedWindow): JSONObject {
        return JSONObject()
            .put("id", window.id)
            .put("route", window.route)
            .put("visible", window.visible)
            .put("options", window.options.toJson())
    }

    private fun pruneDeadSurfaces() {
        val iterator = windows.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (!entry.value.surface.isAlive()) {
                closeSurfaceQuietly(entry.value)
                iterator.remove()
            }
        }
    }

    private fun closeSurfaceQuietly(window: OwnedWindow) {
        try {
            window.surface.close()
        } catch (error: Exception) {
            AppLogger.e(TAG, "Error closing floating window ${window.id}", error)
        }
    }

    private fun requireValidId(args: JSONObject): String {
        val id = args.opt("id") as? String
        if (id.isNullOrEmpty() || id.trim() != id || id.length > MAX_ID_LENGTH) {
            throw IllegalArgumentException(
                "Window id must be a trimmed string of 1-$MAX_ID_LENGTH characters"
            )
        }
        return id
    }

    private fun validateGeometry(options: ToolPkgFloatingWindowOptions) {
        options.width?.let {
            require(it in ToolPkgFloatingWindowOptions.MIN_SIZE..ToolPkgFloatingWindowOptions.MAX_SIZE) {
                "Window width must be ${ToolPkgFloatingWindowOptions.MIN_SIZE} through " +
                    "${ToolPkgFloatingWindowOptions.MAX_SIZE} logical pixels"
            }
        }
        options.height?.let {
            require(it in ToolPkgFloatingWindowOptions.MIN_SIZE..ToolPkgFloatingWindowOptions.MAX_SIZE) {
                "Window height must be ${ToolPkgFloatingWindowOptions.MIN_SIZE} through " +
                    "${ToolPkgFloatingWindowOptions.MAX_SIZE} logical pixels"
            }
        }
    }

    private fun key(owner: ToolPkgRuntimeOwner, id: String) = owner to id

    companion object {
        private const val TAG = "ToolPkgFloatWin"

        const val MAX_WINDOWS_PER_OWNER = 16
        const val MAX_ID_LENGTH = 128

        /** 对齐 Operit2 的 {...owned.state, ...patch} 浅合并。 */
        internal fun shallowMerge(base: JSONObject, patch: JSONObject): JSONObject {
            val merged = JSONObject()
            for (name in base.keys()) {
                merged.put(name, base.get(name))
            }
            for (name in patch.keys()) {
                merged.put(name, patch.get(name))
            }
            return merged
        }
    }
}
