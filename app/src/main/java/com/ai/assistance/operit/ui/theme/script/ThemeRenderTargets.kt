package com.ai.assistance.operit.ui.theme.script

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import com.ai.assistance.operit.data.theme.script.ThemeScriptContract
import com.ai.assistance.operit.data.theme.script.ThemeScriptSurface
import com.ai.assistance.operit.data.theme.script.ThemeStyleTargets
import com.ai.assistance.operit.data.theme.script.actionButtonSurface
import java.util.concurrent.ConcurrentHashMap

/**
 * 同一会话的消息行共享订阅槽。只为读取过的协议目标建立槽，缺失的样式只记 null。
 * 将比较移到低频发布端，高频读取只查一次索引和一个普通快照值。
 */
private class TargetFields<T>(
    private val ids: Set<String>,
    private val select: (ThemeScriptState.Ready?, String) -> T?,
    initial: ThemeScriptState,
) {
    private var source = initial as? ThemeScriptState.Ready
    private val reads = ConcurrentHashMap<String, MutableState<T?>>()

    operator fun get(id: String): T? {
        val slot = reads[id] ?: observe(id) ?: return null
        return slot.value
    }

    @Synchronized
    private fun observe(id: String): MutableState<T?>? {
        if (id !in ids) return null
        return reads.getOrPut(id) { mutableStateOf(select(source, id)) }
    }

    @Synchronized
    fun publish(output: ThemeScriptState.Ready?) {
        source = output
        for ((id, value) in reads) value.value = select(output, id)
    }
}

/** 一次性提交完整结果，避免素材与样式来自不同求值。普通控件只订阅各自的目标值。 */
internal class ThemeRenderTargets(initial: ThemeScriptState) {
    var state by mutableStateOf(initial)
        private set
    private val ready get() = state as? ThemeScriptState.Ready

    private fun lookup(output: ThemeScriptState.Ready?, id: String): ThemeScriptSurface? {
        val appearance = output?.appearance ?: return null
        return if (id in ThemeScriptContract.actionButtonIds) appearance.actionButtonSurface(id) else appearance.surfaces[id]
    }

    private val surfaces = TargetFields(ThemeScriptContract.surfaceIds, ::lookup, initial)
    private val icons = TargetFields(ThemeScriptContract.iconIds, { output, id -> output?.appearance?.icons?.get(id) }, initial)
    private val styles = TargetFields(ThemeStyleTargets.textIds, { output, id -> output?.appearance?.textStyles?.get(id) }, initial)
    // 文字轮廓按显式声明及父区域继承，不与操作按钮的容器继承混用。
    private val strokes = TargetFields(ThemeScriptContract.surfaceIds, { output, id ->
        output?.appearance?.surfaces?.get(id)?.textStyle?.stroke
    }, initial)
    private val layerImages = TargetFields<Map<String, ThemeScriptImage>>(ThemeScriptContract.surfaceIds, { output, id ->
        val layers = lookup(output, id)?.layers.orEmpty()
        val images = output?.images.orEmpty()
        if (images.isEmpty() || layers.isEmpty()) null else buildMap {
            for (layer in layers) layer.asset?.let { put(it, images.getValue(it)) }
        }
    }, initial)
    private val iconImages = TargetFields(ThemeScriptContract.iconIds, { output, id ->
        val asset = output?.appearance?.icons?.get(id)?.asset
        if (asset == null) null else mapOf(asset to output.images.getValue(asset))
    }, initial)

    private fun <T> field(read: (ThemeScriptState.Ready?) -> T) =
        derivedStateOf(structuralEqualityPolicy()) { read(ready) }

    val failure by derivedStateOf(structuralEqualityPolicy()) { state as? ThemeScriptState.Failed }
    val palette by field { it?.appearance?.palette }
    val typography by field { it?.appearance?.typography }
    val textColor by field { it?.appearance?.typography?.color }
    val hasTextStyles by field { it?.appearance?.textStyles?.isNotEmpty() == true }
    val fonts by field { it?.fonts.orEmpty() }
    val textDecorators by field { it?.textDecorators }
    val adornments by field { it?.adornments }
    val adornmentPaths by field { it?.adornmentPaths.orEmpty() }

    fun surface(id: String) = surfaces[id]
    fun stroke(id: String) = strokes[id]
    fun icon(id: String) = icons[id]
    fun textStyle(id: String) = styles[id]
    fun imagesForLayers(id: String) = layerImages[id].orEmpty()
    fun imagesForIcon(id: String) = iconImages[id].orEmpty()

    fun publish(next: ThemeScriptState) {
        if (state === next) return
        val output = next as? ThemeScriptState.Ready
        Snapshot.withMutableSnapshot {
            surfaces.publish(output)
            icons.publish(output)
            styles.publish(output)
            strokes.publish(output)
            layerImages.publish(output)
            iconImages.publish(output)
            state = next
        }
    }
}

/** 预览和测试仍可提供独立快照；工作室外壳的 Disabled 必须切断主界面所有目标。 */
internal object LocalThemeScriptState {
    private val local = compositionLocalOf<ThemeRenderTargets?> { null }
    val targets: ThemeRenderTargets?
        @Composable @ReadOnlyComposable get() = local.current
    val current: ThemeScriptState
        @Composable @ReadOnlyComposable get() = targets?.state ?: ThemeScriptState.Disabled

    infix fun provides(session: ThemeRenderTargets?) = local provides session
    infix fun provides(value: ThemeScriptState) =
        local provides if (value == ThemeScriptState.Disabled) null else ThemeRenderTargets(value)
}
