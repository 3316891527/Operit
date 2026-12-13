package com.ai.assistance.operit.ui.features.management.databackup.components

import android.text.format.Formatter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.backup.*
import com.ai.assistance.operit.ui.theme.script.ThemeScriptButton as Button
import com.ai.assistance.operit.ui.theme.script.ThemeScriptOutlinedButton as OutlinedButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeOutlinedTextField as OutlinedTextField
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun archiveDate(time: Long, pattern: String = "yyyy-MM-dd HH:mm"): String =
    SimpleDateFormat(pattern, Locale.getDefault()).format(Date(time))

@Composable
internal fun archiveSize(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)

@Composable
internal fun BackupHeading(title: String, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Medium)
        actions()
    }
}

@Composable
internal fun BackupCaption(value: String, modifier: Modifier = Modifier) {
    Text(value, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun BackupRule() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))
}

@Composable
internal fun ArchiveActions(primary: String, secondary: String, onPrimary: () -> Unit,
    onSecondary: () -> Unit, enabled: Boolean, secondaryEnabled: Boolean = enabled) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onPrimary, Modifier.weight(1f), enabled = enabled, shape = RoundedCornerShape(9.dp),
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)) {
            Icon(Icons.Default.Add, null, Modifier.size(17.dp))
            Spacer(Modifier.width(4.dp))
            Text(primary, fontSize = 13.sp)
        }
        OutlinedButton(onSecondary, Modifier.weight(1f), enabled = secondaryEnabled, shape = RoundedCornerShape(9.dp),
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)) {
            Icon(Icons.Default.History, null, Modifier.size(17.dp))
            Spacer(Modifier.width(4.dp))
            Text(secondary, fontSize = 13.sp)
        }
    }
}

@Composable
internal fun SnapshotPanel(
    snapshots: List<BackupArchive>, selected: BackupArchive?, loading: Boolean, busy: Boolean,
    onSelect: (BackupArchive) -> Unit, onDetails: (BackupArchive) -> Unit,
    onCreate: () -> Unit, onPick: () -> Unit, onRestore: (BackupArchive) -> Unit,
    status: @Composable () -> Unit,
) {
    DataBackupCard {
        Column(Modifier.padding(horizontal = 15.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Layers, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
                BackupCaption(stringResource(R.string.data_backup_snapshot_title), Modifier.weight(1f))
                TextButton(onClick = onPick, enabled = !busy, contentPadding = PaddingValues(0.dp)) {
                    Text(stringResource(R.string.bw_from_file), fontSize = 12.sp)
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(16.dp))
                }
            }
            if (selected != null) {
                Row(Modifier.fillMaxWidth().clickable { onDetails(selected) }.heightIn(min = 44.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(archiveDate(selected.modified, "MM.dd  HH:mm"), Modifier.weight(1f),
                        fontSize = 23.sp, fontWeight = FontWeight.Medium)
                    BackupCaption(archiveSize(selected.bytes))
                }
            } else {
                BackupCaption(stringResource(when {
                    loading -> R.string.bw_scanning
                    snapshots.isEmpty() -> R.string.data_backup_never
                    else -> R.string.bw_changed
                }), Modifier.padding(vertical = 12.dp))
            }
            if (snapshots.isNotEmpty()) {
                SnapshotScale(snapshots, selected, onSelect)
            } else if (!loading) {
                BackupCaption(stringResource(R.string.data_backup_snapshot_desc))
            }
            ArchiveActions(stringResource(R.string.bw_create), stringResource(R.string.bw_restore),
                onCreate, { selected?.let(onRestore) }, !busy, !busy && selected != null && !loading)
            status()
        }
    }
}

