package com.ai.assistance.operit.ui.features.management.settings.components.speech

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.WakeWordPreferences
import com.ai.assistance.operit.ui.common.oktoast.OKToast
import com.ai.assistance.operit.ui.features.management.settings.components.speech.workbench.*
import com.ai.assistance.operit.ui.main.components.LocalIsCurrentScreen
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.ai.assistance.operit.ui.features.management.settings.components.speech.workbench.SpeechSectionLabel
import com.ai.assistance.operit.ui.features.management.settings.components.speech.workbench.SpeechWakeAttachments

/** 使用原有唤醒配置键，按监听、识别方式、唤醒后行为和附件组织。 */
@Composable
fun WakeSettingsSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val isCurrentScreen = LocalIsCurrentScreen.current
    val prefs = remember { WakeWordPreferences(context.applicationContext) }
    val listening by prefs.alwaysListeningEnabledFlow.collectAsState(initial = WakeWordPreferences.DEFAULT_ALWAYS_LISTENING_ENABLED)
    val savedPhrase by prefs.literalDraftFlow.collectAsState(initial = null)
    val savedPattern by prefs.patternDraftFlow.collectAsState(initial = null)
    val regexEnabled by prefs.wakePhraseRegexEnabledFlow.collectAsState(initial = WakeWordPreferences.DEFAULT_WAKE_PHRASE_REGEX_ENABLED)
    val mode by prefs.wakeRecognitionModeFlow.collectAsState(initial = WakeWordPreferences.WakeRecognitionMode.STT)
    val templates by prefs.personalWakeTemplatesFlow.collectAsState(initial = emptyList())
    val savedTimeout by prefs.voiceCallInactivityTimeoutSecondsFlow.collectAsState(initial = null)
    val greetingEnabled by prefs.wakeGreetingEnabledFlow.collectAsState(initial = WakeWordPreferences.DEFAULT_WAKE_GREETING_ENABLED)
    val savedGreeting by prefs.wakeGreetingTextFlow.collectAsState(initial = null)
    val newChat by prefs.wakeCreateNewChatOnWakeEnabledFlow.collectAsState(initial = WakeWordPreferences.DEFAULT_WAKE_CREATE_NEW_CHAT_ON_WAKE_ENABLED)
    val savedGroup by prefs.autoNewChatGroupFlow.collectAsState(initial = null)
    val attachEnabled by prefs.voiceAutoAttachEnabledFlow.collectAsState(initial = WakeWordPreferences.DEFAULT_VOICE_AUTO_ATTACH_ENABLED)
    val attachItems by prefs.voiceAutoAttachItemsFlow.collectAsState(initial = WakeWordPreferences.getDefaultVoiceAutoAttachItems(context))
    val scope = rememberCoroutineScope()
    var enrollment by rememberSaveable { mutableStateOf(false) }

    fun save(action: suspend () -> Unit) {
        scope.launch {
            try {
                action()
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                AppLogger.e("WakeSettings", "保存唤醒设置失败", failure)
                OKToast.error(context, context.getString(R.string.speech_workbench_save_error, failure.localizedMessage.orEmpty()), OKToast.LENGTH_SHORT).show()
            }
        }
    }
    val listenPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) save { prefs.saveAlwaysListeningEnabled(true) }
        else OKToast.warning(context, context.getString(R.string.microphone_permission_denied_toast), OKToast.LENGTH_SHORT).show()
    }
    val enrollmentPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) enrollment = true
        else OKToast.warning(context, context.getString(R.string.microphone_permission_denied_toast), OKToast.LENGTH_SHORT).show()
    }
    if (savedPattern == null || savedPhrase == null || savedTimeout == null || savedGreeting == null || savedGroup == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    // 等实际配置到达再初始化输入，避免默认值闪回覆盖已发布的设置。
    val phrase = checkNotNull(savedPhrase)
    val pattern = checkNotNull(savedPattern)
    val colors = MaterialTheme.colorScheme
    var editPattern by remember { mutableStateOf(false) }
    val badRegex = stringResource(R.string.speech_workbench_regex_error)
    val timeoutHint = stringResource(R.string.voice_wakeup_inactivity_timeout_supporting)
    val empty = stringResource(R.string.sv_required)
    Column(modifier.fillMaxWidth()) {
        WakeToggle(Icons.Default.Mic, R.string.sv_listen, listening, stringResource(R.string.sv_listen_help)) { enabled ->
            if (enabled && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                listenPermission.launch(Manifest.permission.RECORD_AUDIO)
            } else save { prefs.saveAlwaysListeningEnabled(enabled) }
        }
        SpeechWorkbenchRow(stringResource(R.string.sv_assistant), stringResource(R.string.sv_system), {
            try { context.startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            catch (failure: Exception) {
                AppLogger.e("WakeSettings", "打开系统助手设置失败", failure)
                OKToast.error(context, context.getString(R.string.cannot_open_settings), OKToast.LENGTH_SHORT).show()
            }
        }, icon = Icons.Default.Smartphone)
        SpeechDivider()
        SpeechSectionLabel(stringResource(R.string.sv_method))
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp).clip(RoundedCornerShape(9.dp))
            .background(colors.surfaceContainer).padding(3.dp)) {
            listOf(WakeWordPreferences.WakeRecognitionMode.STT to R.string.voice_wakeup_phrase_label,
                WakeWordPreferences.WakeRecognitionMode.PERSONAL_TEMPLATE to R.string.sv_personal).forEach { (value, label) ->
                val shape = RoundedCornerShape(7.dp)
                Box(Modifier.weight(1f).clip(shape).then(if (value == mode) Modifier.background(colors.surfaceContainerHighest) else Modifier)
                    .clickable { save { prefs.saveWakeRecognitionMode(value) } }.heightIn(min = 40.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(label), fontSize = 13.sp, color = if (value == mode) colors.onSurface else colors.onSurfaceVariant)
                }
            }
        }
        if (mode == WakeWordPreferences.WakeRecognitionMode.STT) {
            if (!regexEnabled) SpeechProperty(stringResource(R.string.voice_wakeup_phrase_label), phrase,
                validate = { if (it.isBlank()) empty else null }) { value -> save { prefs.saveWakeInput(value, false) } }
            WakeToggle(Icons.Default.Code, R.string.sv_regex, regexEnabled) { checked ->
                if (checked) editPattern = true else save { prefs.saveWakeInput(phrase, false) }
            }
            if (regexEnabled) SpeechAttribute(stringResource(R.string.voice_wakeup_regex_title), pattern, icon = Icons.Default.Edit) { editPattern = true }
            if (editPattern) SpeechTextDialog(stringResource(R.string.voice_wakeup_regex_title), pattern, { editPattern = false },
                placeholder = stringResource(R.string.sv_regex_example), multiline = true,
                validate = { if (validSpeechExpression(it)) null else badRegex }) { value -> save { prefs.saveWakeInput(value, true) } }
            Text(stringResource(R.string.speech_workbench_wake_local_hint), Modifier.padding(vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        } else {
            SpeechWorkbenchRow(stringResource(R.string.sv_enroll), stringResource(R.string.sv_samples, templates.size), {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) enrollment = true
                else enrollmentPermission.launch(Manifest.permission.RECORD_AUDIO)
            }, icon = Icons.Default.Mic)
            if (templates.isNotEmpty()) TextButton(onClick = { save { prefs.savePersonalWakeTemplates(emptyList()) } }) {
                Text(stringResource(R.string.voice_wakeup_personal_clear), color = colors.error)
            }
        }
        SpeechDivider()
        SpeechSectionLabel(stringResource(R.string.sv_after))
        WakeToggle(Icons.Default.RecordVoiceOver, R.string.sv_greet, greetingEnabled) { save { prefs.saveWakeGreetingEnabled(it) } }
        if (greetingEnabled) SpeechProperty(stringResource(R.string.sv_reply), checkNotNull(savedGreeting), multiline = true) { value ->
            save { prefs.saveWakeGreetingText(value) }
        }
        WakeToggle(Icons.Default.Add, R.string.sv_new_chat, newChat) { save { prefs.saveWakeCreateNewChatOnWakeEnabled(it) } }
        if (newChat) SpeechProperty(stringResource(R.string.voice_wakeup_auto_new_chat_group_label), checkNotNull(savedGroup)) { value ->
            save { prefs.saveAutoNewChatGroup(value) }
        }
        SpeechProperty(stringResource(R.string.sv_timeout), savedTimeout.toString(), keyboardType = KeyboardType.Number,
            hint = timeoutHint, validate = { if (it.toIntOrNull()?.let { n -> n in 1..600 } == true) null else timeoutHint }) { value ->
            save { prefs.saveVoiceCallInactivityTimeoutSeconds(value.toInt()) }
        }
        SpeechDivider()
        SpeechSectionLabel(stringResource(R.string.voice_keyword_attachments_title))
        WakeToggle(Icons.Default.AttachFile, R.string.voice_keyword_attachments_enabled_title, attachEnabled,
            stringResource(R.string.voice_keyword_attachments_enabled_desc)) { save { prefs.saveVoiceAutoAttachEnabled(it) } }
        if (attachEnabled) SpeechWakeAttachments(attachItems) { updated -> save { prefs.saveVoiceAutoAttachItems(updated) } }
    }
    if (enrollment && isCurrentScreen) PersonalWakeEnrollmentDialog(prefs, { enrollment = false }, phrase)
}

@Composable
private fun WakeToggle(icon: ImageVector, label: Int, checked: Boolean, hint: String = "", update: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = update).heightIn(min = 52.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
        Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(stringResource(label), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
            if (hint.isNotEmpty()) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onCheckedChange = null)
    }
}
