package com.ai.assistance.operit.ui.features.conversation.workspace.preview

import android.graphics.Typeface
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as SampleText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.conversation.workspace.OpenFileInfo
import com.ai.assistance.operit.ui.theme.script.ThemeScriptAlertDialog as AlertDialog
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton as IconButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeOutlinedTextField as OutlinedTextField
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val sampleSizes = listOf(12, 18, 24, 36, 48, 60)
private const val FONT_SAMPLE_LIMIT = 512
private const val FONT_CHARACTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ\nabcdefghijklmnopqrstuvwxyz\n0123456789\n!@#\$%&*()[]{}<>+-=,.;:?/"

private data class WorkspaceLoadedFont(val family: FontFamily, val names: WorkspaceFontNames, val size: Long)

@Composable
internal fun WorkspaceFontPreview(file: OpenFileInfo, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val state by produceState<Result<WorkspaceLoadedFont>?>(null, file.path, file.environment, file.lastModified) {
        value = withContext(Dispatchers.IO) {
            try {
                val source = checkNotNull(resolvePreviewSourceFile(context, file, file.environment).file)
                val typeface = checkNotNull(Typeface.Builder(source).build())
                Result.success(WorkspaceLoadedFont(FontFamily(typeface), readWorkspaceFontNames(source), source.length()))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                AppLogger.w("WorkspaceFontPreview", "加载字体预览失败", error)
                Result.failure(error)
            }
        }
    }
    val result = state
    val font = result?.getOrNull()
    when {
        result == null -> PreviewLoadingBox(modifier)
        font == null -> PreviewErrorBox(stringResource(R.string.cannot_open_file, file.name), modifier)
        else -> WorkspaceFontSamples(file.name, font, modifier)
    }
}

@Composable
private fun WorkspaceFontSamples(fileName: String, font: WorkspaceLoadedFont, modifier: Modifier) {
    var editedSample by rememberSaveable { mutableStateOf<String?>(null) }
    val defaultSample = stringResource(R.string.workspace_preview_font_sample)
    val sample = editedSample ?: defaultSample
    var editing by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(font.names.family ?: fileName, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton(onClick = { editing = true }) {
                Icon(Icons.Default.Edit, stringResource(R.string.workspace_preview_edit_sample))
            }
            IconButton(onClick = { info = true }) {
                Icon(Icons.Default.Info, stringResource(R.string.workspace_preview_font_info))
            }
        }
        HorizontalDivider()
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                SampleText(FONT_CHARACTERS, fontFamily = font.family, fontSize = 24.sp, lineHeight = 34.sp)
            }
            items(sampleSizes) { size ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("$size sp", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SampleText(sample, fontFamily = font.family, fontSize = size.sp, lineHeight = (size * 1.35f).sp)
                }
            }
        }
    }
    if (editing) {
        var draft by remember { mutableStateOf(sample) }
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(stringResource(R.string.workspace_preview_edit_sample)) },
            text = { OutlinedTextField(value = draft, onValueChange = { if (it.length <= FONT_SAMPLE_LIMIT) draft = it },
                modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 6) },
            confirmButton = { TextButton(onClick = { editedSample = draft; editing = false }) { Text(stringResource(R.string.confirm)) } },
            dismissButton = { TextButton(onClick = { editing = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (info) {
        val context = LocalContext.current
        WorkspacePreviewCellDialog(
            title = stringResource(R.string.workspace_preview_font_info),
            content = {
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(fileName)
                        font.names.family?.let { Text(stringResource(R.string.workspace_preview_font_family, it)) }
                        font.names.style?.let { Text(stringResource(R.string.workspace_preview_font_style, it)) }
                        Text(Formatter.formatFileSize(context, font.size))
                    }
                }
            },
            onDismiss = { info = false },
        )
    }
}
