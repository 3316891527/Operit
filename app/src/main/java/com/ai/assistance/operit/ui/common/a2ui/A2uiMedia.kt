package com.ai.assistance.operit.ui.common.a2ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.MediaItem
import com.google.android.exoplayer2.PlaybackException
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.ui.PlayerView
import com.ai.assistance.operit.core.theme.studio.StudioMediaTurn
import com.ai.assistance.operit.data.theme.studio.StudioImageStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI

private enum class MediaStage { Waiting, Loading, Ready, Failed }

/** 资源和类型共同决定授权范围。换源后从占位开始，不能把原播放器绑定到下一条资源。 */
@Composable
internal fun CardMedia(kind: String, url: String, title: String, modifier: Modifier = Modifier) {
    if (kind == "Image" && url.startsWith(StudioMediaTurn.SCHEME)) {
        val chat = LocalA2uiOwner.current?.chatId
        key(chat, url) {
            var failed by remember { mutableStateOf(false) }
            val file by produceState<java.io.File?>(null) {
                value = withContext(Dispatchers.IO) {
                    chat?.let { StudioImageStore.preview(it, url.removePrefix(StudioMediaTurn.SCHEME)) }
                }
                failed = value == null
            }
            if (file != null && !failed) {
                AsyncImage(model = file, contentDescription = title, contentScale = ContentScale.Fit,
                    modifier = modifier.fillMaxWidth().heightIn(min = 96.dp, max = 560.dp), onError = { failed = true })
            } else if (failed) {
                Text(stringResource(R.string.a2ui_media_failed), color = MaterialTheme.colorScheme.onSurface)
            }
        }
        return
    }
    key(kind, url) {
        var stage by remember { mutableStateOf(MediaStage.Waiting) }
        val host = remember { if (A2uiProtocol.safeUrl(url)) URI(url).host else null }
        val colors = MaterialTheme.colorScheme
        val audio = kind == "Audio"
        val image = kind == "Image"
        val icon = when (kind) {
            "Image" -> Icons.Outlined.Image
            "Audio" -> Icons.Outlined.PlayCircle
            else -> Icons.Outlined.Videocam
        }
        Surface(modifier.fillMaxWidth(), shape = CardContainerShape, color = colors.surfaceContainerHigh) {
            Column {
                val retry = stage == MediaStage.Failed
                val prompt = host != null && (stage == MediaStage.Waiting || retry)
                val load = stringResource(when {
                    retry -> R.string.a2ui_retry_media
                    image -> R.string.a2ui_load_image
                    else -> R.string.a2ui_play_media
                })
                Row(
                    Modifier.fillMaxWidth().then(if (prompt) Modifier.clickable(
                        enabled = LocalCardBrowse.current, role = Role.Button, onClickLabel = load,
                    ) { stage = MediaStage.Loading } else Modifier)
                        .heightIn(min = if (prompt && !audio) 96.dp else 64.dp).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(icon, null, Modifier.size(if (prompt) 28.dp else 20.dp), tint = colors.primary)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (title.isNotBlank()) Text(title, style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                        if (host == null) Text(stringResource(R.string.a2ui_bad_url), color = colors.error)
                        else Text(host, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                        if (retry) Text(stringResource(R.string.a2ui_media_failed), style = MaterialTheme.typography.bodySmall,
                            color = colors.error)
                        if (prompt) Text(load, style = MaterialTheme.typography.labelLarge, color = colors.primary)
                    }
                    if (stage == MediaStage.Loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                }
                // 失败时移出组合并释放本次请求；重试只需再点一次，不会自动请求。
                if (stage == MediaStage.Loading || stage == MediaStage.Ready) {
                    if (image) {
                        val context = LocalContext.current
                        AsyncImage(
                            model = remember(context) { ImageRequest.Builder(context).data(url).size(1280, 1280).build() },
                            contentDescription = title,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp, max = 300.dp),
                            contentScale = ContentScale.Fit,
                            onSuccess = { stage = MediaStage.Ready }, onError = { stage = MediaStage.Failed },
                        )
                    } else {
                        CardPlayer(url, audio) { stage = it }
                        TextButton(onClick = { stage = MediaStage.Waiting }, modifier = Modifier.align(Alignment.End)) {
                            Text(stringResource(R.string.a2ui_close_media), color = LocalContentColor.current)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CardPlayer(url: String, audio: Boolean, onStage: (MediaStage) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var visible by remember { mutableStateOf(false) }
    val notify by rememberUpdatedState(onStage)
    val player = remember(context, url) { ExoPlayer.Builder(context).build() }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) = notify(MediaStage.Failed)
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_BUFFERING -> notify(MediaStage.Loading)
                    Player.STATE_READY, Player.STATE_ENDED -> notify(MediaStage.Ready)
                }
            }
        }
        player.addListener(listener)
        player.playWhenReady = false
        player.setMediaItem(MediaItem.fromUri(url))
        player.prepare()
        onDispose { player.removeListener(listener); player.release() }
    }
    DisposableEffect(player, lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) player.pause() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(player, visible) { if (!visible) player.pause() }
    AndroidView(
        factory = { PlayerView(it).apply { useController = true; controllerShowTimeoutMs = 0 } },
        update = { it.player = player }, onReset = null, onRelease = { it.player = null },
        modifier = Modifier.fillMaxWidth().height(if (audio) 88.dp else 210.dp).onGloballyPositioned {
            val bounds = it.boundsInWindow()
            visible = bounds.width > 0 && bounds.height > 0
        },
    )
}
