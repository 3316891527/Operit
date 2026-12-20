package com.ai.assistance.operit.ui.features.management.settings.model

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.config.model.ApiProviderType
import com.ai.assistance.operit.data.config.model.ModelConfigData
import com.ai.assistance.operit.data.config.model.ModelConfigDefaults
import com.ai.assistance.operit.data.config.model.RequestOverrides
import com.ai.assistance.operit.data.config.model.forModel
import com.ai.assistance.operit.data.config.model.overridesFor
import com.ai.assistance.operit.data.config.model.parseRequestHeaders
import com.ai.assistance.operit.data.config.model.supportsModelClock
import com.ai.assistance.operit.data.config.model.validModelHeader
import com.ai.assistance.operit.data.config.model.withOverride
import com.ai.assistance.operit.ui.features.management.settings.contextsummary.formatSummaryNumber
import com.ai.assistance.operit.ui.features.management.settings.contextsummary.summaryThresholdPercent
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeOutlinedTextField as OutlinedTextField
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

private enum class Item(val title: Int) {
    STREAM(R.string.model_workspace_streaming), TOOLS(R.string.model_workspace_tool_call),
    IMAGE(R.string.model_workspace_images), AUDIO(R.string.model_workspace_audio), VIDEO(R.string.model_workspace_video),
    WINDOW(R.string.model_v51_context_window), MAX(R.string.settings_max_context_length),
    SUMMARY(R.string.model_v51_summary_auto), RATIO(R.string.model_v51_summary_ratio),
    COUNT(R.string.model_v51_summary_by_message), MESSAGES(R.string.settings_summary_message_count_threshold),
}

private fun Item.value(source: ModelConfigData): Any = when (this) {
    Item.STREAM -> source.enableStreamOutput
    Item.TOOLS -> source.enableToolCall
    Item.IMAGE -> source.enableDirectImageProcessing
    Item.AUDIO -> source.enableDirectAudioProcessing
    Item.VIDEO -> source.enableDirectVideoProcessing
    Item.WINDOW -> source.contextLength
    Item.MAX -> source.maxContextLength
    Item.SUMMARY -> source.enableSummary
    Item.RATIO -> source.summaryTokenThreshold
    Item.COUNT -> source.enableSummaryByMessageCount
    Item.MESSAGES -> source.summaryMessageCountThreshold
}
private fun Item.change(d: RequestOverrides, v: Any?): RequestOverrides = when (this) {
    Item.STREAM -> d.copy(stream = v as Boolean?)
    Item.TOOLS -> d.copy(tools = v as Boolean?)
    Item.IMAGE -> d.copy(images = v as Boolean?)
    Item.AUDIO -> d.copy(audio = v as Boolean?)
    Item.VIDEO -> d.copy(video = v as Boolean?)
    Item.WINDOW -> d.copy(context = v as Float?)
    Item.MAX -> d.copy(maximum = v as Float?)
    Item.SUMMARY -> d.copy(summary = v as Boolean?)
    Item.RATIO -> d.copy(threshold = v as Float?)
    Item.COUNT -> d.copy(byCount = v as Boolean?)
    Item.MESSAGES -> d.copy(messages = v as Int?)
}
private fun Item.number(value: Any): String = when {
    this == Item.RATIO -> summaryThresholdPercent(value as Float)
    value is Float -> formatSummaryNumber(value)
    else -> value.toString()
}
@Composable
private fun Item.label(value: Any): String = when {
    value is Boolean -> stringResource(if (value) R.string.enabled else R.string.disabled)
    this == Item.RATIO -> stringResource(R.string.model_v51_percent_value, number(value))
    value is Float -> number(value) + " K"
    else -> number(value)
}

@Composable
private fun OverrideLine(label: String, detail: String, inherited: Boolean, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick = open).heightIn(min = 46.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(label, Modifier.weight(1f), fontSize = 14.sp)
        Text(if (inherited) stringResource(R.string.mo_inherited, detail) else detail,
            Modifier.widthIn(max = 144.dp), fontSize = 13.sp,
            color = if (inherited) colors.onSurfaceVariant else colors.primary)
        Icon(Icons.Default.ChevronRight, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
    }
}

