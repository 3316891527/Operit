package com.ai.assistance.operit.ui.theme.script

import com.ai.assistance.operit.core.theme.studio.StudioScriptRuntime
import com.ai.assistance.operit.core.theme.studio.StudioRenderEnvironment
import com.ai.assistance.operit.core.theme.studio.ThemeScriptResolver
import com.ai.assistance.operit.data.preferences.ThemePreferenceSnapshot
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.ai.assistance.operit.data.theme.script.ThemeScriptAppearance
import com.ai.assistance.operit.ui.theme.resolveThemeColorScheme
import java.io.File

/** 复用实际角色的色板、资源准备和脚本输入构造，不依赖正在展示的主题。 */
internal class StudioScriptRuntimeImpl(private val fontDirectory: File) : StudioScriptRuntime {
    override fun compile(source: String, file: String) = ThemeScriptResolver.checkSyntax(source, file)

    override fun prepare(bundle: ThemeScriptBundle): (ThemeScriptAppearance) -> Unit {
        val images = ThemeScriptAssets.prepare(bundle, fontDirectory)
        return { appearance -> ThemeScriptAssets.validateAppearance(appearance, images) }
    }

    override suspend fun render(bundle: ThemeScriptBundle, environment: StudioRenderEnvironment, mode: String): ThemeScriptAppearance {
        val settings = environment.settings(mode)
        val snapshot = ThemePreferenceSnapshot("studio-check", values = settings)
        val colors = resolveThemeColorScheme(snapshot, mode == "dark")
        val input = themeScriptContext(settings, colors, mode == "dark", environment.viewport, bundle.manifest.appearance)
        return ThemeScriptResolver.resolve(bundle, input).appearance
    }
}
