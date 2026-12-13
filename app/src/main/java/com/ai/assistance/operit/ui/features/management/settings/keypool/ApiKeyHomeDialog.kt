package com.ai.assistance.operit.ui.features.management.settings.keypool

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.keypool.ApiKeyAvailabilityStatus
import com.ai.assistance.operit.api.chat.keypool.ApiKeyInfo
import com.ai.assistance.operit.api.chat.keypool.ApiKeyPoolTestState
import com.ai.assistance.operit.ui.features.management.settings.model.ModelWorkspaceDialog
import com.ai.assistance.operit.ui.theme.script.ThemeScriptButton as Button
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton as IconButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeOutlinedTextField as OutlinedTextField
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
internal fun ApiKeyNotApplicableRow(value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        KeyNote(stringResource(R.string.model_keys_title), Modifier.width(78.dp))
        KeyNote(value)
    }
}

@Composable
internal fun ApiKeyHomeDialog(
    keys: List<ApiKeyInfo>,
    filter: String,
    cooldowns: Map<String, List<ApiKeyCooldownRemaining>>,
    saving: Boolean,
    started: Boolean,
    showTestProgress: Boolean,
    testState: ApiKeyPoolTestState,
    onFilterChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onDone: () -> Unit,
    onTest: () -> Unit,
    onNavigate: (KeyScreen) -> Unit,
    onReorder: (String, String) -> Unit,
) {
    val enabled = remember(keys) { keys.count { it.isEnabled } }
    val hasUntested = remember(keys) {
        keys.any { it.isEnabled && it.availabilityStatus == ApiKeyAvailabilityStatus.UNTESTED }
    }
    val isLarge = keys.size > MAX_EDITABLE_KEYS
    val visible = remember(keys, filter, isLarge) {
        if (isLarge) emptyList() else keys.filter { it.matchesKeyFilter(filter) }
    }
    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        val fromId = from.key as? String
        val toId = to.key as? String
        if (fromId != null && toId != null) onReorder(fromId, toId)
    }
    val heading = when (keys.size) {
        0 -> R.string.api_key_pool_empty_title
        1 -> if (enabled == 0) R.string.model_keys_single_disabled else R.string.model_keys_single_enabled
        else -> R.string.model_keys_pool
    }
    val testRunning = started || (showTestProgress && testState.running)
    val testLabel = when {
        testRunning -> R.string.api_key_pool_test_pause
        showTestProgress && testState.paused && hasUntested -> R.string.api_key_pool_test_continue
        !hasUntested -> R.string.model_keys_retest
        else -> R.string.api_key_pool_test_short
    }
    ModelWorkspaceDialog(title = stringResource(R.string.model_keys_title), onDismiss = onDismiss, scrollable = false) {
        LazyColumn(state = lazyListState, modifier = Modifier.fillMaxWidth().weight(1f, fill = false)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (keys.size > 1) stringResource(heading, enabled, keys.size) else stringResource(heading),
                            style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold,
                        )
                        KeyNote(stringResource(when (keys.size) {
                            0 -> R.string.model_keys_empty_hint
                            1 -> R.string.model_keys_single_hint
                            else -> R.string.model_keys_pool_hint
                        }))
                    }
                    IconButton(onClick = { onNavigate(KeyScreen.Menu) }, enabled = !saving) {
                        Icon(Icons.Default.MoreHoriz, stringResource(R.string.model_keys_manage))
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            if (keys.isEmpty()) {
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Default.Key, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(onClick = { onNavigate(KeyScreen.Editor(null)) }, enabled = !saving, shape = RoundedCornerShape(9.dp)) {
                            Icon(Icons.Default.Add, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.api_key_pool_add_short))
                        }
                        TextButton(onClick = { onNavigate(KeyScreen.Import) }, enabled = !saving) {
                            Text(stringResource(R.string.api_key_pool_import_keys))
                        }
                    }
                }
            } else {
                item {
                    ApiKeyCounts(keys)
                    Spacer(Modifier.height(10.dp))
                    if (cooldowns.isNotEmpty()) {
                        KeyNote(
                            stringResource(R.string.api_key_pool_cooling_summary, cooldowns.size, cooldowns.values.flatten().minOf { it.seconds }),
                            Modifier.padding(bottom = 8.dp),
                        )
                    }
                    if (isLarge) {
                        KeyNote(stringResource(R.string.api_key_pool_large_hint, MAX_EDITABLE_KEYS), Modifier.padding(vertical = 10.dp))
                    } else if (keys.size > 6) {
                        ApiKeyFilterField(filter, onFilterChange, Modifier.padding(bottom = 6.dp), enabled = !saving)
                    }
                }
                if (!isLarge && visible.isEmpty()) item {
                    KeyNote(stringResource(R.string.model_keys_no_matches), Modifier.padding(vertical = 14.dp))
                }
                items(visible, key = { it.id }) { key ->
                    ReorderableItem(reorderableState, key = key.id) { dragging ->
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).then(
                                if (dragging) Modifier.background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                                else Modifier
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (keys.size > 1) {
                                val drag = if (filter.isBlank() && !saving) Modifier.longPressDraggableHandle() else Modifier
                                IconButton(
                                    onClick = { onNavigate(KeyScreen.Order(key.id)) }, modifier = Modifier.size(36.dp).then(drag),
                                    enabled = !saving,
                                ) {
                                    Icon(Icons.Default.DragHandle, stringResource(R.string.model_keys_reorder), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            KeyIdentity(
                                key = key, cooling = cooldowns[key.id].orEmpty().isNotEmpty(),
                                modifier = Modifier.weight(1f).clickable(enabled = !saving) { onNavigate(KeyScreen.Editor(key.id)) }
                                    .padding(vertical = 8.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            KeyStatus(key)
                            IconButton(onClick = { onNavigate(KeyScreen.Actions(key.id)) }, modifier = Modifier.size(38.dp), enabled = !saving) {
                                Icon(Icons.Default.MoreHoriz, stringResource(R.string.model_keys_manage_entry, keyTitle(key)), Modifier.size(18.dp))
                            }
                        }
                        KeyDivider()
                    }
                }
                item {
                    if (showTestProgress) {
                        ApiKeyTestProgress(testState, started)
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        KeyCommand(testLabel, modifier = Modifier.weight(1f), enabled = !saving && enabled > 0, onClick = onTest)
                        KeyCommand(R.string.api_key_pool_clear_marks, Modifier.weight(1f), enabled = !saving) { onNavigate(KeyScreen.ClearMarks) }
                        if (!isLarge) {
                            KeyCommand(R.string.api_key_pool_add_short, Modifier.weight(1f), enabled = !saving, icon = true) {
                                onNavigate(KeyScreen.Editor(null))
                            }
                        }
                    }
                }
            }
            item { KeyNote(stringResource(R.string.model_keys_draft_hint), Modifier.padding(top = 8.dp, bottom = 6.dp)) }
        }
        if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
        KeyDialogActions(
            confirmLabel = stringResource(R.string.done), onCancel = onDismiss, onConfirm = onDone,
            enabled = !saving, cancelEnabled = !saving,
        )
    }
}

@Composable
private fun KeyCommand(
    label: Int,
    modifier: Modifier,
    enabled: Boolean,
    icon: Boolean = false,
    onClick: () -> Unit,
) {
    TextButton(onClick = onClick, enabled = enabled, modifier = modifier, contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp)) {
        if (icon) Icon(Icons.Default.Add, null, Modifier.size(14.dp))
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun ApiKeyCounts(keys: List<ApiKeyInfo>) {
    val counts = remember(keys) { keys.groupingBy { it.poolSelectionPreset() }.eachCount() }
    val presets = remember { ApiKeyPoolSelectionPreset.entries.filter { it != ApiKeyPoolSelectionPreset.ALL } }
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.025f), shape)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        presets.forEachIndexed { index, preset ->
            if (index > 0) VerticalDivider(Modifier.height(32.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    (counts[preset] ?: 0).toString(), style = MaterialTheme.typography.titleMedium,
                    color = preset.statusColor(), fontWeight = FontWeight.SemiBold,
                )
                Text(
                    stringResource(preset.labelRes()), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun ApiKeyTestProgress(state: ApiKeyPoolTestState, starting: Boolean) {
    if (starting || state.totalToTest > 0 || state.lastError != null) {
        Spacer(Modifier.height(12.dp))
        if (state.lastError != null && !starting) {
            Text(
                stringResource(R.string.model_keys_test_error), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        } else if (starting) {
            KeyNote(stringResource(R.string.model_keys_testing))
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 5.dp))
        } else if (state.totalToTest > 0) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                KeyNote(stringResource(when {
                    state.running -> R.string.model_keys_testing
                    state.paused -> R.string.model_keys_test_paused
                    else -> R.string.model_keys_test_completed
                }))
                KeyNote(stringResource(R.string.model_keys_ratio, state.tested, state.totalToTest))
            }
            LinearProgressIndicator(
                progress = { (state.tested.toFloat() / state.totalToTest).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().padding(top = 5.dp),
            )
        }
    }
}

@Composable
internal fun ApiKeyFilterField(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    OutlinedTextField(
        value = value, onValueChange = onValueChange, modifier = modifier.fillMaxWidth(), enabled = enabled,
        label = { Text(stringResource(R.string.model_keys_filter)) }, singleLine = true,
        leadingIcon = { Icon(Icons.Default.Search, null, Modifier.size(18.dp)) }, shape = RoundedCornerShape(9.dp),
    )
}

@Composable
internal fun keyTitle(key: ApiKeyInfo): String = key.keyDisplayName().ifEmpty { stringResource(R.string.model_keys_unnamed) }

@Composable
internal fun KeyIdentity(key: ApiKeyInfo, modifier: Modifier = Modifier, cooling: Boolean = false) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(keyTitle(key), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val masked = maskApiKey(key.key)
        Text(
            if (cooling) stringResource(R.string.model_keys_mask_cooling, masked) else masked,
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun KeyStatus(key: ApiKeyInfo) {
    val tint = key.statusColor()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(6.dp).background(tint, CircleShape))
        Text(key.statusLabel(), style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
    }
}

@Composable
internal fun KeyDivider() = HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.58f))

@Composable
internal fun KeyNote(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
