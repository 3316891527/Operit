package com.ai.assistance.operit.ui.features.management.settings.contextsummary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.config.FunctionalPrompts
import com.ai.assistance.operit.data.config.model.ModelConfigData
import com.ai.assistance.operit.data.config.model.ModelConfigDefaults
import com.ai.assistance.operit.data.config.model.ModelConfigSelection
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import com.ai.assistance.operit.data.preferences.FunctionalConfigManager
import com.ai.assistance.operit.data.preferences.ModelConfigManager
import com.ai.assistance.operit.ui.common.oktoast.OKToast
import com.ai.assistance.operit.ui.features.management.settings.DebouncedModelConfigAutoSaveEffect
import com.ai.assistance.operit.ui.features.management.settings.ModelConfigSaveCoordinator
import com.ai.assistance.operit.ui.features.management.settings.RegisterModelConfigSaveAction
import com.ai.assistance.operit.ui.features.management.settings.model.WorkspaceLine
import com.ai.assistance.operit.ui.features.management.settings.model.WorkspaceSectionLabel
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.util.android.LocaleUtils
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.roundToInt

private enum class SummaryEditor { WINDOW, MAXIMUM, RATIO, MESSAGE_COUNT, STRUCTURE, RULES, DIALOGUE_REVIEW }

private class ContextSummaryInputException(message: String) : IllegalArgumentException(message)

