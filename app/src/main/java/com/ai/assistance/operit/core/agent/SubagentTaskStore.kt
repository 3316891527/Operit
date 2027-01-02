package com.ai.assistance.operit.core.agent

import android.content.Context
import androidx.room.withTransaction
import com.ai.assistance.operit.core.chat.context.TokenUsageBreakdown
import com.ai.assistance.operit.core.chat.message.ChatMessageTimestampAllocator
import com.ai.assistance.operit.data.chat.archive.OperitArchivedChat
import com.ai.assistance.operit.data.chat.archive.OperitArchivedMessage
import com.ai.assistance.operit.data.chat.archive.OperitArchivedMessageVariant
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.ChatEntity
import com.ai.assistance.operit.data.model.ChatKind
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.MessageEntity
import com.ai.assistance.operit.data.model.SubagentRunEntity
import com.ai.assistance.operit.data.chat.a2ui.A2uiStateStore
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 运行快照与消息共用 Room 事务；已消费的会话内容只有 messages 一份。 */
internal class SubagentTaskStore(private val context: Context, private val database: AppDatabase = AppDatabase.getDatabase(context)) {
    private val chats = database.chatDao()
    private val runs = database.subagentRunDao()
    private val messages = database.messageDao()
    private val content = database.chatContentDao()
    private val json = Json { encodeDefaults = true }

    suspend fun load(): List<SubagentTask> = database.withTransaction {
        val stored = runs.getAll().map(::decode)
        SubagentTree.validate(stored)
        if (stored.isEmpty()) return@withTransaction stored
        // 树校验保证非根父节点本身也是子节点。批量核对每条父子关系以及所有根的实际类型。
        val identities = runs.getChatIdentities().associateBy { it.id }
        stored.forEach { task ->
            val child = requireNotNull(identities[task.childChatId]) { "Child conversation no longer exists" }
            check(child.chatKind == ChatKind.SUBAGENT && child.parentChatId == task.parentChatId) { "Invalid child conversation ownership" }
            check(identities[task.rootChatId]?.chatKind == ChatKind.NORMAL) { "Invalid root conversation" }
        }
        // 过去全量反序列化 ChatMessage 时会顺带占位；改为仅观察可能与新发号冲突的标识。
        runs.getReservedTimestamps(ChatMessageTimestampAllocator.firstCandidate).forEach(ChatMessageTimestampAllocator::observe)
        stored
    }

    suspend fun create(task: SubagentTask, inheritedContext: ChatMessage? = null): SubagentTask = database.withTransaction {
        check(runs.getById(task.id) == null) { "Task already exists" }
        val parent = requireNotNull(chats.getChatById(task.parentChatId)) { "Parent conversation no longer exists" }
        val all = runs.getAll().map(::decode)
        SubagentTree.validate(all + task)
        check(chats.getChatById(task.rootChatId)?.chatKind == ChatKind.NORMAL) { "Invalid tree root" }
        check((task.parentTaskId == null) == (parent.chatKind == ChatKind.NORMAL)) { "Invalid parent conversation kind" }
        check(chats.getChatById(task.childChatId) == null) { "Child conversation identity already exists" }
        val child = ChatEntity(
            id = task.childChatId, title = task.title,
            createdAt = task.createdAt, updatedAt = task.createdAt,
            parentChatId = parent.id, chatKind = ChatKind.SUBAGENT,
            group = parent.group, folderId = parent.folderId,
            workspace = task.workspacePath, workspaceEnv = task.workspaceEnv,
            characterCardName = parent.characterCardName, characterGroupId = parent.characterGroupId,
        )
        chats.insertChat(child)
        runs.insert(entity(task))
        require((inheritedContext == null) == (task.forkTurns == "none")) { "Context snapshot does not match the selected fork" }
        if (inheritedContext != null) {
            check(inheritedContext.sender == "summary" && inheritedContext.timestamp < task.requestTimestamp) { "Inherited context must precede the new brief" }
            persistMessage(task.childChatId, inheritedContext)
        }
        persistMessage(task.childChatId, ChatMessage(sender = "user", content = task.goal, timestamp = task.requestTimestamp))
        task.forTaskList()
    }

    suspend fun save(
        task: SubagentTask,
        expectedExecutionId: String,
        changedMessages: List<ChatMessage> = emptyList(),
        usage: TokenUsageBreakdown? = null,
        windowSize: Long? = null,
    ): SubagentTask = database.withTransaction {
        val previous = decode(requireNotNull(runs.getById(task.id)) { "Task no longer exists" })
        check(previous.executionId == expectedExecutionId) { "The stored execution identity changed" }
        SubagentTransitions.validate(previous, task)
        val child = requireChild(task)
        val next = if (previous.executionId != task.executionId)
            task.copy(executionInputBase = child.inputTokens, executionOutputBase = child.outputTokens) else task
        changedMessages.forEach { persistMessage(next.childChatId, it) }
        if (usage != null) {
            val input = next.executionInputBase + usage.inputTokens
            val output = next.executionOutputBase + usage.outputTokens
            val total = TokenUsageBreakdown.advance(child.usageBreakdownJson, child.inputTokens, child.outputTokens, input, output, usage)
            chats.updateChatTokenUsage(next.childChatId, input, output,
                windowSize ?: child.currentWindowSize, total.encode())
        }
        chats.updateChatArchived(next.childChatId, next.archived)
        check(runs.update(entity(next)) == 1) { "Task disappeared while saving" }
        val live = next.liveTimestamp
        next.forTaskList(previous, changedMessages.lastOrNull { it.timestamp == live }?.content)
    }

