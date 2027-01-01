package com.ai.assistance.operit.data.dao

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.ChatEntity
import com.ai.assistance.operit.data.model.ChatLocatorPosition
import com.ai.assistance.operit.data.model.MessageEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocatorPreviewsAndroidTest {
    @Test fun previewSearchAndPositionUseTheSameConversationOrder() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), AppDatabase::class.java,
        ).build()
        try {
            for (id in listOf("a", "b")) db.chatDao().insertChat(ChatEntity(id = id, title = id))
            val dao = db.messageDao()
            val first = MessageEntity(
                chatId = "a", sender = "user", sections = "[]", searchText = "禁止显示命中",
                timestamp = 1, orderIndex = 0, displayMode = "HIDDEN_PLACEHOLDER",
            )
            val second = first.copy(displayMode = "NORMAL", timestamp = 2, orderIndex = 1, searchText = "其他")
            val third = second.copy(orderIndex = 2, searchText = "命中", isFavorite = true)
            dao.insertMessages(listOf(first, second, third, third.copy(chatId = "b")))
            assertEquals(ChatLocatorPosition(1, 3), dao.getLocatorPosition("a", 2))
            val all = dao.getLocatorPreviewsForChat("a", "", 48)
            assertEquals(listOf("", "其他", "命中"), all.map { it.previewContent })
            assertEquals(0, all.first().contentLength)
            val search = dao.getLocatorPreviewsForChat("a", "命中", 48)
            assertEquals(listOf(null, null, "命中"), search.map { it.previewContent })
            assertEquals(true, search.last().isFavorite)
        } finally {
            db.close()
        }
    }
}
