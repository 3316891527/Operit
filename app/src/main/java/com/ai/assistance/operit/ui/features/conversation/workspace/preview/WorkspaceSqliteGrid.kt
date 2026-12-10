package com.ai.assistance.operit.ui.features.conversation.workspace.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

/** 每页最多 100 行。横轴只组合可见列，行号与表头共用纵向滚动位置。 */
@Composable
internal fun WorkspaceSqliteGrid(
    columns: List<String>,
    columnState: LazyListState,
    firstRow: Long,
    rowCount: Int,
    sort: WorkspaceSqliteSort?,
    valueAt: (Int, Int) -> WorkspaceSqliteCell?,
    onSort: (Int) -> Unit,
    onCell: (Int, Int, WorkspaceSqliteCell) -> Unit,
    modifier: Modifier = Modifier,
) {
    val y = rememberScrollState()
    val line = MaterialTheme.colorScheme.outlineVariant
    val header = MaterialTheme.colorScheme.surfaceContainerHigh
    val surface = MaterialTheme.colorScheme.surface
    val alt = MaterialTheme.colorScheme.surfaceContainerLow
    val indexWidth = maxOf(42, (firstRow + rowCount).toString().length * 8 + 18).dp
    val blobLabel = stringResource(R.string.workspace_preview_sqlite_blob)
    val frozenHeader = Modifier
        .height(38.dp)
        .zIndex(1f)
        .offset { IntOffset(0, y.value) }
        .fillMaxWidth()
        .background(header)
        .sqliteGridLines(line)
        .padding(horizontal = 9.dp)
    val cell = Modifier.fillMaxWidth().height(42.dp)
    Box(modifier.fillMaxWidth().background(surface)) {
        Row(Modifier.fillMaxWidth().verticalScroll(y)) {
            Column(Modifier.width(indexWidth)) {
                Box(frozenHeader, contentAlignment = Alignment.Center) {
                    Text("#", style = MaterialTheme.typography.labelMedium)
                }
                repeat(rowCount) { row ->
                    Box(cell.background(if (row % 2 == 0) surface else alt).sqliteGridLines(line), contentAlignment = Alignment.Center) {
                        Text((firstRow + row + 1).toString(), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                }
            }
            LazyRow(Modifier.weight(1f), state = columnState) {
                itemsIndexed(columns, key = { index, _ -> index }) { index, title ->
                    val width = (title.length.coerceIn(19, 28) * 8 + 18).dp
                    val sorted = sort?.column == index
                    Column(Modifier.width(width)) {
                        Row(frozenHeader.clickable(role = Role.Button) { onSort(index) }.semantics { heading() },
                            horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(title, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelLarge)
                            if (sorted) {
                                val descending = sort?.descending == true
                                Icon(if (descending) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                                    stringResource(if (descending) R.string.workspace_sqlite_descending else R.string.workspace_sqlite_ascending),
                                    Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                        repeat(rowCount) { row ->
                            val value = valueAt(row, index)
                            val background = if (row % 2 == 0) surface else alt
                            val open = if (value == null) Modifier else Modifier.clickable { onCell(row, index, value) }
                            Box(cell.background(background).sqliteGridLines(line).then(open).padding(horizontal = 9.dp),
                                contentAlignment = Alignment.CenterStart) {
                                val text = when {
                                    value == null -> "…"
                                    value.blobBytes != null -> "$blobLabel (${value.blobBytes})"
                                    value.text == null -> "NULL"
                                    value.hasMore -> value.text + "…"
                                    else -> value.text
                                }
                                Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                                    color = if (value?.text == null && value?.blobBytes == null) MaterialTheme.colorScheme.onSurfaceVariant
                                    else MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
            }
        }
        if (rowCount == 0) {
            Box(Modifier.fillMaxSize().padding(top = 38.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.workspace_preview_no_rows), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun Modifier.sqliteGridLines(color: Color): Modifier = drawWithContent {
    drawContent()
    val x = if (layoutDirection == LayoutDirection.Ltr) size.width - 0.5f else 0.5f
    val bottom = size.height - 0.5f
    drawLine(color, Offset(x, 0f), Offset(x, size.height))
    drawLine(color, Offset(0f, bottom), Offset(size.width, bottom))
}
