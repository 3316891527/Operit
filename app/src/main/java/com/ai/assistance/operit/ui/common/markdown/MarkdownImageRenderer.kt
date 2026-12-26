package com.ai.assistance.operit.ui.common.markdown

import coil.compose.SubcomposeAsyncImageContent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalDensity
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.ai.assistance.operit.util.logging.AppLogger
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import coil.request.ErrorResult
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.common.image.currentAppImageLoader
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 消息外壳可选择靠起始边排图，普通 Markdown 与全屏预览保持原有居中布局。 */
internal val LocalMarkdownImageStartAligned = staticCompositionLocalOf { false }

private const val TAG = "MarkdownImageRenderer"

/** 判断Markdown图片语法是否完整 检查是否有完整的 ![alt](url) 语法 */
internal fun isCompleteImageMarkdown(content: String): Boolean {
    // 最基本的检查：包含![和]和(和)
    return content.contains("![") &&
            content.contains("](") &&
            content.indexOf(')') > content.indexOf('(')
}

/** 从Markdown图片语法中提取Alt文本 */
internal fun extractMarkdownImageAlt(imageContent: String): String {
    val startMarker = imageContent.indexOf("![")
    if (startMarker == -1) return ""

    val startBracket = startMarker + 2 // 跳过"!["
    val endBracket = imageContent.indexOf(']', startBracket)

    if (endBracket == -1) return ""
    return imageContent.substring(startBracket, endBracket).trim()
}

