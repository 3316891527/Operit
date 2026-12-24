package com.ai.assistance.operit.ui.features.management.settings.components.speech.workbench

import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.material.icons.filled.Edit
import androidx.compose.ui.Alignment
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton as IconButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.speech.tts.TtsService
import com.ai.assistance.operit.api.speech.tts.TtsServiceFactory
import com.ai.assistance.operit.ui.main.components.LocalIsCurrentScreen
import com.ai.assistance.operit.util.logging.AppLogger
import com.ai.assistance.operit.core.speech.text.TtsCleaner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.ai.assistance.operit.api.speech.runtime.SpeechServiceDisposal
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

private class SynthesisTestState {
    var service by mutableStateOf<TtsService?>(null)
    var preparing by mutableStateOf(false)
    var speaking by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var command: Job? = null
    var generation = 0

    fun release() {
        generation++
        val pending = command
        val retiring = service
        pending?.cancel()
        command = null
        service = null
        preparing = false
        speaking = false
        // 先解除界面引用，再在独立 IO 协程等待原生任务结束，禁止在滑块重组时等待推理锁。
        if (pending != null || retiring != null) SpeechServiceDisposal.submit("SpeechSynthesisTest") {
            try {
                pending?.join()
            } finally {
                retiring?.shutdown()
            }
        }
    }
}

/** 只在聚焦或键盘展开时请求一次。短屏容不下整张卡片时交给输入框保证光标可见。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SpeechPreviewImeEffect(
    listState: LazyListState,
    requester: BringIntoViewRequester,
    cardHeight: Int,
    ime: WindowInsets = WindowInsets.ime,
    target: WindowInsets = WindowInsets.imeAnimationTarget,
) {
    val density = LocalDensity.current
    val latestHeight by rememberUpdatedState(cardHeight)
    LaunchedEffect(listState, requester, density, ime, target) {
        snapshotFlow {
            val bottom = ime.getBottom(density)
            bottom > 0 && bottom == target.getBottom(density)
        }.collectLatest { expanded ->
            if (!expanded) return@collectLatest
            // 等待最终窗口尺寸参与测量，不绑定特定输入法的动画时长。
            withFrameNanos { }
            if (latestHeight in 1..listState.layoutInfo.viewportSize.height) requester.bringIntoView()
        }
    }
}

/** 试听拥有独立实例，配置变化、切换标签、离页和退到后台均结束本次播放。 */
@Composable
internal fun SpeechSynthesisTestSection(draft: TtsProfileDraft, compact: Boolean = false) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isCurrentScreen = LocalIsCurrentScreen.current
    val scope = rememberCoroutineScope()
    val defaultText = stringResource(R.string.speech_workbench_sample_text)
    var text by rememberSaveable(draft.profile.id) { mutableStateOf(defaultText) }
    val state = remember(draft) { SynthesisTestState() }
    val service = state.service
    LaunchedEffect(service) {
        service?.speakingStateFlow?.collect { state.speaking = it }
    }
    DisposableEffect(state, lifecycleOwner, isCurrentScreen) {
        if (!isCurrentScreen) state.release()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) state.release()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            state.release()
        }
    }
    var editing by remember { mutableStateOf(false) }
    val active = state.preparing || state.speaking
    Column {
        if (!compact) {
            Row(Modifier.fillMaxWidth().clickable(enabled = !active) { editing = true }.padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                Icon(Icons.Default.Edit, stringResource(R.string.edit), Modifier.size(17.dp), tint = MaterialTheme.colorScheme.onSurface)
            }
            HorizontalDivider()
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SpeechTransport(mic = false, active = active, enabled = isCurrentScreen && (active || text.isNotBlank()),
                modifier = Modifier.weight(1f),
                onClick = {
                    if (active) {
                        val playingService = state.service
                        state.generation++
                        val generation = state.generation
                        state.command?.cancel()
                        state.preparing = true
                        state.command = scope.launch {
                            try {
                                withContext(Dispatchers.IO) { playingService?.stop() }
                            } catch (failure: CancellationException) {
                                throw failure
                            } catch (failure: Exception) {
                                AppLogger.e("SpeechSynthesisTest", "停止试听失败", failure)
                                if (generation == state.generation) state.error = context.getString(R.string.tts_stop_error, failure.localizedMessage.orEmpty())
                            } finally {
                                if (generation == state.generation) state.release()
                            }
                        }
                    } else {
                        state.release()
                        state.error = null
                        state.preparing = true
                        val generation = state.generation
                        state.command = scope.launch {
                            try {
                                val profile = draft.toProfile()
                                val cleaned = TtsCleaner.clean(text, profile.cleanerRegexs).trim()
                                require(cleaned.isNotBlank()) { context.getString(R.string.tts_input_empty) }
                                val created = TtsServiceFactory.createVoiceService(context.applicationContext, profile)
                                state.service = created
                                check(created.initialize()) { context.getString(R.string.tts_init_failed) }
                                ensureActive()
                                check(created.speak(cleaned, interrupt = true, rate = profile.speechRate, pitch = profile.pitch)) { context.getString(R.string.tts_speak_failed) }
                            } catch (failure: CancellationException) {
                                throw failure
                            } catch (failure: Exception) {
                                AppLogger.e("SpeechSynthesisTest", "朗读试听失败", failure)
                                if (generation == state.generation) {
                                    state.error = failure.localizedMessage ?: failure.javaClass.simpleName
                                    state.release()
                                }
                            } finally {
                                if (generation == state.generation) state.preparing = false
                            }
                        }
                    }
                },
            )
            if (compact) IconButton(onClick = { editing = true }, enabled = !active) {
                Icon(Icons.Default.Edit, stringResource(R.string.tts_input_text), Modifier.size(17.dp))
            }
        }
        state.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    }
    if (editing) {
        var value by remember { mutableStateOf(text) }
        val dismiss = { editing = false }
        SpeechWorkbenchSheet(stringResource(R.string.sv_audition), dismiss, scrollable = false) {
            // 试听文本已移入对话框，键盘展开时仅滚动当前对话框，不挪动下层配置页。
            val list = rememberLazyListState()
            val requester = remember { BringIntoViewRequester() }
            var height by remember { mutableIntStateOf(0) }
            if (isCurrentScreen) SpeechPreviewImeEffect(list, requester, height)
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), state = list) {
                item {
                    SpeechWorkbenchField(stringResource(R.string.tts_input_text), value, { value = it },
                        modifier = Modifier.bringIntoViewRequester(requester).onSizeChanged { height = it.height },
                        multiline = true)
                }
            }
            SpeechActions(dismiss, value.isNotBlank(), { text = value; dismiss() })
        }
    }
}
