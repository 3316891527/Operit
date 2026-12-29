package com.ai.assistance.operit.services.floating

import com.ai.assistance.operit.core.tools.packTool.runtime.ToolPkgRuntimeOwner
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.ai.assistance.operit.core.tools.javascript.JsEngine
import com.ai.assistance.operit.core.tools.packTool.runtime.PackageManager
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgComposeDslParser
import com.ai.assistance.operit.core.tools.packTool.floating.ToolPkgFloatingWindowFrames
import com.ai.assistance.operit.core.tools.packTool.floating.ToolPkgFloatingWindowOptions
import com.ai.assistance.operit.core.tools.packTool.floating.ToolPkgFloatingWindowSurface
import com.ai.assistance.operit.core.tools.runtime.AIToolHandler
import com.ai.assistance.operit.ui.common.composedsl.RenderToolPkgComposeDslNode
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 插件悬浮窗的渲染会话：解析插件注册的 UiRoute，持有专用 JS 引擎租约，
 * 首次渲染建立 compose_dsl 会话，后续 state 更新走 rerenderComposeDslTree，
 * 动作分发走 dispatchComposeDslActionAsync。
 *
 * 渲染链对齐 ToolPkgDesktopWidgetDslRenderer（脚本/state 经 runtimeOptions 注入）
 * 与 XmlRenderPluginRegistry（引擎租约 + 节点渲染复用）。
 */