@Composable
private fun OverrideChoice(label: String, selected: Boolean, detail: String? = null, choose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(11.dp)
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(shape)
            .border(1.dp, if (selected) colors.primary else colors.outlineVariant, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = choose)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(label, Modifier.weight(1f), fontSize = 14.sp,
            color = if (selected) colors.primary else colors.onSurface)
        if (detail != null) {
            Text(detail, Modifier.widthIn(max = 106.dp)
                .background(colors.surfaceContainerHigh, RoundedCornerShape(6.dp))
                .padding(horizontal = 7.dp, vertical = 3.dp),
                fontSize = 12.sp, color = colors.onSurfaceVariant)
        }
        Icon(
            if (selected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = if (selected) colors.primary else colors.outline,
        )
    }
}

@Composable
internal fun ModelOverrideDialog(
    source: ModelConfigData, model: String, saving: Boolean, close: () -> Unit, save: (RequestOverrides) -> Unit,
) {
    var draft by remember(source, model) { mutableStateOf(source.overridesFor(model)) }
    val effective = remember(draft, source, model) { source.withOverride(model, draft).forModel(model) }
    val clock = remember(source, model) { source.supportsModelClock(model) }
    val media = source.apiProviderType !in setOf(ApiProviderType.OPENAI_CODEX, ApiProviderType.ANTIGRAVITY)
    var selected by remember { mutableStateOf<Item?>(null) }
    var headers by remember { mutableStateOf(false) }
    var reset by remember { mutableStateOf(false) }
    val item = selected
    if (item != null) {
        val base = item.value(source)
        val inherited = item.change(draft, null) == draft
        val back: () -> Unit = { selected = null }
        val choose: (Any?) -> Unit = { draft = item.change(draft, it); back() }
        ModelWorkspaceDialog(stringResource(item.title), close, onBack = back) {
            if (base is Boolean) {
                // 默认值只是继承选项的说明；显式开关与默认值相同时仍然只选中一项。
                Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OverrideChoice(stringResource(R.string.mo_inherit), inherited, item.label(base)) { choose(null) }
                    val enabled = item.value(effective) == true
                    OverrideChoice(stringResource(R.string.mo_on), !inherited && enabled) { choose(true) }
                    OverrideChoice(stringResource(R.string.mo_off), !inherited && !enabled) { choose(false) }
                }
            } else {
                WorkspaceOption(stringResource(R.string.mo_inherit), item.label(base), selected = inherited) { choose(null) }
                var text by remember(item) { mutableStateOf(item.number(item.value(effective))) }
                val value = text.trim().toFloatOrNull()?.takeIf { it.isFinite() && it > 0f }
                val parsed: Any? = when (item) {
                    Item.MESSAGES -> text.toIntOrNull()?.takeIf { it in 1..ModelConfigDefaults.MAX_SUMMARY_MESSAGE_COUNT_THRESHOLD }
                    Item.RATIO -> value?.takeIf { it < 100f && it / 100f > 0f }?.div(100f)
                    Item.WINDOW -> value?.takeIf { it <= effective.maxContextLength }
                    Item.MAX -> value?.takeIf { draft.context == null || it >= requireNotNull(draft.context) }
                    else -> null
                }
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), singleLine = true, isError = parsed == null,
                    label = { Text(stringResource(item.title) + when (item) {
                        Item.RATIO -> " (%)"
                        Item.MESSAGES -> " (1–${ModelConfigDefaults.MAX_SUMMARY_MESSAGE_COUNT_THRESHOLD})"
                        else -> " (K)"
                    }) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                if (parsed == null && value != null && (item == Item.WINDOW || item == Item.MAX)) {
                    Text(stringResource(R.string.model_workspace_summary_context_limit), color = MaterialTheme.colorScheme.error)
                }
                WorkspaceConfirm(parsed != null, back) { choose(parsed) }
            }
        }
        return
    }
    if (headers) {
        OverrideHeaders(source, draft.headers, close, { headers = false }) { draft = draft.copy(headers = it) }
        return
    }
    if (reset) {
        ModelWorkspaceDialog(stringResource(R.string.mo_reset), close, onBack = { reset = false }) {
            Text(stringResource(R.string.mo_reset_hint))
            WorkspaceConfirm(true, { reset = false }, stringResource(R.string.reset)) {
                draft = RequestOverrides(); reset = false
            }
        }
        return
    }
    ModelWorkspaceDialog(model, close, scrollable = false) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            WorkspaceSectionLabel(stringResource(R.string.model_workspace_capabilities),
                if (draft == RequestOverrides()) null else stringResource(R.string.reset)) { reset = true }
            val general = listOf(Item.STREAM, Item.TOOLS, Item.IMAGE) + if (media) listOf(Item.AUDIO, Item.VIDEO) else emptyList()
            general.forEach { row ->
                OverrideLine(stringResource(row.title), row.label(row.value(effective)), row.change(draft, null) == draft) { selected = row }
                WorkspaceDivider()
            }
            if (clock) CapabilityRow(ClockPath, stringResource(R.string.model_link_persistent_clock), draft.clock,
                { draft = draft.copy(clock = it) }, description = stringResource(R.string.model_link_persistent_clock_desc))
            Spacer(Modifier.height(10.dp))
            WorkspaceSectionLabel(stringResource(R.string.model_workspace_summary))
            val length = if (effective.enableMaxContextMode) effective.maxContextLength else effective.contextLength
            Text(if (effective.enableSummary) stringResource(R.string.model_v51_summary_trigger_at,
                formatSummaryNumber(length * effective.summaryTokenThreshold)) else stringResource(R.string.model_v51_summary_off),
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            val rows = buildList {
                add(Item.WINDOW); add(Item.MAX); add(Item.SUMMARY)
                if (effective.enableSummary) {
                    add(Item.RATIO); add(Item.COUNT)
                    if (effective.enableSummaryByMessageCount) add(Item.MESSAGES)
                }
            }
            rows.forEach { row ->
                OverrideLine(stringResource(row.title), row.label(row.value(effective)), row.change(draft, null) == draft) { selected = row }
                WorkspaceDivider()
            }
            val count = remember(effective.customHeaders) { parseRequestHeaders(effective.customHeaders).size }
            OverrideLine(stringResource(R.string.settings_custom_headers), stringResource(R.string.headers_configured_count, count),
                draft.headers.isEmpty()) { headers = true }
        }
        WorkspaceConfirm(!saving, close, stringResource(R.string.done)) { if (draft == source.overridesFor(model)) close() else save(draft) }
    }
}

