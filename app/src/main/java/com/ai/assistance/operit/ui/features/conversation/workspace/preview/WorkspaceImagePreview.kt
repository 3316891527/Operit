package com.ai.assistance.operit.ui.features.conversation.workspace.preview

import com.ai.assistance.operit.ui.features.conversation.workspace.OpenFileInfo
import com.ai.assistance.operit.ui.features.conversation.workspace.key
import com.ai.assistance.operit.ui.features.conversation.workspace.svg.isWorkspaceSvg
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.LaunchedEffect
import com.ai.assistance.operit.ui.common.image.ImagePageGestures
import com.ai.assistance.operit.ui.common.image.ImagePages
import com.ai.assistance.operit.ui.common.image.ZoomableImageViewport
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.common.icons.SvgImageAssetDecoder

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun WorkspaceImagePages(file: OpenFileInfo, savedPage: Int?, onPage: (Int) -> Unit) {
    val pages = remember(file) { file.imageSiblings.ifEmpty { listOf(file) } }
    val initial = remember(file) { pages.indexOfFirst { it.key == file.key }.also { require(it >= 0) } }
    val pager = rememberPagerState(initialPage = savedPage ?: initial, pageCount = { pages.size })
    LaunchedEffect(pager.settledPage) { onPage(pager.settledPage) }
    ImagePages(pager, { pages[it].key }) { index, gestures ->
        val target = pages[index]
        val source by rememberWorkspacePreviewFileState(target, target.environment.takeUnless { it == "android" })
        val uri = remember(source.file) { workspacePreviewUriFromFile(source.file) }
        WorkspaceImagePreview(
            fileName = target.name,
            position = if (pages.size == 1) "" else "${index + 1} / ${pages.size}",
            gestures = gestures,
            isSvg = target.mimeType.equals("image/svg+xml", ignoreCase = true) || isWorkspaceSvg(target.name),
            previewUri = uri,
            isSourceLoading = source.loading,
            errorMessage = source.errorMessage,
        )
    }
}

@Composable
private fun WorkspaceImagePreview(
    fileName: String,
    position: String,
    gestures: ImagePageGestures,
    isSvg: Boolean,
    previewUri: Uri?,
    isSourceLoading: Boolean,
    errorMessage: String?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val resolvedErrorMessage = errorMessage ?: context.getString(R.string.cannot_open_file, fileName)

    val painter =
        if (previewUri != null) {
            rememberAsyncImagePainter(
                model =
                    remember(context, previewUri, isSvg) {
                        ImageRequest.Builder(context)
                            .data(previewUri)
                            .memoryCachePolicy(CachePolicy.DISABLED)
                            .diskCachePolicy(CachePolicy.DISABLED)
                            .crossfade(false)
                            .apply {
                                if (isSvg) {
                                    decoderFactory(SvgImageAssetDecoder.Factory(2048))
                                    allowHardware(false)
                                }
                            }
                            .build()
                    }
            )
        } else {
            null
        }
    val painterState = painter?.state
    val isImageLoading =
        previewUri != null &&
            (painterState == null ||
                painterState is AsyncImagePainter.State.Empty ||
                painterState is AsyncImagePainter.State.Loading)
    val hasImageError = painterState is AsyncImagePainter.State.Error

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(if (isSvg) Color(0xFFE6E6E6) else Color.Black)
                .drawBehind {
                    if (isSvg) {
                        val cell = 12.dp.toPx()
                        for (row in 0..(size.height / cell).toInt()) {
                            for (column in 0..(size.width / cell).toInt()) {
                                if ((row + column) % 2 == 0) drawRect(Color(0xFFCCCCCC),
                                    Offset(column * cell, row * cell), Size(cell, cell))
                            }
                        }
                    }
                },
        contentAlignment = Alignment.Center
    ) {
        when {
            previewUri == null -> {
                if (!isSourceLoading) {
                    WorkspaceImageErrorMessage(message = resolvedErrorMessage, lightBackground = isSvg)
                }
            }

            hasImageError -> {
                WorkspaceImageErrorMessage(message = resolvedErrorMessage, lightBackground = isSvg)
            }

            painter != null -> {
                ZoomableImageViewport(gestures, painter.intrinsicSize, doubleTapScale = 2.5f) { imageModifier ->
                    Image(
                        painter = painter,
                        contentDescription = fileName,
                        contentScale = ContentScale.Fit,
                        modifier = imageModifier,
                    )
                }
            }
        }
        AnimatedVisibility(
            visible = isSourceLoading || (!hasImageError && isImageLoading),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            WorkspaceImageLoadingBadge(fileName = fileName)
        }

        Surface(
            modifier =
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(16.dp),
            color = Color.Black.copy(alpha = 0.72f),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text(
                text = if (position.isEmpty()) fileName else "$position  ·  $fileName",
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                color = Color.White,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun WorkspaceImageLoadingBadge(fileName: String) {
    Surface(
        color = Color.Black.copy(alpha = 0.76f),
        shape = RoundedCornerShape(18.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                color = Color.White,
                strokeWidth = 2.5.dp
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.loading),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = fileName,
                    color = Color.White.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun WorkspaceImageErrorMessage(message: String, lightBackground: Boolean) {
    ReportExternalPreviewFailure()
    Text(
        text = message,
        color = if (lightBackground) Color(0xFF202124) else Color.White,
        style = MaterialTheme.typography.bodyMedium
    )
}
