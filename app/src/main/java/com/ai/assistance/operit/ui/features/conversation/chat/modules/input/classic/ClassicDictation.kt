package com.ai.assistance.operit.ui.features.conversation.chat.modules.input.classic

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.speech.audio.VoiceMessageRecorder
import com.ai.assistance.operit.api.speech.stt.transcribeVoiceMessage
import com.ai.assistance.operit.ui.common.oktoast.OKToast
import com.ai.assistance.operit.ui.features.conversation.chat.modules.voice.VoiceRecordingInterruptionEffect
import com.ai.assistance.operit.ui.features.conversation.chat.viewmodel.ChatViewModel
import com.ai.assistance.operit.ui.features.conversation.workspace.hub.WorkspaceHubPage
import com.ai.assistance.operit.ui.main.components.LocalIsCurrentScreen
import com.ai.assistance.operit.ui.theme.LocalIsThemePagePreview
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive

/** 转写替换选区，保留光标两侧文本和提及标注，不提交消息。 */
internal fun TextFieldValue.insertDictation(text: String): TextFieldValue {
    val start = selection.min
    val end = selection.max
    val result = buildAnnotatedString {
        append(annotatedString.subSequence(0, start))
        append(text)
        append(annotatedString.subSequence(end, annotatedString.length))
    }
    return TextFieldValue(result, TextRange(start + text.length))
}

internal class ClassicDictation(
    val start: () -> Unit,
    val active: Boolean,
    val seconds: Int,
    val recognizing: Boolean,
    val finish: () -> Unit,
    val cancel: () -> Unit,
)

@Composable
internal fun rememberClassicDictation(
    viewModel: ChatViewModel,
    onChange: (TextFieldValue) -> Unit,
): ClassicDictation? {
    val page by viewModel.workspaceHubPage.collectAsState()
    if (LocalIsThemePagePreview.current || !LocalIsCurrentScreen.current || page != WorkspaceHubPage.CHAT) return null
    val context = LocalContext.current
    val chatId by viewModel.currentChatId.collectAsState()
    val latestChange by rememberUpdatedState(onChange)
    return key(chatId) {
        var session by remember { mutableStateOf<VoiceMessageRecorder?>(null) }
        var seconds by remember { mutableIntStateOf(0) }
        var recognizing by remember { mutableStateOf(false) }
        val origin = chatId
        fun startRecording() {
            if (viewModel.currentChatId.value != origin || session != null || viewModel.workspaceHubPage.value != WorkspaceHubPage.CHAT) return
            seconds = 0
            recognizing = false
            session = VoiceMessageRecorder(context)
        }
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startRecording()
            else OKToast.warning(context, context.getString(R.string.voice_message_permission)).show()
        }
        val cancel: () -> Unit = {
            session?.cancel()
            session = null
        }
        session?.let { recorder ->
            VoiceRecordingInterruptionEffect(cancel)
            DisposableEffect(recorder) { onDispose { recorder.cancel() } }
            LaunchedEffect(recorder) {
                val draft = viewModel.userMessage.value
                try {
                    val recording = recorder.record { _, duration -> seconds = (duration / 1000).toInt() }
                    ensureActive()
                    if (session !== recorder) return@LaunchedEffect
                    recognizing = true
                    val text = transcribeVoiceMessage(context, recording).transcript
                    ensureActive()
                    if (session === recorder && viewModel.currentChatId.value == origin &&
                        viewModel.workspaceHubPage.value == WorkspaceHubPage.CHAT && viewModel.userMessage.value.text == draft.text
                    ) latestChange(draft.insertDictation(text))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    if (session === recorder) {
                        AppLogger.e("ClassicDictation", "语音转文字失败", failure)
                        val hint = if (recognizing) R.string.voice_message_stt_failed else R.string.voice_message_record_failed
                        OKToast.warning(context, failure.message ?: context.getString(hint)).show()
                    }
                } finally {
                    // 转写的音频从不交给消息持久化，识别完成或中途取消均删除临时录音。
                    recorder.cancel()
                    if (session === recorder) session = null
                }
            }
        }
        ClassicDictation(
            start = {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    startRecording()
                } else permission.launch(Manifest.permission.RECORD_AUDIO)
            },
            active = session != null, seconds = seconds, recognizing = recognizing,
            finish = { session?.finish() }, cancel = cancel,
        )
    }
}

@Composable
internal fun DictationControls(state: ClassicDictation) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = state.cancel) { Icon(Icons.Default.Close, stringResource(R.string.cancel)) }
        if (state.recognizing) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Text(stringResource(R.string.voice_message_transcribing), modifier = Modifier.padding(start = 10.dp))
        } else {
            Text(
                stringResource(if (state.seconds == 0) R.string.voice_message_preparing else R.string.voice_message_recording),
                modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            )
            Text("${state.seconds} / 60", style = MaterialTheme.typography.labelMedium)
            TextButton(onClick = state.finish) { Text(stringResource(R.string.voice_message_done)) }
        }
    }
}
