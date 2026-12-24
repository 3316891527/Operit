package com.ai.assistance.operit.ui.features.management.settings.components.speech.workbench

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.components.slider.WorkbenchSlider
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.ui.theme.script.ThemeScriptButton as Button
import com.ai.assistance.operit.ui.theme.script.ThemeScriptOutlinedButton as OutlinedButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import java.util.Locale
import kotlin.math.roundToInt

// 让语音属性与输入弹窗复用字段定义，离线资源工作台仍保持自己的面板形式。
internal val LocalSpeechDialogs = staticCompositionLocalOf { false }
internal val LocalSpeechProperties = staticCompositionLocalOf { false }

@Composable
internal fun SpeechActions(cancel: () -> Unit, enabled: Boolean, confirm: () -> Unit, label: Int = R.string.done) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(onClick = cancel, modifier = Modifier.weight(.7f), shape = RoundedCornerShape(9.dp)) {
            Text(stringResource(R.string.cancel))
        }
        Button(onClick = confirm, enabled = enabled, modifier = Modifier.weight(1f), shape = RoundedCornerShape(9.dp)) {
            Text(stringResource(label))
        }
    }
}

@Composable
internal fun SpeechTextDialog(
    label: String, value: String, onDismiss: () -> Unit,
    placeholder: String = "", hint: String = "", multiline: Boolean = false, secret: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text, validate: (String) -> String? = { null },
    onCommit: (String) -> Unit,
) {
    var input by remember(label, value) { mutableStateOf(value) }
    val error = remember(input, validate) { validate(input) }
    SpeechWorkbenchSheet(label, onDismiss) {
        SpeechWorkbenchField(label, input, { input = it }, placeholder = placeholder, hint = hint,
            multiline = multiline, secret = secret, keyboardType = keyboardType, error = error)
        SpeechActions(onDismiss, error == null, { onCommit(input); onDismiss() })
    }
}

@Composable
internal fun SpeechProperty(
    label: String, value: String, modifier: Modifier = Modifier, enabled: Boolean = true,
    secret: Boolean = false, hint: String = "", placeholder: String = "", multiline: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text, validate: (String) -> String? = { null }, onCommit: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    SpeechAttribute(label, if (secret && value.isNotEmpty()) "••••••••••••" else value,
        modifier = modifier, enabled = enabled, icon = Icons.Default.Edit, onClick = { open = true })
    if (open) SpeechTextDialog(label, value, { open = false }, placeholder, hint, multiline, secret, keyboardType, validate, onCommit)
}

@Composable
internal fun SpeechAttribute(
    label: String, value: String, modifier: Modifier = Modifier, enabled: Boolean = true,
    icon: ImageVector = Icons.Default.KeyboardArrowDown, onClick: () -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).heightIn(min = 47.dp)
        .padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.widthIn(min = 78.dp, max = 96.dp), color = muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(value.ifBlank { stringResource(R.string.not_set) }, Modifier.weight(1f), fontSize = 14.sp,
            color = if (value.isBlank()) muted else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(icon, null, Modifier.size(16.dp), tint = muted)
    }
    HorizontalDivider(thickness = .5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .45f))
}

@Composable
internal fun SpeechDivider() {
    Spacer(Modifier.height(18.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Spacer(Modifier.height(14.dp))
}

@Composable
internal fun SpeechGain(title: String, value: Float, ceiling: Float, update: (Float) -> Unit) {
    var edit by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
        TextButton(onClick = { edit = true }, contentPadding = PaddingValues(horizontal = 6.dp)) {
            Text(String.format(Locale.ROOT, "%.2f×", value), fontSize = 13.sp)
        }
    }
    WorkbenchSlider(value = value, onValueChange = { update((it * 100f).roundToInt() / 100f) }, valueRange = .5f..ceiling)
    if (edit) {
        val message = stringResource(R.string.sv_gain_range, ceiling.toString())
        SpeechTextDialog(title, value.toString(), { edit = false }, keyboardType = KeyboardType.Decimal,
            validate = { if (it.toFloatOrNull()?.let { n -> n in .5f..ceiling } == true) null else message }) { update(it.toFloat()) }
    }
}
