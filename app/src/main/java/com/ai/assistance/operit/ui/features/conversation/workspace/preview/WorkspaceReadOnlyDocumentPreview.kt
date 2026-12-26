package com.ai.assistance.operit.ui.features.conversation.workspace.preview

import com.ai.assistance.operit.core.workspace.files.isPdf
import com.ai.assistance.operit.core.workspace.files.isSpreadsheetDocument
import com.ai.assistance.operit.core.workspace.files.isWordDocument
import com.ai.assistance.operit.core.workspace.files.resolvedMimeType

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.view.MotionEvent
import android.webkit.WebView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.files.transfer.BinaryFileIo
import com.ai.assistance.operit.core.tools.builtin.ToolGetter
import com.ai.assistance.operit.util.logging.AppLogger
import com.ai.assistance.operit.util.document.DocumentConversionUtil
import com.ai.assistance.operit.core.workspace.files.OpenFileInfo
import java.io.File
import java.io.FileNotFoundException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val DOCUMENT_PREVIEW_TAG = "WorkspaceDocPreview"

internal data class WorkspacePreviewFileState(
    val loading: Boolean = true,
    val file: File? = null,
    val errorMessage: String? = null
)

private data class WorkspaceHtmlPreviewState(
    val loading: Boolean = true,
    val html: String? = null,
    val errorMessage: String? = null
)

private data class WorkspacePdfPreviewState(
    val loading: Boolean = true,
    val pageCount: Int = 0,
    val errorMessage: String? = null
)

@Composable
internal fun WorkspaceReadOnlyDocumentPreview(
    fileInfo: OpenFileInfo,
    workspaceEnv: String?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val previewFileState by rememberWorkspacePreviewFileState(
        fileInfo = fileInfo,
        workspaceEnv = workspaceEnv
    )

    when {
        previewFileState.loading -> {
            PreviewLoadingBox(modifier = modifier)
        }

        previewFileState.file == null -> {
            PreviewErrorBox(
                message = previewFileState.errorMessage
                    ?: context.getString(R.string.cannot_open_file, fileInfo.name),
                modifier = modifier
            )
        }

        fileInfo.isPdf -> {
            WorkspacePdfPreview(
                sourceFile = previewFileState.file,
                modifier = modifier
            )
        }

        fileInfo.isWordDocument || fileInfo.isSpreadsheetDocument -> {
            WorkspaceHtmlDocumentPreview(
                fileInfo = fileInfo,
                sourceFile = previewFileState.file,
                modifier = modifier
            )
        }

        else -> {
            PreviewErrorBox(
                message = context.getString(R.string.cannot_open_file, fileInfo.name),
                modifier = modifier
            )
        }
    }
}

@Composable
internal fun rememberWorkspacePreviewFileState(
    fileInfo: OpenFileInfo,
    workspaceEnv: String?
): State<WorkspacePreviewFileState> {
    val context = LocalContext.current
    return produceState(
        initialValue = WorkspacePreviewFileState(),
        key1 = fileInfo.path,
        key2 = fileInfo.lastModified,
        key3 = workspaceEnv
    ) {
        value = withContext(Dispatchers.IO) {
            resolvePreviewSourceFile(context, fileInfo, workspaceEnv)
        }
    }
}

internal fun workspacePreviewUriFromFile(file: File?): Uri? = file?.let { Uri.fromFile(it) }

@Composable
private fun WorkspaceHtmlDocumentPreview(
    fileInfo: OpenFileInfo,
    sourceFile: File?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val htmlPreviewState by produceState(
        initialValue = WorkspaceHtmlPreviewState(),
        key1 = sourceFile?.absolutePath,
        key2 = sourceFile?.lastModified(),
        key3 = fileInfo.resolvedMimeType
    ) {
        value = withContext(Dispatchers.IO) {
            buildHtmlPreviewState(context, sourceFile, fileInfo)
        }
    }

    when {
        htmlPreviewState.loading -> {
            PreviewLoadingBox(modifier = modifier)
        }

        htmlPreviewState.html == null -> {
            PreviewErrorBox(
                message = htmlPreviewState.errorMessage
                    ?: context.getString(R.string.cannot_open_file, fileInfo.name),
                modifier = modifier
            )
        }

        else -> {
            ReadOnlyHtmlWebView(
                html = htmlPreviewState.html,
                modifier = modifier
            )
        }
    }
}

/** 本地只读副本按原文件名识别，不通过工作区工具重新查找来源。 */
private fun snapshotInfo(file: File) = OpenFileInfo(file.path, "", 0L)