/** 从Markdown图片语法中提取URL */
internal fun extractMarkdownImageUrl(imageContent: String): String = extractLinkUrl(imageContent)
/** Markdown图片渲染器组件 支持流式渲染和图片预览功能 */
@Composable
fun MarkdownImageRenderer(
        imageMarkdown: String,
        modifier: Modifier = Modifier,
        maxImageHeight: Int = 160, // 更小的默认最大高度
        enableDialogs: Boolean = true
) {
    // 只有完整的Markdown图片语法才会被渲染
    if (!isCompleteImageMarkdown(imageMarkdown)) {
        return
    }

    val startAligned = LocalMarkdownImageStartAligned.current
    val imageAlignment = if (startAligned) Alignment.CenterStart else Alignment.Center
    val imageAlt = extractMarkdownImageAlt(imageMarkdown)
    val imageUrl = com.ai.assistance.operit.util.markdown.resolveMarkdownResource(extractMarkdownImageUrl(imageMarkdown), LocalMarkdownDocumentPath.current)

    if (imageUrl.isEmpty()) {
        return
    }

    if (isLikelyVideoUrl(imageUrl)) {
        MarkdownVideoRenderer(
            videoMarkdown = imageMarkdown,
            modifier = modifier,
            maxVideoHeight = 220
        )
        return
    }

    if (isLikelyAudioUrl(imageUrl)) {
        MarkdownAudioRenderer(
            audioMarkdown = imageMarkdown,
            modifier = modifier
        )
        return
    }

    val photo = remember(imageUrl, imageAlt) { MessagePhoto(PhotoSource.Markdown, imageUrl, imageAlt) }
    var loaded by remember(imageUrl) { mutableStateOf(false) }
    val open = rememberPhotoOpener(photo, enableDialogs && loaded)
    // 只保存成功渲染后的尺寸，加载态和失败态不能反向覆盖它。
    val density = LocalDensity.current
    var renderedHeight by rememberSaveable(imageUrl, maxImageHeight, density.density) { mutableIntStateOf(0) }
    val context = LocalContext.current
    val request = remember(context, imageUrl) {
        markdownImageRequest(context, imageUrl)
    }
    var failedResult by remember(request) { mutableStateOf<ErrorResult?>(null) }
    var lastLoggedFailure by remember(request) { mutableStateOf<MarkdownImageLoadDiagnostic?>(null) }
    var showErrorDetails by remember(request, imageMarkdown) { mutableStateOf(false) }

    // 无障碍朗读描述：只朗读块类型
    val accessibilityDesc = if (imageAlt.isNotEmpty()) {
        "${stringResource(R.string.image_block)}: $imageAlt"
    } else {
        stringResource(R.string.image_block)
    }

    Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp)
                .semantics { contentDescription = accessibilityDesc }
    ) {
        // 图片容器 - 移除容器的圆角，只保留基本的布局
        Box(
                modifier =
                        Modifier.wrapContentHeight()
                            .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp)) // 增加圆角大小为12dp
                                .clickable(enabled = enableDialogs && loaded, onClick = open)
        ) {
            SubcomposeAsyncImage(
                    model = request,
                    contentDescription = null,
                    imageLoader = currentAppImageLoader(),
                    modifier = Modifier.clip(RoundedCornerShape(12.dp))
                        .align(imageAlignment)
                        .heightIn(max = maxImageHeight.dp),
                    alignment = imageAlignment,
                    contentScale = ContentScale.Fit,
                    onLoading = {
                        loaded = false
                        failedResult = null
                        showErrorDetails = false
                    },
                    onSuccess = {
                        loaded = true
                        failedResult = null
                        lastLoggedFailure = null
                    },
                    onError = { state ->
                        loaded = false
                        val result = state.result
                        failedResult = result
                        val diagnostic = formatMarkdownImageLoadDiagnostic(imageUrl, imageMarkdown, result.throwable)
                        // 只在 Coil 回调中记录脱敏文本，同一请求的同一错误不重复写入。
                        if (diagnostic != lastLoggedFailure) {
                            lastLoggedFailure = diagnostic
                            AppLogger.w(TAG, diagnostic.logMessage())
                        }
                    },
                    success = {
                        SubcomposeAsyncImageContent(modifier = Modifier.onSizeChanged { size ->
                            if (size.height > 0) renderedHeight = size.height
                        })
                    },
                    loading = {
                        Box(
                                modifier =
                                        Modifier.fillMaxWidth()
                                                .height(if (renderedHeight > 0) with(density) { renderedHeight.toDp() } else maxImageHeight.dp)
                                                .background(
                                                        Color.LightGray.copy(alpha = 0.1f)
                                                ), // 更淡的背景
                                contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp), // 更小的加载指示器
                                    strokeWidth = 2.dp, // 更细的加载指示器
                                    color = MaterialTheme.colorScheme.primary
                            )
                        }
                    },
                    error = {
                        MarkdownImageLoadErrorLabel(expanded = showErrorDetails) {
                            showErrorDetails = !showErrorDetails
                        }
                    }
            )
        }

        // 详情放在图片高度约束和预览点击区域之外，便于选择和复制。
        val failure = failedResult
        if (showErrorDetails && failure != null) {
            val diagnostic = remember(failure, imageUrl, imageMarkdown) {
                formatMarkdownImageLoadDiagnostic(imageUrl, imageMarkdown, failure.throwable)
            }
            MarkdownImageLoadErrorDetails(diagnostic)
        }

        // 显示图片说明，仅在需要时显示
        if (imageAlt.isNotEmpty()) {
            Text(
                    text = imageAlt,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier =
                            Modifier.fillMaxWidth() // 确保文本占据整个宽度
                                    .padding(horizontal = 2.dp, vertical = 1.dp),
                    textAlign = if (startAligned) TextAlign.Start else TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
            )
        }
    }

}

/** 两个查看入口与保存使用同一地址规则，直接保留图片原始字节。 */
internal suspend fun saveImageFromUrl(context: Context, imageUrl: String): Boolean =
    withContext(Dispatchers.IO) {
        val image = sandboxImageOrNull(imageUrl)
        try {
            val ext = image?.extension ?: "jpg"
            val mime = image?.mime ?: "image/jpeg"
            val name = "markdown_${System.currentTimeMillis()}.$ext"
            val stream = if (image != null) image.open(context) else java.net.URL(imageUrl).openStream()
            stream.use { input ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                        put(MediaStore.MediaColumns.MIME_TYPE, mime)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Markdown")
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                        ?: return@withContext false
                    try {
                        checkNotNull(resolver.openOutputStream(uri)).use { input.copyTo(it) }
                        values.clear()
                        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                        check(resolver.update(uri, values, null, null) > 0)
                    } catch (error: Exception) {
                        resolver.delete(uri, null, null)
                        throw error
                    }
                } else {
                    val pictures = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                    val file = File(File(pictures, "Markdown").apply { mkdirs() }, name)
                    try {
                        FileOutputStream(file).use { input.copyTo(it) }
                    } catch (error: Exception) {
                        file.delete()
                        throw error
                    }
                }
            }
            true
        } catch (error: Exception) {
            AppLogger.w(TAG, "保存图片失败：${error.javaClass.simpleName}")
            false
        }
    }