@Composable
private fun SnapshotScale(files: List<BackupArchive>, selected: BackupArchive?, onSelect: (BackupArchive) -> Unit) {
    val axis = remember(files) { files.asReversed() }
    val state = rememberLazyListState()
    val mark = MaterialTheme.colorScheme.onSurfaceVariant
    val active = MaterialTheme.colorScheme.primary
    LaunchedEffect(axis, selected?.key) {
        val index = axis.indexOfFirst { it.key == selected?.key }
        if (index >= 0 && state.layoutInfo.visibleItemsInfo.none { it.index == index }) state.scrollToItem(index)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cell = (maxWidth / axis.size.coerceIn(1, 4)).coerceAtLeast(62.dp)
        LazyRow(state = state) {
            itemsIndexed(axis, key = { _, file -> file.key }) { index, file ->
                val chosen = selected?.key == file.key
                val description = "${archiveDate(file.modified)} · ${archiveSize(file.bytes)} · ${file.file.name}"
                Column(Modifier.width(cell).selectable(selected = chosen, onClick = { onSelect(file) })
                    .semantics { contentDescription = description }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Canvas(Modifier.fillMaxWidth().height(27.dp)) {
                        for (i in -6..5) {
                            if (i == 0 || (index == 0 && i < 0) || (index == axis.lastIndex && i > 0)) continue
                            val x = center.x + size.width * i / 12f
                            val h = (if (i % 3 == 0) 6.dp else 3.dp).toPx()
                            drawLine(mark.copy(alpha = .36f), Offset(x, center.y - h), Offset(x, center.y + h), 1.dp.toPx())
                        }
                        if (chosen) {
                            drawCircle(active.copy(alpha = .2f), 10.dp.toPx())
                            drawCircle(active, 5.dp.toPx())
                        } else drawCircle(mark, 3.5.dp.toPx(), style = Stroke(1.dp.toPx()))
                    }
                    Text(archiveDate(file.modified, "MM.dd"), color = if (chosen) active else mark, fontSize = 12.sp)
                }
            }
        }
    }
}

private val ArchiveKind.label: Int get() = when (this) {
    ArchiveKind.SNAPSHOT -> R.string.data_backup_snapshot_title
    ArchiveKind.DATABASE -> R.string.bw_database
    ArchiveKind.CHAT -> R.string.data_backup_count_chats
    ArchiveKind.CHARACTER -> R.string.data_backup_count_characters
    ArchiveKind.MEMORY -> R.string.bw_memory
    ArchiveKind.MODEL -> R.string.bw_models
}

private val ArchiveKind.icon get() = when (this) {
    ArchiveKind.SNAPSHOT -> Icons.Default.Layers
    ArchiveKind.DATABASE -> Icons.Default.Storage
    ArchiveKind.CHAT -> Icons.Default.ChatBubbleOutline
    ArchiveKind.CHARACTER -> Icons.Default.AssignmentInd
    ArchiveKind.MEMORY -> Icons.Default.Psychology
    ArchiveKind.MODEL -> Icons.Default.Inventory2
}

@Composable
internal fun ArchiveListRow(file: BackupArchive, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(file.kind.icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            val type = when {
                file.kind != ArchiveKind.DATABASE -> file.kind.label
                file.file.name.startsWith("room_db_manual_backup_") -> R.string.bw_manual
                else -> R.string.bw_auto
            }
            Text("${stringResource(type)}  ·  ${file.file.extension.uppercase(Locale.ROOT)}", fontSize = 14.sp)
            BackupCaption(archiveDate(file.modified))
        }
        BackupCaption(archiveSize(file.bytes))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(16.dp))
    }
    BackupRule()
}

@Composable
internal fun ArchiveDetails(file: BackupArchive, busy: Boolean, onClose: () -> Unit, onRestore: () -> Unit) {
    val restorable = file.kind == ArchiveKind.SNAPSHOT || file.kind == ArchiveKind.DATABASE
    DataBackupDialog(onDismissRequest = onClose, title = { Text(stringResource(file.kind.label)) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(file.file.name, fontSize = 15.sp)
            BackupCaption("${archiveDate(file.modified, "yyyy-MM-dd HH:mm:ss")}  ·  ${archiveSize(file.bytes)}")
            BackupCaption(file.file.absolutePath)
            BackupCaption(stringResource(when (file.kind) {
                ArchiveKind.DATABASE -> R.string.backup_room_db_low_level_desc
                ArchiveKind.SNAPSHOT -> R.string.backup_raw_snapshot_desc
                else -> R.string.bw_single_hint
            }))
        }
    }, confirmButton = {
        if (restorable) Button(onClick = onRestore, enabled = !busy) { Text(stringResource(R.string.bw_restore)) }
        else TextButton(onClick = onClose) { Text(stringResource(R.string.data_backup_done)) }
    }, dismissButton = { if (restorable) TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } })
}