@Composable
private fun OverrideHeaders(source: ModelConfigData, values: Map<String, String?>, close: () -> Unit,
    back: () -> Unit, set: (Map<String, String?>) -> Unit) {
    val base = remember(source.customHeaders) { parseRequestHeaders(source.customHeaders) }
    val names = (base.keys + values.keys).distinctBy { it.lowercase() }
    var editing by remember { mutableStateOf<String?>(null) }
    val name = editing
    if (name == null) {
        ModelWorkspaceDialog(stringResource(R.string.settings_custom_headers), close, onBack = back) {
            names.forEach { header ->
                val key = values.keys.firstOrNull { it.equals(header, true) }
                val label = when {
                    key == null -> R.string.mo_inherit
                    values[key] == null -> R.string.disabled
                    else -> R.string.enabled
                }
                WorkspaceLine(header, stringResource(label)) { editing = header }
            }
            TextButton(onClick = { editing = "" }) { Text(stringResource(R.string.headers_add_header)) }
        }
        return
    }
    val existing = values.keys.firstOrNull { it.equals(name, true) }
    var key by remember(name) { mutableStateOf(name) }
    var value by remember(name) { mutableStateOf(existing?.let { values[it] } ?: base[name].orEmpty()) }
    val trimmed = key.trim()
    val valid = validModelHeader(trimmed, value) &&
        (name.isNotEmpty() || names.none { it.equals(trimmed, true) })
    val done: () -> Unit = { editing = null }
    val rest = values.filterKeys { !it.equals(name, true) }
    ModelWorkspaceDialog(if (name.isEmpty()) stringResource(R.string.headers_add_header) else name, close, onBack = done) {
        if (name.isEmpty()) OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.headers_key_label)) })
        OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.headers_value_label)) })
        if (existing != null) TextButton(onClick = { set(rest); done() }) {
            Text(stringResource(if (name in base) R.string.mo_restore else R.string.delete))
        }
        if (name in base && (existing == null || values[existing] != null)) TextButton(onClick = {
            set(rest + (name to null)); done()
        }) { Text(stringResource(R.string.mo_hide)) }
        if (!valid && key.isNotEmpty()) Text(stringResource(R.string.mw_header_invalid), color = MaterialTheme.colorScheme.error)
        WorkspaceConfirm(valid, done) { set(rest + (trimmed to value)); done() }
    }
}
