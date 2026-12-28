package com.ai.assistance.operit.services.floating

import com.ai.assistance.operit.core.tools.packTool.runtime.ToolPkgRuntimeOwner
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.provider.Settings
import com.ai.assistance.operit.core.tools.packTool.runtime.PackageManager
import com.ai.assistance.operit.core.tools.packTool.floating.ToolPkgFloatingWindowController
import com.ai.assistance.operit.core.tools.packTool.floating.ToolPkgFloatingWindowSurfaceFactory
import com.ai.assistance.operit.util.logging.AppLogger
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * 插件悬浮窗的生产装配：懒建控制器（Android 依赖注入）、能力查询、权限跳转、
 * 审计调度。JS 桥接层（JsEngine）经 [command] 进入。
 *
 * 线程纪律（防死锁，控制器锁内会阻塞等待主线程与 JS 引擎执行器）：
 * - 主线程绝不等待控制器锁：拖拽几何回报投递到专用单线程执行器
 * - 审计跑在专用 HandlerThread，不占主线程
 * - JS 命令与拖拽坐标按进入后台队列的顺序处理
 */
object ToolPkgFloatingWindowRuntime {
    private const val TAG = "ToolPkgFloatRuntime"
    private const val AUDIT_INTERVAL_MS = 5_000L

    @Volatile
    private var controllerInstance: ToolPkgFloatingWindowController? = null