@Composable
private fun ArchiveTotals(files: List<BackupArchive>) {
    val totals = remember(files) {
        val groups = LongArray(3)
        for (item in files) groups[when (item.kind) {
            ArchiveKind.SNAPSHOT -> 0
            ArchiveKind.DATABASE -> 1
            else -> 2
        }] += item.bytes
        groups
    }
    val colors = listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary,
        MaterialTheme.colorScheme.outline)
    val names = listOf(R.string.bw_snapshots, R.string.bw_database, R.string.bw_single)
    if (totals.sum() > 0L) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            totals.forEachIndexed { i, bytes ->
                if (bytes > 0) Spacer(Modifier.weight(bytes.toFloat() / totals.sum()).height(6.dp)
                    .background(colors[i], RoundedCornerShape(3.dp)))
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
            totals.forEachIndexed { i, bytes ->
                BackupCaption("${stringResource(names[i])} ${archiveSize(bytes)}", Modifier.weight(1f))
            }
        }
    }
}

@Composable
internal fun ArchivePage(index: ArchiveIndex, scanning: Boolean, databaseOnly: Boolean, onOpen: (BackupArchive) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable(databaseOnly) { mutableStateOf(if (databaseOnly) ArchiveKind.DATABASE else null) }
    val labels = ArchiveKind.values().associateWith { stringResource(it.label) }
    // 大目录按日期分组和搜索时复用格式化器，不阻塞输入和滚动。
    val days by produceState<Map<String, List<BackupArchive>>?>(null, index, query, filter, labels) {
        val term = query.trim()
        val kind = filter
        value = withContext(Dispatchers.Default) {
            val date = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
            val grouped = linkedMapOf<String, MutableList<BackupArchive>>()
            for (file in index.files) {
                if (kind != null && file.kind != kind) continue
                val time = date.format(Date(file.modified))
                if (term.isNotEmpty() && !file.file.name.contains(term, true) &&
                    !labels.getValue(file.kind).contains(term, true) && !time.contains(term)) continue
                grouped.getOrPut(time.substringBefore(' ')) { mutableListOf() }.add(file)
            }
            grouped
        }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(query, filter) { listState.scrollToItem(0) }
    LazyColumn(state = listState, contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp)) {
        item {
            BackupHeading(stringResource(R.string.data_backup_files)) {
                BackupCaption("${stringResource(R.string.data_backup_file_count, index.files.size)} · ${archiveSize(index.files.sumOf { it.bytes })}")
            }
            ArchiveTotals(index.files)
            if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (index.incomplete) BackupCaption(stringResource(R.string.bw_incomplete))
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true,
                placeholder = { BackupCaption(stringResource(R.string.bw_search)) },
                leadingIcon = { Icon(Icons.Default.Search, null) }, shape = RoundedCornerShape(10.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                FilterChip(filter == null, { filter = null }, label = { Text(stringResource(R.string.bw_all)) })
                labels.forEach { (kind, label) ->
                    FilterChip(filter == kind, { filter = kind }, label = { Text(label) })
                }
            }
            if (!scanning && days?.isEmpty() == true) BackupCaption(stringResource(R.string.bw_empty))
        }
        days.orEmpty().forEach { (date, files) ->
            item(key = date) {
                Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp)) {
                    BackupCaption(date, Modifier.weight(1f))
                    BackupCaption(archiveSize(files.sumOf { it.bytes }))
                }
                BackupRule()
            }
            items(files, key = { it.key }) { file -> ArchiveListRow(file) { onOpen(file) } }
        }
    }
}

@Composable
internal fun WorkspaceLink(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector,
    detail: String = "", subtitle: String = "", showStatusDot: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp).padding(vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp)
            if (subtitle.isNotEmpty()) BackupCaption(subtitle)
        }
        if (detail.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (showStatusDot) {
                    val green = if (MaterialTheme.colorScheme.surface.luminance() < .5f) {
                        Color(0xFF71D2AD)
                    } else {
                        Color(0xFF087357)
                    }
                    Spacer(Modifier.size(6.dp).background(green, CircleShape))
                }
                BackupCaption(detail)
            }
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(17.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun TransferHeading(profile: String) {
    Row(Modifier.fillMaxWidth().padding(top = 13.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${stringResource(R.string.bw_transfer)}  ·  $profile", Modifier.weight(1f), maxLines = 1,
            overflow = TextOverflow.Ellipsis, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        listOf(R.string.backup_export, R.string.backup_import).forEach { label ->
            Box(Modifier.width(48.dp), contentAlignment = Alignment.Center) { BackupCaption(stringResource(label)) }
        }
    }
    BackupRule()
}