@Composable
fun ModelContextSummaryContent(
    config: ModelConfigData,
    configManager: ModelConfigManager,
    saveCoordinator: ModelConfigSaveCoordinator,
    showNotification: (String, OKToast.Kind) -> Unit,
) {
    val context = LocalContext.current
    val useEnglish = !LocaleUtils.usesChineseContent(context)
    val incoming = remember(config, useEnglish) { ContextSummaryDraft.from(config, useEnglish) }
    var draft by remember(config.id) { mutableStateOf(incoming) }
    var synchronizedDraft by remember(config.id) { mutableStateOf(incoming) }
    var editor by remember(config.id) { mutableStateOf<SummaryEditor?>(null) }
    val saveMutex = remember(config.id) { Mutex() }
    LaunchedEffect(incoming) {
        draft = draft.mergeUnedited(synchronizedDraft, incoming)
        synchronizedDraft = incoming
    }
    suspend fun persistCurrentDraft() {
        saveMutex.withLock {
            // 窗口和总结设置共用事务，排队期间以最新已确认草稿为准。
            val snapshot = draft
            if (snapshot == synchronizedDraft) return@withLock
            snapshot.validationError()?.let { throw ContextSummaryInputException(context.getString(it.messageResId)) }
            val saved = configManager.updateContextSummarySettings(
                configId = config.id,
                contextLength = requireNotNull(snapshot.contextLength.toFloatOrNull()),
                maxContextLength = requireNotNull(snapshot.maxContextLength.toFloatOrNull()),
                enableSummary = snapshot.enableSummary,
                summaryTokenThreshold = snapshot.thresholdPercent.toFloatOrNull()?.div(100f),
                enableSummaryByMessageCount = snapshot.byMessageCount,
                summaryMessageCountThreshold = snapshot.messageCount.toIntOrNull(),
                summaryCustomRules = snapshot.rules,
                summarySectionOverrides = FunctionalPrompts.buildSummarySectionOverrides(snapshot.sections, useEnglish),
                enablePreviousSummaryReview = snapshot.previousReview,
                enableSummaryDialogueReview = snapshot.dialogueReview,
                summaryDialogueReviewTitle = snapshot.reviewTitle.trim(),
            )
            val savedDraft = ContextSummaryDraft.from(saved, useEnglish)
            draft = draft.mergeUnedited(snapshot, savedDraft)
            synchronizedDraft = savedDraft
        }
    }
    RegisterModelConfigSaveAction(saveCoordinator, "context-summary:${config.id}") { _ -> persistCurrentDraft() }
    DebouncedModelConfigAutoSaveEffect(
        effectKey = config.id,
        valueProvider = { draft },
        persist = { persistCurrentDraft() },
        onError = { error ->
            if (error !is ContextSummaryInputException) {
                AppLogger.e("ModelContextSummary", "保存上下文与总结设置失败", error)
                showNotification(context.getString(R.string.save_failed) + ": " + error.message.orEmpty(), OKToast.Kind.Error)
            }
        },
    )

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ContextWindowPanel(draft, { editor = SummaryEditor.WINDOW }, { editor = SummaryEditor.MAXIMUM })
        Column {
            WorkspaceParameterSwitch(stringResource(R.string.model_v51_summary_auto), draft.enableSummary) {
                draft = draft.copy(enableSummary = it)
            }
            if (draft.enableSummary) {
                val percent = draft.thresholdPercent.toFloatOrNull()?.takeIf { it.isFinite() }
                if (percent != null) {
                    WorkspaceSlider(
                        label = stringResource(R.string.model_v51_summary_ratio),
                        detail = null,
                        valueText = stringResource(R.string.model_v51_percent_value, draft.thresholdPercent),
                        value = percent,
                        range = 1f..99f,
                        onValueChange = { draft = draft.copy(thresholdPercent = it.roundToInt().toString()) },
                        onEdit = { editor = SummaryEditor.RATIO },
                    )
                } else {
                    WorkspaceLine(stringResource(R.string.model_v51_summary_ratio), draft.thresholdPercent) { editor = SummaryEditor.RATIO }
                }
                WorkspaceParameterSwitch(stringResource(R.string.model_v51_summary_by_message), draft.byMessageCount) {
                    draft = draft.copy(byMessageCount = it)
                }
                if (draft.byMessageCount) {
                    WorkspaceLine(
                        stringResource(R.string.settings_summary_message_count_threshold),
                        draft.messageCount,
                    ) { editor = SummaryEditor.MESSAGE_COUNT }
                }
            }
        }
        draft.validationError()?.let {
            Text(stringResource(it.messageResId), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        SummaryDivider()
        Column {
            WorkspaceSectionLabel(stringResource(R.string.model_v51_summary_content))
            WorkspaceParameterSwitch(stringResource(R.string.model_v51_summary_previous), draft.previousReview) {
                draft = draft.copy(previousReview = it)
            }
            SummaryDivider()
            WorkspaceLine(
                stringResource(R.string.settings_summary_structure),
                pluralStringResource(R.plurals.model_v51_summary_section_count, draft.sections.size, draft.sections.size),
            ) { editor = SummaryEditor.STRUCTURE }
            SummaryDivider()
            WorkspaceLine(
                stringResource(R.string.model_v51_summary_rules),
                draft.rules.lineSequence().firstOrNull { it.isNotBlank() }?.trim()
                    ?: stringResource(R.string.not_configured),
            ) { editor = SummaryEditor.RULES }
            SummaryDivider()
            WorkspaceLine(
                stringResource(R.string.settings_summary_dialogue_review),
                stringResource(if (draft.dialogueReview) R.string.model_v51_enabled else R.string.model_v51_disabled),
            ) { editor = SummaryEditor.DIALOGUE_REVIEW }
        }
        SummaryDivider()
        SummaryModelReference(configManager, config.groupId)
    }

    val dismiss = { editor = null }
    when (editor) {
        SummaryEditor.WINDOW, SummaryEditor.MAXIMUM -> {
            val editingMaximum = editor == SummaryEditor.MAXIMUM
            val title = if (editingMaximum) R.string.settings_max_context_length else R.string.settings_context_length
            val help = if (editingMaximum) R.string.settings_max_context_length_subtitle else R.string.settings_context_length_subtitle
            WorkspaceNumberEditor(
                title = stringResource(title),
                value = if (editingMaximum) draft.maxContextLength else draft.contextLength,
                keyboardType = KeyboardType.Decimal,
                help = stringResource(help),
                validate = { text ->
                    val number = text.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f }
                    val other = (if (editingMaximum) draft.contextLength else draft.maxContextLength)
                        .toFloatOrNull()?.takeIf { it.isFinite() && it > 0f }
                    when {
                        number == null -> context.getString(if (editingMaximum) R.string.model_config_error_valid_max_context_length else R.string.model_config_error_valid_context_length)
                        other != null && (if (editingMaximum) number < other else number > other) ->
                            context.getString(R.string.model_workspace_summary_context_limit)
                        else -> null
                    }
                },
                onDismiss = dismiss,
                onSave = {
                    val number = formatSummaryNumber(it.toFloat())
                    draft = if (editingMaximum) draft.copy(maxContextLength = number) else draft.copy(contextLength = number)
                    dismiss()
                },
            )
        }
        SummaryEditor.RATIO -> WorkspaceNumberEditor(
            title = stringResource(R.string.model_v51_summary_ratio),
            value = draft.thresholdPercent,
            keyboardType = KeyboardType.Decimal,
            help = stringResource(R.string.model_workspace_summary_threshold_hint),
            validate = { text ->
                val value = text.toFloatOrNull()
                if (value != null && value.isFinite() && value > 0f && value < 100f) null
                else context.getString(R.string.model_workspace_summary_threshold_error)
            },
            onDismiss = dismiss,
            onSave = { draft = draft.copy(thresholdPercent = formatSummaryNumber(it.toFloat())); dismiss() },
        )
        SummaryEditor.MESSAGE_COUNT -> WorkspaceNumberEditor(
            title = stringResource(R.string.settings_summary_message_count_threshold),
            value = draft.messageCount,
            keyboardType = KeyboardType.Number,
            help = stringResource(R.string.settings_summary_message_count_threshold_subtitle),
            validate = { text ->
                if (text.toIntOrNull()?.let { it in 1..ModelConfigDefaults.MAX_SUMMARY_MESSAGE_COUNT_THRESHOLD } == true) null
                else context.getString(R.string.model_config_error_valid_message_count)
            },
            onDismiss = dismiss,
            onSave = { draft = draft.copy(messageCount = it.toInt().toString()); dismiss() },
        )
        SummaryEditor.STRUCTURE -> SummaryStructureDialog(draft.sections, dismiss) { section ->
            draft = draft.copy(sections = draft.sections.map { if (it.id == section.id) section else it })
        }
        SummaryEditor.RULES -> SummaryRulesDialog(draft.rules, dismiss) { draft = draft.copy(rules = it); dismiss() }
        SummaryEditor.DIALOGUE_REVIEW -> DialogueReviewDialog(draft.dialogueReview, draft.reviewTitle, dismiss) { enabled, title ->
            draft = draft.copy(dialogueReview = enabled, reviewTitle = title)
            dismiss()
        }
        null -> Unit
    }
}

