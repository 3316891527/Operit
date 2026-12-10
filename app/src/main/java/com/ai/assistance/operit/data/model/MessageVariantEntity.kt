package com.ai.assistance.operit.data.model

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.ai.assistance.operit.core.chat.protocol.MessageSectionCodec
import com.ai.assistance.operit.data.chat.serialization.MessageSectionStorage

@Entity(
    tableName = "message_variants",
    foreignKeys = [
        ForeignKey(
            entity = ChatEntity::class,
            parentColumns = ["id"],
            childColumns = ["chatId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["chatId", "messageTimestamp"]),
        Index(value = ["chatId", "messageTimestamp", "variantIndex"], unique = true),
    ],
)
data class MessageVariantEntity(
    @PrimaryKey(autoGenerate = true) val variantId: Long = 0,
    val chatId: String,
    val messageTimestamp: Long,
    val variantIndex: Int,
    val sections: String,
    val searchText: String,
    val roleName: String = "",
    val provider: String = "",
    val modelName: String = "",
    val inputTokens: Long = 0L,
    val outputTokens: Long = 0L,
    val cachedInputTokens: Long = 0L,
    val sentAt: Long = 0L,
    val outputDurationMs: Long = 0L,
    val waitDurationMs: Long = 0L,
    val completedAt: Long = 0L,
) {
    fun applyTo(baseMessage: ChatMessage, variantCount: Int): ChatMessage =
        applySectionsTo(baseMessage, variantCount, MessageSectionStorage.decode(sections, searchText))

    internal fun applySectionsTo(
        baseMessage: ChatMessage,
        variantCount: Int,
        sections: List<MessageSection>,
        originalContent: String? = null,
    ): ChatMessage {
        val content = if (originalContent != null && MessageSectionCodec.rendersAs(sections, originalContent)) {
            originalContent
        } else {
            MessageSectionCodec.render(sections)
        }
        return baseMessage.copy(
            content = content,
            sections = sections,
            toolTimingState = null,
            toolTimingStartIndex = 0,
            roleName = roleName.ifBlank { baseMessage.roleName },
            selectedVariantIndex = variantIndex,
            variantCount = variantCount,
            provider = provider,
            modelName = modelName,
            inputTokens = inputTokens,
            outputTokens = outputTokens,
            cachedInputTokens = cachedInputTokens,
            sentAt = sentAt,
            outputDurationMs = outputDurationMs,
            waitDurationMs = waitDurationMs,
            completedAt = completedAt,
        )
    }

    companion object {
        fun fromChatMessage(
            chatId: String,
            messageTimestamp: Long,
            variantIndex: Int,
            message: ChatMessage,
            variantId: Long = 0,
        ): MessageVariantEntity {
            val sections = message.resolvedSections()
            return fromChatMessageMetadata(chatId, messageTimestamp, variantIndex, message, variantId).copy(
                sections = MessageSectionStorage.encodeForDatabase(sections),
                searchText = MessageSectionCodec.searchText(sections),
            )
        }

        internal fun fromChatMessageMetadata(
            chatId: String,
            messageTimestamp: Long,
            variantIndex: Int,
            message: ChatMessage,
            variantId: Long = 0,
        ): MessageVariantEntity = MessageVariantEntity(
                variantId = variantId,
                chatId = chatId,
                messageTimestamp = messageTimestamp,
                variantIndex = variantIndex,
                sections = "",
                searchText = "",
                roleName = message.roleName,
                provider = message.provider,
                modelName = message.modelName,
                inputTokens = message.inputTokens,
                outputTokens = message.outputTokens,
                cachedInputTokens = message.cachedInputTokens,
                sentAt = message.sentAt,
                outputDurationMs = message.outputDurationMs,
                waitDurationMs = message.waitDurationMs,
                completedAt = message.completedAt,
            )
    }
}