class ToolPkgFloatingWindowSession private constructor(
    private val context: Context,
    private val windowOwner: ToolPkgRuntimeOwner,
    override val id: String,
    private val route: PackageManager.ToolPkgUiRoute,
    initialOptions: ToolPkgFloatingWindowOptions,
    initialState: JSONObject,
    onGeometryChanged: (ToolPkgFloatingWindowSession, Int, Int) -> Unit,
) : ToolPkgFloatingWindowSurface {

    private val owner = windowOwner.packageName
    private val packageManager =
        PackageManager.getInstance(
            context,
            AIToolHandler.getInstance(context)
        )

    val executionContextKey = "toolpkg_floating:$owner:$id"

    private val jsEngine: JsEngine

    private val frames: ToolPkgFloatingWindowFrames
    private val runtimeOptions = buildRuntimeOptions()
    private var hasDispatchedInitialOnLoad by mutableStateOf(false)
    private val isV2 = packageManager.isV2ToolPkg(owner)
    internal val media = ToolPkgWindowMedia(context, owner)
    internal fun fullscreen(value: Boolean) = host.fullscreen(value)
    internal fun snapshot() = host.snapshot()
    internal fun focus(value: Boolean) = host.focus(value)
    private val host: ToolPkgFloatingWindowHost

    init {
        val script = checkNotNull(packageManager.getToolPkgComposeDslScriptForRoute(route)) {
            "Floating window render script not found: ${route.uiModuleId}"
        }
        jsEngine = packageManager.acquireToolPkgExecutionEngine(
            contextKey = executionContextKey,
            containerPackageName = route.containerPackageName,
            expectedOwner = windowOwner,
        )
        try {
            check(windowOwner.active) { "Expired floating window owner" }
            val raw = jsEngine.executeComposeDslScript(
                script, runtimeOptions + ToolPkgFloatingWindowFrames.initialOptions(initialState)
            )
            check(windowOwner.active) { "Expired floating window owner" }
            val parsed = checkNotNull(ToolPkgComposeDslParser.parseRenderResult(raw)) {
                "Floating window route failed to render: ${route.routeId}"
            }
            frames = ToolPkgFloatingWindowFrames(windowOwner, isV2, parsed)
            // 先验证首帧，再挂到窗口管理器。任一步失败都要归还引擎。
            host = ToolPkgFloatingWindowHost(
                context = context,
                id = id,
                initialOptions = initialOptions,
                content = { Content() },
                onVisibilityChanged = media::setVisible,
                onGeometryChanged = { x, y -> onGeometryChanged(this, x, y) },
            )
        } catch (error: Throwable) {
            releaseEngine()
            throw error
        }
    }

    companion object {
        private const val TAG = "ToolPkgFloatSession"

        /**
         * 打开一个渲染会话：route 必须是 owner 已注册的 UiRoute（routeId 大小写不敏感，
         * 对齐桌面小组件匹配规则）；任何一步失败都会释放引擎租约并抛错。
         */
        internal fun open(
            context: Context,
            owner: ToolPkgRuntimeOwner,
            id: String,
            routeId: String,
            options: ToolPkgFloatingWindowOptions,
            state: JSONObject,
            onGeometryChanged: (ToolPkgFloatingWindowSession, Int, Int) -> Unit,
        ): ToolPkgFloatingWindowSession {
            val packageManager = PackageManager.getInstance(
                context,
                AIToolHandler.getInstance(context)
            )
            val route = packageManager
                .getToolPkgUiRoutes(resolveContext = context)
                .firstOrNull { candidate ->
                    candidate.containerPackageName == owner.packageName &&
                        candidate.routeId.equals(routeId, ignoreCase = true)
                }
                ?: throw IllegalArgumentException(
                    "Floating window route not registered by this plugin: $routeId"
                )
            return ToolPkgFloatingWindowSession(
                context = context,
                windowOwner = owner,
                id = id,
                route = route,
                initialOptions = options,
                initialState = state,
                onGeometryChanged = onGeometryChanged,
            )
        }
    }

    @Composable
    private fun Content() {
        val display by frames.display.collectAsState()
        val result = display.result
        val rootNode = result.tree
        val rootOnLoadActionId = remember(rootNode) {
            ToolPkgComposeDslParser.extractActionId(rootNode.props["onLoad"])
        }
        LaunchedEffect(rootNode, rootOnLoadActionId, hasDispatchedInitialOnLoad) {
            if (rootOnLoadActionId.isNullOrBlank() || hasDispatchedInitialOnLoad) return@LaunchedEffect
            hasDispatchedInitialOnLoad = true
            dispatchAction(rootOnLoadActionId, null)
        }
        val error = display.error
        if (error != null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(text = error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            }
        } else {
            RenderToolPkgComposeDslNode(
                result = result,
                jsEngine = jsEngine,
                onFrame = if (isV2) ::refreshEffect else null,
                modifier = Modifier.fillMaxSize(),
                camera = media.camera,
                imageOwner = owner.takeIf { isV2 },
                onAction = ::dispatchAction,
                onTextInputAction = ::dispatchAction,
            )
        }
    }
    override fun applyOptions(options: ToolPkgFloatingWindowOptions) = host.applyOptions(options)

    override fun show() = host.show()

    override fun hide() = host.hide()

    override fun close() {
        if (!frames.close()) return
        try {
            host.close()
        } finally {
            releaseEngine()
        }
    }

    override fun updateState(state: JSONObject, patch: JSONObject) {
        rerender(runtimeOptions + frames.updateOptions(state, patch))
    }

    // 效果回调只要求重读当前会话。不得附带上一次宿主补丁，也不能在主线程等待 JS。
    private suspend fun refreshEffect() = withContext(Dispatchers.IO) {
        if (!frames.active) return@withContext
        try {
            rerender(runtimeOptions)
        } catch (error: CancellationException) {
            throw error
        } catch (error: IllegalStateException) {
            if (frames.active) AppLogger.e(TAG, "Floating window $id effect refresh failed", error)
        }
    }

    private fun rerender(options: Map<String, Any?>) {
        check(frames.active) { "Expired floating window owner" }
        val before = frames.display.value.result
        try {
            val raw = jsEngine.rerenderComposeDslTree(runtimeOptions = options)
            val parsed = checkNotNull(ToolPkgComposeDslParser.parseRenderResult(raw)) {
                "Floating window state update returned an invalid render result"
            }
            frames.publish(parsed)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            frames.fail(before, "compose_dsl rerender error: ${error.message}")
            throw IllegalStateException("Floating window $id state update failed: ${error.message}", error)
        }
    }

    override fun isAlive(): Boolean = host.isAlive()
    private fun dispatchAction(actionId: String, payload: Any?) {
        val normalizedActionId = actionId.trim()
        if (!frames.active || normalizedActionId.isBlank()) return
        var expected = frames.display.value.result
        fun receive(raw: Any?) {
            if (!frames.active) return
            val result = ToolPkgComposeDslParser.parseRenderResult(raw) ?: return
            if (frames.publish(result)) expected = result
        }
        jsEngine.dispatchComposeDslActionAsync(
            actionId = normalizedActionId,
            payload = payload,
            runtimeOptions = runtimeOptions + frames.actionOptions(expected),
            onIntermediateResult = ::receive,
            onFinalResult = ::receive,
            onComplete = {},
            onError = { error ->
                if (!frames.active) return@dispatchComposeDslActionAsync
                frames.fail(expected, "compose_dsl runtime error: $error")
                AppLogger.e(TAG, "Floating window $id action failed: $error")
            },
        )
    }

    private fun buildRuntimeOptions(): Map<String, Any?> {
        return mapOf(
            "packageName" to route.containerPackageName,
            "containerPackageName" to route.containerPackageName,
            "toolPkgId" to route.toolPkgId,
            "__operit_ui_package_name" to route.containerPackageName,
            "__operit_ui_toolpkg_id" to route.toolPkgId,
            "uiModuleId" to route.uiModuleId,
            "__operit_ui_module_id" to route.uiModuleId,
            "__operit_toolpkg_runtime_kind" to "ui",
            "executionContextKey" to executionContextKey,
            "__operit_execution_context_key" to executionContextKey,
            "__operit_compose_execution_context_key" to executionContextKey,
            "__operit_script_screen" to route.screen,
            "moduleSpec" to route.moduleSpec,
        )
    }

    private fun releaseEngine() {
        try {
            packageManager.releaseToolPkgExecutionEngine(executionContextKey, jsEngine)
        } catch (error: Exception) {
            AppLogger.e(TAG, "Error releasing floating window engine $executionContextKey", error)
        }
    }
}
