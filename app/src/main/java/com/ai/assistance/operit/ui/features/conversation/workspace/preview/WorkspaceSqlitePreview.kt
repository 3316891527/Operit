package com.ai.assistance.operit.ui.features.conversation.workspace.preview

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.conversation.workspace.OpenFileInfo
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton as IconButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation

private data class WorkspaceSqliteCatalog(val reader: WorkspaceSqliteReader, val objects: List<WorkspaceSqliteObject>)

@Composable
internal fun WorkspaceSqlitePreview(file: OpenFileInfo, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    key(file.path, file.environment, file.lastModified) {
        var attempt by remember { mutableIntStateOf(0) }
        key(attempt) {
            var copy by remember { mutableStateOf<WorkspaceSqliteCopyProgress?>(null) }
            var cancelled by remember { mutableStateOf(false) }
            val state by produceState<Result<WorkspaceSqliteCatalog>?>(null, cancelled) {
                if (cancelled) return@produceState
                try {
                    withWorkspaceSqliteReader(context, file, onCopy = { copy = it }) { reader ->
                        value = Result.success(WorkspaceSqliteCatalog(reader, reader.objects()))
                        awaitCancellation()
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (failure: Exception) {
                    AppLogger.w("WorkspaceSqlitePreview", "无法打开数据库预览", failure)
                    value = Result.failure(failure)
                }
            }
            val result = state
            val catalog = result?.getOrNull()
            val copying = copy
            when {
                cancelled -> Box(modifier, contentAlignment = Alignment.Center) {
                    TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.action_retry)) }
                }
                catalog != null -> WorkspaceSqliteBrowser(catalog, modifier)
                result?.exceptionOrNull() is WorkspaceSqliteSourceChanged ->
                    PreviewErrorBox(stringResource(R.string.workspace_preview_sqlite_changing), modifier)
                result?.exceptionOrNull() is WorkspaceSqliteInsufficientSpace ->
                    PreviewErrorBox(stringResource(R.string.workspace_sqlite_insufficient_space), modifier)
                result != null -> PreviewErrorBox(stringResource(R.string.cannot_open_file, file.name), modifier)
                copying != null -> Box(modifier, contentAlignment = Alignment.Center) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 36.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        val total = copying.total
                        Text(stringResource(R.string.workspace_sqlite_copying))
                        if (total != null && total > 0) {
                            LinearProgressIndicator(progress = { (copying.copied.toDouble() / total).coerceIn(0.0, 1.0).toFloat() }, modifier = Modifier.fillMaxWidth())
                            Text(stringResource(R.string.workspace_sqlite_copy_bytes, Formatter.formatShortFileSize(context, copying.copied),
                                Formatter.formatShortFileSize(context, total)))
                        } else LinearProgressIndicator(Modifier.fillMaxWidth())
                        TextButton(onClick = { cancelled = true }) { Text(stringResource(R.string.cancel)) }
                    }
                }
                else -> PreviewLoadingBox(modifier)
            }
        }
    }
}

@Composable
private fun WorkspaceSqliteBrowser(catalog: WorkspaceSqliteCatalog, modifier: Modifier) {
    var kind by rememberSaveable { mutableStateOf(WorkspaceSqliteKind.TABLE) }
    var selectedName by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedIndex by rememberSaveable { mutableStateOf<String?>(null) }
    val entries = remember(catalog, kind) { catalog.objects.filter { it.kind == kind } }
    val selected = remember(entries, selectedName) { entries.find { it.name == selectedName } }
    val counts = remember(catalog) { mutableStateMapOf<String, Long>() }
    BackHandler(enabled = selected != null) { selectedName = null }
    Column(modifier) {
        if (selected == null) {
            SecondaryTabRow(selectedTabIndex = kind.ordinal, modifier = Modifier.fillMaxWidth()) {
                WorkspaceSqliteKind.entries.forEach { category ->
                    Tab(selected = category == kind, onClick = { kind = category; selectedName = null },
                        text = { Text(stringResource(category.label), maxLines = 1) })
                }
            }
            if (entries.isEmpty()) {
                PreviewErrorBox(stringResource(R.string.workspace_preview_no_objects), Modifier.weight(1f))
            } else key(kind) {
                LazyColumn(Modifier.weight(1f)) {
                    items(entries, key = { it.name }) { entry ->
                        SqliteObjectRow(catalog.reader, entry, counts) {
                            if (entry.kind == WorkspaceSqliteKind.INDEX) selectedIndex = entry.name else selectedName = entry.name
                        }
                    }
                }
            }
        } else key(selected) {
            WorkspaceSqliteObjectView(catalog.reader, selected, counts, Modifier.weight(1f)) { selectedName = null }
        }
    }
    val index = entries.firstOrNull { it.kind == WorkspaceSqliteKind.INDEX && it.name == selectedIndex }
    if (index != null) WorkspaceSqliteIndexDialog(catalog.reader, index, onClose = { selectedIndex = null }) {
        kind = WorkspaceSqliteKind.TABLE
        selectedName = index.owner
        selectedIndex = null
    }
}

