package com.ai.assistance.operit.ui.common.composedsl

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.extensions.toolpkg.ToolPkgV2ChatHooks
import com.ai.assistance.operit.core.tools.packTool.metadata.TOOLPKG_RUNTIME_COMPOSE_DSL
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgNavigationHost as Host
import com.ai.assistance.operit.data.model.ChatMessage

internal fun ChatMessage.navigationSnapshot(): Map<String, Any?> = mapOf(
    "timestamp" to timestamp, "variantIndex" to selectedVariantIndex, "variantCount" to variantCount,
    "sender" to sender, "parts" to ToolPkgV2ChatHooks.messageParts(this),
)

internal val LocalToolPkgMenuPresenter = compositionLocalOf<((ToolPkgDialogRequest) -> Unit)?> { null }
internal val LocalToolPkgMessageChat = compositionLocalOf<String?> { null }

@Composable
internal fun ToolPkgMessageAfter(chatId: String, message: ChatMessage, onRollback: () -> Unit) {
    val entries = LocalToolPkgHosts.current[Host.MESSAGE_AFTER]
    if (entries.isEmpty() || chatId.isBlank() || LocalToolPkgMessageChat.current != chatId) return
    val streaming = message.contentStream != null
    key(chatId, message.timestamp, message.selectedVariantIndex) {
        val snapshot = remember(message.content, message.variantCount, message.sender, streaming) { message.navigationSnapshot() }
        val limit = (LocalConfiguration.current.screenHeightDp * .5f).dp
        for (item in entries) key(item) {
            Column(Modifier.fillMaxWidth().heightIn(max = limit)) {
                ToolPkgHostPage(item, chatId, mapOf("input" to item.input, "chatId" to chatId,
                    "message" to snapshot, "isStreaming" to streaming)) { result ->
                    if (!streaming && result.size == 1 && result["type"] == "toolpkg.message.rollback") onRollback()
                }
            }
        }
    }
}

@Composable
internal fun ToolPkgInputMenu(chatId: String?, sections: Boolean, dismiss: () -> Unit) {
    val items = LocalToolPkgHosts.current[if (sections) Host.INPUT_MENU_SECTIONS else Host.INPUT_MENU]
    if (items.isEmpty()) return
    val context = LocalContext.current
    val present = LocalToolPkgMenuPresenter.current ?: return
    val limit = (LocalConfiguration.current.screenHeightDp * .45f).dp
    for (item in items) key(item) {
        Column(Modifier.fillMaxWidth().heightIn(max = limit)) {
            ToolPkgHostPage(item, chatId, mapOf("chatId" to chatId, "input" to item.input)) { result ->
                when (result["type"]) {
                    "toolpkg.ui.message" -> if (result.size == 2) {
                        (result["message"] as? String)?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
                    }
                    "toolpkg.ui.present" -> if (result.size == 3 && "input" in result) {
                        val page = item.owner.uiRoutes.singleOrNull {
                            it.routeId == result["routeId"] && it.runtime == TOOLPKG_RUNTIME_COMPOSE_DSL
                        }
                        if (page != null) {
                            present(ToolPkgDialogRequest(item, page, chatId, result["input"]))
                            dismiss()
                        }
                    }
                }
            }
        }
    }
}