internal fun snapshotMimeType(file: File): String = snapshotInfo(file).resolvedMimeType

@Composable
internal fun WorkspaceSnapshotPreview(file: File, mime: String, modifier: Modifier = Modifier) {
    val info = snapshotInfo(file).copy(mimeType = mime)
    when {
        info.isPdf -> WorkspacePdfPreview(file, modifier)
        mime.startsWith("font/") -> WorkspaceFontPreview(info, modifier)
        mime == "application/vnd.sqlite3" -> WorkspaceSqlitePreview(info, modifier)
        else -> error("不是受支持的只读副本类型")
    }
}

@Composable
private fun WorkspacePdfPreview(
    sourceFile: File?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val pdfPreviewState by produceState(
        initialValue = WorkspacePdfPreviewState(),
        key1 = sourceFile?.absolutePath,
        key2 = sourceFile?.lastModified()
    ) {
        value = withContext(Dispatchers.IO) {
            resolvePdfPreviewState(sourceFile)
        }
    }

    when {
        pdfPreviewState.loading -> {
            PreviewLoadingBox(modifier = modifier)
        }

        pdfPreviewState.pageCount <= 0 -> {
            PreviewErrorBox(
                message = pdfPreviewState.errorMessage
                    ?: context.getString(R.string.cannot_open_file, sourceFile?.name ?: ""),
                modifier = modifier
            )
        }

        else -> {
            val pageIndexes = List(pdfPreviewState.pageCount) { it }
            LazyColumn(
                modifier = modifier.background(Color(0xFFE5E7EB)),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(16.dp)
            ) {
                items(pageIndexes) { pageIndex ->
                    WorkspacePdfPage(
                        sourceFile = sourceFile,
                        pageIndex = pageIndex
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkspacePdfPage(
    sourceFile: File?,
    pageIndex: Int
) {
    val bitmap by produceState<Bitmap?>(
        initialValue = null,
        key1 = sourceFile?.absolutePath,
        key2 = sourceFile?.lastModified(),
        key3 = pageIndex
    ) {
        value = withContext(Dispatchers.IO) {
            renderPdfPage(sourceFile, pageIndex)
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = Color.White,
        shadowElevation = 2.dp
    ) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap!!.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.fillMaxWidth(),
                    contentScale = ContentScale.FillWidth
                )
            } else {
                CircularProgressIndicator(modifier = Modifier.padding(24.dp))
            }
        }
    }
}

@Composable
private fun ReadOnlyHtmlWebView(
    html: String?,
    modifier: Modifier = Modifier
) {
    AndroidView(
        factory = { androidContext ->
            WebView(androidContext).apply {
                installDocumentPreviewTouchInterceptor()
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                settings.allowFileAccess = true
                settings.allowContentAccess = true
            }
        },
        update = { webView ->
            webView.loadDataWithBaseURL(
                "https://workspace-preview.local/",
                html.orEmpty(),
                "text/html",
                "UTF-8",
                null
            )
        },
        onRelease = { webView ->
            webView.stopLoading()
            webView.removeAllViews()
            webView.destroy()
        },
        modifier = modifier
    )
}

@Composable
internal fun PreviewLoadingBox(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator()
    }
}

/** 只有外部标签需要在预览失败后提供系统打开入口。 */
internal val LocalExternalPreviewFailure = androidx.compose.runtime.compositionLocalOf<() -> Unit> { {} }

@Composable
internal fun ReportExternalPreviewFailure() {
    val report = LocalExternalPreviewFailure.current
    androidx.compose.runtime.LaunchedEffect(Unit) { report() }
}

@Composable
internal fun PreviewErrorBox(
    message: String,
    modifier: Modifier = Modifier
) {
    ReportExternalPreviewFailure()
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )
    }
}