@Composable
private fun SqliteObjectRow(reader: WorkspaceSqliteReader, entry: WorkspaceSqliteObject, counts: MutableMap<String, Long>, onOpen: () -> Unit) {
    val fields = if (entry.kind.hasData) rememberSqliteQuery(reader, entry) { reader.fieldCount(entry) }?.getOrNull() else null
    val count = if (entry.kind.hasData) SqliteRowCount(reader, entry, counts) else null
    val index = if (entry.kind == WorkspaceSqliteKind.INDEX) rememberSqliteQuery(reader, entry) { reader.index(entry) }?.getOrNull() else null
    val uniqueLabel = stringResource(R.string.workspace_sqlite_unique)
    val metadata = when {
        fields != null && count != null -> stringResource(R.string.workspace_sqlite_object_summary, fields, count)
        fields != null -> stringResource(R.string.workspace_sqlite_field_count, fields)
        index != null -> buildList {
            add(entry.owner)
            if (index.unique) add(uniqueLabel)
            val columns = index.columns.joinToString(", ") { it.name ?: if (it.kind == -1) "rowid" else "…" }
            if (columns.isNotEmpty()) add("($columns)")
        }.joinToString(" · ")
        entry.kind == WorkspaceSqliteKind.INDEX || entry.kind == WorkspaceSqliteKind.TRIGGER -> entry.owner
        else -> null
    }
    val icon = when (entry.kind) {
        WorkspaceSqliteKind.TABLE -> painterResource(R.drawable.workspace_sqlite_table)
        WorkspaceSqliteKind.VIEW -> rememberVectorPainter(Icons.Default.Visibility)
        WorkspaceSqliteKind.INDEX -> rememberVectorPainter(Icons.AutoMirrored.Filled.List)
        WorkspaceSqliteKind.TRIGGER -> rememberVectorPainter(Icons.Default.Bolt)
    }
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).heightIn(min = 62.dp).padding(horizontal = 16.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(13.dp), verticalAlignment = Alignment.CenterVertically) {
        val tint = when (entry.kind) {
            WorkspaceSqliteKind.TABLE, WorkspaceSqliteKind.VIEW -> MaterialTheme.colorScheme.primary
            WorkspaceSqliteKind.INDEX -> MaterialTheme.colorScheme.tertiary
            WorkspaceSqliteKind.TRIGGER -> MaterialTheme.colorScheme.secondary
        }
        Icon(icon, null, Modifier.size(22.dp), tint = tint)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(entry.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            metadata?.let {
                Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(19.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    HorizontalDivider(Modifier.padding(start = 51.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun SqliteRowCount(reader: WorkspaceSqliteReader, entry: WorkspaceSqliteObject, counts: MutableMap<String, Long>): Long? {
    val count = counts[entry.name]
    if (count == null) {
        val result = rememberSqliteQuery(reader, entry) { reader.rowCount(entry) }?.getOrNull()
        LaunchedEffect(result) { if (result != null) counts[entry.name] = result }
    }
    return count
}

@Composable
private fun WorkspaceSqliteObjectView(reader: WorkspaceSqliteReader, entry: WorkspaceSqliteObject,
    counts: MutableMap<String, Long>, modifier: Modifier, onBack: () -> Unit,
) {
    var definition by rememberSaveable { mutableStateOf(false) }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().height(42.dp).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(42.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.file_manager_return), Modifier.size(20.dp))
            }
            Text(entry.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (entry.kind.hasData) {
            SecondaryTabRow(selectedTabIndex = if (definition) 1 else 0) {
                Tab(selected = !definition, onClick = { definition = false }, modifier = Modifier.height(38.dp),
                    text = { Text(stringResource(R.string.workspace_preview_sqlite_data)) })
                Tab(selected = definition, onClick = { definition = true }, modifier = Modifier.height(38.dp),
                    text = { Text(stringResource(R.string.workspace_preview_sqlite_structure)) })
            }
        } else HorizontalDivider()
        if (entry.kind.hasData && !definition) {
            val state = rememberSqliteQuery(reader, entry) { reader.shape(entry) }
            val shape = state?.getOrNull()
            when {
                state == null -> PreviewLoadingBox(Modifier.weight(1f))
                shape == null -> SqliteQueryError(Modifier.weight(1f), state.exceptionOrNull())
                else -> WorkspaceSqliteData(reader, shape, counts, Modifier.weight(1f))
            }
        } else WorkspaceSqliteStructure(reader, entry, Modifier.weight(1f))
    }
}

@Composable
private fun WorkspaceSqliteData(reader: WorkspaceSqliteReader, shape: WorkspaceSqliteShape,
    counts: MutableMap<String, Long>, modifier: Modifier,
) {
    var pageIndex by rememberSaveable { mutableLongStateOf(0L) }
    var sortColumn by rememberSaveable { mutableIntStateOf(-1) }
    var descending by rememberSaveable { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val columnState = rememberLazyListState()
    val sort = sortColumn.takeIf { it in shape.columns.indices }?.let { WorkspaceSqliteSort(it, descending) }
    val firstRow = pageIndex * WORKSPACE_SQLITE_PAGE_SIZE
    val total = SqliteRowCount(reader, shape.target, counts)
    val result = rememberSqliteQuery(reader, shape, firstRow, sort, attempt) { reader.page(shape, firstRow, 0, sort) }
    val page = result?.getOrNull()
    val columnGroups by remember(columnState) {
        derivedStateOf {
            val items = columnState.layoutInfo.visibleItemsInfo
            (items.firstOrNull()?.index ?: 0) / WORKSPACE_SQLITE_QUERY_COLUMNS..
                (items.lastOrNull()?.index ?: 0) / WORKSPACE_SQLITE_QUERY_COLUMNS
        }
    }
    val groups = remember(page) { mutableStateMapOf<Int, Result<WorkspaceSqlitePage>>() }
    LaunchedEffect(page, columnGroups) {
        if (page == null || page.rows.isEmpty()) return@LaunchedEffect
        groups.keys.filter { it !in (columnGroups.first - 1)..(columnGroups.last + 1) }.forEach { groups.remove(it) }
        for (group in columnGroups) {
            if (group == 0 || groups.containsKey(group)) continue
            groups[group] = runSqliteQuery {
                reader.page(shape, firstRow, group * WORKSPACE_SQLITE_QUERY_COLUMNS, sort, page.version)
            }
        }
    }
    val groupError = columnGroups.firstNotNullOfOrNull { groups[it]?.exceptionOrNull() }
    val error = result?.exceptionOrNull() ?: groupError
    Column(modifier) {
        when {
            error != null -> Column(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                SqliteQueryError(Modifier.fillMaxWidth(), error)
                TextButton(onClick = { counts.remove(shape.target.name); attempt++ }) { Text(stringResource(R.string.action_retry)) }
            }
            page == null -> PreviewLoadingBox(Modifier.weight(1f))
            else -> key(firstRow, sort, attempt) {
                var selection by remember { mutableStateOf<SqliteCellSelection?>(null) }
                WorkspaceSqliteGrid(shape.columns, columnState, firstRow, page.rows.size, sort,
                    valueAt = { row, column ->
                        val group = column / WORKSPACE_SQLITE_QUERY_COLUMNS
                        val loaded = if (group == 0) page else groups[group]?.getOrNull()
                        loaded?.rows?.getOrNull(row)?.getOrNull(column % WORKSPACE_SQLITE_QUERY_COLUMNS)
                    },
                    onSort = { column ->
                        descending = sortColumn == column && !descending
                        sortColumn = column
                        pageIndex = 0
                    },
                    onCell = { row, column, cell -> selection = SqliteCellSelection(firstRow + row, column, cell) },
                    modifier = Modifier.weight(1f),
                )
                selection?.let { WorkspaceSqliteCellView(reader, shape, it, sort, page.version) { selection = null } }
            }
        }
        SqlitePagingBar(pageIndex, firstRow, page, total, previous = { pageIndex-- }, next = { pageIndex++ })
    }
}

@Composable
private fun SqlitePagingBar(pageIndex: Long, firstRow: Long, page: WorkspaceSqlitePage?, total: Long?, previous: () -> Unit, next: () -> Unit) {
    val rows = page?.rows?.size ?: 0
    val lastRow = firstRow + rows
    val totalPages = total?.let { maxOf(1, (it / WORKSPACE_SQLITE_PAGE_SIZE) + if (it % WORKSPACE_SQLITE_PAGE_SIZE > 0) 1 else 0) }
    val pageLabel = if (totalPages == null) stringResource(R.string.workspace_preview_page, pageIndex + 1)
        else stringResource(R.string.workspace_sqlite_current_page, pageIndex + 1, totalPages)
    val range = if (page == null) null else if (rows == 0 && total != null) stringResource(R.string.workspace_sqlite_count, total)
        else if (rows == 0) null else if (total != null) stringResource(R.string.workspace_sqlite_full_range, total, firstRow + 1, lastRow, rows)
        else stringResource(R.string.workspace_sqlite_range, firstRow + 1, lastRow, rows)
    HorizontalDivider()
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).background(MaterialTheme.colorScheme.surfaceContainerLow).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IconButton(previous, enabled = pageIndex > 0) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.workspace_preview_previous))
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(pageLabel, style = MaterialTheme.typography.labelLarge)
            range?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) }
        }
        IconButton(next, enabled = page?.hasNext == true) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.workspace_preview_next))
        }
    }
}

