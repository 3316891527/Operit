package com.ai.assistance.operit.ui.features.management.settings.contextsummary

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.config.model.SummarySectionConfig
import com.ai.assistance.operit.ui.features.management.settings.model.ModelWorkspaceDialog
import com.ai.assistance.operit.ui.features.management.settings.model.WorkspaceLine
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeOutlinedTextField as OutlinedTextField
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import java.text.NumberFormat
import kotlin.math.roundToInt

internal const val SUMMARY_TICK_COUNT = 49

internal data class SummaryTickPositions(val activeCount: Int, val triggerIndex: Int?)

internal fun summaryTickPositions(window: Float, limit: Float, triggerPercent: Float?): SummaryTickPositions {
    if (!window.isFinite() || !limit.isFinite() || window <= 0f || limit <= 0f) {
        return SummaryTickPositions(0, null)
    }
    val fraction = (window.toDouble() / limit.toDouble()).coerceIn(0.0, 1.0)
    val marker = triggerPercent?.takeIf { it.isFinite() && it > 0f && it < 100f }?.let {
        ((SUMMARY_TICK_COUNT - 1) * fraction * it / 100.0).roundToInt()
    }
    return SummaryTickPositions((fraction * SUMMARY_TICK_COUNT).roundToInt().coerceAtLeast(1), marker)
}

@Composable
internal fun ContextWindowPanel(
    draft: ContextSummaryDraft,
    onEditWindow: () -> Unit,
    onEditMaximum: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val context = draft.contextLength.toFloatOrNull()
    val maximum = draft.maxContextLength.toFloatOrNull()
    val threshold = draft.thresholdPercent.toFloatOrNull()
    val positions = if (context != null && maximum != null) {
        summaryTickPositions(context, maximum, threshold.takeIf { draft.enableSummary })
    } else {
        SummaryTickPositions(0, null)
    }
    val trigger = if (positions.triggerIndex != null && context != null && threshold != null) {
        NumberFormat.getNumberInstance().apply { maximumFractionDigits = 2 }.format(context.toDouble() * threshold / 100.0)
    } else null
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.model_v51_context_window), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = onEditWindow) {
                    Icon(Icons.Default.Edit, null, Modifier.size(14.dp))
                    Text(stringResource(R.string.model_v51_adjust), Modifier.padding(start = 6.dp))
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom,
                modifier = Modifier.clickable(onClick = onEditWindow),
            ) {
                Text(draft.contextLength, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    stringResource(R.string.model_v51_context_unit, draft.maxContextLength),
                    Modifier.padding(bottom = 4.dp),
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Canvas(Modifier.fillMaxWidth().height(42.dp).padding(vertical = 2.dp)) {
                val spacing = size.width / SUMMARY_TICK_COUNT
                val stroke = (spacing * 0.5f).coerceAtMost(4.dp.toPx())
                if (stroke <= 0f) return@Canvas
                for (index in 0 until SUMMARY_TICK_COUNT) {
                    val isTrigger = index == positions.triggerIndex
                    val height = when {
                        isTrigger -> 1f
                        index % 4 == 0 -> 0.76f
                        else -> 0.53f
                    }
                    val x = spacing * (index + 0.5f)
                    val bottom = size.height - stroke / 2f
                    drawLine(
                        color = when {
                            isTrigger -> colors.onSurface
                            index < positions.activeCount -> colors.primary
                            else -> colors.outlineVariant
                        },
                        start = Offset(x, (size.height - stroke) * (1f - height) + stroke / 2f),
                        end = Offset(x, bottom),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round,
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = when {
                        trigger != null -> stringResource(R.string.model_v51_summary_trigger_at, trigger)
                        !draft.enableSummary -> stringResource(R.string.model_v51_summary_off)
                        else -> ""
                    },
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                TextButton(onClick = onEditMaximum) {
                    Text(stringResource(R.string.model_v51_context_max_value, draft.maxContextLength))
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
internal fun SummaryRulesDialog(value: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(value) }
    ModelWorkspaceDialog(stringResource(R.string.model_v51_summary_rules), onDismiss) {
        Text(
            stringResource(R.string.settings_summary_custom_rules_desc),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.model_v51_summary_rules)) },
            minLines = 5,
        )
        WorkspaceDialogActions(onDismiss, { onSave(text) })
    }
}

@Composable
internal fun SummaryStructureDialog(
    sections: List<SummarySectionConfig>,
    onDismiss: () -> Unit,
    onChange: (SummarySectionConfig) -> Unit,
) {
    var editingId by remember { mutableStateOf<String?>(null) }
    val editingSection = sections.firstOrNull { it.id == editingId }
    if (editingSection == null) {
        ModelWorkspaceDialog(stringResource(R.string.settings_summary_structure), onDismiss) {
            sections.forEachIndexed { index, section ->
                key(section.id) {
                    if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    WorkspaceLine(
                        label = section.title,
                        value = stringResource(if (section.enabled) R.string.model_v51_enabled else R.string.model_v51_disabled),
                        onClick = { editingId = section.id },
                    )
                }
            }
        }
    } else {
        val closeSection = { editingId = null }
        var draft by remember(editingSection.id) { mutableStateOf(editingSection) }
        ModelWorkspaceDialog(editingSection.title, closeSection) {
            WorkspaceParameterSwitch(stringResource(R.string.model_v51_summary_include_section), draft.enabled) {
                draft = draft.copy(enabled = it)
            }
            OutlinedTextField(
                value = draft.title,
                onValueChange = { draft = draft.copy(title = it) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.settings_summary_section_title)) },
                singleLine = true,
            )
            OutlinedTextField(
                value = draft.instruction,
                onValueChange = { draft = draft.copy(instruction = it) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.settings_summary_section_instruction)) },
                minLines = 4,
            )
            WorkspaceDialogActions(closeSection, { onChange(draft); closeSection() })
        }
    }
}

@Composable
internal fun DialogueReviewDialog(enabled: Boolean, title: String, onDismiss: () -> Unit, onSave: (Boolean, String) -> Unit) {
    var useReview by remember { mutableStateOf(enabled) }
    var reviewTitle by remember { mutableStateOf(title) }
    ModelWorkspaceDialog(stringResource(R.string.settings_summary_dialogue_review), onDismiss) {
        Text(
            stringResource(R.string.settings_summary_dialogue_review_desc),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        WorkspaceParameterSwitch(stringResource(R.string.settings_summary_dialogue_review), useReview) { useReview = it }
        if (useReview) {
            OutlinedTextField(
                value = reviewTitle,
                onValueChange = { reviewTitle = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.settings_summary_dialogue_review_title)) },
                supportingText = { Text(stringResource(R.string.settings_summary_dialogue_review_title_desc)) },
                singleLine = true,
            )
        }
        WorkspaceDialogActions(onDismiss, { onSave(useReview, reviewTitle) })
    }
}
