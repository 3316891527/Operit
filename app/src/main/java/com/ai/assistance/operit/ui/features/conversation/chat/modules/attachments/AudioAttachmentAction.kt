package com.ai.assistance.operit.ui.features.conversation.chat.modules.attachments

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.speech.audio.AudioAttachmentRecorder
import com.ai.assistance.operit.core.chat.attachment.DraftRecording
import com.ai.assistance.operit.ui.common.oktoast.OKToast
import com.ai.assistance.operit.ui.features.conversation.chat.modules.voice.VoicePlaybackCoordinator
import com.ai.assistance.operit.ui.features.conversation.chat.modules.voice.VoiceRecordingInterruptionEffect
import com.ai.assistance.operit.ui.features.conversation.chat.modules.voice.VoiceRecordingLayer
import com.ai.assistance.operit.ui.features.conversation.chat.viewmodel.ChatViewModel
import com.ai.assistance.operit.ui.features.conversation.workspace.hub.WorkspaceHubPage
import com.ai.assistance.operit.ui.main.components.LocalIsCurrentScreen
import com.ai.assistance.operit.ui.theme.LocalIsThemePagePreview
import com.ai.assistance.operit.ui.theme.script.ComposerMenuMotion
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first

private class AudioRequest(val menu: ComposerMenuMotion, val accept: (DraftRecording) -> Boolean)

/** 权限和录制都归属发起请求的输入栏，不在短命的菜单弹窗里持有录音器。 */
@Composable
internal fun rememberAudioAttachmentAction(viewModel: ChatViewModel): (ComposerMenuMotion) -> Unit {
    val page by viewModel.workspaceHubPage.collectAsState()
    if (LocalIsThemePagePreview.current || !LocalIsCurrentScreen.current || page != WorkspaceHubPage.CHAT) return {}
    val context = LocalContext.current
    val chatId by viewModel.currentChatId.collectAsState()
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val window = LocalWindowInfo.current
    return key(viewModel, chatId) {
        val origin = chatId
        var pending by remember { mutableStateOf<AudioRequest?>(null) }
        var authorized by remember { mutableStateOf(false) }
        var active by remember { mutableStateOf<AudioRequest?>(null) }
        fun current() = viewModel.currentChatId.value == origin && viewModel.workspaceHubPage.value == WorkspaceHubPage.CHAT
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) {
                pending = null
                OKToast.warning(context, context.getString(R.string.voice_message_permission)).show()
            } else if (pending != null && current()) authorized = true
        }
        pending?.let { request ->
            DisposableEffect(lifecycle, request) {
                // 菜单尚在退出或权限结果未交付时离开应用，不在下次返回时自动开麦。
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_STOP && pending === request) {
                        pending = null
                        authorized = false
                    }
                }
                lifecycle.addObserver(observer)
                onDispose { lifecycle.removeObserver(observer) }
            }
            LaunchedEffect(request, authorized) {
                // 弹窗有独立焦点，须先完成退出动画，再判断宿主窗口是否可以采集。
                snapshotFlow { request.menu.mounted }.first { !it }
                if (!current() || pending !== request) return@LaunchedEffect
                if (!authorized && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
                    PackageManager.PERMISSION_GRANTED) {
                    permission.launch(Manifest.permission.RECORD_AUDIO)
                    return@LaunchedEffect
                }
                lifecycle.currentStateFlow.first { it == Lifecycle.State.RESUMED }
                snapshotFlow { window.isWindowFocused }.first { it }
                if (current() && pending === request && !request.menu.mounted &&
                    lifecycle.currentState == Lifecycle.State.RESUMED) active = request
                pending = null
                authorized = false
            }
        }
        active?.let { request ->
            key(request) {
                AudioRecordingSession(
                    accept = { active === request && current() && request.accept(it) },
                    dismiss = { if (active === request) active = null },
                )
            }
        }
        val start: (ComposerMenuMotion) -> Unit = { menu ->
            if (pending == null && active == null && current()) {
                focus.clearFocus()
                keyboard?.hide()
                VoicePlaybackCoordinator.stopCurrent?.invoke()
                pending = AudioRequest(menu, viewModel.captureRecordingTarget(origin))
            }
        }
        start
    }
}

@Composable
private fun AudioRecordingSession(accept: (DraftRecording) -> Boolean, dismiss: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val recorder = remember { AudioAttachmentRecorder() }
    var levels by remember { mutableStateOf(emptyList<Float>()) }
    var elapsed by remember { mutableLongStateOf(0L) }
    var finishing by remember { mutableStateOf(false) }
    var cancelled by remember { mutableStateOf(false) }
    var handedOff by remember { mutableStateOf(false) }
    fun cancel() {
        if (handedOff || cancelled) return
        cancelled = true
        recorder.cancel()
        dismiss()
    }
    VoiceRecordingInterruptionEffect(::cancel)
    DisposableEffect(view) {
        val previous = view.keepScreenOn
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = previous }
    }
    LaunchedEffect(recorder) {
        try {
            val result = recorder.record { level, time ->
                levels = (levels + level).takeLast(32)
                elapsed = time
            }
            currentCoroutineContext().ensureActive()
            // 手动完成和截止都只从这里交接一次。完成后浮层不再拥有文件。
            if (!cancelled) {
                handedOff = accept(DraftRecording(result.file, result.durationMs, result.waveform))
                if (!handedOff) {
                    OKToast.warning(context, context.getString(R.string.voice_message_record_failed)).show()
                } else if (!finishing) {
                    OKToast.info(context, context.getString(R.string.attachment_record_limit)).show()
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (!cancelled) {
                AppLogger.e("AudioAttachment", "录制音频附件失败", error)
                OKToast.warning(context, context.getString(R.string.voice_message_record_failed)).show()
            }
        } finally {
            if (!handedOff) recorder.cancel()
            dismiss()
        }
    }
    VoiceRecordingLayer {
        AudioAttachmentOverlay(levels, elapsed, finishing, ::cancel) {
            if (!finishing && !cancelled) {
                finishing = true
                recorder.finish()
            }
        }
    }
}
