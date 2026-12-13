package com.ai.assistance.operit.ui.features.management.settings.sections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.config.model.ModelConfigData
import com.ai.assistance.operit.data.config.model.ModelParameter
import com.ai.assistance.operit.data.config.model.ParameterCategory
import com.ai.assistance.operit.data.config.model.ParameterValueType
import com.ai.assistance.operit.data.config.model.StandardModelParameters
import com.ai.assistance.operit.data.preferences.ModelConfigManager
import com.ai.assistance.operit.ui.common.oktoast.OKToast
import com.ai.assistance.operit.ui.features.management.settings.DebouncedModelConfigAutoSaveEffect
import com.ai.assistance.operit.ui.features.management.settings.ModelConfigSaveCoordinator
import com.ai.assistance.operit.ui.features.management.settings.RegisterModelConfigSaveAction
import com.ai.assistance.operit.ui.features.management.settings.contextsummary.WorkspaceParameterSwitch
import com.ai.assistance.operit.ui.features.management.settings.contextsummary.WorkspaceDialogActions
import com.ai.assistance.operit.ui.features.management.settings.contextsummary.WorkspaceNumberEditor
import com.ai.assistance.operit.ui.features.management.settings.contextsummary.WorkspaceSlider
import com.ai.assistance.operit.ui.features.management.settings.model.ModelWorkspaceChoiceDialog
import com.ai.assistance.operit.ui.features.management.settings.model.ModelWorkspaceDialog
import com.ai.assistance.operit.ui.features.management.settings.model.WorkspaceLine
import com.ai.assistance.operit.ui.features.management.settings.model.WorkspaceSectionLabel
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeOutlinedTextField as OutlinedTextField
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.util.logging.AppLogger
import java.text.NumberFormat
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

private enum class ParameterEditor { VALUE, CUSTOM_LIST, CUSTOM_FORM, DELETE_CUSTOM, RESET }

