package com.ai.assistance.operit.ui.features.conversation.workspace.hub

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ChatHistory
import com.ai.assistance.operit.integrations.files.ExternalFile
import com.ai.assistance.operit.integrations.files.ExternalFileKind
import com.ai.assistance.operit.ui.features.conversation.chat.viewmodel.ChatViewModel
import com.ai.assistance.operit.ui.features.conversation.workspace.FileBrowser
import com.ai.assistance.operit.ui.features.conversation.workspace.OpenFileInfo
import com.ai.assistance.operit.ui.features.conversation.workspace.browser.LocalWorkspaceBrowserActive
import com.ai.assistance.operit.ui.features.conversation.workspace.links.WorkspaceFileLink
import com.ai.assistance.operit.ui.features.conversation.workspace.links.WorkspaceFileLinkDialog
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
    var opening by rememberSaveable(tab.id) { mutableStateOf(true) }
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
    CompositionLocalProvider(LocalWorkspaceHeader provides null, LocalWorkspaceBrowserActive provides true) {
        val opened = editor
        val directory = tab.directory
        if (directory != null) {
            FileBrowser(initialPath = directory.path, environment = "android", focusFile = tab.name,
                onCancel = model::showWorkspaceHubHome, onFileOpen = { editor = it })
        } else {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tab.name, style = MaterialTheme.typography.titleMedium)
                Text(if (tab.temporary) stringResource(R.string.external_file_copy) else file.path,
                    style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { opening = true }) { Text(stringResource(R.string.open)) }
                    TextButton(enabled = !saving, onClick = { export.launch(file.name) }) {
                        Text(stringResource(R.string.workspace_editor_save_as))
                    }
                }
            }
        }
        if (opened != null) {
            WorkspaceFileLinkDialog(model, chat,
                WorkspaceFileLink(opened.path, opened.environment, line = opened.initialLine,
                    editAsText = opened.mimeType.startsWith("text/")),
                onDismiss = { editor = null })
        } else if (opening) {
            WorkspaceFileLinkDialog(model, chat,
                WorkspaceFileLink(file.path, "android", editAsText = tab.kind != ExternalFileKind.APK),
                onDismiss = { opening = false }, temporaryCopy = tab.temporary)
        }
    }
}
