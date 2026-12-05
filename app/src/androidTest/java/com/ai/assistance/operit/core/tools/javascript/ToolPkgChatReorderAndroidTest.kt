package com.ai.assistance.operit.core.tools.javascript

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.ChatEntity
import com.ai.assistance.operit.data.model.ChatKind
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ToolPkgChatReorderAndroidTest {
    @Test
    fun v2ChatReorderChangesOnlyOrderAndRejectsInvalidBatches() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = AppDatabase.getDatabase(context).chatDao()
        val first = ChatEntity(
            title = "排序用例一",
            displayOrder = 80,
            pinned = true,
            group = "排序用例分组",
            lastUsedAt = 41,
        )
        val second = ChatEntity(
            title = "排序用例二",
            displayOrder = 90,
            folderId = first.id,
            parentChatId = first.id,
            locked = true,
            lastUsedAt = 42,
        )
        val child = ChatEntity(title = "排序用例子代理", chatKind = ChatKind.SUBAGENT)
        val missingId = "missing-${first.id}"
        val engine = JsEngine(context)

        fun reorder(vararg ids: String): JSONObject {
            val array = JSONArray(ids.toList())
            val raw = engine.executeScriptFunction(
                script = """
                    exports.main = async () => {
                        try { return { receipt: await tools.Chat.reorder($array) }; }
                        catch (error) { return { error: error.message }; }
                    };
                """.trimIndent(),
                functionName = "main",
                params = emptyMap(),
                timeoutSec = 15,
                toolPkgApiVersion = "2.0.0",
            )
            return JSONObject(raw as String)
        }

        try {
            listOf(first, second, child).forEach { dao.insertChat(it) }
            assertEquals("", reorder(second.id, first.id).getString("receipt"))
            val orderedFirst = first.copy(displayOrder = 1)
            val orderedSecond = second.copy(displayOrder = 0)
            assertEquals(orderedFirst, dao.getChatById(first.id))
            assertEquals(orderedSecond, dao.getChatById(second.id))

            // 首项原本排在第二位，后续 ID 无效时仍必须保留该顺序。
            assertEquals("Duplicate chat id in order: ${first.id}", reorder(first.id, first.id).getString("error"))
            assertEquals("Chat does not exist: $missingId", reorder(first.id, missingId).getString("error"))
            assertEquals("Subagent conversations cannot be reordered", reorder(first.id, child.id).getString("error"))
            assertEquals(orderedFirst, dao.getChatById(first.id))
            assertEquals(orderedSecond, dao.getChatById(second.id))
            assertEquals(child, dao.getChatById(child.id))
        } finally {
            engine.destroy()
            listOf(child, second, first).forEach { dao.deleteChat(it.id) }
        }
    }
}
