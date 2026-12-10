package com.ai.assistance.operit.data.chat.archive

import android.database.sqlite.SQLiteConstraintException
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ai.assistance.operit.core.chat.protocol.MessageSectionCodec
import com.ai.assistance.operit.data.chat.serialization.MessageSectionStorage
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.db.MessageTextChunks
import com.ai.assistance.operit.data.model.ChatEntity
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.ChatMessageDisplayMode
import com.ai.assistance.operit.data.model.MessageEntity
import com.ai.assistance.operit.data.model.MessageVariantEntity
import com.ai.assistance.operit.data.repository.ChatHistoryManager
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChatHistoryWriteRoomTest {
    @Test
    fun replacesLargeBaseMessageAndVariantInPlace() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = AppDatabase.getDatabase(context)
        val manager = ChatHistoryManager.getInstance(context)
        val chatId = "history-write-test-${UUID.randomUUID()}"
        val timestamp = 42L
        database.chatDao().insertChat(ChatEntity(id = chatId, title = "定稿写入测试"))
        try {
            val old = sample("旧记录", timestamp, 0)
            val oldSections = MessageSectionStorage.encode(old.sections)
            assertTrue(oldSections.length > 2 * 1024 * 1024)
            val oldRow = MessageEntity.fromChatMessage(chatId, old, orderIndex = 7).copy(sections = oldSections)
            val messageId = database.messageDao().insertMessage(oldRow)
            val oldVariant = MessageVariantEntity.fromChatMessage(chatId, timestamp, 1, old).copy(sections = oldSections)
            val variantId = database.messageVariantDao().insertVariant(oldVariant)

            repeat(2) { index ->
                val expectedBase = sample("正文$index", timestamp, 0)
                val expectedVariant = sample("候选$index", timestamp, 1)
                manager.updateMessage(chatId, expectedBase)
                manager.updateMessage(chatId, expectedVariant)

                val base = checkNotNull(database.chatContentDao().getMessageByTimestamp(chatId, timestamp))
                val variant = checkNotNull(database.chatContentDao().getVariantForMessage(chatId, timestamp, 1))
                assertEquals(messageId, base.messageId)
                assertEquals(7, base.orderIndex)
                assertEquals(1, base.selectedVariantIndex)
                assertEquals(variantId, variant.variantId)
                assertEquals(expectedBase.content, base.toChatMessage().content)
                assertEquals(expectedVariant.content, variant.applyTo(base.toChatMessage(), 2).content)
                assertEquals(MessageSectionCodec.searchText(expectedBase.sections), base.searchText)
                assertEquals(MessageSectionCodec.searchText(expectedVariant.sections), variant.searchText)
                assertTrue(base.sections.length < oldSections.length)
                assertTrue(variant.sections.length < oldSections.length)
            }
        } finally {
            database.chatDao().deleteChat(chatId)
        }
    }

    @Test
    fun insertsBaseAndVariantWithCharactersAtChunkBoundaries() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = AppDatabase.getDatabase(context)
        val manager = ChatHistoryManager.getInstance(context)
        val chatId = "history-write-test-${UUID.randomUUID()}"
        val timestamp = 43L
        database.chatDao().insertChat(ChatEntity(id = chatId, title = "分块边界测试"))
        try {
            val chunk = MessageTextChunks.CHAR_COUNT
            val text = "a".repeat(chunk - 1) + "😀" + "b".repeat(chunk - 2) + "\uFEFF\u0000\"\\\n中文"
            val base = ChatMessage(
                sender = "ai", content = text, timestamp = timestamp, roleName = "角色",
                displayMode = ChatMessageDisplayMode.HIDDEN_PLACEHOLDER, isFavorite = true,
            )
            val baseSections = MessageSectionStorage.encodeForDatabase(base.resolvedSections())
            manager.addMessage(chatId, base)
            val candidate = ChatMessage("ai", "候选$text", timestamp = timestamp + 1)
            val added = manager.addMessageVariant(chatId, timestamp, candidate)
            val baseRow = checkNotNull(database.chatContentDao().getMessageByTimestamp(chatId, timestamp))
            val variant = checkNotNull(database.chatContentDao().getVariantForMessage(chatId, timestamp, 1))
            assertEquals(baseSections, baseRow.sections)
            assertEquals(text, baseRow.searchText)
            assertEquals(1, baseRow.selectedVariantIndex)
            assertEquals(1, added.selectedVariantIndex)
            assertEquals(candidate.content, added.message.content)
            assertEquals(timestamp, added.message.timestamp)
            assertEquals(base.roleName, added.message.roleName)
            assertEquals(base.displayMode, added.message.displayMode)
            assertTrue(added.message.isFavorite)
            assertEquals(MessageSectionStorage.encodeForDatabase(candidate.resolvedSections()), variant.sections)
            assertEquals(candidate.content, variant.searchText)

            val emptyTimestamp = timestamp + 2
            manager.updateMessage(chatId, ChatMessage("ai", timestamp = emptyTimestamp))
            val emptyRow = checkNotNull(database.chatContentDao().getMessageByTimestamp(chatId, emptyTimestamp))
            assertEquals("[]", emptyRow.sections)
            assertEquals("", emptyRow.searchText)
            assertEquals(1, emptyRow.orderIndex)
        } finally {
            database.chatDao().deleteChat(chatId)
        }
    }

    @Test
    fun preservesSearchTextEncodingWhenTheFirstCharacterIsAReverseBom() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = AppDatabase.getDatabase(context)
        val manager = ChatHistoryManager.getInstance(context)
        val chatId = "history-write-test-${UUID.randomUUID()}"
        val timestamp = 45L
        database.chatDao().insertChat(ChatEntity(id = chatId, title = "反向 BOM 测试"))
        try {
            val chunk = MessageTextChunks.CHAR_COUNT
            // 平台按反向 BOM 换序后，两个跨块码元会组成一个 emoji。
            val text = "\uFFFE" + "a".repeat(chunk - 2) + "\u3DD8\u00DE" + "\uFFFE\u0000中文".repeat(chunk)
            val old = ChatMessage("ai", text, timestamp = timestamp)
            database.messageDao().insertMessage(MessageEntity.fromChatMessage(chatId, old, orderIndex = 0))
            val whole = checkNotNull(database.chatContentDao().getMessageByTimestamp(chatId, timestamp))
            manager.addMessage(chatId, old.copy(timestamp = timestamp + 1))
            val chunks = checkNotNull(database.chatContentDao().getMessageByTimestamp(chatId, timestamp + 1))
            assertTrue(whole.searchText.contains("😀"))
            assertEquals(whole.searchText, chunks.searchText)
            assertEquals(whole.sections, chunks.sections)
        } finally {
            database.chatDao().deleteChat(chatId)
        }
    }

    @Test
    fun failedTextWriteRollsBackAndCanBeRetried() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = AppDatabase.getDatabase(context)
        val manager = ChatHistoryManager.getInstance(context)
        val chatId = "history-write-test-${UUID.randomUUID()}"
        val timestamp = 44L
        database.chatDao().insertChat(ChatEntity(id = chatId, title = "写入回滚测试"))
        try {
            val old = ChatMessage("ai", "旧内容", timestamp = timestamp, roleName = "旧角色")
            val new = ChatMessage("ai", "新内容😀".repeat(MessageTextChunks.CHAR_COUNT), timestamp = timestamp, roleName = "新角色")
            manager.addMessage(chatId, old)
            val before = checkNotNull(database.chatContentDao().getMessageByTimestamp(chatId, timestamp))
            val error = runCatching {
                database.withTransaction {
                    database.openHelper.writableDatabase.execSQL(
                        """
                        CREATE TEMP TRIGGER reject_history_test_sections
                        BEFORE UPDATE OF sections ON main.messages
                        WHEN NEW.sections <> ''
                        BEGIN SELECT RAISE(ABORT, 'history test text write rejected'); END
                        """.trimIndent(),
                    )
                    manager.updateMessage(chatId, new)
                }
            }.exceptionOrNull()
            assertTrue(error is SQLiteConstraintException)
            assertTrue(error?.message.orEmpty().contains("history test text write rejected"))
            assertEquals(before, database.chatContentDao().getMessageByTimestamp(chatId, timestamp))
            manager.updateMessage(chatId, new)
            val after = checkNotNull(database.chatContentDao().getMessageByTimestamp(chatId, timestamp))
            assertEquals(before.messageId, after.messageId)
            assertEquals(new.content, after.toChatMessage().content)
            assertEquals(new.content, after.searchText)
            assertEquals(new.roleName, after.roleName)
        } finally {
            database.chatDao().deleteChat(chatId)
        }
    }

    private fun sample(label: String, timestamp: Long, selectedVariantIndex: Int): ChatMessage {
        val body = "$label\n" + "数据😀\u0000\n引号\"\\".repeat(3_600)
        val result = "<tool_result_x4 name=\"read_file\" status=\"ok\"><content>$body</content></tool_result_x4>"
        return ChatMessage("ai", result.repeat(36) + label, timestamp = timestamp, selectedVariantIndex = selectedVariantIndex)
    }
}
