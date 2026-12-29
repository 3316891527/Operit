package com.ai.assistance.operit.ui.features.conversation.chat.modules.attachments

import android.widget.Toast
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgTextAttachment
import com.ai.assistance.operit.ui.common.composedsl.ToolPkgDialogRequest
import com.ai.assistance.operit.ui.common.composedsl.ToolPkgHostEntry
import com.ai.assistance.operit.ui.common.composedsl.ToolPkgPresentationDialog
import com.ai.assistance.operit.ui.features.conversation.chat.viewmodel.ChatViewModel

internal val LocalPluginAttachmentPicker = compositionLocalOf<((ToolPkgHostEntry) -> Unit)?> { null }

private class PendingAttachment(val dialog: ToolPkgDialogRequest, val deliver: (ToolPkgTextAttachment) -> Unit)

/** 弹层交给输入栏持有，收起“＋”不会取消请求，切换草稿或离页则立即释放。 */
@Composable
internal fun rememberPluginAttachmentPicker(chatId: String?, viewModel: ChatViewModel): (ToolPkgHostEntry) -> Unit {
    val context = LocalContext.current
    var pending by remember(viewModel, chatId) { mutableStateOf<PendingAttachment?>(null) }
    pending?.let { current ->
        ToolPkgPresentationDialog(current.dialog, onDismiss = { pending = null }) { value ->
            val text = ToolPkgTextAttachment.parse(value)
            if (text != null) current.deliver(text)
            else Toast.makeText(context, R.string.tp_attachment_unverified, Toast.LENGTH_LONG).show()
        }
    }
    return remember(viewModel, chatId) {
        { item ->
            if (pending == null && item.active()) {
                viewModel.pluginAttachmentReceiver(chatId)?.let { deliver ->
                    pending = PendingAttachment(ToolPkgDialogRequest(item, item.route, chatId, item.input), deliver)
                }
            }
        }
    }
}
