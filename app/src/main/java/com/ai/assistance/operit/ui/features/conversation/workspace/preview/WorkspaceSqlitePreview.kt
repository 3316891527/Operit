package com.ai.assistance.operit.ui.features.conversation.workspace.preview

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.conversation.workspace.OpenFileInfo
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton as IconButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation

private data class WorkspaceSqliteCatalog(val reader: WorkspaceSqliteReader, val objects: List<WorkspaceSqliteObject>)

@Composable
internal fun WorkspaceSqlitePreview(file: OpenFileInfo, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    key(file.path, file.environment, file.lastModified) {
        val state by produceState<Result<WorkspaceSqliteCatalog>?>(null) {
            try {
                withWorkspaceSqliteSnapshot(context, file) { reader ->
                    value = Result.success(WorkspaceSqliteCatalog(reader, reader.objects()))
                    awaitCancellation()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                AppLogger.w("WorkspaceSqlitePreview", "无法打开数据库预览", failure)
                value = Result.failure(failure)
            }
        }
        val result = state
        val catalog = result?.getOrNull()
        when {
            result == null -> PreviewLoadingBox(modifier)
            catalog != null -> WorkspaceSqliteBrowser(catalog, modifier)
            result.exceptionOrNull() is WorkspaceSqliteSourceChanged ->
                PreviewErrorBox(stringResource(R.string.workspace_preview_sqlite_changing), modifier)
            else -> PreviewErrorBox(stringResource(R.string.cannot_open_file, file.name), modifier)
        }
    }
}

@Composable
private fun WorkspaceSqliteBrowser(catalog: WorkspaceSqliteCatalog, modifier: Modifier) {
    var kind by rememberSaveable { mutableStateOf(WorkspaceSqliteKind.TABLE) }
    var selectedName by rememberSaveable { mutableStateOf<String?>(null) }
    val entries = remember(catalog, kind) { catalog.objects.filter { it.kind == kind } }
    val selected = remember(entries, selectedName) { entries.find { it.name == selectedName } }
    BackHandler(enabled = selected != null) { selectedName = null }
    Column(modifier) {
        if (selected == null) {
            PrimaryScrollableTabRow(selectedTabIndex = kind.ordinal, edgePadding = 8.dp) {
                WorkspaceSqliteKind.entries.forEach { category ->
                    Tab(selected = category == kind, onClick = { kind = category; selectedName = null },
                        text = { Text(stringResource(category.label)) })
                }
            }
            if (entries.isEmpty()) {
                PreviewErrorBox(stringResource(R.string.workspace_preview_no_objects), Modifier.weight(1f))
            } else key(kind) {
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 4.dp)) {
                    items(entries, key = { it.name }) { entry ->
                        Column(Modifier.fillMaxWidth().clickable { selectedName = entry.name }.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text(entry.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (entry.kind == WorkspaceSqliteKind.INDEX || entry.kind == WorkspaceSqliteKind.TRIGGER) {
                                Text(entry.owner, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        } else key(selected) {
            WorkspaceSqliteObjectView(catalog.reader, selected, Modifier.weight(1f)) { selectedName = null }
        }
    }
}

@Composable
private fun WorkspaceSqliteObjectView(reader: WorkspaceSqliteReader, entry: WorkspaceSqliteObject, modifier: Modifier, onBack: () -> Unit) {
    var definition by rememberSaveable { mutableStateOf(false) }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.file_manager_return))
            }
            Text(entry.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (entry.kind.hasData) {
            SecondaryTabRow(selectedTabIndex = if (definition) 1 else 0) {
                Tab(selected = !definition, onClick = { definition = false }, text = { Text(stringResource(R.string.workspace_preview_sqlite_data)) })
                Tab(selected = definition, onClick = { definition = true }, text = { Text(stringResource(R.string.workspace_preview_sqlite_structure)) })
            }
        } else HorizontalDivider()
        if (entry.kind.hasData && !definition) {
            val state = rememberSqliteQuery(reader, entry) { reader.shape(entry) }
            val shape = state?.getOrNull()
            when {
                state == null -> PreviewLoadingBox(Modifier.weight(1f))
                shape == null -> SqliteQueryError(Modifier.weight(1f))
                else -> WorkspaceSqliteData(reader, shape, Modifier.weight(1f))
            }
        } else WorkspaceSqliteStructure(reader, entry, Modifier.weight(1f))
    }
}

@Composable
private fun WorkspaceSqliteData(reader: WorkspaceSqliteReader, shape: WorkspaceSqliteShape, modifier: Modifier) {
    var pageIndex by rememberSaveable { mutableLongStateOf(0L) }
    var columnStart by rememberSaveable { mutableIntStateOf(0) }
    val firstRow = pageIndex * WORKSPACE_SQLITE_PAGE_SIZE
    val totalColumns = shape.columns.size
    // 重新打开文件时可能取得不同的列数，旧的列页位置需要落在新的范围内。
    val firstColumn = columnStart.coerceAtMost((totalColumns - 1) / WORKSPACE_GRID_COLUMNS * WORKSPACE_GRID_COLUMNS)
    val columnEnd = minOf(firstColumn + WORKSPACE_GRID_COLUMNS, totalColumns)
    val headers = shape.columns.subList(firstColumn, columnEnd)
    Column(modifier) {
        if (totalColumns > WORKSPACE_GRID_COLUMNS) WorkspacePreviewPager(
            label = stringResource(R.string.workspace_preview_columns, firstColumn + 1, columnEnd, totalColumns),
            hasPrevious = firstColumn > 0, hasNext = columnEnd < totalColumns,
            onPrevious = { columnStart = firstColumn - WORKSPACE_GRID_COLUMNS }, onNext = { columnStart = columnEnd },
            modifier = Modifier.fillMaxWidth(),
        )
        key(firstRow, firstColumn) {
            val state = rememberSqliteQuery(reader, shape, firstRow, firstColumn) { reader.page(shape, firstRow, firstColumn) }
            val page = state?.getOrNull()
            when {
                state == null -> PreviewLoadingBox(Modifier.weight(1f))
                page == null -> SqliteQueryError(Modifier.weight(1f))
                else -> {
                    val blobLabel = stringResource(R.string.workspace_preview_sqlite_blob)
                    val rows = remember(page, blobLabel) { page.rows.map { row -> row.map { it.gridText(blobLabel) } } }
                    var selection by remember { mutableStateOf<Pair<Int, Int>?>(null) }
                    WorkspacePreviewGrid(headers, rows, firstRow, Modifier.weight(1f)) { row, column -> selection = row to column }
                    selection?.let { (row, column) ->
                        WorkspaceSqliteCellView(reader, shape, firstRow + row, firstColumn + column, page.rows[row][column]) {
                            selection = null
                        }
                    }
                }
            }
            WorkspacePreviewPager(
                label = stringResource(R.string.workspace_preview_page, pageIndex + 1),
                hasPrevious = state != null && pageIndex > 0, hasNext = page?.hasNext == true,
                onPrevious = { pageIndex-- }, onNext = { pageIndex++ }, modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun WorkspaceSqliteCellView(
    reader: WorkspaceSqliteReader,
    shape: WorkspaceSqliteShape,
    row: Long,
    column: Int,
    preview: WorkspaceSqliteCell,
    onClose: () -> Unit,
) {
    WorkspacePreviewCellDialog(shape.columns[column], content = {
        var page by remember { mutableLongStateOf(0L) }
        Column {
            if (preview.hasMore) {
                key(page) {
                    val state = rememberSqliteQuery(reader, shape, row, column, page) {
                        reader.cell(shape, row, column, page * WORKSPACE_CELL_DETAIL_LIMIT)
                    }
                    val cell = state?.getOrNull()
                    when {
                        state == null -> PreviewLoadingBox(Modifier.fillMaxWidth().height(112.dp))
                        cell == null -> Text(stringResource(R.string.workspace_preview_sqlite_query_failed), color = MaterialTheme.colorScheme.error)
                        else -> SqliteCellText(cell)
                    }
                    if (page > 0 || cell?.hasMore == true) WorkspacePreviewPager(
                        label = stringResource(R.string.workspace_preview_page, page + 1),
                        hasPrevious = state != null && page > 0, hasNext = cell?.hasMore == true,
                        onPrevious = { page-- }, onNext = { page++ }, modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else SqliteCellText(preview)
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

@Composable
private fun WorkspaceSqliteStructure(reader: WorkspaceSqliteReader, entry: WorkspaceSqliteObject, modifier: Modifier) {
    val state = rememberSqliteQuery(reader, entry) { reader.definition(entry) }
    val definition = state?.getOrNull()
    when {
        state == null -> PreviewLoadingBox(modifier)
        definition == null -> SqliteQueryError(modifier)
        else -> LazyColumn(modifier, contentPadding = PaddingValues(12.dp)) {
            items(definition.fields) { field ->
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Text(field.name, style = MaterialTheme.typography.titleSmall)
                    val metadata = listOfNotNull(
                        field.type.takeIf { it.isNotBlank() },
                        "NOT NULL".takeIf { field.notNull },
                        "PK ${field.primaryKeyPosition}".takeIf { field.primaryKeyPosition > 0 },
                        field.defaultValue?.let { "DEFAULT $it" },
                    ).joinToString(" · ")
                    if (metadata.isNotBlank()) Text(metadata, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
                HorizontalDivider()
            }
            item {
                SelectionContainer(Modifier.padding(vertical = 8.dp)) {
                    val sql = definition.sql
                    if (sql != null) Text(sql, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    else Text(stringResource(R.string.workspace_preview_sqlite_no_sql), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** 列表键逐项比较查询参数，避开 Compose 2.2.21 编译展开参数时的错误。 */
@Composable
private fun <T> rememberSqliteQuery(vararg keys: Any, read: suspend () -> T): Result<T>? = key(keys.asList()) {
    val result by produceState<Result<T>?>(null) {
        value = try {
            Result.success(read())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            AppLogger.w("WorkspaceSqlitePreview", "数据库预览查询失败", failure)
            Result.failure(failure)
        }
    }
    result
}

@Composable
private fun SqliteQueryError(modifier: Modifier) = PreviewErrorBox(stringResource(R.string.workspace_preview_sqlite_query_failed), modifier)

private fun WorkspaceSqliteCell.gridText(blobLabel: String): String? = when {
    blobBytes != null -> "$blobLabel ($blobBytes)"
    hasMore -> "$text…"
    else -> text
}

private val WorkspaceSqliteKind.label: Int
    get() = when (this) {
        WorkspaceSqliteKind.TABLE -> R.string.workspace_preview_sqlite_tables
        WorkspaceSqliteKind.VIEW -> R.string.workspace_preview_sqlite_views
        WorkspaceSqliteKind.INDEX -> R.string.workspace_preview_sqlite_indexes
        WorkspaceSqliteKind.TRIGGER -> R.string.workspace_preview_sqlite_triggers
    }
