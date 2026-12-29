package com.ai.assistance.operit.ui.common.composedsl

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import com.ai.assistance.operit.core.tools.javascript.JsEngine
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgComposeDslRenderResult
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield

@Composable
internal fun RetainToolPkgComposeDslActions(
    jsEngine: JsEngine,
    renderResult: ToolPkgComposeDslRenderResult?
) {
    // 组合提交后再确认新树，避免后台生成中间结果时提前释放屏幕仍在使用的回调。
    LaunchedEffect(jsEngine, renderResult?.actionSnapshot) {
        // 等待本次组合中的子视图 SideEffect 更新回调引用，再通知脚本引擎。
        yield()
        if (renderResult != null) jsEngine.retainComposeDslActions(renderResult)
    }
}

/** 异步状态写入可以早于首帧提交。等待同一页面的渲染锁，再核对脚本实例。 */
@Composable
internal fun ObserveToolPkgComposeDslFrames(
    jsEngine: JsEngine,
    renderMutex: Mutex,
    currentContext: () -> String?,
    rerender: suspend () -> Unit
) {
    val context = rememberUpdatedState(currentContext)
    val draw = rememberUpdatedState(rerender)
    ObserveToolPkgComposeDslFrames(jsEngine) { requested ->
        renderMutex.withLock {
            if (context.value() == requested) draw.value()
        }
    }
}

/** 同一引擎只由当前挂载的宿主消费帧通知；重组时更新回调，不重启接收器。 */
@Composable
internal fun ObserveToolPkgComposeDslFrames(jsEngine: JsEngine, onFrame: suspend (String) -> Unit) {
    val draw = rememberUpdatedState(onFrame)
    LaunchedEffect(jsEngine) {
        for (requested in jsEngine.composePage.frames) {
            withFrameNanos { }
            draw.value(requested)
        }
    }
}
