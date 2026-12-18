package com.ai.assistance.operit.ui.features.conversation.workspace.hub

import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ChatHistory
import com.ai.assistance.operit.integrations.files.ExternalFile
import com.ai.assistance.operit.ui.features.conversation.chat.viewmodel.ChatViewModel
import com.ai.assistance.operit.ui.features.conversation.workspace.FileBrowser
import com.ai.assistance.operit.ui.features.conversation.workspace.OpenFileInfo
import com.ai.assistance.operit.ui.features.conversation.workspace.archive.WorkspaceFileRoute
import com.ai.assistance.operit.ui.features.conversation.workspace.browser.FileBrowserOperations
import com.ai.assistance.operit.ui.features.conversation.workspace.browser.LocalWorkspaceBrowserActive
import com.ai.assistance.operit.ui.features.conversation.workspace.browser.WorkspaceFileIcon
import com.ai.assistance.operit.ui.features.conversation.workspace.browser.WorkspaceLocation
import com.ai.assistance.operit.ui.features.conversation.workspace.links.WorkspaceFileLink
import com.ai.assistance.operit.ui.features.conversation.workspace.links.WorkspaceFileLinkDialog
import com.ai.assistance.operit.ui.features.conversation.workspace.preview.LocalExternalPreviewFailure
import com.ai.assistance.operit.ui.theme.script.ThemeScriptButton as Button
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 外部标签只承载单文件或已确认可读的目录，不绑定或替换聊天工作区。 */
@Composable
internal fun ExternalFilePage(tab: ExternalFile, model: ChatViewModel, currentChat: ChatHistory?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val file = requireNotNull(tab.file)
    val chat = currentChat ?: remember(tab.id) { ChatHistory(title = tab.name, messages = emptyList()) }
    val supported = tab.route != WorkspaceFileRoute.SYSTEM
    val editable = tab.route == WorkspaceFileRoute.TEXT
    var opening by rememberSaveable(tab.id) { mutableStateOf(supported) }
    var openFailed by rememberSaveable(tab.id) { mutableStateOf(false) }
    val operations = remember(context) { FileBrowserOperations(context) }
    fun dispatch(share: Boolean) {
        scope.launch {
            try {
                operations.externalOpen(file.path, "android", share)
            } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) {
                Toast.makeText(context, R.string.file_error_open_failed, Toast.LENGTH_LONG).show()
            }
        }
    }
    var editor by remember(tab.id) { mutableStateOf<OpenFileInfo?>(null) }
    var saving by remember(tab.id) { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) scope.launch {
            saving = true
            val result = try {
                withContext(Dispatchers.IO) {
                    file.inputStream().use { input ->
                        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { output -> input.copyTo(output) }
                    }
                }
                R.string.save_successful
            } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) {
                R.string.save_failed
            } finally { saving = false }
            Toast.makeText(context, result, Toast.LENGTH_SHORT).show()
        }
    }
    CompositionLocalProvider(
        LocalWorkspaceHeader provides null,
        LocalWorkspaceBrowserActive provides true,
        LocalExternalPreviewFailure provides { openFailed = true },
    ) {
        val opened = editor
        val directory = tab.directory
        if (directory != null) {
            FileBrowser(initialPath = directory.path, environment = "android", focusFile = tab.name,
                onCancel = model::showWorkspaceHubHome, onFileOpen = { editor = it })
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            WorkspaceFileIcon(WorkspaceLocation(file.path), directory = false, version = tab.id)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(tab.name, style = MaterialTheme.typography.titleMedium)
                                Text(Formatter.formatFileSize(context, tab.size), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        HorizontalDivider()
                        Text(tab.mime, style = MaterialTheme.typography.bodyMedium)
                        if (!supported) Text(stringResource(R.string.external_file_no_preview),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(modifier = Modifier.fillMaxWidth(), onClick = { opening = true }) {
                            Text(stringResource(if (supported) R.string.open else R.string.workspace_changes_open_editor))
                        }
                    }
                }
                Text(if (!tab.temporary) file.path else stringResource(
                    if (editable || !supported) R.string.external_file_copy else R.string.external_file_temporary),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(enabled = !saving, onClick = { export.launch(file.name) }) {
                    Text(stringResource(R.string.workspace_editor_save_as))
                }
                if (!supported || openFailed) {
                    TextButton(onClick = { dispatch(false) }) { Text(stringResource(R.string.workspace_open_with)) }
                }
                TextButton(onClick = { dispatch(true) }) { Text(stringResource(R.string.share)) }
            }
        }
        if (opened != null) {
            WorkspaceFileLinkDialog(model, chat,
                WorkspaceFileLink(opened.path, opened.environment, line = opened.initialLine,
                    editAsText = opened.mimeType.startsWith("text/")),
                onDismiss = { editor = null }, browserFile = opened)
        } else if (opening) {
            WorkspaceFileLinkDialog(model, chat,
                WorkspaceFileLink(file.path, "android", editAsText = !supported || editable, resolvedMime = tab.mime),
                onDismiss = { opening = false }, onOpenResult = { openFailed = !it }, temporaryCopy = tab.temporary && (editable || !supported))
        }
    }
}
