package com.ai.assistance.operit.ui.features.management.settings.components.speech.workbench

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.management.settings.components.speech.SpeechRecognitionPreview
import com.ai.assistance.operit.ui.theme.script.ThemeScriptButton as Button
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

@Composable
internal fun SpeechHomeHeader(tab: Int, enabled: Boolean, onTab: (Int) -> Unit, create: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.sv_title), Modifier.weight(1f), fontSize = 25.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
        if (tab != 2) Button(onClick = create, enabled = enabled, shape = RoundedCornerShape(9.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
            Icon(Icons.Default.Add, null, Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.sv_new), fontSize = 13.sp)
        }
    }
    SecondaryTabRow(selectedTabIndex = tab, containerColor = androidx.compose.ui.graphics.Color.Transparent) {
        listOf(R.string.speech_workbench_tab_tts, R.string.speech_workbench_tab_stt, R.string.voice_wakeup_section_title).forEachIndexed { i, label ->
            Tab(selected = tab == i, enabled = enabled, onClick = { onTab(i) }) {
                Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(when (i) {
                        0 -> Icons.AutoMirrored.Filled.VolumeUp
                        1 -> Icons.Default.Mic
                        else -> Icons.Default.RecordVoiceOver
                    }, null, Modifier.size(16.dp))
                    Text(stringResource(label), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
internal fun SpeechHome(
    current: SpeechEntry, entries: List<SpeechEntry>, form: SpeechForm,
    open: (SpeechEntry) -> Unit, switch: () -> Unit, create: () -> Unit, change: (SpeechForm) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val others = entries.filterNot { it.id == current.id }
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(if (current.tts) R.string.sv_current_tts else R.string.sv_current_stt), Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
        TextButton(onClick = switch, contentPadding = PaddingValues(horizontal = 4.dp)) {
            Text(stringResource(R.string.speech_workbench_switch))
            Icon(Icons.Default.KeyboardArrowDown, null, Modifier.size(16.dp))
        }
    }
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = colors.surface,
        border = BorderStroke(.7.dp, colors.outlineVariant.copy(alpha = .7f))) {
        Column(Modifier.padding(horizontal = 15.dp).padding(bottom = 6.dp)) {
            SpeechEntryRow(current) { open(current) }
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = .55f))
            SpeechPreview(form, compact = true)
        }
    }
    Spacer(Modifier.height(23.dp))
    SpeechSectionLabel(stringResource(R.string.sv_others), others.size.toString())
    if (others.isEmpty()) {
        Column(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.sv_only), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            TextButton(onClick = create) { Text(stringResource(R.string.sv_add)) }
        }
    }
    others.forEachIndexed { index, entry ->
        if (index != 0) HorizontalDivider(color = colors.outlineVariant.copy(alpha = .45f))
        SpeechEntryRow(entry) { open(entry) }
    }
    SpeechDivider()
    SpeechSectionLabel(stringResource(if (current.tts) R.string.sv_read_options else R.string.sv_listen_options))
    when (form) {
        is SpeechForm.Read -> {
            TtsAutoReadSetting()
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = .45f))
            SpeechRules(form.draft.profile) { change(SpeechForm.Read(form.draft.copy(profile = it))) }
        }
        is SpeechForm.Listen -> {
            val local = form.profile.serviceType.onDevice
            var info by remember { mutableStateOf(false) }
            SpeechWorkbenchRow(stringResource(R.string.sv_dictation),
                stringResource(if (local) R.string.sv_stream else R.string.sv_chunk),
                { info = true }, icon = Icons.Default.Mic)
            if (info) SpeechWorkbenchSheet(stringResource(R.string.sv_dictation), { info = false }) {
                Text(stringResource(if (local) R.string.sv_stream_info else R.string.sv_chunk_info), color = MaterialTheme.colorScheme.onSurface)
                Text(stringResource(R.string.sv_test_info), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun SpeechPreview(form: SpeechForm, compact: Boolean) {
    if (!form.ready()) {
        if (compact) Text(stringResource(R.string.sv_incomplete), Modifier.padding(vertical = 12.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    key(form.id, form.type) {
        when (form) {
            is SpeechForm.Read -> SpeechSynthesisTestSection(form.draft, compact)
            is SpeechForm.Listen -> SpeechRecognitionPreview(form.id, form.profile.serviceType, form.profile.httpConfig, compact = compact)
        }
    }
}

@Composable
internal fun SpeechDetails(
    form: SpeechForm, added: Set<String>, current: Boolean, replacing: Boolean, changedType: Boolean, busy: Boolean, pending: Boolean,
    invalidName: String?, activate: () -> Unit, change: (SpeechForm) -> Unit, commit: (Boolean) -> Unit,
) {
    val creating = form.id.isEmpty()
    val staged = creating || replacing
    var asCurrent by remember { mutableStateOf(true) }
    Row(Modifier.fillMaxWidth().heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SpeechMark(form.type, 28.dp)
        val heading = when {
            replacing && changedType -> stringResource(R.string.sv_replace)
            creating -> stringResource(if (form is SpeechForm.Read) R.string.sv_new_tts else R.string.sv_new_stt)
            else -> form.name
        }
        Text(heading, Modifier.weight(1f), fontSize = 21.sp, maxLines = 2,
            fontWeight = FontWeight.SemiBold, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface)
        if (!staged) {
            if (current) {
                Icon(Icons.Default.Check, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.sv_active), fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
            } else TextButton(onClick = activate, enabled = !busy) { Text(stringResource(R.string.sv_activate)) }
        }
    }
    Spacer(Modifier.height(12.dp))
    if (staged) SpeechWorkbenchField(stringResource(R.string.sv_name), form.name,
        { change(form.renamed(it)) }, enabled = !busy, error = invalidName)
    when (form) {
        is SpeechForm.Read -> TtsProfileEditor(form.draft, added) { change(SpeechForm.Read(it)) }
        is SpeechForm.Listen -> SttProfileEditor(form.profile, added) { change(SpeechForm.Listen(it)) }
    }
    SpeechDivider()
    SpeechSectionLabel(stringResource(if (form is SpeechForm.Read) R.string.sv_audition else R.string.sv_recognition))
    SpeechPreview(form, compact = false)
    Spacer(Modifier.height(16.dp))
    if (!form.ready()) Text(stringResource(R.string.sv_incomplete), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (staged) {
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (creating) Row(Modifier.weight(1f).toggleable(asCurrent, role = Role.Switch, enabled = !busy,
                onValueChange = { asCurrent = it }), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Switch(asCurrent, onCheckedChange = null, enabled = !busy)
                Text(stringResource(R.string.sv_activate), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
            }
            Button(onClick = { commit(asCurrent) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(9.dp),
                enabled = !busy && invalidName == null && form.ready(), contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text(stringResource(if (creating) R.string.sv_create else R.string.sv_save_changes))
            }
        }
    } else Text(stringResource(if (pending) R.string.speech_workbench_saving else R.string.speech_workbench_saved),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