@Composable
fun ModelParametersSection(
    config: ModelConfigData,
    configManager: ModelConfigManager,
    saveCoordinator: ModelConfigSaveCoordinator,
    showNotification: (String, OKToast.Kind) -> Unit,
    thinkingContent: @Composable () -> Unit,
    requestSettingsContent: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    var parameters by remember(config.id) { mutableStateOf<List<ModelParameter<*>>>(emptyList()) }
    var persisted by remember(config.id) { mutableStateOf<List<ModelParameter<*>>>(emptyList()) }
    var loadError by remember(config.id) { mutableStateOf(false) }
    var editor by remember(config.id) { mutableStateOf<ParameterEditor?>(null) }
    var editingId by remember(config.id) { mutableStateOf<String?>(null) }
    var penaltiesExpanded by remember(config.id) { mutableStateOf(false) }
    val saveMutex = remember(config.id) { Mutex() }
    LaunchedEffect(config.id) {
        try {
            val loaded = configManager.getModelParametersForSnapshot(config)
            parameters = loaded
            persisted = loaded
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // 配置无法解码时不以空列表覆盖持久化的自定义参数。
            AppLogger.e("ModelParameters", "加载模型参数失败", error)
            loadError = true
        }
    }
    suspend fun persistParameters() {
        saveMutex.withLock {
            val snapshot = parameters
            if (snapshot == persisted) return@withLock
            configManager.updateParameters(config.id, snapshot)
            persisted = snapshot
        }
    }
    RegisterModelConfigSaveAction(saveCoordinator, "parameters:${config.id}") { _ -> persistParameters() }
    DebouncedModelConfigAutoSaveEffect(
        effectKey = config.id,
        valueProvider = { parameters },
        persist = { persistParameters() },
        onError = { error ->
            AppLogger.e("ModelParameters", "保存模型参数失败", error)
            showNotification(context.getString(R.string.save_failed) + ": " + error.message.orEmpty(), OKToast.Kind.Error)
        },
    )

    val standard = parameters.filterNot { it.isCustom }
    val generation = standard.filter { it.category == ParameterCategory.GENERATION }
    val sampling = standard.filter { it.category == ParameterCategory.CREATIVITY }
    val penalties = standard.filter { it.category == ParameterCategory.REPETITION }
    val custom = parameters.filter { it.isCustom }
    fun beginEditing(parameter: ModelParameter<*>, action: ParameterEditor) {
        editingId = parameter.id
        editor = action
    }
    fun update(parameter: ModelParameter<*>) {
        parameters = parameters.map { if (it.id == parameter.id) parameter else it }
    }
    fun closeEditor() {
        val fromCustom = editingId?.let { id -> custom.any { it.id == id } } == true
        editor = if (fromCustom) ParameterEditor.CUSTOM_LIST else null
        editingId = null
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (loadError) {
            Text(stringResource(R.string.model_v51_parameter_load_error), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        Column {
            WorkspaceSectionLabel(stringResource(R.string.model_v51_generation))
            generation.forEach { parameter ->
                val output = NumberFormat.getIntegerInstance().format(parameter.currentValue as Number)
                val value = stringResource(R.string.model_v51_token_value, output)
                WorkspaceLine(
                    label = parameterLabel(parameter),
                    value = if (parameter.isEnabled) value else stringResource(R.string.model_v51_parameter_inactive_value, value),
                    onClick = { beginEditing(parameter, ParameterEditor.VALUE) },
                )
            }
            thinkingContent()
        }
        ParameterDivider()
        Column {
            WorkspaceSectionLabel(stringResource(R.string.model_v51_sampling))
            sampling.forEach { parameter ->
                key(parameter.id) {
                    StandardParameterSlider(parameter, { beginEditing(parameter, ParameterEditor.VALUE) }) { update(it) }
                }
            }
            if (penalties.isNotEmpty()) {
                val frequency = penalties.first { it.id == "frequency_penalty" }
                val presence = penalties.first { it.id == "presence_penalty" }
                WorkspaceLine(
                    label = stringResource(if (penaltiesExpanded) R.string.model_v51_hide_penalties else R.string.model_v51_penalties),
                    value = stringResource(R.string.model_v51_penalty_pair, frequency.currentValue.toString(), presence.currentValue.toString()),
                    onClick = { penaltiesExpanded = !penaltiesExpanded },
                )
                if (penaltiesExpanded) {
                    listOf("frequency_penalty", "presence_penalty", "repetition_penalty").forEach { id ->
                        val parameter = penalties.first { it.id == id }
                        key(id) {
                            StandardParameterSlider(parameter, { beginEditing(parameter, ParameterEditor.VALUE) }) { update(it) }
                        }
                    }
                }
            }
        }
        ParameterDivider()
        Column {
            WorkspaceSectionLabel(stringResource(R.string.model_v51_requests))
            requestSettingsContent()
            if (parameters.isNotEmpty()) {
                ParameterDivider()
                WorkspaceLine(
                    label = stringResource(R.string.custom_parameters_section),
                    value = pluralStringResource(R.plurals.model_v51_custom_count, custom.size, custom.size),
                    onClick = { editor = ParameterEditor.CUSTOM_LIST },
                )
            }
        }
        if (parameters.isNotEmpty()) {
            TextButton(onClick = { editor = ParameterEditor.RESET }, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(R.string.reset_parameters))
            }
        }
    }

    val currentParameter = parameters.firstOrNull { it.id == editingId }
    when (editor) {
        ParameterEditor.VALUE -> currentParameter?.let { parameter ->
            ParameterValueDialog(parameter, ::closeEditor) { update(it); closeEditor() }
        }
        ParameterEditor.CUSTOM_LIST -> ModelWorkspaceDialog(
            title = stringResource(R.string.custom_parameters_section),
            onDismiss = { editor = null },
        ) {
            if (custom.isEmpty()) {
                Text(stringResource(R.string.parameters_empty_custom), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            custom.forEachIndexed { index, parameter ->
                key(parameter.id) {
                    if (index > 0) ParameterDivider()
                    WorkspaceLine(parameter.name, parameterValuePreview(parameter)) { beginEditing(parameter, ParameterEditor.VALUE) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { beginEditing(parameter, ParameterEditor.CUSTOM_FORM) }) {
                            Text(stringResource(R.string.edit_custom_parameter))
                        }
                        TextButton(onClick = { beginEditing(parameter, ParameterEditor.DELETE_CUSTOM) }) {
                            Text(stringResource(R.string.delete_action))
                        }
                    }
                }
            }
            TextButton(onClick = { editor = ParameterEditor.CUSTOM_FORM }) {
                Text(stringResource(R.string.add_custom_parameter))
            }
        }
        ParameterEditor.CUSTOM_FORM -> CustomParameterDialog(currentParameter, onDismiss = {
            editingId = null
            editor = ParameterEditor.CUSTOM_LIST
        }) { parameter ->
            if (currentParameter == null) parameters = parameters + parameter else update(parameter)
            editingId = null
            editor = ParameterEditor.CUSTOM_LIST
        }
        ParameterEditor.DELETE_CUSTOM -> currentParameter?.let { customParameter ->
            ModelWorkspaceDialog(stringResource(R.string.confirm_delete), ::closeEditor) {
                Text(customParameter.name)
                WorkspaceDialogActions(
                    onDismiss = ::closeEditor,
                    onSave = {
                        parameters = parameters.filterNot { it.id == customParameter.id }
                        editingId = null
                        editor = ParameterEditor.CUSTOM_LIST
                    },
                    saveLabel = stringResource(R.string.delete_action),
                )
            }
        }
        ParameterEditor.RESET -> ModelWorkspaceDialog(stringResource(R.string.reset_parameters), { editor = null }) {
            Text(stringResource(R.string.model_v51_parameter_reset_hint))
            WorkspaceDialogActions(
                onDismiss = { editor = null },
                onSave = {
                    parameters = parameters.map { it.withValue(requireNotNull(it.defaultValue), enabled = false) }
                    editor = null
                },
                saveLabel = stringResource(R.string.reset_parameters),
            )
        }
        null -> Unit
    }
}

@Composable
private fun ParameterDivider() = HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

@Composable
private fun parameterLabel(parameter: ModelParameter<*>): String = when {
    parameter.isCustom -> parameter.name
    parameter.id == "max_tokens" -> stringResource(R.string.model_v51_max_output)
    parameter.id == "top_p" -> stringResource(R.string.model_v51_top_p)
    parameter.id == "top_k" -> stringResource(R.string.model_v51_top_k)
    else -> stringResource(StandardModelParameters.DEFINITIONS.first { it.id == parameter.id }.nameResId)
}

@Composable
private fun parameterValuePreview(parameter: ModelParameter<*>): String =
    if (parameter.isEnabled) parameter.currentValue.toString() else stringResource(R.string.model_v51_disabled)

@Composable
private fun StandardParameterSlider(
    parameter: ModelParameter<*>,
    onEdit: () -> Unit,
    onChange: (ModelParameter<*>) -> Unit,
) {
    val label = parameterLabel(parameter)
    val current = (parameter.currentValue as Number).toFloat()
    if (!current.isFinite()) {
        WorkspaceLine(label, current.toString(), onClick = onEdit)
        return
    }
    val min = (parameter.minValue as Number).toFloat()
    val max = (parameter.maxValue as Number).toFloat()
    val detail = when (parameter.id) {
        "temperature" -> "Temperature"
        "top_p" -> "Top P"
        "top_k" -> "Top K"
        else -> null
    }
    // 使用现有参数范围；拖动只量化滑轨步进，精确输入保留原有小数精度。
    WorkspaceSlider(
        label = label,
        detail = detail?.takeUnless { label.equals(it, ignoreCase = true) },
        valueText = if (parameter.valueType == ParameterValueType.INT) parameter.currentValue.toString() else NumberFormat.getNumberInstance().apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 4
        }.format(current),
        value = current,
        range = min..max,
        onValueChange = { value ->
            val updated = if (parameter.valueType == ParameterValueType.INT) value.roundToInt()
            else if (parameter.category == ParameterCategory.REPETITION) (value * 10f).roundToInt() / 10f
            else (value * 100f).roundToInt() / 100f
            onChange(parameter.withValue(updated, enabled = true))
        },
        onEdit = onEdit,
        isActive = parameter.isEnabled,
    )
}

@Suppress("UNCHECKED_CAST")
private fun ModelParameter<*>.withValue(value: Any, enabled: Boolean): ModelParameter<*> =
    (this as ModelParameter<Any?>).copy(currentValue = value, isEnabled = enabled)

internal fun parseParameterValue(type: ParameterValueType, value: String): Any? = when (type) {
    ParameterValueType.INT -> value.trim().toIntOrNull()
    ParameterValueType.FLOAT -> value.trim().toFloatOrNull()?.takeIf { it.isFinite() }
    ParameterValueType.STRING -> value
    ParameterValueType.BOOLEAN -> value.trim().lowercase(Locale.ROOT).toBooleanStrictOrNull()
    ParameterValueType.OBJECT -> try {
        Json.parseToJsonElement(value)
        value
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}

private fun ParameterValueType.invalidValueResId(): Int = when (this) {
    ParameterValueType.INT -> R.string.must_be_integer
    ParameterValueType.FLOAT -> R.string.must_be_float
    ParameterValueType.BOOLEAN -> R.string.must_be_boolean
    ParameterValueType.OBJECT -> R.string.must_be_valid_json
    ParameterValueType.STRING -> error("字符串类型不需要数值校验")
}

internal fun parameterWithinBounds(value: Any, min: Any?, max: Any?): Boolean {
    if (value !is Number) return true
    val number = value.toDouble()
    return number.isFinite() && (min !is Number || number >= min.toDouble()) && (max !is Number || number <= max.toDouble())
}

@Composable
private fun ParameterValueDialog(parameter: ModelParameter<*>, onDismiss: () -> Unit, onSave: (ModelParameter<*>) -> Unit) {
    val context = LocalContext.current
    var enabled by remember(parameter.id) { mutableStateOf(parameter.isEnabled) }
    val title = parameterLabel(parameter)
    val description = if (parameter.isCustom) parameter.description else stringResource(StandardModelParameters.DEFINITIONS.first { it.id == parameter.id }.descriptionResId)
    val type = parameter.valueType
    fun validationError(input: String): String? {
        val value = parseParameterValue(type, input) ?: return context.getString(type.invalidValueResId())
        if (parameterWithinBounds(value, parameter.minValue, parameter.maxValue)) return null
        return context.getString(
            R.string.model_v51_parameter_bounds,
            parameter.minValue?.toString() ?: "−∞",
            parameter.maxValue?.toString() ?: "∞",
        )
    }
    val useLabel = stringResource(R.string.model_v51_send_parameter)
    if (type == ParameterValueType.INT || type == ParameterValueType.FLOAT) {
        WorkspaceNumberEditor(
            title = title,
            value = parameter.currentValue.toString(),
            keyboardType = if (type == ParameterValueType.INT && (parameter.minValue as? Number)?.toInt()?.let { it >= 0 } == true) KeyboardType.Number else KeyboardType.Decimal,
            help = description,
            validate = ::validationError,
            onDismiss = onDismiss,
            onSave = { onSave(parameter.withValue(requireNotNull(parseParameterValue(type, it)), enabled)) },
            onChange = { enabled = true },
        ) {
            WorkspaceParameterSwitch(useLabel, enabled) { enabled = it }
        }
    } else {
        var value by remember(parameter.id) { mutableStateOf(parameter.currentValue.toString()) }
        var error by remember(parameter.id) { mutableStateOf<String?>(null) }
        ModelWorkspaceDialog(title, onDismiss) {
            if (description.isNotBlank()) Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (type == ParameterValueType.BOOLEAN) {
                WorkspaceParameterSwitch(stringResource(R.string.parameter_value), value.toBoolean()) { value = it.toString(); enabled = true }
            } else {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it; error = null; enabled = true },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.parameter_value)) },
                    isError = error != null,
                    supportingText = if (error != null) ({ Text(error.orEmpty()) }) else null,
                    minLines = if (type == ParameterValueType.OBJECT) 4 else 2,
                )
            }
            WorkspaceParameterSwitch(useLabel, enabled) { enabled = it }
            WorkspaceDialogActions(onDismiss, {
                error = validationError(value)
                if (error == null) onSave(parameter.withValue(requireNotNull(parseParameterValue(type, value)), enabled))
            })
        }
    }
}

