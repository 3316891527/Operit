package com.ai.assistance.operit.ui.features.conversation.workspace.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.theme.script.ThemeScriptAlertDialog as AlertDialog
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton as IconButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

@Composable
internal fun WorkspacePreviewGrid(
    headers: List<String>,
    rows: List<List<String?>>,
    firstRow: Long,
    modifier: Modifier = Modifier,
    onCellOpen: ((Int, Int) -> Unit)? = null,
) {
    BoxWithConstraints(modifier) {
        val indexWidth = 64.dp
        val columnWidth = if (headers.isEmpty()) 152.dp else maxOf(152.dp, (maxWidth - indexWidth) / headers.size)
        val width = maxOf(maxWidth, indexWidth + columnWidth * headers.size)
        val scroll = rememberScrollState()
        Column(Modifier.fillMaxSize().horizontalScroll(scroll).width(width)) {
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant), verticalAlignment = Alignment.CenterVertically) {
                Text("#", Modifier.width(indexWidth).padding(horizontal = 12.dp, vertical = 10.dp))
                headers.forEach { label ->
                    Text(
                        label, Modifier.width(columnWidth).semantics { heading() }.padding(horizontal = 12.dp, vertical = 10.dp),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
            HorizontalDivider()
            if (rows.isEmpty()) {
                Box(Modifier.width(this@BoxWithConstraints.maxWidth).weight(1f), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.workspace_preview_no_rows), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else LazyColumn(Modifier.weight(1f)) {
                itemsIndexed(rows) { index, row ->
                    Row(
                        Modifier.fillMaxWidth().background(
                            if (index % 2 == 0) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            (firstRow + index + 1).toString(),
                            Modifier.width(indexWidth).padding(horizontal = 8.dp, vertical = 10.dp),
                            maxLines = 1, style = MaterialTheme.typography.labelMedium,
                        )
                        row.forEachIndexed { column, value ->
                            val openCell = if (onCellOpen == null) Modifier else Modifier.clickable { onCellOpen(index, column) }
                            Text(
                                value ?: "NULL", Modifier.width(columnWidth).then(openCell).padding(horizontal = 12.dp, vertical = 10.dp),
                                color = if (value == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                }
            }
        }
    }
}

@Composable
internal fun WorkspacePreviewPager(
    label: String,
    hasPrevious: Boolean,
    hasNext: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier, horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onPrevious, enabled = hasPrevious) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.workspace_preview_previous))
        }
        Text(label, style = MaterialTheme.typography.labelLarge)
        IconButton(onClick = onNext, enabled = hasNext) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.workspace_preview_next))
        }
    }
}

@Composable
internal fun WorkspacePreviewCellDialog(
    title: String,
    content: @Composable () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = content,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
internal fun WorkspacePreviewCellText(text: String, modifier: Modifier = Modifier) {
    SelectionContainer(modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