    private suspend fun requireStoredTask(task: SubagentTask): SubagentTask {
        val stored = decode(requireNotNull(runs.getById(task.id)) { "Task no longer exists" })
        check(stored.executionId == task.executionId) { "The stored execution identity changed" }
        check(stored.rootChatId == task.rootChatId && stored.childChatId == task.childChatId &&
            stored.parentChatId == task.parentChatId) { "Task ownership changed" }
        requireChild(stored)
        return stored
    }

    /** 继续执行严格读取真实子聊天，不能把读取失败解释成空历史。 */
    suspend fun transcript(task: SubagentTask): List<ChatMessage> = database.withTransaction {
        val stored = requireStoredTask(task)
        content.getMessagesForChat(stored.childChatId).map { it.toChatMessage() }
    }

    /** 详情仅在页面打开时读取封存段。当前片段由检查点驱动，不随每个流式更新重查历史。 */
    suspend fun history(task: SubagentTask): List<SubagentMessage> = database.withTransaction {
        val stored = requireStoredTask(task)
        val live = stored.liveTimestamp
        check(live == task.liveTimestamp) { "The active message changed" }
        // 在同一快照内按消息标识分批解码，避免整段历史的结构化正文和检索文本同时驻留。
        val pageSize = 16
        val result = mutableListOf<SubagentMessage>()
        var after: Long? = null
        while (true) {
            val page = if (after == null) content.getMessagesForChatAsc(stored.childChatId, pageSize)
                else content.getMessagesForChatAfterTimestampExclusiveAsc(stored.childChatId, after, pageSize)
            for (row in page) {
                currentCoroutineContext().ensureActive()
                if (row.timestamp != live) result.add(row.forHistory(stored.executionId))
            }
            if (page.size < pageSize) break
            after = page.last().timestamp
        }
        result
    }

    /** 近期消息与当前输出使用同一事务快照；未消费指令同样占用最近八条的名额。 */
    suspend fun inspect(task: SubagentTask): SubagentInspection = database.withTransaction {
        val stored = requireStoredTask(task)
        val live = stored.liveTimestamp
        val limit = 8
        val pending = stored.pendingInputs.takeLast(limit)
        val count = limit - pending.size
        val rows = if (count == 0) emptyList() else content.getMessagesForChatDesc(
            stored.childChatId, if (live == null) count else count + 1,
        )
        val active = live?.let { timestamp ->
            rows.firstOrNull { it.timestamp == timestamp } ?: content.getMessageByTimestamp(stored.childChatId, timestamp)
        }
        val recent = rows.asSequence().filterNot { it.timestamp == live }.take(count)
            .map { it.forHistory(stored.executionId) }.toList().asReversed()
        SubagentInspection(stored.copy(currentOutput = active?.toChatMessage()?.content.orEmpty()), recent + pending)
    }

    private fun MessageEntity.forHistory(executionId: String) = SubagentMessage(
        id = timestamp.toString(), role = if (sender == "ai") "assistant" else sender,
        content = toChatMessage().content, executionId = executionId, createdAt = timestamp,
    )

    suspend fun deleteForParent(chatId: String): List<String> = database.withTransaction {
        val children = SubagentTree.descendants(runs.getAll().map(::decode), chatId).sortedByDescending { it.depth }.map { task ->
            val child = requireChild(task)
            check(!task.status.isActive) { "Stop the child execution before deleting its conversation" }
            check(!child.locked) { "Child conversation is locked" }
            child
        }
        // 先验证整组，再在同一事务删除，避免中途失败留下半组子会话。
        children.forEach { chats.deleteChat(it.id) }
        children.map { it.id }
    }

    suspend fun exportGraph(rootChatId: String): SubagentGraphArchive? = database.withTransaction {
        val tasks = SubagentTree.descendants(runs.getAll().map(::decode), rootChatId)
        if (tasks.isEmpty()) return@withTransaction null
        SubagentTree.validate(tasks)
        val children = tasks.map { task ->
            val child = requireChild(task)
            val rows = content.getMessagesForChat(child.id)
            val variants = content.getVariantsForMessages(child.id, rows.map { it.timestamp }).groupBy { it.messageTimestamp }
            OperitArchivedChat.fromChatHistory(child.toChatHistory(emptyList()), rows.map { row ->
                OperitArchivedMessage(row.toChatMessage(), variants[row.timestamp].orEmpty().map(OperitArchivedMessageVariant::fromEntity))
            })
        }
        val graph = SubagentGraphArchive(tasks = tasks, chats = children)
        SubagentGraphTransfer.validate(OperitArchivedChat(id = rootChatId, title = "", messages = emptyList(), subagentGraph = graph))
        graph
    }