private data class SqliteCellSelection(val row: Long, val column: Int, val cell: WorkspaceSqliteCell)

@Composable
private fun WorkspaceSqliteCellView(reader: WorkspaceSqliteReader, shape: WorkspaceSqliteShape, selection: SqliteCellSelection,
    sort: WorkspaceSqliteSort?, version: Long, onClose: () -> Unit,
) {
    WorkspacePreviewCellDialog(shape.columns[selection.column], content = {
        var page by remember { mutableLongStateOf(0L) }
        Column {
            if (selection.cell.hasMore) {
                val state = rememberSqliteQuery(reader, shape, selection, sort, version, page) {
                    reader.cell(shape, selection.row, selection.column, page * WORKSPACE_CELL_DETAIL_LIMIT, sort, version)
                }
                val cell = state?.getOrNull()
                when {
                    state == null -> PreviewLoadingBox(Modifier.fillMaxWidth().height(112.dp))
                    cell == null -> SqliteQueryError(Modifier.fillMaxWidth(), state.exceptionOrNull())
                    else -> SqliteCellText(cell)
                }
                if (page > 0 || cell?.hasMore == true) WorkspacePreviewPager(
                    label = stringResource(R.string.workspace_preview_page, page + 1),
                    hasPrevious = state != null && page > 0, hasNext = cell?.hasMore == true,
                    onPrevious = { page-- }, onNext = { page++ }, modifier = Modifier.fillMaxWidth(),
                )
            } else SqliteCellText(selection.cell)
        }
    }, onDismiss = onClose)
}

