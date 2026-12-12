package com.ai.assistance.operit.integrations.files

import android.widget.Toast
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.packTool.install.PackageFileImportSupport
import com.ai.assistance.operit.core.tools.packTool.runtime.PackageManager
import com.ai.assistance.operit.core.tools.runtime.AIToolHandler
import com.ai.assistance.operit.ui.features.conversation.chat.viewmodel.ChatViewModel
import com.ai.assistance.operit.ui.features.management.databackup.themes.ThemeTransferEntry
import com.ai.assistance.operit.ui.main.SharedFileHandler
import com.ai.assistance.operit.ui.theme.script.ThemeScriptAlertDialog as AlertDialog
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 只消费打开请求；分享仍交给原来的会话选择和导入流程。 */
@Composable
internal fun ExternalOpenHost(model: ChatViewModel) {
    val pending = SharedFileHandler.externalOpen
    val request = pending.collectAsState().value ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var choice by remember(request) { mutableStateOf<ExternalFile?>(null) }
    var busy by remember(request) { mutableStateOf(false) }
    var showProgress by remember(request) { mutableStateOf(false) }
    LaunchedEffect(request) {
        kotlinx.coroutines.delay(250)
        showProgress = true
    }
    fun finish(retain: Boolean = false): Boolean {
        val consumed = pending.compareAndSet(request, null)
        val item = choice
        if (consumed && !retain && item?.temporary == true) scope.launch(Dispatchers.IO) {
            item.file?.delete()
            item.file?.parentFile?.delete()
        }
        return consumed
    }
    fun attach() {
        if (finish()) SharedFileHandler.setSharedFiles(listOf(request.uri), attachmentOnly = true)
    }
    LaunchedEffect(request) {
        try {
            val item = ExternalFileResolver.resolve(context, request)
            when (item.kind) {
                ExternalFileKind.ATTACHMENT -> attach()
                ExternalFileKind.APK, ExternalFileKind.TEXT -> {
                    if (finish()) model.openExternalTab(item)
                }
                else -> choice = item
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            if (finish()) Toast.makeText(context, R.string.external_file_failed, Toast.LENGTH_LONG).show()
        }
    }
    val item = choice
    if (item == null || busy) {
        if (!showProgress) return
        AlertDialog(onDismissRequest = { if (!busy) finish() }, title = { Text(stringResource(R.string.workspace_archive_preparing)) },
            text = { CircularProgressIndicator() }, confirmButton = {
                if (!busy) TextButton(onClick = { finish() }) { Text(stringResource(R.string.cancel)) }
            })
    } else if (item.kind == ExternalFileKind.THEME) {
        ThemeTransferEntry(request.uri, request.id) { finish() }
    } else {
        AlertDialog(onDismissRequest = { finish() },
            title = { Text(stringResource(R.string.import_package)) },
            text = {
                androidx.compose.foundation.layout.Column {
                    Text(item.name)
                    Text(stringResource(R.string.package_share_choice_import_hint))
                    if (item.kind == ExternalFileKind.SCRIPT) {
                        TextButton(onClick = { if (finish(retain = true)) model.openExternalTab(item) }) { Text(stringResource(R.string.edit)) }
                        TextButton(onClick = { attach() }) { Text(stringResource(R.string.package_share_choice_chat)) }
                    }
                }
            },
            dismissButton = { TextButton(onClick = { finish() }) { Text(stringResource(R.string.cancel)) } },
            confirmButton = {
                TextButton(enabled = !busy, onClick = importClick@{
                    if (busy) return@importClick
                    busy = true
                    scope.launch {
                        val message = try {
                            withContext(Dispatchers.IO) {
                                val manager = PackageManager.getInstance(context, AIToolHandler.getInstance(context))
                                val source = item.file?.takeIf { item.temporary }?.let {
                                    androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", it)
                                } ?: request.uri
                                val result = PackageFileImportSupport.importSharedUris(context, manager, listOf(source))
                                if (result.successCount == 1) context.getString(R.string.package_share_import_success, 1)
                                else result.firstError ?: context.getString(R.string.package_share_import_failed)
                            }
                        } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) {
                            context.getString(R.string.package_share_import_failed)
                        }
                        finish()
                        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                    }
                }) { Text(stringResource(R.string.import_action)) }
            })
    }
}
