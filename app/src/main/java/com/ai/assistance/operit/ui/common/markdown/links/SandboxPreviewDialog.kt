package com.ai.assistance.operit.ui.common.markdown.links

import com.ai.assistance.operit.ui.common.image.ImagePageGestures
import android.content.Context
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.ui.common.dialogs.AppFullscreenDialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.files.sandbox.*
import com.ai.assistance.operit.core.files.transfer.BinaryFileIo
import com.ai.assistance.operit.core.files.transfer.BinaryReadLimitExceeded
import com.ai.assistance.operit.ui.common.oktoast.OKToast
import com.ai.assistance.operit.ui.features.conversation.chat.modules.attachments.preview.AudioAttachmentPlayer
import com.ai.assistance.operit.ui.features.conversation.chat.modules.attachments.preview.VideoAttachmentPlayer
import com.ai.assistance.operit.ui.features.conversation.workspace.archive.listArchiveSnapshot
import com.ai.assistance.operit.ui.features.conversation.workspace.links.AttachmentPreview
import com.ai.assistance.operit.ui.features.conversation.workspace.links.WorkspaceFileOpenException
import com.ai.assistance.operit.ui.features.conversation.workspace.links.WorkspaceFileOpenReason
import com.ai.assistance.operit.ui.features.conversation.workspace.links.attachmentPreview
import com.ai.assistance.operit.ui.features.conversation.workspace.preview.LocalExternalPreviewFailure
import com.ai.assistance.operit.ui.features.conversation.workspace.preview.WorkspaceDelimitedPreview
import com.ai.assistance.operit.ui.features.conversation.workspace.preview.WorkspaceImagePreview
import com.ai.assistance.operit.ui.features.conversation.workspace.preview.WorkspaceSnapshotPreview
import com.ai.assistance.operit.ui.features.conversation.workspace.preview.snapshotMimeType
import com.ai.assistance.operit.ui.features.conversation.workspace.text.readWorkspaceTextInput
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.util.document.DocumentConversionUtil
import com.ai.assistance.operit.util.files.PathMapper
import java.io.File
import kotlinx.coroutines.*

/** 普通 Markdown 也可独立预览，不依赖聊天页的工作区宿主。 */
@Composable
internal fun rememberSandboxLinkHandler(onOther: (String) -> Unit): (String) -> Unit {
    var attachment by remember { mutableStateOf<String?>(null) }
    attachment?.let { url -> SandboxPreviewDialog(url) { attachment = null } }
    return { url -> if (isSandboxLink(url)) attachment = url else onOther(url) }
}

@Composable
internal fun SandboxPreviewDialog(url: String, onDismiss: () -> Unit) = key(url) {
    val context = LocalContext.current
    var snapshot by remember { mutableStateOf<File?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(url) {
        try {
            val output = SandboxOutput.parse(url)
            output.withSnapshot(File(PathMapper.mapLinuxPath(context, "/")), context.cacheDir) {
                snapshot = it
                awaitCancellation()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            failure = when (error) {
                is InvalidSandboxAddress -> context.getString(R.string.sandbox_invalid_address)
                is UnreadableSandboxOutput -> context.getString(R.string.sandbox_unreadable)
                is BinaryReadLimitExceeded -> context.getString(R.string.sandbox_preview_limit, SANDBOX_SNAPSHOT_MIB)
                else -> context.getString(R.string.file_error_open_failed)
            }
        }
    }
    AppFullscreenDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.safeDrawingPadding()) {
                val file = snapshot
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss, enabled = !saving) { Text(stringResource(R.string.close)) }
                    Text(file?.name ?: stringResource(R.string.attachment_file), modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (file != null && LocalActivityResultRegistryOwner.current != null) {
                        SaveSnapshot(file, saving) { saving = it }
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    when {
                        failure != null -> AttachmentNotice(failure.orEmpty())
                        file == null -> CircularProgressIndicator()
                        // 预览失败仅属于附件，不触发外部文件标签的系统打开操作。
                        else -> CompositionLocalProvider(LocalExternalPreviewFailure provides {}) { SnapshotPreview(file) }
                    }
                }
            }
        }
    }
}

/** 只写入用户刚选择的文档，不向外部应用发送原始协议、宿主路径或读取授权。 */
@Composable
private fun SaveSnapshot(file: File, saving: Boolean, onSaving: (Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val contract = remember(file) { ActivityResultContracts.CreateDocument(snapshotMimeType(file)) }
    val picker = rememberLauncherForActivityResult(contract) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        onSaving(true)
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val execution = currentCoroutineContext()
                    require(uri.scheme == "content")
                    file.inputStream().use { source ->
                        checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { target ->
                            BinaryFileIo.copy(source, target) { execution.ensureActive() }
                        }
                    }
                }
                OKToast.success(context, R.string.save_successful).show()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                OKToast.error(context, R.string.save_failed).show()
            } finally {
                onSaving(false)
            }
        }
    }
    TextButton(enabled = !saving, onClick = {
        try {
            picker.launch(file.name)
        } catch (_: RuntimeException) {
            OKToast.error(context, R.string.save_failed).show()
        }
    }) { Text(stringResource(R.string.save)) }
}

