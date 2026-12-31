package com.ai.assistance.operit.ui.theme.script

import android.content.Context
import com.ai.assistance.operit.core.theme.studio.ThemeScriptEvaluation
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundleStore
import com.ai.assistance.operit.data.theme.script.ThemeScriptAppearance
import com.ai.assistance.operit.data.theme.script.ThemeTextDecorators
import com.ai.assistance.operit.data.theme.studio.LocalThemeUpgrade
import java.io.File

/** 输入是已按明暗模式展开的求值结果，交互态切换需要的图层也必须提前准备。 */
internal fun ThemeScriptAppearance.usedAssets(decorators: ThemeTextDecorators): Set<String> = buildSet {
    fun font(family: String?) {
        if (family != null && family.startsWith("asset:")) add(family.removePrefix("asset:"))
    }
    font(typography.family)
    textStyles.values.forEach { font(it.family) }
    addAll(decorators.fontAssets)
    icons.values.forEach { add(it.asset) }
    for (surface in surfaces.values) {
        font(surface.textStyle.family)
        for (layer in surface.layers) layer.asset?.let { add(it) }
    }
}

/** 主界面和每个预览各自持有一份。文件读取、素材解码、路径解析均在后台完成。 */
internal class ScriptPreparation {
    private var validated: ThemeScriptBundle? = null
    private var renderedBundle: ThemeScriptBundle? = null
    private var rendered: ThemeScriptState.Ready? = null

    @Synchronized
    fun bundle(context: Context, uri: String?, draft: ThemeScriptBundle?): ThemeScriptBundle {
        validated?.let { if (draft == null || draft === it) return it }
        val bundle = if (draft == null) {
            val file = LocalThemeUpgrade.appliedFile(context.filesDir, requireNotNull(uri), File(context.cacheDir, "theme-transfer"))
            ThemeScriptBundleStore.read(file)
        } else {
            ThemeScriptBundleStore.validate(draft)
            draft
        }
        validated = bundle
        return bundle
    }

    @Synchronized
    fun render(context: Context, bundle: ThemeScriptBundle, result: ThemeScriptEvaluation, captureTime: Int?): ThemeScriptState.Ready {
        val previous = rendered
        val sameBundle = renderedBundle === bundle
        val sameAppearance = previous?.appearance === result.appearance
        val sameDecorators = previous?.textDecorators === result.textDecorators
        val images = if (previous != null && sameBundle && sameAppearance && sameDecorators) {
            previous.images
        } else {
            val ids = result.appearance.usedAssets(result.textDecorators)
            when {
                ids.isEmpty() -> emptyMap()
                sameBundle && previous != null && previous.images.keys == ids -> previous.images
                else -> ThemeScriptAssets.prepare(
                    bundle, File(context.cacheDir, "theme-fonts"), renderedBundle, previous?.images.orEmpty(), ids,
                )
            }
        }
        if (captureTime != null) images.values.filterIsInstance<ThemeGif>().distinct().forEach { it.freezeAt(captureTime) }
        if (!sameAppearance || images !== previous?.images) ThemeScriptAssets.validateAppearance(result.appearance, images)
        if (previous != null && sameAppearance && sameDecorators && images === previous.images && previous.adornments === result.adornments) {
            return previous
        }
        val paths = if (previous != null && previous.adornments === result.adornments) previous.adornmentPaths else result.adornments.preparePaths()
        val ready = ThemeScriptState.Ready(result.appearance, images, result.textDecorators, result.adornments, paths)
        renderedBundle = bundle
        rendered = ready
        return ready
    }
}