@Composable
private fun SqliteCellText(cell: WorkspaceSqliteCell) {
    val bytes = cell.blobBytes
    val text = when {
        bytes != null -> stringResource(R.string.workspace_preview_sqlite_blob_size, bytes)
        cell.text != null -> cell.text
        else -> "NULL"
    }
    WorkspacePreviewCellText(text)
}

/** 列表键逐项比较查询参数，避开 Compose 2.2.21 编译展开参数时的错误。 */
@Composable
internal fun <T> rememberSqliteQuery(vararg keys: Any?, read: suspend () -> T): Result<T>? = key(keys.asList()) {
    val result by produceState<Result<T>?>(null) { value = runSqliteQuery(read) }
    result
}

private suspend fun <T> runSqliteQuery(read: suspend () -> T): Result<T> = try {
    Result.success(read())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Exception) {
    AppLogger.w("WorkspaceSqlitePreview", "数据库预览查询失败", failure)
    Result.failure(failure)
}

@Composable
internal fun SqliteQueryError(modifier: Modifier, error: Throwable? = null) = PreviewErrorBox(
    stringResource(if (error is WorkspaceSqliteSourceChanged) R.string.workspace_sqlite_rows_changed
        else R.string.workspace_preview_sqlite_query_failed), modifier,
)

private val WorkspaceSqliteKind.label: Int
    get() = when (this) {
        WorkspaceSqliteKind.TABLE -> R.string.workspace_preview_sqlite_tables
        WorkspaceSqliteKind.VIEW -> R.string.workspace_preview_sqlite_views
        WorkspaceSqliteKind.INDEX -> R.string.workspace_preview_sqlite_indexes
        WorkspaceSqliteKind.TRIGGER -> R.string.workspace_preview_sqlite_triggers
    }