private sealed interface Preview {
    class Html(val document: String) : Preview
    class Table(val text: String, val separator: Char) : Preview
    class Lines(val rows: List<String>) : Preview
    class Media(val kind: AttachmentPreview, val mime: String) : Preview
    class Notice(val message: String) : Preview
}

private suspend fun loadPreview(context: Context, file: File): Preview {
    val execution = currentCoroutineContext()
    fun text(source: File): String = source.inputStream().use { stream ->
        readWorkspaceTextInput(stream, checkCancelled = { execution.ensureActive() }).content
    }
    if (file.length() == 0L) return Preview.Notice(context.getString(R.string.sandbox_empty))
    val mime = snapshotMimeType(file)
    return when (val kind = attachmentPreview(file.name, mime)) {
        AttachmentPreview.HTML -> Preview.Html(offlineDocument(text(file)))
        AttachmentPreview.DOCUMENT -> {
            val html = File.createTempFile("converted-", ".html", file.parentFile)
            val extension = file.extension.lowercase()
            val spreadsheet = extension == "xls" || extension == "xlsx"
            val converted = if (spreadsheet) {
                DocumentConversionUtil.convertSpreadsheetToHtml(file, html)
            } else {
                DocumentConversionUtil.convertToHtml(context, file, html, extension)
            }
            check(converted)
            Preview.Html(offlineDocument(text(html), spreadsheet))
        }
        AttachmentPreview.TABLE -> Preview.Table(text(file), if (mime == "text/csv") ',' else '\t')
        AttachmentPreview.TEXT -> Preview.Lines(textBlocks(text(file)))
        AttachmentPreview.ARCHIVE -> {
            val rows = listArchiveSnapshot(file)
            if (rows.isEmpty()) Preview.Notice(context.getString(R.string.sandbox_empty)) else Preview.Lines(rows)
        }
        AttachmentPreview.UNSUPPORTED -> Preview.Notice(context.getString(R.string.sandbox_unsupported))
        AttachmentPreview.IMAGE, AttachmentPreview.AUDIO, AttachmentPreview.VIDEO,
        AttachmentPreview.BINARY -> Preview.Media(kind, mime)
    }
}

@Composable
private fun SnapshotPreview(file: File) {
    val context = LocalContext.current
    val preview by produceState<Preview?>(null, file) {
        value = try {
            withContext(Dispatchers.IO) { loadPreview(context, file) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val message = if (error is WorkspaceFileOpenException && error.reason == WorkspaceFileOpenReason.TOO_LARGE)
                context.getString(R.string.workspace_text_memory_low) else context.getString(R.string.cannot_open_file, file.name)
            Preview.Notice(message)
        }
    }
    val full = Modifier.fillMaxSize()
    when (val content = preview) {
        null -> CircularProgressIndicator()
        is Preview.Notice -> AttachmentNotice(content.message)
        is Preview.Html -> OfflineAttachmentHtml(content.document, full)
        is Preview.Table -> WorkspaceDelimitedPreview(content.text, content.separator, full)
        is Preview.Lines -> SelectionContainer {
            LazyColumn(full, contentPadding = PaddingValues(16.dp)) {
                items(content.rows) { row ->
                    Text(row, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
        is Preview.Media -> {
            val uri = remember(file) { Uri.fromFile(file) }
            when (content.kind) {
                AttachmentPreview.IMAGE -> WorkspaceImagePreview(
                    fileName = file.name,
                    position = "",
                    gestures = remember(uri) { ImagePageGestures() },
                    isSvg = content.mime == "image/svg+xml",
                    previewUri = uri,
                    isSourceLoading = false,
                    errorMessage = null,
                    modifier = full,
                )
                AttachmentPreview.AUDIO -> AudioAttachmentPlayer(uri, full, autoPlay = false)
                AttachmentPreview.VIDEO -> VideoAttachmentPlayer(uri, full, autoPlay = false)
                AttachmentPreview.BINARY -> WorkspaceSnapshotPreview(file, content.mime, full)
                else -> error("不是二进制预览类型")
            }
        }
    }
}

@Composable
private fun AttachmentNotice(message: String) {
    Text(message, modifier = Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurface)
}

/** 文本只排版，不解析其中的 XML、工具标签或图片；限制单块布局长度。 */
internal fun textBlocks(text: String): List<String> = buildList {
    var start = 0
    while (start < text.length) {
        var end = minOf(start + 4096, text.length)
        if (end < text.length) {
            val line = text.substring(start, end).lastIndexOf('\n')
            if (line >= 0) end = start + line + 1
            else if (text[end - 1].isHighSurrogate()) end--
        }
        add(text.substring(start, end).removeSuffix("\n").removeSuffix("\r"))
        start = end
    }
}