internal suspend fun resolvePreviewSourceFile(
    context: android.content.Context,
    fileInfo: OpenFileInfo,
    workspaceEnv: String?
): WorkspacePreviewFileState {
    return try {
        if (workspaceEnv.isNullOrBlank() || workspaceEnv.equals("android", ignoreCase = true)) {
            val localFile = File(fileInfo.path)
            if (!localFile.isFile) throw FileNotFoundException(fileInfo.path)
            return WorkspacePreviewFileState(loading = false, file = localFile)
        }

        val previewDir = File(context.cacheDir, "workspace_document_preview").apply { mkdirs() }
        val extension = fileInfo.name.substringAfterLast('.', "bin").ifBlank { "bin" }
        val previewFile = File(previewDir, "${workspaceEnv.hashCode()}_${fileInfo.path.hashCode()}_${fileInfo.lastModified}.$extension")
        val execution = currentCoroutineContext()
        val temporary = File.createTempFile("preview-", ".tmp", previewDir)
        try {
            ToolGetter.getFileSystemTools(context).openBinaryInput(fileInfo.path, workspaceEnv).use { source ->
                temporary.outputStream().use { destination ->
                    BinaryFileIo.copy(source.stream, destination) { execution.ensureActive() }
                }
            }
            execution.ensureActive()
            check(temporary.renameTo(previewFile)) { "Cannot publish preview file" }
        } finally {
            temporary.delete()
        }
        WorkspacePreviewFileState(loading = false, file = previewFile)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLogger.e(DOCUMENT_PREVIEW_TAG, "Failed to resolve preview source file", e)
        WorkspacePreviewFileState(
            loading = false,
            errorMessage = context.getString(R.string.cannot_open_file, fileInfo.name)
        )
    }
}

private fun buildHtmlPreviewState(
    context: android.content.Context,
    sourceFile: File?,
    fileInfo: OpenFileInfo
): WorkspaceHtmlPreviewState {
    if (sourceFile == null || !sourceFile.exists()) {
        return WorkspaceHtmlPreviewState(
            loading = false,
            errorMessage = context.getString(R.string.cannot_open_file, fileInfo.name)
        )
    }

    return try {
        val htmlDir = File(context.cacheDir, "workspace_document_html").apply { mkdirs() }
        val htmlFile = File(
            htmlDir,
            "${sourceFile.absolutePath.hashCode()}_${sourceFile.lastModified()}.html"
        )

        val extension = sourceFile.extension.lowercase(Locale.ROOT)
        val success = when {
            fileInfo.isWordDocument -> {
                DocumentConversionUtil.convertToHtml(context, sourceFile, htmlFile, extension)
            }

            fileInfo.isSpreadsheetDocument -> {
                DocumentConversionUtil.convertSpreadsheetToHtml(sourceFile, htmlFile)
            }

            else -> false
        }

        if (!success || !htmlFile.exists()) {
            return WorkspaceHtmlPreviewState(
                loading = false,
                errorMessage = context.getString(R.string.cannot_open_file, fileInfo.name)
            )
        }

        WorkspaceHtmlPreviewState(
            loading = false,
            html = htmlFile.readText()
        )
    } catch (e: Exception) {
        AppLogger.e(DOCUMENT_PREVIEW_TAG, "Failed to build HTML document preview", e)
        WorkspaceHtmlPreviewState(
            loading = false,
            errorMessage = context.getString(R.string.cannot_open_file, fileInfo.name)
        )
    }
}

private fun resolvePdfPreviewState(sourceFile: File?): WorkspacePdfPreviewState {
    if (sourceFile == null || !sourceFile.exists()) {
        return WorkspacePdfPreviewState(
            loading = false,
            errorMessage = "PDF file unavailable"
        )
    }

    return try {
        ParcelFileDescriptor.open(sourceFile, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                WorkspacePdfPreviewState(
                    loading = false,
                    pageCount = renderer.pageCount,
                    errorMessage = if (renderer.pageCount <= 0) "Empty PDF document" else null
                )
            }
        }
    } catch (e: Exception) {
        AppLogger.e(DOCUMENT_PREVIEW_TAG, "Failed to inspect PDF preview", e)
        WorkspacePdfPreviewState(
            loading = false,
            errorMessage = "Unable to render PDF"
        )
    }
}

private fun renderPdfPage(sourceFile: File?, pageIndex: Int): Bitmap? {
    if (sourceFile == null || !sourceFile.exists()) return null

    return try {
        ParcelFileDescriptor.open(sourceFile, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                if (pageIndex !in 0 until renderer.pageCount) return null

                renderer.openPage(pageIndex).use { page ->
                    val scale = 2
                    val bitmap =
                        Bitmap.createBitmap(
                            page.width * scale,
                            page.height * scale,
                            Bitmap.Config.ARGB_8888
                        )
                    bitmap.eraseColor(android.graphics.Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap
                }
            }
        }
    } catch (e: Exception) {
        AppLogger.e(DOCUMENT_PREVIEW_TAG, "Failed to render PDF page $pageIndex", e)
        null
    }
}

private fun WebView.installDocumentPreviewTouchInterceptor() {
    setOnTouchListener { view, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> view.parent?.requestDisallowInterceptTouchEvent(true)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                view.parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        false
    }
}
