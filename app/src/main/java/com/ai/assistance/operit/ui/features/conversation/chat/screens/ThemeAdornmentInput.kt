package com.ai.assistance.operit.ui.features.conversation.chat.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.adornments.AdornmentInput
import com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.adornments.AdornmentPhase
import com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.adornments.messageTemplate
import com.ai.assistance.operit.ui.features.conversation.chat.viewmodel.ChatViewModel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** 草稿在输入层转成一个布尔值。同一状态内继续打字不会令消息列表跟着重组。 */
@Composable
internal fun themeAdornmentInput(vm: ChatViewModel, chatId: String, lastSentAt: Long?): AdornmentInput {
    val template = messageTemplate() ?: return AdornmentInput()
    if ((!template.needsUser && !template.needsAi) || chatId.isBlank()) return AdornmentInput()
    return key(chatId, vm) {
        val loaded by vm.loadedChatId.collectAsState()
        val selected by vm.currentChatId.collectAsState()
        if (chatId != selected || chatId != loaded) return@key AdornmentInput()
        val phase by remember(vm) {
            vm.processingStateForChat(chatId).map { AdornmentPhase.from(it) }.distinctUntilChanged()
        }.collectAsState(initial = AdornmentPhase.Idle)
        val request = lastSentAt?.takeIf { it > 0L && vm.activeRequestSentAt(chatId) == it }
        if (!template.needsUser) return@key AdornmentInput(phase, request = request)
        val draft by remember(vm) {
            combine(vm.userMessage, vm.attachments) { field, files -> field.text.isNotBlank() || files.isNotEmpty() }
                .distinctUntilChanged()
        }.collectAsState(initial = false)
        val queued by remember(vm, chatId) {
            vm.pendingMessageQueueStates.map { !it[chatId]?.messages.isNullOrEmpty() }.distinctUntilChanged()
        }.collectAsState(initial = false)
        AdornmentInput(phase, draft, queued, request)
    }
}
