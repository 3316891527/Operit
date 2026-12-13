package com.ai.assistance.operit.ui.features.management.settings.contextsummary

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.components.slider.WorkbenchSlider
import com.ai.assistance.operit.ui.features.management.settings.model.ModelWorkspaceDialog
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeOutlinedTextField as OutlinedTextField
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

@Composable
internal fun WorkspaceDialogActions(
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    saveLabel: String = stringResource(R.string.save),
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        TextButton(onClick = onSave) { Text(saveLabel) }
    }
}

@Composable
internal fun WorkspaceNumberEditor(
    title: String,
    value: String,
    keyboardType: KeyboardType,
    help: String,
    validate: (String) -> String?,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    onChange: (String) -> Unit = {},
    extraContent: @Composable ColumnScope.() -> Unit = {},
) {
    var input by remember { mutableStateOf(value) }
    var error by remember { mutableStateOf<String?>(null) }
    fun commit() {
        val text = input.trim()
        val validationError = validate(text)
        error = validationError
        if (validationError == null) onSave(text)
    }
    ModelWorkspaceDialog(title = title, onDismiss = onDismiss) {
        if (help.isNotBlank()) {
            Text(help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OutlinedTextField(
            value = input,
            onValueChange = {
                input = it
                error = null
                onChange(it)
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(title) },
            isError = error != null,
            supportingText = if (error != null) ({ Text(error.orEmpty()) }) else null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { commit() }),
        )
        extraContent()
        WorkspaceDialogActions(onDismiss, ::commit)
    }
}

@Composable
internal fun WorkspaceSlider(
    label: String,
    detail: String?,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onEdit: () -> Unit,
    isActive: Boolean = true,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (detail != null) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val status = if (isActive) valueText else stringResource(R.string.model_v51_parameter_inactive_value, valueText)
        val exactLabel = stringResource(R.string.model_v51_edit_exact, label, status)
        Surface(
            onClick = onEdit,
            modifier = Modifier.semantics { contentDescription = exactLabel },
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Text(
                valueText,
                Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelLarge,
                color = if (isActive) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    WorkbenchSlider(
        value = value.coerceIn(range),
        onValueChange = onValueChange,
        valueRange = range,
        modifier = Modifier.semantics { contentDescription = label },
    )
}

@Composable
internal fun WorkspaceParameterSwitch(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp)
            .toggleable(checked, role = Role.Switch, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = null)
    }
}
