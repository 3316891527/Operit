package com.ai.assistance.operit.ui.features.management.settings.screens.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.workbench.ThemeWorkbenchSegments
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton as IconButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

@Composable
internal fun ThemeChangeSheet(editor: InlineEditor, names: ThemeChangeIndex, history: Boolean, close: () -> Unit) {
    val session = editor.session
    val steps by session.steps.collectAsState()
    val baseline by session.baseline.collectAsState()
    val diff = steps.current.differences(baseline)
    var log by remember { mutableStateOf(history) }
    Dialog(onDismissRequest = close) {
        Surface(Modifier.fillMaxWidth().fillMaxHeight(.86f), shape = RoundedCornerShape(22.dp)) {
            Column {
                Row(Modifier.padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.inline_records), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = close) { Icon(Icons.Default.Close, stringResource(R.string.close)) }
                }
                ThemeWorkbenchSegments(listOf("fields" to stringResource(R.string.inline_changes, diff.size),
                    "steps" to stringResource(R.string.inline_history) + " · ${steps.frames.lastIndex}"), if (log) "steps" else "fields") { log = it == "steps" }
                if (log) {
                    Text(stringResource(R.string.inline_history_hint), Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(10.dp)) {
                        items(steps.frames.indices.reversed().toList(), key = { it }) { i ->
                            val now = steps.frames[i]
                            val before = if (i == 0) baseline else steps.frames[i - 1]
                            val keys = now.differences(before)
                            val here = steps.index == i
                            val title = when {
                                i == 0 && keys.isEmpty() -> stringResource(R.string.theme_workbench_saved)
                                i == 0 -> stringResource(R.string.inline_earliest)
                                else -> keys.take(2).joinToString(" · ") { names.label(it) }
                            }
                            Row(Modifier.fillMaxWidth().background(if (here) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                RoundedCornerShape(12.dp)).clickable { session.jumpTo(i); close() }.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(i.toString(), style = MaterialTheme.typography.labelMedium)
                                Column(Modifier.weight(1f)) {
                                    Text(title, style = MaterialTheme.typography.titleSmall)
                                    if (keys.isNotEmpty()) Text(if (keys.size == 1) {
                                        val k = keys.first()
                                        names.value(before, k) + " → " + names.value(now, k)
                                    } else stringResource(R.string.inline_changes, keys.size), style = MaterialTheme.typography.bodySmall)
                                }
                                if (here) Text(stringResource(R.string.inline_current), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                } else if (diff.isEmpty()) {
                    Text(stringResource(R.string.theme_workbench_saved), Modifier.padding(16.dp))
                } else LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                    diff.groupBy(::blockOf).toSortedMap().forEach { (block, keys) ->
                        item { Text(stringResource(block.title), Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelMedium) }
                        items(keys, key = { it }) { key ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).clickable { close(); editor.go(block, key) }.padding(vertical = 10.dp)) {
                                    Text(names.label(key), style = MaterialTheme.typography.bodyMedium)
                                    Text(names.value(baseline, key) + " → " + names.value(steps.current, key),
                                        maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { session.restoreSetting(key) }) {
                                    Icon(Icons.Default.Restore, stringResource(R.string.inline_restore) + " · " + names.label(key))
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .45f))
                        }
                    }
                }
            }
        }
    }
}
