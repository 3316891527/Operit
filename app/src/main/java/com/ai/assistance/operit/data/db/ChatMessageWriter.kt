package com.ai.assistance.operit.data.db

import androidx.sqlite.db.SupportSQLiteDatabase
import com.ai.assistance.operit.core.chat.protocol.MessageSectionCodec
import com.ai.assistance.operit.data.chat.serialization.MessageSectionStorage
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.MessageEntity
import com.ai.assistance.operit.data.model.MessageSection
import com.ai.assistance.operit.data.model.MessageVariantEntity

/** 在调用方的 Room 写入事务内保存元数据和两列文本。 */
internal class ChatMessageWriter(private val database: AppDatabase) {
    private val messages = database.messageDao()
    private val variants = database.messageVariantDao()

    suspend fun insertMessage(chatId: String, message: ChatMessage, orderIndex: Int) {
        val connection = transactionConnection()
        val sections = message.resolvedSections()
        val row = MessageEntity.fromChatMessageMetadata(chatId, message, orderIndex)
        val id = messages.insertMessage(row)
        writeText(connection, id, UPDATE_MESSAGE_TEXT, sections)
    }

    suspend fun updateMessage(chatId: String, message: ChatMessage, orderIndex: Int, messageId: Long) {
        val connection = transactionConnection()
        val sections = message.resolvedSections()
        messages.updateMessage(MessageEntity.fromChatMessageMetadata(chatId, message, orderIndex, messageId))
        writeText(connection, messageId, UPDATE_MESSAGE_TEXT, sections)
    }

    suspend fun insertVariant(row: MessageVariantEntity, sections: List<MessageSection>) {
        val connection = transactionConnection()
        val id = variants.insertVariant(row)
        writeText(connection, id, UPDATE_VARIANT_TEXT, sections)
    }

    suspend fun updateVariant(chatId: String, message: ChatMessage, variantId: Long) {
        val connection = transactionConnection()
        val sections = message.resolvedSections()
        variants.updateVariant(
            MessageVariantEntity.fromChatMessageMetadata(
                chatId, message.timestamp, message.selectedVariantIndex, message, variantId,
            ),
        )
        writeText(connection, variantId, UPDATE_VARIANT_TEXT, sections)
    }

    private fun transactionConnection(): SupportSQLiteDatabase {
        // Room 的 withTransaction 将系统 SQLite 写入连接固定在事务线程。
        val connection = database.openHelper.writableDatabase
        check(connection.inTransaction()) { "Message content must be written in a Room transaction" }
        return connection
    }

    private fun writeText(
        connection: SupportSQLiteDatabase,
        rowId: Long,
        updateSql: String,
        sections: List<MessageSection>,
    ) {
        // 分块保存在固定连接的临时表中，合并和清理期间不执行挂起调用。
        connection.execSQL(CREATE_CHUNKS)
        connection.compileStatement(INSERT_CHUNK).use { insert ->
            val chunks = MessageTextChunks { ordinal, text, stripPrefix ->
                insert.bindLong(2, ordinal.toLong())
                insert.bindString(3, text)
                insert.bindLong(4, if (stripPrefix) 1L else 0L)
                insert.execute()
            }
            insert.bindLong(1, 0L)
            MessageSectionStorage.appendForDatabase(sections, chunks)
            chunks.finish()
            insert.bindLong(1, 1L)
            MessageSectionCodec.appendSearchText(sections, chunks)
            chunks.finish()
        }
        connection.compileStatement(updateSql).use { update ->
            update.bindLong(1, rowId)
            check(update.executeUpdateDelete() == 1) { "Message row disappeared while saving its content" }
        }
        connection.execSQL("DELETE FROM temp.message_write_chunks")
    }

    private companion object {
        const val CREATE_CHUNKS = """
            CREATE TEMP TABLE IF NOT EXISTS message_write_chunks (
                field INTEGER NOT NULL,
                ordinal INTEGER NOT NULL,
                part TEXT NOT NULL,
                PRIMARY KEY (field, ordinal)
            ) WITHOUT ROWID
        """
        const val INSERT_CHUNK = """
            INSERT INTO temp.message_write_chunks(field, ordinal, part)
            VALUES (?1, ?2, CASE WHEN ?4 = 0 THEN ?3
                ELSE CAST(SUBSTR(CAST(?3 AS BLOB), LENGTH(CAST('x' AS BLOB)) + 1) AS TEXT) END)
        """
        const val MERGE_TEXT = """
            SET sections = (SELECT GROUP_CONCAT(part, '') FROM (
                    SELECT part FROM temp.message_write_chunks WHERE field = 0 ORDER BY ordinal
                )),
                searchText = (SELECT GROUP_CONCAT(part, '') FROM (
                    SELECT part FROM temp.message_write_chunks WHERE field = 1 ORDER BY ordinal
                ))
        """
        const val UPDATE_MESSAGE_TEXT = "UPDATE messages $MERGE_TEXT WHERE messageId = ?"
        const val UPDATE_VARIANT_TEXT = "UPDATE message_variants $MERGE_TEXT WHERE variantId = ?"
    }
}
