package com.ai.assistance.operit.ui.features.management.settings.components.speech.workbench

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences.TtsProfile
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton as IconButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptButton as Button

internal data class SpeechRule(val name: String, val pattern: String)
internal fun TtsProfile.namedRules() = cleanerRegexs.mapIndexedNotNull { index, pattern ->
    if (pattern.isBlank()) null else SpeechRule(cleanerNames.getOrNull(index).orEmpty(), pattern)
}
internal fun TtsProfile.withRules(rules: List<SpeechRule>) = copy(
    cleanerNames = rules.map { it.name.trim() }.dropLastWhile(String::isBlank),
    cleanerRegexs = rules.map { it.pattern },
)
internal fun validSpeechExpression(text: String): Boolean = text.isNotBlank() && runCatching { Regex(text) }.isSuccess

@Composable
internal fun SpeechRules(profile: TtsProfile, update: (TtsProfile) -> Unit) {
    val context = LocalContext.current
    val rules = profile.namedRules()
    var open by remember(profile.id) { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Int?>(null) }
    var templates by remember { mutableStateOf(false) }
    SpeechWorkbenchRow(stringResource(R.string.sv_rules), stringResource(R.string.sv_count, rules.size),
        { open = true }, icon = Icons.Default.CleaningServices)
    if (!open) return
    val examples = listOf(
        SpeechRule(stringResource(R.string.speech_services_tts_cleaner_template_asterisk), "\\*[^*]+\\*"),
        SpeechRule(stringResource(R.string.speech_services_tts_cleaner_template_double_asterisk), "\\*\\*[^*]+\\*\\*"),
        SpeechRule(stringResource(R.string.speech_services_tts_cleaner_template_parenthesis), "\\([^)]+\\)"),
        SpeechRule(stringResource(R.string.speech_services_tts_cleaner_template_chinese_parenthesis), "（[^）]+）"),
        SpeechRule(stringResource(R.string.speech_services_tts_cleaner_template_xml), "<[^>]+>"),
    )
    fun label(index: Int): String {
        val item = rules[index]
        return item.name.ifBlank { examples.find { it.pattern == item.pattern }?.name
            ?: context.getString(R.string.speech_workbench_rule_number, index + 1) }
    }
    val index = editing
    when {
        templates -> SpeechChoicePanel(stringResource(R.string.speech_services_tts_cleaner_template),
            examples.map { SpeechChoice(it.pattern, it.name, it.pattern) }, "",
            onSelect = { text ->
                if (rules.none { it.pattern == text }) update(profile.withRules(rules + SpeechRule("", text)))
                templates = false
            }, onDismiss = { templates = false })
        index != null -> {
            var name by remember(index) { mutableStateOf(if (index < 0) "" else label(index)) }
            var expression by remember(index) { mutableStateOf(rules.getOrNull(index)?.pattern.orEmpty()) }
            val valid = remember(expression) { validSpeechExpression(expression) }
            SpeechWorkbenchSheet(stringResource(if (index < 0) R.string.sv_add_rule else R.string.sv_edit_rule), { editing = null }) {
                SpeechWorkbenchField(stringResource(R.string.sv_rule_name), name, { name = it })
                SpeechWorkbenchField(stringResource(R.string.voice_wakeup_regex_title), expression, { expression = it },
                    multiline = true, error = if (valid || expression.isEmpty()) null else stringResource(R.string.speech_workbench_regex_error))
                SpeechActions({ editing = null }, valid && name.isNotBlank(), {
                    val item = SpeechRule(name.trim(), expression)
                    update(profile.withRules(rules.toMutableList().apply { if (index < 0) add(item) else set(index, item) }))
                    editing = null
                })
            }
        }
        else -> SpeechWorkbenchSheet(stringResource(R.string.sv_rules), { open = false }) {
            Text(stringResource(R.string.sv_rules_scope, profile.name), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            rules.forEachIndexed { i, item ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SpeechWorkbenchRow(label(i), "", { editing = i }, description = item.pattern, modifier = Modifier.weight(1f))
                    IconButton(onClick = { update(profile.withRules(rules.filterIndexed { n, _ -> n != i })) }) {
                        Icon(Icons.Default.Delete, stringResource(R.string.delete), Modifier.size(18.dp))
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(onClick = { templates = true }, modifier = Modifier.weight(.7f)) { Text(stringResource(R.string.speech_services_tts_cleaner_template)) }
                Button(onClick = { editing = -1 }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.sv_add_rule)) }
            }
        }
    }
}