private enum class CustomEditorChoice { TYPE, CATEGORY }

@Composable
private fun CustomParameterDialog(
    existing: ModelParameter<*>?,
    onDismiss: () -> Unit,
    onSave: (ModelParameter<*>) -> Unit,
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var apiName by remember { mutableStateOf(existing?.apiName.orEmpty()) }
    var apiNameEdited by remember { mutableStateOf(existing != null) }
    var description by remember { mutableStateOf(existing?.description.orEmpty()) }
    var type by remember { mutableStateOf(existing?.valueType ?: ParameterValueType.FLOAT) }
    var category by remember { mutableStateOf(existing?.category ?: ParameterCategory.OTHER) }
    var defaultValue by remember { mutableStateOf(existing?.defaultValue?.toString() ?: "0.0") }
    var currentValue by remember { mutableStateOf(existing?.currentValue?.toString().orEmpty()) }
    var minimum by remember { mutableStateOf(existing?.minValue?.toString().orEmpty()) }
    var maximum by remember { mutableStateOf(existing?.maxValue?.toString().orEmpty()) }
    var choice by remember { mutableStateOf<CustomEditorChoice?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val typeLabel = stringResource(R.string.parameter_type)
    val categoryLabel = stringResource(R.string.parameter_category)
    val numeric = type == ParameterValueType.INT || type == ParameterValueType.FLOAT

    fun validateAndSave() {
        if (name.isBlank() || apiName.isBlank()) {
            error = context.getString(R.string.model_v51_parameter_names_required)
            return
        }
        val initial = parseParameterValue(type, defaultValue)
        val current = if (existing == null) initial else parseParameterValue(type, currentValue)
        val min = if (numeric && minimum.isNotBlank()) parseParameterValue(type, minimum) else null
        val max = if (numeric && maximum.isNotBlank()) parseParameterValue(type, maximum) else null
        if (initial == null || current == null || (numeric && (minimum.isNotBlank() && min == null || maximum.isNotBlank() && max == null))) {
            error = context.getString(type.invalidValueResId())
            return
        }
        if (min is Number && max is Number && min.toDouble() > max.toDouble()) {
            error = context.getString(R.string.model_v51_parameter_min_max_order)
            return
        }
        if (!parameterWithinBounds(initial, min, max) || !parameterWithinBounds(current, min, max)) {
            error = context.getString(R.string.model_v51_parameter_bounds, min?.toString() ?: "−∞", max?.toString() ?: "∞")
            return
        }
        onSave(
            ModelParameter(
                id = existing?.id ?: UUID.randomUUID().toString(),
                name = name.trim(),
                apiName = apiName.trim(),
                description = description,
                defaultValue = initial,
                currentValue = current,
                isEnabled = existing?.isEnabled ?: true,
                valueType = type,
                minValue = min,
                maxValue = max,
                category = category,
                isCustom = true,
            )
        )
    }

    when (choice) {
        CustomEditorChoice.TYPE -> ModelWorkspaceChoiceDialog(
            title = typeLabel,
            value = type.name,
            choices = ParameterValueType.entries.map { it.name to typeName(it) },
            onDismiss = { choice = null },
            onSelected = { selected ->
                val newType = ParameterValueType.valueOf(selected)
                if (type != newType) {
                    type = newType
                    // 改变参数类型时初始化新类型的可编辑值，不把旧值强制转换成不同类型。
                    defaultValue = type.initialValue()
                    currentValue = defaultValue
                    minimum = ""
                    maximum = ""
                    error = null
                }
                choice = null
            },
        )
        CustomEditorChoice.CATEGORY -> ModelWorkspaceChoiceDialog(
            title = categoryLabel,
            value = category.name,
            choices = ParameterCategory.entries.map { it.name to categoryName(it) },
            onDismiss = { choice = null },
            onSelected = { category = ParameterCategory.valueOf(it); choice = null },
        )
        null -> ModelWorkspaceDialog(
            title = stringResource(if (existing == null) R.string.add_custom_parameter else R.string.edit_custom_parameter),
            onDismiss = onDismiss,
        ) {
            ParameterFormField(R.string.parameter_name, name, {
                name = it
                if (!apiNameEdited) apiName = it.trim().replace(' ', '_').lowercase(Locale.ROOT)
            })
            ParameterFormField(R.string.parameter_api_name, apiName, { apiName = it; apiNameEdited = true })
            ParameterFormField(R.string.parameter_description, description, { description = it }, multiline = true)
            WorkspaceLine(typeLabel, typeName(type)) { choice = CustomEditorChoice.TYPE }
            WorkspaceLine(categoryLabel, categoryName(category)) { choice = CustomEditorChoice.CATEGORY }
            val keyboard = if (numeric) KeyboardType.Decimal else KeyboardType.Text
            ParameterFormField(R.string.parameter_default_value, defaultValue, { defaultValue = it }, keyboard, type == ParameterValueType.OBJECT)
            if (existing != null) {
                ParameterFormField(R.string.parameter_value, currentValue, { currentValue = it }, keyboard, type == ParameterValueType.OBJECT)
            }
            if (numeric) {
                ParameterFormField(R.string.parameter_min_value, minimum, { minimum = it }, keyboard)
                ParameterFormField(R.string.parameter_max_value, maximum, { maximum = it }, keyboard)
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            WorkspaceDialogActions(onDismiss, ::validateAndSave)
        }
    }
}

@Composable
private fun ParameterFormField(
    label: Int,
    value: String,
    onChange: (String) -> Unit,
    keyboard: KeyboardType = KeyboardType.Text,
    multiline: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) },
        singleLine = !multiline,
        minLines = if (multiline) 2 else 1,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
    )
}

private fun ParameterValueType.initialValue(): String = when (this) {
    ParameterValueType.INT -> "0"
    ParameterValueType.FLOAT -> "0.0"
    ParameterValueType.STRING -> ""
    ParameterValueType.BOOLEAN -> "false"
    ParameterValueType.OBJECT -> "{}"
}

@Composable
private fun typeName(type: ParameterValueType): String = stringResource(when (type) {
    ParameterValueType.INT -> R.string.value_type_int
    ParameterValueType.FLOAT -> R.string.value_type_float
    ParameterValueType.STRING -> R.string.value_type_string
    ParameterValueType.BOOLEAN -> R.string.value_type_boolean
    ParameterValueType.OBJECT -> R.string.value_type_object
})

@Composable
private fun categoryName(category: ParameterCategory): String = stringResource(when (category) {
    ParameterCategory.GENERATION -> R.string.generation_parameters
    ParameterCategory.CREATIVITY -> R.string.creativity_parameters
    ParameterCategory.REPETITION -> R.string.repetition_parameters
    ParameterCategory.OTHER -> R.string.other_parameters
})
