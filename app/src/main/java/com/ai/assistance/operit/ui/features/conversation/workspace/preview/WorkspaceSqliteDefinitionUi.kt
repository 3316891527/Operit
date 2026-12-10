package com.ai.assistance.operit.ui.features.conversation.workspace.preview

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as CodeText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.theme.script.ThemeScriptAlertDialog as AlertDialog
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import kotlinx.coroutines.launch

@Composable
internal fun WorkspaceSqliteStructure(reader: WorkspaceSqliteReader, entry: WorkspaceSqliteObject, modifier: Modifier) {
    val state = rememberSqliteQuery(reader, entry) { reader.definition(entry) }
    val definition = state?.getOrNull()
    when {
        state == null -> PreviewLoadingBox(modifier)
        definition == null -> SqliteQueryError(modifier, state.exceptionOrNull())
        else -> LazyColumn(modifier, contentPadding = PaddingValues(bottom = 12.dp)) {
            if (entry.kind.hasData) {
                item {
                    SqliteSectionTitle(stringResource(R.string.workspace_sqlite_field_count, definition.fields.size))
                    SqliteMetadataRow(
                        stringResource(R.string.workspace_sqlite_field_name), stringResource(R.string.workspace_sqlite_field_type),
                        stringResource(R.string.workspace_sqlite_constraints), heading = true,
                    )
                }
                items(definition.fields, key = { it.name }) { field ->
                    val primary = stringResource(R.string.workspace_sqlite_primary)
                    val notNull = stringResource(R.string.workspace_sqlite_not_null)
                    val defaultLabel = field.defaultValue?.let { stringResource(R.string.workspace_sqlite_default_value, it) }
                    val referenceLabels = field.references.map { stringResource(R.string.workspace_sqlite_reference, it) }
                    val constraints = buildList {
                        if (field.primaryKeyPosition > 0) add(primary)
                        if (field.notNull) add(notNull)
                        for (key in field.uniqueKeys) add("UNIQUE(${key.joinToString(", ")})")
                        defaultLabel?.let { add(it) }
                        addAll(referenceLabels)
                    }
                    SqliteMetadataRow(field.name, field.type.ifBlank { "—" }, constraints.joinToString(" · ").ifEmpty { "—" })
                }
            } else if (entry.kind == WorkspaceSqliteKind.TRIGGER) {
                item { SqliteProperty(stringResource(R.string.workspace_sqlite_owner), entry.owner) }
            }
            item { SqliteDefinitionCode(definition.sql, stringResource(if (entry.kind == WorkspaceSqliteKind.TABLE)
                R.string.workspace_sqlite_create_table else R.string.workspace_sqlite_create_statement)) }
        }
    }
}

@Composable
internal fun WorkspaceSqliteIndexDialog(
    reader: WorkspaceSqliteReader,
    entry: WorkspaceSqliteObject,
    onClose: () -> Unit,
    onTable: () -> Unit,
) {
    val state = rememberSqliteQuery(reader, entry) { reader.index(entry) to reader.definition(entry) }
    val detail = state?.getOrNull()
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.workspace_sqlite_index_details)) },
        text = {
            when {
                state == null -> PreviewLoadingBox(Modifier.fillMaxWidth().height(110.dp))
                detail == null -> SqliteQueryError(Modifier.fillMaxWidth(), state.exceptionOrNull())
                else -> Column(Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                    val (index, definition) = detail
                    SelectionContainer {
                        Text(entry.name, Modifier.padding(bottom = 10.dp), style = MaterialTheme.typography.titleSmall)
                    }
                    SqliteSectionTitle(stringResource(R.string.workspace_sqlite_index_info))
                    SqliteProperty(stringResource(R.string.workspace_sqlite_owner), entry.owner)
                    SqliteProperty(stringResource(R.string.workspace_sqlite_origin), when (index.origin) {
                        "c" -> stringResource(R.string.workspace_sqlite_index_created)
                        "u" -> stringResource(R.string.workspace_sqlite_unique)
                        "pk" -> stringResource(R.string.workspace_sqlite_primary)
                        else -> index.origin
                    })
                    SqliteProperty(stringResource(R.string.workspace_sqlite_unique),
                        stringResource(if (index.unique) R.string.workspace_sqlite_yes else R.string.workspace_sqlite_no))
                    if (index.partial) SqliteProperty(stringResource(R.string.workspace_sqlite_partial), stringResource(R.string.workspace_sqlite_yes))
                    SqliteSectionTitle(stringResource(R.string.workspace_sqlite_index_fields))
                    SqliteMetadataRow(stringResource(R.string.workspace_sqlite_field_name), stringResource(R.string.workspace_sqlite_direction),
                        stringResource(R.string.workspace_sqlite_collation), heading = true)
                    for (column in index.columns) {
                        val name = column.name ?: if (column.kind == -1) "rowid" else stringResource(R.string.workspace_sqlite_expression)
                        SqliteMetadataRow(name, stringResource(if (column.descending) R.string.workspace_sqlite_descending else R.string.workspace_sqlite_ascending),
                            column.collation.orEmpty())
                    }
                    SqliteDefinitionCode(definition.sql, stringResource(R.string.workspace_sqlite_create_statement))
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.close)) } },
        dismissButton = { TextButton(onClick = onTable) { Text(stringResource(R.string.workspace_sqlite_open_table)) } },
    )
}

