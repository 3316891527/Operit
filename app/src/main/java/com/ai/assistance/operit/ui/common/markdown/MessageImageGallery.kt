package com.ai.assistance.operit.ui.common.markdown

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.ui.common.dialogs.AppFullscreenDialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.theme.studio.StudioMediaTurn
import com.ai.assistance.operit.data.theme.studio.StudioImageStore
import com.ai.assistance.operit.ui.common.a2ui.LocalA2uiOwner
import com.ai.assistance.operit.ui.common.image.*
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.util.markdown.MarkdownNodeStable
import com.ai.assistance.operit.util.markdown.MarkdownProcessorType
import com.ai.assistance.operit.util.markdown.resolveMarkdownResource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val LocalMessageImages = compositionLocalOf<MessageImages?> { null }
internal val LocalImageNode = staticCompositionLocalOf { -1 }
internal val LocalImageDialogs = staticCompositionLocalOf { true }

/** 一条消息的所有懒加载分片共享图片顺序，动态卡片只登记已实际呈现的组件。 */
internal class MessageImages(
    private val nodes: List<MarkdownNodeStable>,
    private val visible: Set<Int>?,
) {
    private val mounted = mutableMapOf<Int, LinkedHashMap<Any, MessagePhoto?>>()

    fun update(index: Int, slot: Any, photo: MessagePhoto?) {
        mounted.getOrPut(index) { linkedMapOf() }[slot] = photo
    }

    fun remove(index: Int, slot: Any) {
        val entries = mounted[index] ?: return
        entries.remove(slot)
        if (entries.isEmpty()) mounted.remove(index)
    }

    suspend fun open(index: Int, selected: MessagePhoto, chat: String?, document: String?): PhotoSequence {
        val ready = mounted.mapValues { it.value.values.filterNotNull() }
        return withContext(Dispatchers.Default) {
            adjacentPhotos(nodes, visible, index, selected) { i ->
                ready[i] ?: listOfNotNull(unmountedPhoto(nodes[i], chat, document))
            }
        }
    }
}

/** 离屏节点只接受普通图片语法和已完成的根图片卡片，不枚举隐藏组件或自动授权外链。 */
private fun unmountedPhoto(node: MarkdownNodeStable, chat: String?, document: String?): MessagePhoto? {
    try {
        if (node.type == MarkdownProcessorType.IMAGE && isCompleteImageMarkdown(node.content)) {
            val url = resolveMarkdownResource(extractMarkdownImageUrl(node.content), document)
            if (url.isBlank() || isLikelyVideoUrl(url) || isLikelyAudioUrl(url)) return null
            return MessagePhoto(PhotoSource.Markdown, url, extractMarkdownImageAlt(node.content))
        }
        if (chat == null || node.type != MarkdownProcessorType.CODE_BLOCK) return null
        val block = extractFencedCodeBlockContent(node.content)
        if (!block.closed || block.language != "a2ui") return null
        val info = StudioImageStore.cardInfo(chat, block.code) ?: return null
        return MessagePhoto(PhotoSource.Studio, StudioMediaTurn.SCHEME + info.reference, "Theme Studio")
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        // 不接纳无法解析的相邻图片；错误留在对应消息处展示。
        return null
    }
}

