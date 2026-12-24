package com.ai.assistance.operit.ui.features.management.settings.components.speech

import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.ui.theme.script.ThemeScriptButton as Button

import com.ai.assistance.operit.ui.common.oktoast.OKToast

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Job
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.speech.wake.PersonalWakeEnrollment
import com.ai.assistance.operit.data.preferences.WakeWordPreferences
import com.ai.assistance.operit.ui.features.management.settings.components.speech.workbench.SpeechWorkbenchSheet
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 录制三次个人唤醒样本，全部完成后保存为现有模板格式。 */
@Composable
internal fun PersonalWakeEnrollmentDialog(wakePrefs: WakeWordPreferences, onDismiss: () -> Unit, phrase: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val samples = remember { mutableStateListOf<FloatArray>() }
    var recording by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) job?.cancel() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); job?.cancel() }
    }
    SpeechWorkbenchSheet(stringResource(R.string.sv_enroll), onDismiss, dismissEnabled = !saving) {
        Text(stringResource(R.string.sv_read_phrase, phrase), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        Text(stringResource(R.string.sv_samples, samples.size), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
        Row(Modifier.fillMaxWidth().height(36.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(3) { index ->
                val tint = if (index < samples.size) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    if (recording && index == samples.size) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                        val step = size.width / 16f
                        repeat(16) { i ->
                            val half = size.height * (.09f + .27f * kotlin.math.abs(kotlin.math.sin(i * .85f)))
                            val x = step * (i + .5f)
                            drawLine(tint, androidx.compose.ui.geometry.Offset(x, center.y - half),
                                androidx.compose.ui.geometry.Offset(x, center.y + half), step * .38f, androidx.compose.ui.graphics.StrokeCap.Round)
                        }
                    }
                }
            }
        }
        Button(enabled = !recording && !saving, modifier = Modifier.fillMaxWidth(), onClick = {
            if (samples.size < 3) {
                recording = true
                job = scope.launch {
                    try {
                        val sample = PersonalWakeEnrollment.recordOneTemplate(context)
                        if (sample != null) samples.add(sample)
                        else OKToast.warning(context, context.getString(R.string.voice_message_no_speech)).show()
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (error: Exception) {
                        AppLogger.e("PersonalWakeEnrollment", "录制唤醒模板失败", error)
                        OKToast.error(context, context.getString(R.string.recognition_error, error.message.orEmpty())).show()
                    } finally { recording = false }
                }
            } else {
                saving = true
                scope.launch {
                    try {
                        wakePrefs.savePersonalWakeTemplates(samples.map { WakeWordPreferences.PersonalWakeTemplate(features = it.toList()) })
                        onDismiss()
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (error: Exception) {
                        AppLogger.e("PersonalWakeEnrollment", "保存唤醒模板失败", error)
                        OKToast.error(context, context.getString(R.string.speech_workbench_save_error, error.message.orEmpty())).show()
                    } finally { saving = false }
                }
            }
        }) {
            Text(when {
                recording -> stringResource(R.string.voice_wakeup_personal_config_recording)
                samples.size == 3 -> stringResource(R.string.save)
                else -> stringResource(R.string.sv_record_step, samples.size + 1)
            })
        }
        if (samples.isNotEmpty() && !saving && !recording) TextButton(onClick = { samples.removeAt(samples.lastIndex) }) {
            Text(stringResource(R.string.sv_retake))
        }
    }
}
