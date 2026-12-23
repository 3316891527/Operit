package com.ai.assistance.operit.ui.features.conversation.chat.modules.input.classic

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.speech.stt.LiveDictation
import com.ai.assistance.operit.ui.common.oktoast.OKToast
import com.ai.assistance.operit.ui.features.conversation.chat.modules.voice.VoiceRecordingInterruptionEffect
import com.ai.assistance.operit.ui.features.conversation.chat.viewmodel.ChatViewModel
import com.ai.assistance.operit.ui.features.conversation.workspace.hub.WorkspaceHubPage
import com.ai.assistance.operit.ui.main.components.LocalIsCurrentScreen
import com.ai.assistance.operit.ui.theme.LocalIsThemePagePreview
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.CancellationException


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

/** 每次从原选区生成新假设，键入、移动光标或外部改稿后不再接管。 */
internal class DictationDraft(val original: TextFieldValue) {
    var expected = original
        private set

    fun matches(value: TextFieldValue): Boolean =
        value.annotatedString == expected.annotatedString && value.selection == expected.selection

    fun replace(text: String): TextFieldValue {
        expected = original.insertDictation(text)
        return expected
    }
}

internal class ClassicDictation(
    val session: LiveDictation?,
    val start: () -> Unit,
    val detach: () -> Unit,
) {
    val active get() = session != null
}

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
    return key(viewModel, chatId) {
        var session by remember { mutableStateOf<LiveDictation?>(null) }
        val origin = chatId
        fun currentChat() = viewModel.currentChatId.value == origin && viewModel.workspaceHubPage.value == WorkspaceHubPage.CHAT
        fun startRecording() {
            if (currentChat() && session == null) session = LiveDictation()
        }
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startRecording()
            else OKToast.warning(context, context.getString(R.string.voice_message_permission)).show()
        }
        session?.let { current ->
            val draft = remember(current) { DictationDraft(viewModel.userMessage.value) }
            VoiceRecordingInterruptionEffect {
                if (session === current) {
                    session = null
                    if (currentChat() && draft.expected != draft.original && draft.matches(viewModel.userMessage.value)) {
                        latestChange(draft.original)
                    }
                }
            }
            LaunchedEffect(current) {
                try {
                    current.listen(context.applicationContext) { text ->
                        if (session === current && currentChat() && draft.matches(viewModel.userMessage.value)) {
                            latestChange(draft.replace(text))
                        } else if (session === current) {
                            session = null
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    if (session === current && currentChat()) {
                        AppLogger.e("ClassicDictation", "语音转文字失败", failure)
                        OKToast.warning(context, failure.message ?: context.getString(R.string.voice_message_stt_failed)).show()
                    }
                } finally {
                    if (session === current) session = null
                }
            }
        }
        ClassicDictation(
            session = session,
            start = {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    startRecording()
                } else permission.launch(Manifest.permission.RECORD_AUDIO)
            },
            detach = { session = null },
        )
    }
}

/** 音量只重绘麦克风；外圈跟随说话强度扩张，静音时收回，不做定时循环动画。 */
@Composable
internal fun DictationMicrophone(
    session: LiveDictation?, enabled: Boolean, onStart: () -> Unit, modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val stopping = session?.stopping?.collectAsState()?.value == true
    ThemeScriptIconButton(
        onClick = { if (session == null) onStart() else session.finish() },
        enabled = !stopping && (session != null || enabled), modifier = modifier,
    ) {
        when {
            session == null -> Icon(
                Icons.Default.Mic, stringResource(R.string.voice_message_transcribe),
                Modifier.size(20.dp), tint = colors.onSurfaceVariant,
            )
            stopping -> {
                val label = stringResource(R.string.voice_message_transcribing)
                CircularProgressIndicator(Modifier.size(20.dp).semantics { contentDescription = label }, strokeWidth = 2.dp)
            }
            else -> {
                val level by session.level.collectAsState()
                val envelope by animateFloatAsState(level, spring(stiffness = 900f), label = "dictation.volume")
                val trail by animateFloatAsState(level, spring(stiffness = 180f), label = "dictation.wave")
                Box(
                    Modifier.size(34.dp).drawBehind {
                        val radius = size.minDimension / 2f
                        val strength = (envelope * 1.6f).coerceIn(0f, 1f)
                        val wave = (trail * 1.6f).coerceIn(0f, 1f)
                        drawCircle(colors.primary.copy(alpha = .14f + .24f * wave), radius * (.72f + .28f * wave))
                        drawCircle(colors.primary.copy(alpha = .38f), radius * (.68f + .22f * strength))
                        drawCircle(colors.primary, radius * .68f)
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.Mic, stringResource(R.string.voice_message_done), Modifier.size(18.dp), tint = colors.onPrimary)
                }
            }
        }
    }
}
