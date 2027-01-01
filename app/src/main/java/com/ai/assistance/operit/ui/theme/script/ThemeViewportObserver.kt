package com.ai.assistance.operit.ui.theme.script

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.ai.assistance.operit.core.theme.studio.ThemeViewportReads
import com.ai.assistance.operit.data.theme.script.ThemeScriptViewport
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

internal typealias ThemeViewportReader = (ThemeViewportReads) -> ThemeScriptViewport
internal data class ThemeViewportResult<T>(val value: T, val reads: ThemeViewportReads)

private data class ViewportSignal(val fields: ThemeViewportReads, val viewport: ThemeScriptViewport)

/**
 * 每次脚本、模式、色表或设置改变都开始新的观察。只有首轮和真正求值才读取完整快照，
 * 其他时刻仅跟踪上次分支使用的轴。没有视口依赖时，快照流不再访问视口源。
 */
internal suspend fun <T> observeThemeViewport(
    read: ThemeViewportReader,
    evaluate: suspend (ThemeScriptViewport) -> ThemeViewportResult<T>,
    publish: (T) -> Unit,
) {
    var fields by mutableStateOf(ThemeViewportReads.All)
    var committed: ThemeScriptViewport? = null
    snapshotFlow {
        val watched = fields
        if (watched.empty) null else ViewportSignal(watched, read(watched))
    }.distinctUntilChanged { old, next ->
        old != null && next != null && old.fields == next.fields &&
            old.fields.unchanged(old.viewport, next.viewport)
    }.collectLatest { signal ->
        if (signal == null) return@collectLatest
        // 订阅范围收窄、开合后原路返回时都复用已提交的结果。
        if (committed?.let { signal.fields.unchanged(it, signal.viewport) } == true) return@collectLatest
        delay(75)
        val full = read(ThemeViewportReads.All)
        if (!signal.fields.unchanged(signal.viewport, full)) return@collectLatest
        val result = evaluate(full)
        currentCoroutineContext().ensureActive()
        // 新分支可能首次读取先前未监听的高度。求值期间该值已变则重新收集，不能发布过期结果。
        if (!result.reads.empty && !result.reads.unchanged(full, read(result.reads))) {
            committed = null
            fields = ThemeViewportReads.All
            return@collectLatest
        }
        committed = full
        publish(result.value)
        fields = result.reads
    }
}
