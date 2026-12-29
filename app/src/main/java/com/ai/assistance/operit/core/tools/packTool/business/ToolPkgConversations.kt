package com.ai.assistance.operit.core.tools.packTool.business

import android.content.Context
import android.content.SharedPreferences
import com.ai.assistance.operit.core.extensions.toolpkg.ToolPkgV2ChatHooks
import com.ai.assistance.operit.core.tools.builtin.chat.MessageSendStreamStartResult
import com.ai.assistance.operit.core.tools.builtin.chat.StandardChatManagerTool
import com.ai.assistance.operit.core.tools.protocol.AITool
import com.ai.assistance.operit.core.tools.protocol.ToolParameter
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.repository.ChatHistoryManager
import com.ai.assistance.operit.util.stream.collectRevisionAppliedText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

/** 句柄归属当前容器；页面销毁、迭代结束和提前退出都要停止生产者。 */
internal class ToolPkgConversations(
    private val context: Context,
    private val owner: String,
    private val requests: ToolPkgChatRequests,
    scope: CoroutineScope,
    private val permit: suspend (AITool) -> Unit,
) {
    private val history by lazy { ChatHistoryManager.getInstance(context) }
    private val replies = ToolPkgPullStreams<JSONObject>(scope)
    private val changes = ToolPkgPullStreams<JSONArray>(scope, Long.MAX_VALUE)
    private val scheduled by lazy { ToolPkgSchedule(context, owner) }

    fun close() { changes.close(); replies.close() }

    suspend fun run(op: String, args: JSONObject): Any {
        when (op) {
            "chat.observe.next" -> return changes.next(args.getString("handle"))
            "chat.observe.close" -> return changes.dispose(args.getString("handle"))
            "chat.stream.next" -> return replies.next(args.getString("handle"))
            "chat.stream.close" -> return replies.dispose(args.getString("handle"))
            "chat.stream.open" -> return send(args)
        }
        val chat = args.optString("chatId", "")
        permit(AITool(op.replace('.', '_'), listOf(ToolParameter("package", owner), ToolParameter("chat_id", chat))))
        return when (op) {
            "chat.observe.open" -> observe(args)
            "chat.reorder" -> {
                val ids = args.getJSONArray("chatIds")
                require(ids.length() in 1..500)
                history.reorderConversations(List(ids.length()) { ids.getString(it) })
                "OK"
            }
            "chat.promote" -> { history.promoteBranchToRoot(chat); "OK" }
            "chat.revision" -> {
                val params = args.getJSONObject("params")
                val row = requireNotNull(history.readMessageRevision(chat, params.getLong("messageTimestamp"), params.getInt("variantIndex")))
                val item = JSONObject().put("sender", row.sender).put("timestamp", row.timestamp).put("content", row.content)
                    .put("variantIndex", row.selectedVariantIndex).put("variantCount", row.variantCount)
                    .put("provider", row.provider).put("modelName", row.modelName)
                    .put("parts", JSONArray(ToolPkgV2ChatHooks.messageParts(row)))
                JSONObject().put("chatId", chat).put("limit", 1).put("order", "asc").put("messages", JSONArray().put(item))
            }
            "chat.deliver" -> commitPrepared(context, chat, ChatMessage(sender = "ai", content = args.getString("text"),
                timestamp = args.getLong("timestamp")), args.getBoolean("notify"))
            "chat.schedule" -> {
                history.requireNormalConversation(chat)
                require(history.chatExistsOrThrow(chat))
                scheduled.schedule(args) { instruction ->
                    val tool = messageTool(chat, instruction, "main", false, false, true)
                    permit(tool)
                    execute(tool, requests, context, null).first
                }
            }
            "chat.scheduled" -> scheduled.list()
            "chat.unschedule" -> scheduled.cancel(args.getString("id"))
            else -> throw IllegalArgumentException(op)
        }
    }

    private fun observe(args: JSONObject): JSONObject {
        val parent = if (args.isNull("parentChatId")) null else args.getString("parentChatId").also { require(it.isNotBlank()) }
        val prefs = context.getSharedPreferences("toolpkg-v2-chat-$owner", Context.MODE_PRIVATE)
        return changes.open { emit ->
            val updates = callbackFlow<Unit> {
                val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(Unit) }
                prefs.registerOnSharedPreferenceChangeListener(listener)
                trySend(Unit)
                awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
            }.conflate()
            combine(history.observeConversationParents(), updates) { parents, _ ->
                val snapshot = prefs.all
                val entries = JSONArray()
                for ((id, parentId) in parents) {
                    if (parent != null && parentId != parent) continue
                    val raw = snapshot[id] as? String ?: continue
                    entries.put(JSONObject().put("chatId", id).put("parentChatId", parentId ?: JSONObject.NULL)
                        .put("value", JSONObject(raw)))
                }
                entries.toString()
            }.distinctUntilChanged().collect { emit(JSONArray(it)) }
        }
    }

    private suspend fun send(args: JSONObject): JSONObject {
        val chat = args.getString("chatId")
        val input = args.getJSONObject("input")
        val turn = args.getJSONObject("turn")
        require(args.getString("kind") == "submit" && turn.getString("kind") == "execute")
        require(input.getJSONArray("attachments").length() == 0 && input.isNull("replyToMessageTimestamp"))
        require(turn.isNull("participantId") && turn.isNull("workParentChatId"))
        val text = input.getString("text")
        val tool = messageTool(chat, text, args.getString("runtime"), true, args.getBoolean("notifyReply"), turn.optBoolean("hideUserMessage"))
        permit(tool)
        history.requireNormalConversation(chat)
        return replies.open { emit ->
            val start = System.currentTimeMillis()
            val (answer, user) = execute(tool, requests, context, emit)
            val committed = history.readMessageRevision(chat, answer.timestamp, answer.selectedVariantIndex)
            val outcome = JSONObject().put("status", "completed")
            if (committed == null) outcome.put("type", "not_persisted")
            else {
                outcome.put("type", "committed").put("assistant", JSONObject().put("messageTimestamp", committed.timestamp)
                    .put("variantIndex", committed.selectedVariantIndex))
                if (user != null) outcome.put("userMessageTimestamp", user)
            }
            val result = JSONObject().put("chatId", chat).put("message", text).put("aiResponse", answer.content)
                .put("sentAt", start).put("receivedAt", System.currentTimeMillis()).put("outcome", outcome)
            emit(JSONObject().put("type", "completed").put("result", result))
        }
    }

    private fun messageTool(chat: String, text: String, runtime: String, persist: Boolean, notify: Boolean, hide: Boolean): AITool {
        require(chat.isNotBlank() && text.isNotBlank() && runtime in setOf("main", "floating"))
        return AITool("send_message_to_ai", listOf(ToolParameter("chat_id", chat), ToolParameter("message", text),
            ToolParameter("runtime", runtime), ToolParameter("persist_turn", persist.toString()),
            ToolParameter("notify_reply", notify.toString()), ToolParameter("hide_user_message", hide.toString())))
    }

    /** 读取同一轮的分块、修订后正文与落盘结果；绝不按最近一条 AI 消息猜测归属。 */
    private suspend fun execute(
        tool: AITool, requests: ToolPkgChatRequests, context: Context, emit: (suspend (JSONObject) -> Unit)?
    ): Pair<ChatMessage, Long?> {
        val started = StandardChatManagerTool(context).startMessageToAIStream(tool)
        if (started is MessageSendStreamStartResult.Failed) error(started.result.error ?: "Chat failed")
        val session = (started as MessageSendStreamStartResult.Started).session
        var release: (() -> Unit)? = null
        var finished = false
        try {
            release = requests.capture(session.chatId, session::cancel)
            val delivery = requireNotNull(session.delivery)
            val timestamp = delivery.messageTimestamp
            var revision = 0
            var last = 0L
            val text = StringBuilder()
            suspend fun publish(value: String, streaming: Boolean) {
                if (emit == null) return
                val parts = ToolPkgV2ChatHooks.responseParts(timestamp, value, streaming)
                emit(JSONObject().put("type", "part").put("chatId", session.chatId).put("messageTimestamp", timestamp)
                    .put("revision", ++revision).put("parts", JSONArray(parts)))
            }
            val finalText = withTimeout(session.responseTimeoutMs) {
                val value = session.responseStream.collectRevisionAppliedText { chunk ->
                    if (emit != null) {
                        text.append(chunk)
                        val now = System.nanoTime()
                        if (last == 0L || now - last >= 100_000_000L) { last = now; publish(text.toString(), true) }
                    }
                }
                delivery.awaitFinish()
                value
            }
            session.terminalError()?.let { error(it) }
            val answer = checkNotNull(delivery.completedMessage) { "Turn did not complete" }
            finished = true
            publish(finalText, false)
            return answer to delivery.userTimestamp
        } finally {
            if (!finished) session.cancel()
            release?.invoke()
        }
    }
}