@Composable
private fun SqliteSectionTitle(title: String) {
    Text(title, Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 12.dp, vertical = 9.dp),
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SqliteProperty(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, Modifier.weight(0.9f), style = MaterialTheme.typography.bodySmall)
        Text(value, Modifier.weight(1.5f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SqliteMetadataRow(first: String, second: String, third: String, heading: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val style = if (heading) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodySmall
    Row(Modifier.fillMaxWidth().then(if (heading) Modifier.background(colors.surfaceContainerLow) else Modifier)
        .padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(first, Modifier.weight(1.15f), style = style, fontWeight = if (heading) FontWeight.Medium else FontWeight.Normal)
        Text(second, Modifier.weight(0.77f), style = style, color = colors.onSurfaceVariant)
        Text(third, Modifier.weight(1.12f), style = style, color = colors.onSurfaceVariant)
    }
    HorizontalDivider(color = colors.outlineVariant)
}

private data class SqliteCodePalette(
    val background: Color,
    val foreground: Color,
    val keyword: Color,
    val identifier: Color,
    val literal: Color,
    val comment: Color,
)

// 配对设置代码底色和语法颜色，共用于结构页及索引详情。
private val LightSqliteCodePalette = SqliteCodePalette(
    background = Color(0xFFF2F5FA),
    foreground = Color(0xFF202B3B),
    keyword = Color(0xFF8A3E13),
    identifier = Color(0xFF19539A),
    literal = Color(0xFF286348),
    comment = Color(0xFF536173),
)

private val DarkSqliteCodePalette = SqliteCodePalette(
    background = Color(0xFF1D222C),
    foreground = Color(0xFFE7EDF5),
    keyword = Color(0xFFFFC48B),
    identifier = Color(0xFF99CCFF),
    literal = Color(0xFFA4D99F),
    comment = Color(0xFFA8B5C7),
)

@Composable
private fun SqliteDefinitionCode(sql: String?, title: String) {
    val colors = MaterialTheme.colorScheme
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth().background(colors.surfaceContainerHigh).padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.labelLarge)
        if (sql != null) TextButton(onClick = { scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("SQL", sql))) } }) {
            Text(stringResource(R.string.workspace_sqlite_copy_sql))
        }
    }
    if (sql == null) {
        Text(stringResource(R.string.workspace_preview_sqlite_no_sql), Modifier.padding(12.dp), color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall)
        return
    }
    val palette = if (colors.surfaceContainerLow.luminance() < 0.5f) DarkSqliteCodePalette else LightSqliteCodePalette
    val styled = remember(sql, palette) {
        buildAnnotatedString {
            append(sql)
            for (token in workspaceSqliteSyntax(sql)) {
                val color = when (token.kind) {
                    WorkspaceSqliteTokenKind.KEYWORD -> palette.keyword
                    WorkspaceSqliteTokenKind.IDENTIFIER -> palette.identifier
                    WorkspaceSqliteTokenKind.LITERAL -> palette.literal
                    WorkspaceSqliteTokenKind.COMMENT -> palette.comment
                }
                addStyle(
                    SpanStyle(color = color, fontWeight = if (token.kind == WorkspaceSqliteTokenKind.KEYWORD) FontWeight.SemiBold else null),
                    token.range.first,
                    token.range.last + 1,
                )
            }
        }
    }
    SelectionContainer(Modifier.fillMaxWidth().background(palette.background).padding(12.dp)) {
        CodeText(styled, color = palette.foreground, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
    }
}
