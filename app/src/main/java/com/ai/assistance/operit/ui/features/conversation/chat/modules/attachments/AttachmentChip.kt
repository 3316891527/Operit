package com.ai.assistance.operit.ui.features.conversation.chat.modules.attachments

import com.ai.assistance.operit.core.chat.attachment.ImageAttachmentEditTarget

import android.net.Uri
import com.ai.assistance.operit.ui.features.conversation.chat.modules.voice.DraftRecordingPlayer
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton as IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.chat.attachment.AttachmentInfo
import com.ai.assistance.operit.ui.features.conversation.chat.modules.attachments.images.AttachmentImagePreviewDialog
import com.ai.assistance.operit.ui.features.conversation.chat.modules.attachments.images.AttachmentPreviewImage
import java.io.File

/** 一段新录音追加在末尾时要能立即试听，移除普通附件时不重置滚动位置。 */
@Composable
internal fun rememberAttachmentStrip(attachments: List<AttachmentInfo>): LazyListState {
    val state = rememberLazyListState()
    val last = attachments.lastOrNull()?.recording
    LaunchedEffect(last) {
        if (last != null) state.scrollToItem(attachments.lastIndex)
    }
    return state
}

@Composable
fun AttachmentChip(
    attachmentInfo: AttachmentInfo,
    attachments: List<AttachmentInfo>,
    onRemove: () -> Unit,
    onInsert: () -> Unit,
    onEditImage: ((AttachmentInfo) -> ImageAttachmentEditTarget)? = null,
) {
    val context = LocalContext.current
    val recording = attachmentInfo.recording
    if (recording != null) {
        val colors = MaterialTheme.colorScheme
        Surface(shape = RoundedCornerShape(14.dp), color = colors.surfaceContainerHigh) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DraftRecordingPlayer(attachmentInfo.filePath, recording.durationMs, recording.waveform)
                IconButton(onClick = onRemove, modifier = Modifier.size(42.dp)) {
                    Icon(Icons.Default.Close, context.getString(R.string.remove_attachment),
                        modifier = Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                }
            }
        }
        return
    }
    if (!attachmentInfo.mimeType.startsWith("image/")) {
        FileAttachmentChip(attachmentInfo.fileName, onRemove = onRemove)
        return
    }
    var previewVisible by remember(attachmentInfo.filePath) { mutableStateOf(false) }
    val imageModel = remember(attachmentInfo.filePath) { Uri.fromFile(File(attachmentInfo.filePath)) }

    val images = remember(attachments) {
        attachments.filter { it.mimeType.startsWith("image/") }.map {
            AttachmentPreviewImage(Uri.fromFile(File(it.filePath)), it.fileName)
        }
    }

    if (previewVisible && images.any { it.uri == imageModel }) {
        AttachmentImagePreviewDialog(
            images = images,
            initialImageUri = imageModel,
            onDismiss = { previewVisible = false },
            onEditImage = onEditImage?.let { captureTarget ->
                { image ->
                    val original = attachments.first { Uri.fromFile(File(it.filePath)) == image.uri }
                    val target = captureTarget(original)
                    val replace: (File) -> Boolean = { output ->
                        target.replace(original.copy(
                            filePath = output.absolutePath,
                            fileName = File(original.fileName).nameWithoutExtension + ".png",
                            mimeType = "image/png",
                            fileSize = output.length(),
                            content = "",
                        ))
                    }
                    replace
                }
            },
        )
    }

    Box(
        modifier =
            Modifier.size(80.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable { previewVisible = true }
    ) {
        AsyncImage(
            model = imageModel,
            contentDescription = attachmentInfo.fileName,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        )

        Surface(
            modifier =
                Modifier.align(Alignment.TopEnd)
                    .padding(3.dp)
                    .size(18.dp),
            shape = RoundedCornerShape(999.dp),
            color = Color.Black.copy(alpha = 0.55f),
        ) {
            IconButton(onClick = onRemove, modifier = Modifier.fillMaxSize()) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = context.getString(R.string.remove_attachment),
                    modifier = Modifier.size(10.dp),
                    tint = Color.White,
                )
            }
        }
    }
}
