package com.ai.assistance.operit.ui.features.management.settings.components.speech.workbench

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

internal enum class SpeechPanel { New, Search, Switch, Manage, Copy, Rename, Delete, Discard }

@Composable
internal fun SpeechSearch(
    readers: List<SpeechEntry>, listeners: List<SpeechEntry>, dismiss: () -> Unit, open: (SpeechEntry) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val results = (readers + listeners).filter { it.matches(query.trim()) }
    SpeechWorkbenchSheet(stringResource(R.string.sv_search), dismiss) {
        SpeechWorkbenchField(stringResource(R.string.search), query, { query = it }, placeholder = stringResource(R.string.sv_search_profiles))
        if (results.isEmpty()) Text(stringResource(R.string.speech_workbench_empty_choices), color = MaterialTheme.colorScheme.onSurface)
        results.groupBy { it.tts }.forEach { (tts, entries) ->
            Column {
                SpeechSectionLabel(stringResource(if (tts) R.string.speech_workbench_tab_tts else R.string.speech_workbench_tab_stt))
                entries.forEach { entry -> SpeechEntryRow(entry) { open(entry) } }
            }
        }
    }
}

@Composable
internal fun SpeechSwitch(
    entries: List<SpeechEntry>, activeId: String, busy: Boolean, error: String?,
    dismiss: () -> Unit, create: () -> Unit, select: (String) -> Unit,
) {
    SpeechWorkbenchSheet(stringResource(R.string.sv_switch), dismiss, dismissEnabled = !busy) {
        Column {
            entries.forEach { entry -> SpeechEntryRow(entry, entry.id == activeId) { if (!busy) select(entry.id) } }
        }
        if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
        TextButton(onClick = create, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Add, null)
            Text(stringResource(R.string.sv_add))
        }
    }
}

@Composable
internal fun SpeechManage(form: SpeechForm, canDelete: Boolean, dismiss: () -> Unit, show: (SpeechPanel?) -> Unit) {
    SpeechWorkbenchSheet(stringResource(R.string.sv_manage), dismiss) {
        Column {
            SpeechSectionLabel(form.name)
            SpeechWorkbenchRow(stringResource(R.string.rename), "", { show(SpeechPanel.Rename) }, icon = Icons.Default.Edit)
            SpeechWorkbenchRow(stringResource(R.string.sv_copy), "", { show(SpeechPanel.Copy) }, icon = Icons.Default.ContentCopy)
            SpeechWorkbenchRow(stringResource(R.string.sv_delete), "", { show(SpeechPanel.Delete) },
                enabled = canDelete, icon = Icons.Default.Delete,
                description = if (canDelete) "" else stringResource(R.string.speech_workbench_keep_one_profile))
        }
    }
}

@Composable
internal fun SpeechName(
    initial: String, copy: Boolean, reserved: List<String>, busy: Boolean, error: String?,
    dismiss: () -> Unit, confirm: (String) -> Unit,
) {
    var name by remember { mutableStateOf(initial) }
    val duplicate = name.trim() in reserved
    SpeechWorkbenchSheet(stringResource(if (copy) R.string.sv_copy else R.string.rename), dismiss, dismissEnabled = !busy) {
        SpeechWorkbenchField(stringResource(R.string.sv_name), name, { name = it }, enabled = !busy,
            error = if (duplicate) stringResource(R.string.sv_duplicate) else error)
        SpeechActions(dismiss, !busy && !duplicate && name.isNotBlank(), { confirm(name.trim()) })
    }
}

@Composable
internal fun SpeechDelete(
    form: SpeechForm, entries: List<SpeechEntry>, activeId: String, busy: Boolean, error: String?,
    dismiss: () -> Unit, confirm: (String?) -> Unit,
) {
    val active = form.id == activeId
    val others = entries.filterNot { it.id == form.id }
    var replacement by remember(form.id) { mutableStateOf<String?>(null) }
    SpeechWorkbenchSheet(stringResource(R.string.sv_delete), dismiss, dismissEnabled = !busy) {
        Text(stringResource(R.string.speech_services_profile_delete_message, form.name), color = MaterialTheme.colorScheme.onSurface)
        if (active) Column {
            SpeechSectionLabel(stringResource(R.string.sv_replacement))
            others.forEach { other -> SpeechEntryRow(other, other.id == replacement) { if (!busy) replacement = other.id } }
        }
        if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
        val valid = !active || others.any { it.id == replacement }
        SpeechActions(dismiss, !busy && others.isNotEmpty() && valid, { confirm(replacement) }, R.string.delete)
    }
}
