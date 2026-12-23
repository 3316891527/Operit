package com.ai.assistance.operit.ui.features.management.settings.components.speech.workbench

import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.ui.theme.script.ThemeScriptButton as Button
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.WakeWordPreferences.VoiceAutoAttachItem
import com.ai.assistance.operit.data.preferences.WakeWordPreferences.VoiceAutoAttachType
import com.ai.assistance.operit.ui.features.management.settings.components.speech.CompactSwitchRow
import java.util.UUID

/** 保留附件项目、启用状态和关键词，只调整设置页的选择与编辑方式。 */
@Composable
internal fun SpeechWakeAttachments(items: List<VoiceAutoAttachItem>, onChange: (List<VoiceAutoAttachItem>) -> Unit) {
    val context = LocalContext.current
    var editingId by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    val missing = VoiceAutoAttachType.values().filter { type -> items.none { it.type == type } }
    var open by remember { mutableStateOf(false) }
    SpeechWorkbenchRow(stringResource(R.string.sv_keywords), stringResource(R.string.sv_count, items.size), { open = true }, icon = Icons.Default.Tune)
    if (!open) return
    if (editingId == null && !adding) SpeechWorkbenchSheet(stringResource(R.string.sv_keywords), { open = false }) {
        items.forEach { item ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                SpeechWorkbenchRow(stringResource(item.type.titleRes()), "", { editingId = item.id },
                    description = item.keywords.ifBlank { stringResource(R.string.not_set) }, modifier = Modifier.weight(1f),
                    icon = when (item.type) {
                        VoiceAutoAttachType.SCREEN_OCR -> Icons.Default.ScreenshotMonitor
                        VoiceAutoAttachType.NOTIFICATIONS -> Icons.Default.Notifications
                        VoiceAutoAttachType.LOCATION -> Icons.Default.LocationOn
                        VoiceAutoAttachType.TIME -> Icons.Default.Schedule
                    })
                Switch(checked = item.enabled, onCheckedChange = { checked ->
                    onChange(items.map { if (it.id == item.id) it.copy(enabled = checked) else it })
                })
            }
        }
        if (missing.isNotEmpty()) Button(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.sv_add_rule))
        }
    }
    var pending by remember { mutableStateOf<VoiceAutoAttachItem?>(null) }
    val editing = pending ?: items.firstOrNull { it.id == editingId }
    fun exitEditor() { editingId = null; pending = null }
    if (editing != null) {
        var enabled by remember(editing.id) { mutableStateOf(editing.enabled) }
        var keywords by remember(editing.id) { mutableStateOf(editing.keywords) }
        SpeechWorkbenchSheet(stringResource(editing.type.titleRes()), ::exitEditor) {
            CompactSwitchRow(title = stringResource(R.string.voice_keyword_attachments_enabled_title), description = "", checked = enabled, onCheckedChange = { enabled = it })
            SpeechWorkbenchField(stringResource(R.string.speech_workbench_attachment_keywords), keywords, { keywords = it }, multiline = true, hint = stringResource(R.string.voice_keyword_attachments_keyword_supporting))
            SpeechActions(::exitEditor, !enabled || keywords.isNotBlank(), {
                val updated = editing.copy(enabled = enabled, keywords = keywords)
                onChange(if (pending != null) items + updated else items.map { if (it.id == editing.id) updated else it })
                exitEditor()
            })
            if (pending == null) TextButton(onClick = { onChange(items.filterNot { it.id == editing.id }); exitEditor() }) {
                Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
            }
        }
    }
    if (adding) SpeechChoicePanel(
        title = stringResource(R.string.voice_keyword_attachments_add_item_title),
        choices = missing.map { SpeechChoice(it.name, context.getString(it.titleRes())) },
        selected = "",
        onSelect = {
            val newItem = VoiceAutoAttachItem(id = UUID.randomUUID().toString(), type = VoiceAutoAttachType.valueOf(it), enabled = true, keywords = "")
            pending = newItem
            editingId = newItem.id
            adding = false
        },
        onDismiss = { adding = false },
    )
}

private fun VoiceAutoAttachType.titleRes(): Int = when (this) {
    VoiceAutoAttachType.SCREEN_OCR -> R.string.voice_keyword_attachments_screen_title
    VoiceAutoAttachType.NOTIFICATIONS -> R.string.voice_keyword_attachments_notifications_title
    VoiceAutoAttachType.LOCATION -> R.string.voice_keyword_attachments_location_title
    VoiceAutoAttachType.TIME -> R.string.voice_keyword_attachments_time_title
}