@Composable
internal fun rememberPhotoOpener(photo: MessagePhoto, enabled: Boolean): () -> Unit {
    val images = LocalMessageImages.current
    val index = LocalImageNode.current
    val chat = LocalA2uiOwner.current?.chatId
    val document = LocalMarkdownDocumentPath.current
    val slot = remember { Any() }
    val scope = rememberCoroutineScope()
    var sequence by remember(chat, index, photo, enabled) { mutableStateOf<PhotoSequence?>(null) }
    if (images != null && index >= 0) {
        DisposableEffect(images, index, slot) { onDispose { images.remove(index, slot) } }
        SideEffect { images.update(index, slot, photo.takeIf { enabled }) }
    }
    sequence?.let { selected ->
        MessagePhotoDialog(selected, chat) { sequence = null }
    }
    return {
        if (enabled) scope.launch {
            sequence = if (images != null && index >= 0) images.open(index, photo, chat, document)
                else PhotoSequence(listOf(photo), 0)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessagePhotoDialog(sequence: PhotoSequence, chat: String?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val pager = rememberPagerState(initialPage = sequence.initial, pageCount = { sequence.pages.size })
    val current = pager.currentPage
    val photo = sequence.pages[current]
    val scope = rememberCoroutineScope()
    val saving = remember { mutableStateMapOf<Int, Boolean>() }
    val saved = remember { mutableStateMapOf<Int, Boolean>() }
    AppFullscreenDialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            ImagePages(pager, { it.toString() }) { page, gestures ->
                MessagePhotoPage(sequence.pages[page], chat, gestures)
            }
            Row(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = .62f)).padding(6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, stringResource(R.string.common_close), tint = Color.White)
                }
                Text(photo.title, color = Color.White, modifier = Modifier.weight(1f), maxLines = 1,
                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                if (sequence.pages.size > 1) Text("${current + 1} / ${sequence.pages.size}",
                    modifier = Modifier.padding(horizontal = 10.dp), color = Color.White,
                    style = MaterialTheme.typography.labelLarge)
                // 仅保留原 Markdown 的保存入口，不把卡片预览当成可导出的原件。
                if (photo.source == PhotoSource.Markdown) {
                    IconButton(enabled = saving[current] != true, onClick = {
                        saving[current] = true
                        scope.launch {
                            try { saved[current] = saveImageFromUrl(context, photo.url) }
                            finally { saving.remove(current) }
                        }
                    }) {
                        if (saving[current] == true) CircularProgressIndicator(Modifier.size(24.dp), color = Color.White)
                        else Icon(Icons.Default.Download, stringResource(R.string.save_image), tint = Color.White)
                    }
                }
            }
            saved[current]?.let { ok ->
                Text(stringResource(if (ok) R.string.image_saved else R.string.save_failed),
                    color = Color.White, modifier = Modifier.align(Alignment.BottomCenter)
                        .background(Color.Black.copy(alpha = .65f)).padding(12.dp))
            }
        }
    }
}

@Composable
private fun MessagePhotoPage(photo: MessagePhoto, chat: String?, gestures: ImagePageGestures) {
    val context = LocalContext.current
    var size by remember(photo) { mutableStateOf(Size.Zero) }
    var loading by remember(photo) { mutableStateOf(true) }
    var failed by remember(photo) { mutableStateOf(false) }
    val request by produceState<ImageRequest?>(null, photo, chat) {
        value = when (photo.source) {
            PhotoSource.Markdown -> markdownImageRequest(context, photo.url)
            PhotoSource.WebCard -> ImageRequest.Builder(context).data(photo.url).size(4096).build()
            PhotoSource.Studio -> {
                val file = withContext(Dispatchers.IO) {
                    chat?.let { StudioImageStore.preview(it, photo.url.removePrefix(StudioMediaTurn.SCHEME)) }
                }
                if (file == null) { failed = true; loading = false; return@produceState }
                ImageRequest.Builder(context).data(file).size(4096).build()
            }
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (request != null) ZoomableImageViewport(gestures, size) { imageModifier ->
            AsyncImage(
                model = request, imageLoader = currentAppImageLoader(), contentDescription = photo.title,
                contentScale = ContentScale.Fit, modifier = imageModifier,
                onSuccess = { size = it.painter.intrinsicSize; loading = false },
                onError = { failed = true; loading = false },
            )
        }
        if (loading) CircularProgressIndicator(color = Color.White)
        if (failed) Text(stringResource(R.string.image_load_failed), color = MaterialTheme.colorScheme.error,
            modifier = Modifier.background(MaterialTheme.colorScheme.surface).padding(12.dp))
        if (gestures.zoomed) IconButton(onClick = gestures::reset, modifier = Modifier.align(Alignment.BottomEnd)
            .padding(12.dp).background(Color.Black.copy(alpha = .65f), CircleShape)) {
            Icon(Icons.Default.FullscreenExit, stringResource(R.string.common_reset_zoom), tint = Color.White)
        }
    }
}