    /** 主聊天与全部子节点在同一数据库快照中读取，导出期间的消息追加不会拆散图。 */
    suspend fun exportArchive(rootChatId: String): OperitArchivedChat? = database.withTransaction {
        val graph = exportGraph(rootChatId) ?: return@withTransaction null
        val root = requireNotNull(chats.getChatById(rootChatId)) { "Root conversation no longer exists" }
        val rows = content.getMessagesForChat(rootChatId)
        val variants = content.getVariantsForMessages(rootChatId, rows.map { it.timestamp }).groupBy { it.messageTimestamp }
        OperitArchivedChat.fromChatHistory(root.toChatHistory(emptyList()), rows.map { row ->
            OperitArchivedMessage(row.toChatMessage(), variants[row.timestamp].orEmpty().map(OperitArchivedMessageVariant::fromEntity))
        }).copy(subagentGraph = graph).also(SubagentGraphTransfer::validate)
    }

    suspend fun importGraph(root: OperitArchivedChat): List<SubagentTask> = database.withTransaction {
        SubagentGraphTransfer.validate(root)
        val graph = requireNotNull(root.subagentGraph)
        val allChats = listOf(root) + graph.chats
        check(allChats.all { chats.getChatById(it.id) == null } && graph.tasks.all { runs.getById(it.id) == null }) { "Imported graph identity already exists" }
        allChats.forEach { archived -> chats.insertChat(ChatEntity.fromChatHistory(archived.toChatHistory())) }
        allChats.forEach { archived ->
            archived.messages.forEach { row ->
                persistMessage(archived.id, row.baseMessage)
                database.messageVariantDao().insertVariants(row.variants.map { it.toEntity(archived.id, row.baseMessage.timestamp) })
            }
        }
        graph.tasks.forEach { runs.insert(entity(it)) }
        graph.tasks.map { it.forTaskList() }
    }

    /** 多节点修改先在一个事务落盘，再由协调器一次发布，不能展示半组状态。 */
    suspend fun saveAll(tasks: List<SubagentTask>, expected: Map<String, String>, messageTaskId: String? = null,
        changedMessages: List<ChatMessage> = emptyList(), usage: TokenUsageBreakdown? = null, windowSize: Long? = null): List<SubagentTask> = database.withTransaction {
        tasks.map { task -> save(task, expected.getValue(task.id),
            if (task.id == messageTaskId) changedMessages else emptyList(),
            if (task.id == messageTaskId) usage else null, if (task.id == messageTaskId) windowSize else null) }
    }

    suspend fun clearDeletedState(childIds: List<String>) {
        childIds.forEach { A2uiStateStore.deleteChat(context, it) }
    }

    private suspend fun requireChild(task: SubagentTask): ChatEntity {
        val child = requireNotNull(chats.getChatById(task.childChatId)) { "Child conversation no longer exists" }
        check(child.chatKind == ChatKind.SUBAGENT && child.parentChatId == task.parentChatId) { "Invalid child conversation ownership" }
        check(chats.getChatById(task.rootChatId)?.chatKind == ChatKind.NORMAL) { "Invalid root conversation" }
        val parent = requireNotNull(chats.getChatById(task.parentChatId)) { "Missing direct parent" }
        check((task.parentTaskId == null) == (parent.chatKind == ChatKind.NORMAL)) { "Invalid parent conversation" }
        return child
    }

    private suspend fun persistMessage(chatId: String, message: ChatMessage) {
        val saved = messages.getMessageUpdateRow(chatId, message.timestamp)
        val row = MessageEntity.fromChatMessage(
            chatId, message.freezeToolTimings(),
            saved?.orderIndex ?: ((messages.getMaxOrderIndex(chatId) ?: -1) + 1),
            saved?.messageId ?: 0L,
        )
        if (saved == null) messages.insertMessage(row) else messages.updateMessage(row)
    }

    private fun entity(task: SubagentTask) = SubagentRunEntity(
        id = task.id, parentChatId = task.parentChatId, childChatId = task.childChatId,
        parentToolCallId = task.parentToolCallId, executionId = task.executionId,
        status = task.status.name, archived = task.archived, createdAt = task.createdAt,
        updatedAt = System.currentTimeMillis(), snapshotJson = json.encodeToString(task),
    )

    private fun decode(row: SubagentRunEntity): SubagentTask {
        val task = json.decodeFromString<SubagentTask>(row.snapshotJson)
        check(task.executionTimeoutMinutes in 1..120 && SubagentFork.parse(task.forkTurns).parameter == task.forkTurns) { "Invalid persisted subagent execution options" }
        check(task.schemaVersion == 2 && task.id == row.id && task.parentChatId == row.parentChatId &&
            task.childChatId == row.childChatId && task.parentToolCallId == row.parentToolCallId &&
            task.executionId == row.executionId && task.status.name == row.status && task.archived == row.archived) {
            "Invalid persisted subagent run: ${row.id}"
        }
        return task
    }
}
