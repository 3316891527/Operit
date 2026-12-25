package com.ai.assistance.operit.ui.features.management.settings.screens.theme.studio

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.theme.studio.StudioCaptureQueue
import com.ai.assistance.operit.core.theme.studio.StudioFrameInput
import com.ai.assistance.operit.core.theme.studio.StudioNativePreview
import com.ai.assistance.operit.data.preferences.ThemePreferenceSnapshot
import com.ai.assistance.operit.ui.theme.LocalIsolatedThemeCapture
import com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.LocalThemePreviewUserName
import com.ai.assistance.operit.ui.theme.*
import com.ai.assistance.operit.ui.theme.script.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 只记录独立样例子树，不读取窗口像素，也不将预览绘制到实际聊天。 */
@Composable
internal fun StudioCaptureHost(queue: StudioCaptureQueue<StudioFrameInput, Bitmap> = StudioNativePreview.queue) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lease = remember(queue, lifecycle) { Any() }
    DisposableEffect(lease) {
        val observer = LifecycleEventObserver { _, _ ->
            if (lifecycle.currentState == Lifecycle.State.RESUMED) queue.attach(lease) else queue.detach(lease)
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            queue.detach(lease)
        }
    }
    val pending by queue.pending.collectAsState()
    val request = pending?.takeIf { it.host === lease } ?: return
    // 同一角色同一入口的下一版本也必须从 Loading 开始，不能复用上一帧的 Ready。
    key(request) { StudioCaptureScene(queue, request) }
}

@Composable
private fun StudioCaptureScene(
    queue: StudioCaptureQueue<StudioFrameInput, Bitmap>,
    request: StudioCaptureQueue.Request<StudioFrameInput, Bitmap>,
) {
    val input = request.input
    val context = LocalContext.current
    val snapshot = remember { ThemePreferenceSnapshot("studio-sample", values = input.isolatedValues()) }
    val colors = remember { resolveThemeColorScheme(context, snapshot) }
    val typography = remember {
        with(snapshot.values) { createCustomTypography(context, false, requiredString("font_type"),
            requiredString("system_font_name"), null, requiredFloat("font_scale")) }
    }
    val density = remember { Density(input.viewport.density, input.viewport.fontScale) }
    val layer = rememberGraphicsLayer()
    val drawn = remember { CompletableDeferred<Unit>() }
    CompositionLocalProvider(
        LocalThemePreferenceSnapshot provides snapshot,
        LocalIsThemePagePreview provides true,
        LocalThemePreviewUserName provides "User",
        LocalIsolatedThemeCapture provides true,
        LocalLiquidGlassBackdrop provides null,
        LocalWaterGlassState provides null,
        LocalDensity provides density,
    ) {
        MaterialTheme(colorScheme = colors, typography = typography) {
            ThemeScriptHost(snapshot, draft = input.bundle, viewport = input.viewport) {
                when (val state = LocalThemeScriptState.current) {
                    is ThemeScriptState.Failed -> LaunchedEffect(state) {
                        queue.fail(request, "RESULT_INVALID", "Native theme evaluation failed")
                    }
                    is ThemeScriptState.Ready -> {
                        Layout(
                            modifier = Modifier.clearAndSetSemantics {}.focusProperties { canFocus = false },
                            content = {
                                Box(Modifier.fillMaxSize().drawWithContent {
                                    if (!drawn.isCompleted && size.width.toInt() == input.widthPx && size.height.toInt() == input.heightPx) {
                                        layer.record { this@drawWithContent.drawContent() }
                                        drawn.complete(Unit)
                                    }
                                }) { SyntheticScene(input) }
                            },
                        ) { children, constraints ->
                            val scene = children.single().measure(Constraints.fixed(input.widthPx, input.heightPx))
                            layout(1.coerceIn(constraints.minWidth, constraints.maxWidth), 1.coerceIn(constraints.minHeight, constraints.maxHeight)) { scene.place(0, 0) }
                        }
                        LaunchedEffect(request) {
                            try {
                                drawn.await()
                                val captured = withContext(Dispatchers.Default) {
                                    layer.toImageBitmap().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
                                }
                                if (captured == null || captured.width != input.widthPx || captured.height != input.heightPx) {
                                    captured?.recycle()
                                    queue.fail(request, "PREVIEW_STALE", "Unexpected native frame size")
                                } else queue.complete(request, captured)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                queue.fail(request, "IMAGE_DELIVERY_FAILED", "Native frame unavailable")
                            }
                        }
                    }
                    else -> Unit
                }
            }
        }
    }
}

@Composable
private fun SyntheticScene(input: StudioFrameInput) {
    val background = MaterialTheme.colorScheme.background
    val content = themeScriptContentColor("background", MaterialTheme.colorScheme.onBackground)
    CompositionLocalProvider(LocalContentColor provides content) {
        Column(Modifier.fillMaxSize().background(background).themeScriptDecoration("background")) {
            StudioStatusBarPreview(input.mode == "dark")
            when (input.scene) {
                "chat" -> {
                    Column(Modifier.fillMaxWidth().weight(1f).padding(8.dp), verticalArrangement = Arrangement.Bottom) {
                        NativeMessageSample(true, stringResource(R.string.studio_preview_user_message), "Operit")
                        Spacer(Modifier.height(5.dp))
                        NativeMessageSample(false, stringResource(R.string.studio_preview_assistant_message), "Operit")
                    }
                    NativeInputSample(TextFieldValue(""), false)
                }
                "navigation" -> NativeSidebarSample("Operit")
                "components" -> NativeComponentSamples(null)
            }
        }
    }
}