private val ContextSummaryValidation.messageResId: Int
    get() = when (this) {
        ContextSummaryValidation.CONTEXT_LENGTH -> R.string.model_config_error_valid_context_length
        ContextSummaryValidation.MAX_CONTEXT_LENGTH -> R.string.model_config_error_valid_max_context_length
        ContextSummaryValidation.CONTEXT_LIMIT -> R.string.model_workspace_summary_context_limit
        ContextSummaryValidation.SUMMARY_THRESHOLD -> R.string.model_workspace_summary_threshold_error
        ContextSummaryValidation.MESSAGE_COUNT -> R.string.model_config_error_valid_message_count
    }

@Composable
private fun SummaryDivider() = HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

internal sealed interface SummaryBindingDisplay {
    data class Local(val model: String) : SummaryBindingDisplay
    data object OtherGroup : SummaryBindingDisplay
    data object Unassigned : SummaryBindingDisplay
}

internal fun summaryBindingDisplay(
    mapping: FunctionConfigMapping?,
    selection: ModelConfigSelection,
    groupId: String?,
): SummaryBindingDisplay {
    if (mapping == null) return SummaryBindingDisplay.Unassigned
    val bound = selection.allConfigs.firstOrNull { it.id == mapping.configId } ?: return SummaryBindingDisplay.Unassigned
    // 跨组时只显示绑定状态，不解析名称，也不修改全局绑定。
    if (bound.groupId != groupId || bound.groupId != selection.selectedGroupId) return SummaryBindingDisplay.OtherGroup
    val model = mapping.resolveModelId(bound.modelName)
    return if (model.isBlank()) SummaryBindingDisplay.Unassigned else SummaryBindingDisplay.Local(model)
}

@Composable
private fun SummaryModelReference(configManager: ModelConfigManager, groupId: String?) {
    val context = LocalContext.current
    val functions = remember(context) { FunctionalConfigManager(context) }
    val mappings by functions.functionConfigMappingWithIndexFlow.collectAsState(initial = emptyMap())
    val selection by configManager.configSelectionFlow.collectAsState(initial = ModelConfigSelection())
    val value = when (val binding = summaryBindingDisplay(mappings[FunctionType.SUMMARY], selection, groupId)) {
        is SummaryBindingDisplay.Local -> binding.model
        SummaryBindingDisplay.OtherGroup -> stringResource(R.string.model_v51_summary_model_other_group)
        SummaryBindingDisplay.Unassigned -> stringResource(R.string.not_configured)
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Default.Summarize, null, Modifier.size(18.dp), tint = muted)
            Text(stringResource(R.string.model_v51_summary_model), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(value, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = muted)
        }
        Text(stringResource(R.string.model_v51_summary_model_hint), style = MaterialTheme.typography.bodySmall, color = muted)
    }
}
