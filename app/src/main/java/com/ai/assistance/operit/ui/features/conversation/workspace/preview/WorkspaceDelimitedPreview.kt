package com.ai.assistance.operit.ui.features.conversation.workspace.preview

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.conversation.workspace.editor.EditorTextSnapshot
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

@Composable
internal fun WorkspaceDelimitedPreview(source: EditorTextSnapshot, separator: Char, modifier: Modifier = Modifier) {
    key(source, separator) {
        val parsed by produceState<Result<WorkspaceDelimitedDocument>?>(null) {
            value = withContext(Dispatchers.Default) {
                val execution = currentCoroutineContext()
                try {
                    Result.success(WorkspaceDelimitedDocument.parse(source.toString(), separator) { execution.ensureActive() })
                } catch (error: WorkspaceDelimitedSyntaxException) {
                    Result.failure(error)
                }
            }
        }
        val result = parsed
        when {
            result == null -> PreviewLoadingBox(modifier)
            result.isFailure -> {
                val error = result.exceptionOrNull() as WorkspaceDelimitedSyntaxException
                PreviewErrorBox(stringResource(R.string.workspace_preview_delimited_invalid, error.record), modifier)
            }
            else -> WorkspaceDelimitedTable(result.getOrThrow(), modifier)
        }
    }
}

@Composable
private fun WorkspaceDelimitedTable(document: WorkspaceDelimitedDocument, modifier: Modifier) {
    var header by remember { mutableStateOf(true) }
    var rowPage by remember { mutableIntStateOf(0) }
    var columnStart by remember { mutableIntStateOf(0) }
    Column(modifier) {
        FilterChip(selected = header, onClick = { header = !header; rowPage = 0 },
            label = { Text(stringResource(R.string.workspace_preview_first_row_header)) },
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        if (document.columnCount > WORKSPACE_GRID_COLUMNS) {
            WorkspacePreviewPager(
                label = stringResource(R.string.workspace_preview_columns, columnStart + 1,
                    minOf(columnStart + WORKSPACE_GRID_COLUMNS, document.columnCount), document.columnCount),
                hasPrevious = columnStart > 0, hasNext = columnStart + WORKSPACE_GRID_COLUMNS < document.columnCount,
                onPrevious = { columnStart -= WORKSPACE_GRID_COLUMNS }, onNext = { columnStart += WORKSPACE_GRID_COLUMNS },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        key(rowPage, columnStart, header) {
            val page by produceState<WorkspaceDelimitedPage?>(null) {
                value = withContext(Dispatchers.Default) {
                    val execution = currentCoroutineContext()
                    document.page(rowPage, columnStart, header) { execution.ensureActive() }
                }
            }
            val table = page
            if (table == null) {
                PreviewLoadingBox(Modifier.weight(1f))
            } else {
                val headers = table.headers.mapIndexed { index, field ->
                    val label = remember(field) { field?.display(document.source, WORKSPACE_GRID_TEXT_LIMIT) }
                    if (label.isNullOrBlank()) stringResource(R.string.workspace_preview_column, columnStart + index + 1) else label
                }
                val cells = remember(table) {
                    table.rows.map { row -> row.map { it?.display(document.source, WORKSPACE_GRID_TEXT_LIMIT).orEmpty() } }
                }
                var selected by remember { mutableStateOf<Pair<Int, Int>?>(null) }
                WorkspacePreviewGrid(headers, cells, table.firstRow.toLong(), Modifier.weight(1f)) { row, column ->
                    selected = row to column
                }
                selected?.let { (row, column) ->
                    val text = remember(row, column) {
                        table.rows[row][column]?.display(document.source, WORKSPACE_CELL_DETAIL_LIMIT).orEmpty()
                    }
                    WorkspacePreviewCellDialog(title = headers[column], content = { WorkspacePreviewCellText(text) }) {
                        selected = null
                    }
                }
            }
            WorkspacePreviewPager(
                label = stringResource(R.string.workspace_preview_page, rowPage + 1),
                hasPrevious = table != null && rowPage > 0, hasNext = table?.hasNext == true,
                onPrevious = { rowPage-- }, onNext = { rowPage++ }, modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
