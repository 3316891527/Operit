package com.ai.assistance.operit.core.agent

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.ChatEntity
import com.ai.assistance.operit.data.model.ChatKind
import com.ai.assistance.operit.data.model.ChatMessage
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executor
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** 使用真实 Android SQLite 验证事务与外键；测试存储采用独立内存数据库，不调用真实模型和终端。 */
@RunWith(AndroidJUnit4::class)
class SubagentTreeStoreAndroidTest {
    private lateinit var database: AppDatabase
    private lateinit var store: SubagentTaskStore
    private lateinit var context: Context

    private val reads = ConcurrentLinkedQueue<String>()

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .setQueryCallback(object : RoomDatabase.QueryCallback {
                override fun onQuery(sqlQuery: String, bindArgs: List<Any?>) {
                    val sql = sqlQuery.trimStart().lowercase()
                    if (sql.startsWith("select")) reads.add(sql)
                }
            }, Executor { it.run() })
            .build()
        store = SubagentTaskStore(context, database)
    }

    @After fun close() { database.close() }

    private fun task(id: String, parent: SubagentTask? = null) = SubagentTask(
        id = id, parentChatId = parent?.childChatId ?: "root", childChatId = "$id-chat", parentToolCallId = "$id-call",
        title = id, goal = "保留任务与消息", preset = SubagentPreset(id = "p", name = "帮手", description = "分析", systemPrompt = "独立工作"),
        model = SubagentModel(id = "m", configId = "c", modelName = "helper", capabilities = "分析"),
        rootChatId = "root", parentTaskId = parent?.id, agentName = id, path = (parent?.path ?: "") + "/$id", depth = (parent?.depth ?: 0) + 1,
        status = SubagentStatus.COMPLETED,
    )

    @Test fun nestedCreateExportImportAndLeafFirstDeletePreserveGraph() = runBlocking {
        database.chatDao().insertChat(ChatEntity(id = "root", title = "主聊天"))
        val a = store.create(task("a")); val b = store.create(task("b", a))
        assertEquals(ChatKind.SUBAGENT, database.chatDao().getChatById(b.childChatId)!!.chatKind)
        assertEquals(a.childChatId, database.chatDao().getChatById(b.childChatId)!!.parentChatId)
        database.messageDao().insertMessage(com.ai.assistance.operit.data.model.MessageEntity.fromChatMessage("root", ChatMessage("user", "主会话快照"), 0))
        val root = requireNotNull(store.exportArchive("root"))
        assertEquals("主会话快照", root.messages.single().baseMessage.content)
        val imported = SubagentGraphTransfer.remap(root, "中断")
        val restored = store.importGraph(imported)
        assertEquals(2, restored.size)
        restored.forEach { assertEquals(it.goal, store.history(it).single().content) }
        assertTrue(restored.none { it.id == a.id || it.id == b.id })
        assertEquals(2, store.deleteForParent("root").size)
        assertNull(database.chatDao().getChatById(a.childChatId))
        assertNull(database.chatDao().getChatById(b.childChatId))
        assertEquals(2, store.load().size)
        assertNotNull(database.chatDao().getChatById(imported.id))
    }

    @Test fun restoreOnlyReadsIdentitiesAndInspectionKeepsTheLatestEightInOrder() = runBlocking {
        database.chatDao().insertChat(ChatEntity(id = "root", title = "主聊天"))
        val a = store.create(task("a"))
        val messages = (1..32).map { ChatMessage("ai", "消息$it") }
        store.save(a.copy(archived = true), a.executionId, messages)
        reads.clear()
        val restored = store.load().single()
        assertTrue(restored.archived)
        assertTrue(reads.any { "from subagent_runs" in it })
        assertTrue(reads.filter { "from messages" in it }.all { it.startsWith("select timestamp from messages") })
        assertTrue(reads.none { "sections" in it || "searchtext" in it })
        val inspection = store.inspect(restored)
        assertEquals((25..32).map { "消息$it" }, inspection.recentMessages.map { it.content })
        assertTrue(inspection.recentMessages.all { it.role == "assistant" })
        assertTrue(reads.any { "from messages" in it && "order by timestamp desc limit" in it })
        assertEquals(listOf(a.goal) + messages.map { it.content }, store.history(restored).map { it.content })
        assertEquals(33, store.transcript(restored).size)
    }

    @Test fun checkpointsSplitLiveOutputFromHistoryAndPendingInstructions() = runBlocking {
        database.chatDao().insertChat(ChatEntity(id = "root", title = "主聊天"))
        val a = store.create(task("a").copy(status = SubagentStatus.QUEUED))
        val old = (1..9).map { ChatMessage("ai", "旧段$it") }
        val live = ChatMessage("ai", "实时")
        val running = store.save(a.copy(status = SubagentStatus.RUNNING, assistantTimestamp = live.timestamp),
            a.executionId, old + live)
        assertEquals("实时", running.currentOutput)
        val patch = ChatMessage("ai", "更新", timestamp = live.timestamp)
        reads.clear()
        val updated = store.save(running, a.executionId, listOf(patch))
        assertEquals("更新", updated.currentOutput)
        assertTrue(reads.none { "sectionsbytecount" in it || "searchtextbytecount" in it })
        val pending = (1..9).map { SubagentMessage(role = "user", content = "补充$it", executionId = a.executionId, pending = true) }
        val waiting = store.save(updated.copy(status = SubagentStatus.WAITING, pendingInputs = pending.take(1)), a.executionId)
        assertEquals("更新", waiting.currentOutput)
        val view = store.inspect(waiting)
        assertEquals("更新", view.task.currentOutput)
        assertEquals((3..9).map { "旧段$it" } + "补充1", view.recentMessages.map { it.content })
        assertTrue(view.recentMessages.last().pending)
        assertEquals(listOf(a.goal) + old.map { it.content }, store.history(waiting).map { it.content })
        val mailbox = store.save(waiting.copy(pendingInputs = pending), a.executionId)
        val full = store.inspect(mailbox)
        assertEquals(pending.takeLast(8), full.recentMessages)
        assertEquals("更新", full.task.currentOutput)

        val inputs = pending.map { ChatMessage("user", it.content) }
        val next = ChatMessage("ai", "新段")
        val split = store.save(mailbox.copy(status = SubagentStatus.RUNNING, pendingInputs = emptyList(),
            assistantTimestamp = next.timestamp), a.executionId, inputs)
        assertEquals("", split.currentOutput)
        assertEquals(listOf("更新") + pending.map { it.content }, store.history(split).takeLast(10).map { it.content })
        assertTrue(runCatching { store.history(mailbox) }.exceptionOrNull() is IllegalStateException)
        val finished = store.save(split.copy(status = SubagentStatus.COMPLETED, archived = true), a.executionId, listOf(next))
        assertEquals("", finished.currentOutput)
        assertEquals("新段", store.history(finished).last().content)
        assertEquals(1, store.transcript(finished).count { it.timestamp == live.timestamp })
        assertTrue(runCatching { store.inspect(finished.copy(executionId = "stale")) }.exceptionOrNull() is IllegalStateException)
        assertTrue(runCatching { store.history(finished.copy(childChatId = "root")) }.exceptionOrNull() is IllegalStateException)
    }

    @Test fun restoreStillChecksTheActualChildOwner() = runBlocking {
        database.chatDao().insertChat(ChatEntity(id = "root", title = "主聊天"))
        val a = store.create(task("a"))
        val child = requireNotNull(database.chatDao().getChatById(a.childChatId))
        database.chatDao().insertChat(child.copy(parentChatId = null))
        assertTrue(runCatching { store.load() }.exceptionOrNull() is IllegalStateException)
    }

    @Test fun failedBatchDoesNotPartiallyArchiveAnyNode() = runBlocking {
        database.chatDao().insertChat(ChatEntity(id = "root", title = "主聊天"))
        val a = store.create(task("a")); val b = store.create(task("b", a))
        var rejected = false
        try { store.saveAll(listOf(a.copy(archived = true), b.copy(archived = true)), mapOf(a.id to a.executionId, b.id to "stale")) }
        catch (_: IllegalStateException) { rejected = true }
        assertTrue(rejected)
        assertTrue(store.load().none { it.archived })
        assertFalse(database.chatDao().getChatById(a.childChatId)!!.archived)
    }

    @Test fun mailConsumptionAndRecipientMessageCommitTogether() = runBlocking {
        database.chatDao().insertChat(ChatEntity(id = "root", title = "主聊天"))
        val a = store.create(task("a")); val b = store.create(task("b"))
        val letter = SubagentLetter(invocationId = "trusted", senderTaskId = a.id, recipientTaskId = b.id, content = "核对结果")
        val holder = store.save(b.copy(letters = listOf(letter)), b.executionId)
        val input = com.ai.assistance.operit.core.chat.TurnInputInbox.Input(letter.marker + "\n核对结果", agentPath = "agent_mail/${b.id}/${letter.id}")
        val updates = SubagentDelivery.acknowledge(listOf(a, holder), b.childChatId, listOf(input))
        var rejected = false
        try { store.saveAll(updates, mapOf(b.id to "stale"), b.id, listOf(ChatMessage(sender = "agent", content = input.text))) }
        catch (_: IllegalStateException) { rejected = true }
        assertTrue(rejected)
        assertFalse(store.load().single { it.id == b.id }.letters.single().consumed)
        assertFalse(store.transcript(holder).any { it.sender == "agent" })
        store.saveAll(updates, mapOf(b.id to b.executionId), b.id, listOf(ChatMessage(sender = "agent", content = input.text)))
        val restored = store.load().single { it.id == b.id }
        assertTrue(restored.letters.single().consumed)
        assertTrue(store.transcript(restored).any { it.sender == "agent" && it.content.startsWith(letter.marker) })
    }
}