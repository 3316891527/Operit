package com.ai.assistance.operit.ui.theme.script

import com.ai.assistance.operit.data.theme.studio.LocalThemeUpgrade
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.ai.assistance.operit.data.theme.script.ThemeScriptAppearance
import com.ai.assistance.operit.data.theme.script.ThemeScriptContext
import com.ai.assistance.operit.data.theme.script.ThemeScriptViewport
import com.ai.assistance.operit.data.theme.script.ThemeTextDecorators
import com.ai.assistance.operit.data.preferences.ThemePreferenceSnapshot
import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundleStore
import com.ai.assistance.operit.ui.theme.LocalThemePreferenceSnapshot
import com.ai.assistance.operit.util.logging.AppLogger
import java.io.File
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
    ) : ThemeScriptState {
        val adornmentPaths = adornments.preparePaths()
    }
    data class Failed(
        val message: String,
        val diagnostic: com.ai.assistance.operit.data.theme.script.authoring.ThemeSourceDiagnostic? = null,
    ) : ThemeScriptState
}

internal val LocalCaptureScriptValues = compositionLocalOf<ThemePreferenceValues?> { null }
internal val LocalCaptureGifTime = compositionLocalOf<Int?> { null }
internal val LocalThemeScriptState = compositionLocalOf<ThemeScriptState> { ThemeScriptState.Disabled }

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
    var state by remember(uri, preview) {
        mutableStateOf<ThemeScriptState>(if (uri == null && draft == null) ThemeScriptState.Disabled else ThemeScriptState.Loading)
    }
    // 禁用脚本时不订阅视口、不创建设置快照和求值任务。下方内容始终留在同一组合位置。
    if (uri != null || draft != null) {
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
                    val loaded = withContext(Dispatchers.IO) {
                        if (draft == null) prepared.load(context.filesDir, File(context.cacheDir, "theme-transfer"), requireNotNull(uri))
                        else {
                            ThemeScriptBundleStore.validate(draft)
                            prepared.loadDraft(draft, File(context.cacheDir, "theme-fonts"))
                        }
                    }
                    if (captureTime != null) withContext(Dispatchers.Default) {
                        loaded.images.values.filterIsInstance<ThemeGif>().distinct().forEach { it.freezeAt(captureTime) }
                    }
                    val base = loaded.bundle.manifest.appearance
                    // 单个会话中只有视口变化时，无须反复格式化整张色表。
                    val tokens = colorTokens ?: themeColorTokens(applyThemePalette(colors, base.palette, dark)).also { colorTokens = it }
                    val input = ThemeScriptContext(
                        mode = if (dark) "dark" else "light",
                        appearance = base,
                        colors = tokens,
                        settings = settings,
                        viewport = viewport,
                    )
                    val evaluated = ThemeScriptResolver.resolve(loaded.bundle, input, session)
                    ThemeScriptAssets.validateAppearance(evaluated.appearance, loaded.images)
                    // 把路径解析留在后台线程，长路径不会在滚动或切换状态时重新创建。
                    val ready = withContext(Dispatchers.Default) {
                        ThemeScriptState.Ready(evaluated.appearance, loaded.images, evaluated.textDecorators, evaluated.adornments)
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
            }) { state = it }
        }
    }
    val ready = state as? ThemeScriptState.Ready
    val activeColors = if (ready == null) colors else applyThemeTextColors(applyThemePalette(colors, ready.appearance.palette, dark), ready.appearance.typography)
    val typography = if (ready == null) MaterialTheme.typography else applyThemeTypography(MaterialTheme.typography, ready.appearance.typography, ready.images)
    val textColor = ready?.appearance?.typography?.color?.let(::themeColor)
    CompositionLocalProvider(
        LocalAdornmentClock provides rememberAdornmentClock(ready?.adornments),
        LocalThemeScriptState provides state,
        LocalThemeTextStroke provides ready?.appearance?.typography?.stroke?.takeIf { it.width > 0f }?.resolved(),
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

private data class PreparedScript(val bundle: ThemeScriptBundle, val images: Map<String, ThemeScriptImage>)

private class ScriptPreparation {
    private var loaded: PreparedScript? = null

    @Synchronized
    fun loadDraft(bundle: ThemeScriptBundle, fontDirectory: File): PreparedScript {
        val previous = loaded
        return PreparedScript(bundle, ThemeScriptAssets.prepare(bundle, fontDirectory, previous?.bundle, previous?.images.orEmpty())).also { loaded = it }
    }

    @Synchronized
    fun load(filesDir: File, previewRoot: File, reference: String): PreparedScript {
        loaded?.let { return it }
        val file = LocalThemeUpgrade.appliedFile(filesDir, reference, previewRoot)
        val bundle = ThemeScriptBundleStore.read(file)
        return PreparedScript(bundle, ThemeScriptAssets.prepare(bundle, File(previewRoot.parentFile, "theme-fonts"))).also { loaded = it }
    }
}
