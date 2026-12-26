package com.ai.assistance.operit.ui.common.a2ui

import com.ai.assistance.operit.core.chat.a2ui.protocol.A2uiProtocol
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.theme.studio.StudioMediaTurn
import com.ai.assistance.operit.data.theme.studio.StudioImageStore
import com.ai.assistance.operit.ui.common.image.currentAppImageLoader
import com.ai.assistance.operit.ui.common.markdown.LocalImageDialogs
import com.ai.assistance.operit.ui.common.markdown.MessagePhoto
import com.ai.assistance.operit.ui.common.markdown.PhotoSource
import com.ai.assistance.operit.ui.common.markdown.rememberPhotoOpener
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun studioPreviewHeight(width: Dp, ratio: Float): Dp = (width / ratio).coerceIn(96.dp, 560.dp)

/** 详情弹窗不改变列表高度，不把文件路径、签发引用、查询参数或原始异常消息展示给会话。 */
@Composable
internal fun MediaFailure(label: String, details: String, retry: (() -> Unit)? = null) {
    val browse = LocalCardBrowse.current && LocalImageDialogs.current
    var expanded by remember(details) { mutableStateOf(false) }
    val color = MaterialTheme.colorScheme.error
    Box(Modifier.fillMaxWidth().clickable(enabled = browse, role = Role.Button,
        onClickLabel = stringResource(R.string.view_details)) { expanded = true }
        .heightIn(min = 48.dp).padding(8.dp), contentAlignment = Alignment.Center) {
        Text(label, textAlign = TextAlign.Center, color = color, style = MaterialTheme.typography.bodySmall)
    }
    if (expanded && browse) {
        AlertDialog(
            onDismissRequest = { expanded = false },
            title = { Text(label, color = color) },
            text = { SelectionContainer { Text(details, color = MaterialTheme.colorScheme.onSurface) } },
            confirmButton = {
                Row {
                    TextButton(onClick = { expanded = false }) {
                        Text(stringResource(R.string.common_close), color = MaterialTheme.colorScheme.onSurface)
                    }
                    if (retry != null) TextButton(onClick = { expanded = false; retry() }) {
                        Text(stringResource(R.string.a2ui_retry_media), color = MaterialTheme.colorScheme.primary)
                    }
                }
            },
        )
    }
}

@Composable
internal fun CardImage(chat: String?, url: String, title: String, modifier: Modifier) {
    val local = url.startsWith(StudioMediaTurn.SCHEME)
    val reference = url.removePrefix(StudioMediaTurn.SCHEME)
    val host = remember(url) { if (!local && A2uiProtocol.safeUrl(url)) URI(url).host else null }
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val browse = LocalCardBrowse.current && LocalImageDialogs.current
    val photo = remember(url, title) { MessagePhoto(if (local) PhotoSource.Studio else PhotoSource.WebCard, url, title) }
    var ready by remember { mutableStateOf(false) }
    val open = rememberPhotoOpener(photo, browse && ready)
    var load by remember { mutableStateOf(local) }
    var decodeFailure by remember { mutableStateOf<String?>(null) }
    val source by produceState<StudioImageStore.Lookup?>(null, chat, url) {
        if (local) value = if (chat == null) StudioImageStore.Lookup.OtherChat else withContext(Dispatchers.IO) {
            StudioImageStore.lookup(chat, reference)
        }
    }
    val localRatio = remember(chat, url) {
        if (local && chat != null) StudioImageStore.aspectRatio(chat, reference) else null
    }
    // 只记忆尺寸，不持久化外链的加载许可，也不在失败后自行重试。
    var remoteRatio by rememberSaveable(url) { mutableFloatStateOf(0f) }
    val failure = when {
        !local && host == null -> stringResource(R.string.a2ui_bad_url)
        source == StudioImageStore.Lookup.OtherChat -> stringResource(R.string.message_image_chat)
        source == StudioImageStore.Lookup.Expired -> stringResource(R.string.message_image_expired)
        source == StudioImageStore.Lookup.MissingFile -> stringResource(R.string.message_image_missing)
        decodeFailure != null -> (if (local) stringResource(R.string.image_parse_error) else host.orEmpty()) + "\n" + decodeFailure
        else -> null
    }
    val label = stringResource(R.string.image_load_failed)
    if (failure != null) {
        Box(modifier.fillMaxWidth()) {
            MediaFailure(label, failure, retry = if (!local && host != null) ({
                decodeFailure = null
                load = true
            }) else null)
        }
        return
    }
    val request = remember(context, url, source, load) {
        when {
            !load -> null
            local -> (source as? StudioImageStore.Lookup.Available)?.let { ImageRequest.Builder(context).data(it.file).build() }
            else -> ImageRequest.Builder(context).data(url).size(1280, 1280).build()
        }
    }
    Column(modifier.fillMaxWidth()) {
        if (host != null) {
            val prompt = stringResource(R.string.a2ui_load_image)
            Surface(shape = CardContainerShape, color = colors.surfaceContainerHigh) {
                Row(Modifier.fillMaxWidth().then(if (!load) Modifier.clickable(
                    enabled = browse, role = Role.Button, onClickLabel = prompt,
                ) { load = true } else Modifier).heightIn(min = if (load) 64.dp else 96.dp).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Outlined.Image, null, tint = colors.onSurface)
                    Column(Modifier.weight(1f)) {
                        if (title.isNotBlank()) Text(title, style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                        Text(host, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                        if (!load) Text(prompt, style = MaterialTheme.typography.labelLarge, color = colors.primary)
                    }
                }
            }
        }
        if (load) BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val ratio = if (local) localRatio else remoteRatio
            val slot = when {
                ratio == null || ratio <= 0f || !constraints.hasBoundedWidth -> 96.dp
                local -> studioPreviewHeight(maxWidth, ratio)
                else -> (maxWidth / ratio).coerceIn(96.dp, 300.dp)
            }
            Box(Modifier.fillMaxWidth().height(slot).clickable(enabled = browse && ready,
                role = Role.Button, onClickLabel = stringResource(R.string.image_preview), onClick = open),
                contentAlignment = Alignment.Center) {
                if (request != null) AsyncImage(
                    model = request, imageLoader = currentAppImageLoader(), contentDescription = title,
                    contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize(),
                    onSuccess = { state ->
                        val drawable = state.result.drawable
                        if (!local && drawable.intrinsicHeight > 0 && drawable.intrinsicWidth > 0) {
                            remoteRatio = drawable.intrinsicWidth.toFloat() / drawable.intrinsicHeight
                        }
                        ready = true
                    },
                    onError = { state ->
                        ready = false
                        val error = state.result.throwable
                        decodeFailure = when (error) {
                            is coil.network.HttpException -> "HTTP ${error.response.code}"
                            else -> generateSequence(error) { it.cause }.take(4)
                                .joinToString(" → ") { it.javaClass.simpleName }
                        }
                    },
                )
                if (!ready) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        }
    }
}