    private val commandExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "toolpkg-float-command")
    }
    private val auditThread = HandlerThread("toolpkg-float-audit").apply { start() }
    private val auditHandler = Handler(auditThread.looper)
    private var auditScheduled = false

    internal val v2Commands = setOf("set", "record", "captureCameraFrame", "recordingLevel", "recordingHasSpeech",
        "finishRecording", "cancelRecording", "setFullscreen")

    internal suspend fun capture(context: Context, owner: ToolPkgRuntimeOwner, op: String, args: JSONObject): JSONObject? {
        check(owner.active && owner.packageName in enabledOwners())
        val controller = obtainController(context.applicationContext)
        val session = controller.surface(owner, args, true) as? ToolPkgFloatingWindowSession ?: return null
        val value = if (op == "record") session.media.record(args.optJSONObject("options") ?: JSONObject())
            else session.media.frame()
        if (!owner.active || owner.packageName !in enabledOwners() || controller.surface(owner, args, true) !== session) return null
        return value
    }

    /** 只枚举应用自身任务及调用包的活浮窗；不通过 shell 获取其他应用窗口。 */
    internal suspend fun nativeWindows(owner: ToolPkgRuntimeOwner, op: String, args: JSONObject): JSONObject =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            check(owner.active && owner.packageName in enabledOwners())
            val context = com.ai.assistance.operit.core.application.OperitApplication.instance.applicationContext
            val activity = com.ai.assistance.operit.core.application.ActivityLifecycleManager.getCurrentActivity()
            @Suppress("DEPRECATION")
            fun taskId(task: android.app.ActivityManager.AppTask): Int =
                if (android.os.Build.VERSION.SDK_INT >= 29) task.taskInfo.taskId else task.taskInfo.id
            val tasks = (context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).appTasks
                .filter { taskId(it) >= 0 }.associateBy { "task:${taskId(it)}" }
            val controller = obtainController(context)
            val windows = controller.command(owner, "list", JSONObject()) as org.json.JSONArray
            val surfaces = (0 until windows.length()).associate { i ->
                val item = windows.getJSONObject(i)
                "overlay:${item.getString("id")}" to (controller.surface(owner, item, false) as ToolPkgFloatingWindowSession)
            }
            if (op == "window.list") {
                val rows = org.json.JSONArray()
                for ((key, task) in tasks) {
                    val current = taskId(task) == activity?.taskId
                    val row = JSONObject().put("windowId", key).put("packageName", context.packageName)
                        .put("title", task.taskInfo.baseIntent.component?.shortClassName.orEmpty())
                        .put("isActive", current).put("isMinimized", !current)
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) {
                        row.put("isFocused", current && activity?.hasWindowFocus() == true)
                        if (current) {
                            val rect = android.graphics.Rect()
                            checkNotNull(activity).window.decorView.getWindowVisibleDisplayFrame(rect)
                            row.put("bounds", rect.toShortString())
                        }
                    }
                    rows.put(row)
                }
                for ((key, session) in surfaces) rows.put(session.snapshot().put("windowId", key)
                    .put("title", session.id).put("packageName", owner.packageName))
                return@withContext JSONObject().put("windows", rows)
            }
            val target = if (args.isNull("window_id")) null else args.getString("window_id")
            require(target == null || tasks.containsKey(target) || surfaces.containsKey(target))
            for ((key, session) in surfaces) {
                if (key == target) {
                    controller.command(owner, "show", JSONObject().put("id", session.id), expectedSurface = session)
                    session.focus(true)
                } else if (args.optBoolean("close_windows")) {
                    controller.command(owner, "close", JSONObject().put("id", session.id), expectedSurface = session)
                } else session.focus(false)
            }
            if (target != null) tasks[target]?.moveToFront()
            JSONObject().put("actionType", "focus_window").put("actionDescription", target ?: "clear")
        }

    internal fun enqueue(command: () -> Unit) {
        commandExecutor.execute { command() }
    }

    /**
     * 执行悬浮窗命令，返回可直接放进 JS 桥接信封的值。
     */
    internal fun command(engineContext: Context, owner: ToolPkgRuntimeOwner, operation: String, argsJson: String): Any? {
        val appContext = engineContext.applicationContext
        check(owner.active && owner.packageName in enabledOwners()) { "Floating window owner is not enabled" }
        val controller = obtainController(appContext)
        val args = if (argsJson.isBlank()) JSONObject() else JSONObject(argsJson)
        if (operation in v2Commands && operation != "set") {
            val session = controller.surface(owner, args, false) as ToolPkgFloatingWindowSession
            return when (operation) {
                "setFullscreen" -> { session.fullscreen(args.getBoolean("fullscreen")); null }
                "recordingLevel" -> session.media.level
                "recordingHasSpeech" -> session.media.speech
                "finishRecording", "cancelRecording" -> { session.media.stop(operation == "cancelRecording"); null }
                else -> throw IllegalArgumentException(operation)
            }
        }
        // fill 指向同一个系统浮窗，不能把应用内专用窗口升级为跨应用浮窗。
        val content = if (operation == "set") args.optJSONObject("content") else args.takeIf { operation == "open" }
        val fill = content?.takeIf { it.has("fill") }?.getBoolean("fill")
        if (fill != null) requireNotNull(content).remove("fill")
        if (operation == "open" || operation == "set") owner.watchWindows(::postClose)
        val result = controller.command(owner, operation, args)
        if (fill != null && (operation == "open" || result == "shown")) {
            (controller.surface(owner, args, false) as ToolPkgFloatingWindowSession).fullscreen(fill)
        }
        scheduleAudit(controller)
        return result
    }

    private fun postClose(owner: ToolPkgRuntimeOwner) {
        enqueue { controllerInstance?.closeRevoked(owner) }
    }

    private fun obtainController(appContext: Context): ToolPkgFloatingWindowController {
        controllerInstance?.let { return it }
        synchronized(this) {
            controllerInstance?.let { return it }
            val factory = ToolPkgFloatingWindowSurfaceFactory { owner, id, route, options, state ->
                check(Settings.canDrawOverlays(appContext)) { "Overlay permission is required to open a floating window" }
                ToolPkgFloatingWindowSession.open(
                    context = appContext,
                    owner = owner,
                    id = id,
                    routeId = route,
                    options = options,
                    state = state,
                    onGeometryChanged = { surface, x, y ->
                        enqueue {
                            controllerInstance?.reportGeometry(owner, surface, x, y)
                        }
                    },
                )
            }
            val controller = ToolPkgFloatingWindowController(
                surfaceFactory = factory,
                capabilitiesProvider = { capabilities(appContext) },
                requestPermissionAction = { requestOverlayPermission(appContext) },
                enabledOwnersProvider = { enabledOwners() },
            )
            controllerInstance = controller
            return controller
        }
    }

    /** 对齐 Operit2 capabilities 契约；无副作用、不弹权限提示。 */
    private fun capabilities(appContext: Context): JSONObject {
        val granted = Settings.canDrawOverlays(appContext)
        return JSONObject()
            .put("scope", if (granted) "system" else "unsupported")
            .put("systemOverlay", granted)
            .put("cameraSupported", granted && appContext.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_CAMERA_ANY))
            .put("cameraRequiresApplicationWindow", false)
            .put("applicationOverlay", false)
            .put("supported", granted)
            .put("permissionGranted", granted)
            .put("positioning", true)
            .put("alwaysOnTop", true)
            .put("clickThrough", true)
            .put("focusable", true)
    }

    /** 已授权直接 true；未授权跳系统设置页并返回是否已发起（插件随后复查 capabilities）。 */
    private fun requestOverlayPermission(appContext: Context): Boolean {
        if (Settings.canDrawOverlays(appContext)) {
            return true
        }
        return try {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${appContext.packageName}")
            )
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(intent)
            true
        } catch (error: Exception) {
            AppLogger.e(TAG, "Error requesting overlay permission", error)
            false
        }
    }

    private fun enabledOwners(): Set<String> {
        val packageManager = PackageManager.peekInstance() ?: return emptySet()
        return packageManager.getEnabledToolPkgContainerRuntimes().mapTo(HashSet()) { it.packageName }
    }

    /**
     * 有窗口存在时启动周期审计（对齐 Operit2 的 5 秒 reconcile），
     * 最后一个窗口关闭后自然停止。容器撤销另外入队，不等待审计。
     */
    private fun scheduleAudit(controller: ToolPkgFloatingWindowController) {
        auditHandler.post {
            if (auditScheduled || !controller.hasWindows()) return@post
            auditScheduled = true
            auditHandler.postDelayed(object : Runnable {
                override fun run() {
                    try {
                        controller.audit()
                    } catch (error: Exception) {
                        AppLogger.e(TAG, "Floating window audit failed", error)
                    }
                    if (controller.hasWindows()) {
                        auditHandler.postDelayed(this, AUDIT_INTERVAL_MS)
                    } else {
                        auditScheduled = false
                    }
                }
            }, AUDIT_INTERVAL_MS)
        }
    }
}
