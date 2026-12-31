package com.ai.assistance.operit.ui.theme.script

import com.ai.assistance.operit.data.theme.script.ThemeMessageAdornments
import com.ai.assistance.operit.core.theme.studio.ThemeEvaluationSession
import com.ai.assistance.operit.core.theme.studio.ThemeViewportReads
import com.ai.assistance.operit.core.theme.studio.ThemeScriptResolver
import com.ai.assistance.operit.data.preferences.scriptSettings
import com.ai.assistance.operit.ui.theme.script.text.LocalThemeTextStroke
import com.ai.assistance.operit.ui.theme.script.text.resolved
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.ai.assistance.operit.data.theme.script.ThemeScriptAppearance
import com.ai.assistance.operit.data.theme.script.ThemeScriptContext
import com.ai.assistance.operit.data.theme.script.ThemeScriptViewport
import com.ai.assistance.operit.data.theme.script.ThemeTextDecorators
import com.ai.assistance.operit.data.preferences.ThemePreferenceSnapshot
import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.ai.assistance.operit.ui.theme.LocalThemePreferenceSnapshot
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal sealed interface ThemeScriptState {
    data object Disabled : ThemeScriptState
    data object Loading : ThemeScriptState
    data class Ready(
        val appearance: ThemeScriptAppearance,
        val images: Map<String, ThemeScriptImage>,
        val textDecorators: ThemeTextDecorators,
        val adornments: ThemeMessageAdornments = ThemeMessageAdornments.Empty,
        val adornmentPaths: Map<String, androidx.compose.ui.graphics.Path> = adornments.preparePaths(),
    ) : ThemeScriptState {
        // 字体单独分组，正文不因无关图片替换而重新排版。
        val fonts = if (images.isEmpty()) emptyMap() else images.filterValues { it is ThemeScriptImage.Font }
    }
    data class Failed(
        val message: String,
        val diagnostic: com.ai.assistance.operit.data.theme.script.authoring.ThemeSourceDiagnostic? = null,
    ) : ThemeScriptState
}

internal val LocalCaptureScriptValues = compositionLocalOf<ThemePreferenceValues?> { null }
internal val LocalCaptureGifTime = compositionLocalOf<Int?> { null }

/** 主界面和草稿预览各自提供快照，异步结果只写回对应的求值会话。 */
@Composable
fun ThemeScriptHost(
    snapshot: ThemePreferenceSnapshot = LocalThemePreferenceSnapshot.current,
    draft: ThemeScriptBundle? = null,
    viewport: ThemeScriptViewport,
    content: @Composable () -> Unit,
) {
    ThemeScriptSession(snapshot, draft, { viewport }, content)
}

@Composable
internal fun ThemeScriptSession(
    snapshot: ThemePreferenceSnapshot,
    draft: ThemeScriptBundle?,
    readViewport: ThemeViewportReader,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val dark = if (snapshot.useSystemTheme) isSystemInDarkTheme() else snapshot.themeMode == "dark"
    val uri = snapshot.values.string(ThemePreferenceValues.SCRIPT_URI_KEY)
    val preview = draft != null
    // 展示状态属于宿主会话；视口或草稿变化只提交新外观，不能移除正在编辑的输入节点。
    val targets = remember(uri, preview) {
        if (uri == null && !preview) null else ThemeRenderTargets(ThemeScriptState.Loading)
    }
    // 禁用脚本时不订阅视口、不创建设置快照和求值任务。下方内容始终留在同一组合位置。
    if (targets != null) {
        val scriptValues = LocalCaptureScriptValues.current ?: snapshot.values
        val settings = remember(scriptValues) { scriptValues.scriptSettings() }
        val prepared = remember(uri, preview) { ScriptPreparation() }
        val captureTime = LocalCaptureGifTime.current
        val viewportSource by rememberUpdatedState(readViewport)
        LaunchedEffect(uri, settings, colors, dark, draft, captureTime) {
            val session = ThemeEvaluationSession()
            var colorTokens: Map<String, String>? = null
            observeThemeViewport<ThemeScriptState>(read = { fields -> viewportSource(fields) }, evaluate = { viewport ->
                try {
                    val bundle = withContext(Dispatchers.IO) { prepared.bundle(context, uri, draft) }
                    val base = bundle.manifest.appearance
                    // 单个会话中只有视口变化时，无须反复格式化整张色表。
                    val tokens = colorTokens ?: themeColorTokens(applyThemePalette(colors, base.palette, dark)).also { colorTokens = it }
                    val input = ThemeScriptContext(
                        mode = if (dark) "dark" else "light",
                        appearance = base,
                        colors = tokens,
                        settings = settings,
                        viewport = viewport,
                    )
                    val evaluated = ThemeScriptResolver.resolve(bundle, input, session)
                    val ready = withContext(Dispatchers.IO) {
                        prepared.render(context, bundle, evaluated, captureTime)
                    }
                    currentCoroutineContext().ensureActive()
                    ThemeViewportResult(ready, evaluated.viewportReads)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    currentCoroutineContext().ensureActive()
                    AppLogger.e("ThemeScript", "主题脚本求值失败", error)
                    val failure = ThemeScriptState.Failed(themeResourceErrorMessage(error).take(4096),
                        (error as? com.ai.assistance.operit.core.theme.studio.ThemeScriptFailure)?.diagnostic)
                    // 失败的脚本没有完整的读取记录，下一次环境变化仍允许重新求值。
                    ThemeViewportResult(failure, ThemeViewportReads.All)
                }
            }, publish = targets::publish)
        }
    }
    val palette = targets?.palette
    val globalText = targets?.typography
    val baseTypography = MaterialTheme.typography
    val fonts = if (globalText?.family?.startsWith("asset:") == true) targets.fonts else emptyMap()
    val activeColors = remember(colors, palette, dark, globalText?.color) {
        if (palette == null || globalText == null) colors
        else applyThemeTextColors(applyThemePalette(colors, palette, dark), globalText)
    }
    val typography = remember(baseTypography, globalText, fonts) {
        if (globalText == null) baseTypography else applyThemeTypography(baseTypography, globalText, fonts)
    }
    val textColor = remember(globalText?.color) { globalText?.color?.let(::themeColor) }
    val stroke = remember(globalText?.stroke) { globalText?.stroke?.takeIf { it.width > 0f }?.resolved() }
    CompositionLocalProvider(
        LocalAdornmentClock provides rememberAdornmentClock(targets?.adornments),
        LocalThemeScriptState provides targets,
        LocalThemeTextStroke provides stroke,
        // 主题根不继承窗口默认黑色；生效色板已包含脚本声明的全局文字色。
        LocalContentColor provides activeColors.onBackground,
        LocalTextStyle provides (if (textColor == null) LocalTextStyle.current else LocalTextStyle.current.copy(color = textColor)),
    ) {
        MaterialTheme(colorScheme = activeColors, typography = typography) {
            Box { content() }
        }
    }
}

/** 参数来源仍是既有主题，排除资源位置和角色业务元数据。 */
fun themeScriptContext(
    values: ThemePreferenceValues,
    colors: ColorScheme,
    dark: Boolean,
    viewport: ThemeScriptViewport,
    appearance: ThemeScriptAppearance = ThemeScriptAppearance(1),
): ThemeScriptContext {
    return ThemeScriptContext(
        mode = if (dark) "dark" else "light",
        appearance = appearance,
        viewport = viewport,
        colors = themeColorTokens(applyThemePalette(colors, appearance.palette, dark)),
        settings = values.scriptSettings(),
    )
}
