package com.ai.assistance.operit.core.tools.packTool.business

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.ai.assistance.operit.api.chat.AIForegroundService
import com.ai.assistance.operit.core.tools.runtime.AIToolHandler
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.repository.ChatHistoryManager
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** 先提交记录、再通知。重复投递不会再响铃，通知失败不会导致消息重写。 */
internal suspend fun commitPrepared(context: Context, chat: String, message: ChatMessage, notify: Boolean): JSONObject {
    val duplicate = ChatHistoryManager.getInstance(context).insertPreparedMessage(chat, message)
    val receipt = JSONObject().put("chatId", chat).put("timestamp", message.timestamp).put("duplicate", duplicate)
        .put("notificationError", JSONObject.NULL).put("notificationAttempted", false).put("notificationRegistered", false)
    if (notify && !duplicate) {
        receipt.put("notificationAttempted", true)
        try {
            val sent = AIForegroundService.dispatchReplyNotification(context, chat, message.roleName.ifBlank { null },
                message.content, null, true, reportFailure = true)
            receipt.put("notificationRegistered", sent)
        } catch (e: Exception) {
            receipt.put("notificationError", e.javaClass.simpleName)
        }
    }
    return receipt
}

/** 工作队列只保存身份及任务键，正文留在按包隔离的私有目录。 */
internal class ToolPkgSchedule(private val context: Context, private val owner: String) {
    private companion object {
        val locks = Array(64) { Mutex() }
        val preparing = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    }
    private val lock = locks[owner.hashCode() and 63]
    private val prefs = context.getSharedPreferences("toolpkg-scheduled-$owner", Context.MODE_PRIVATE)
    private fun get(id: String) = prefs.getString(id, null)?.let { JSONObject(it) }
    private fun save(row: JSONObject) { check(prefs.edit().putString(row.getString("id"), row.toString()).commit()) }
    private fun receipt(row: JSONObject) = JSONObject().apply {
        for (key in listOf("id","chatId","timestamp","text","status","error","notificationError","notificationAttempted","notificationRegistered")) {
            put(key, row.get(key))
        }
    }
    private fun currentVersion(): String? {
        val manager = AIToolHandler.getInstance(context).getOrCreatePackageManager()
        manager.ensureInitialized()
        val pkg = manager.getEnabledToolPkgContainerRuntimes().singleOrNull { it.packageName == owner } ?: return null
        val source = java.io.File(pkg.sourcePath)
        return "${pkg.version}:${pkg.apiVersion}:${source.length()}:${source.lastModified()}"
    }
    suspend fun list() = lock.withLock {
        val items = prefs.all.values.map { JSONObject(it as String) }.sortedBy { it.getLong("timestamp") }
        for (item in items) {
            if (item.getString("status") == "preparing" && item.getString("work") !in preparing) {
                save(item.put("status", "invalidated").put("error", "Preparation interrupted"))
            }
        }
        JSONObject().put("messages", JSONArray(items.map { receipt(it) }))
    }
    suspend fun cancel(id: String) = lock.withLock {
        val entry = get(id)
        val accepted = entry != null && entry.getString("status") in setOf("preparing", "scheduled")
        if (accepted) {
            save(entry.put("status", "cancelled"))
            WorkManager.getInstance(context).cancelWorkById(UUID.fromString(entry.getString("work")))
        }
        JSONObject().put("id", id).put("cancelled", accepted)
    }
    suspend fun schedule(args: JSONObject, generate: suspend (String) -> ChatMessage): JSONObject {
        val id = args.getString("id").also { require(it.isNotBlank() && it.length <= 256) }
        val chat = args.getString("chatId")
        val due = args.getLong("timestamp").also { require(it > 0L) }
        val text = args.getString("text")
        val title = args.getString("title")
        val instruction = if (args.isNull("generation")) null else args.getJSONObject("generation").getString("instruction")
        require(if (instruction == null) text.isNotBlank() else instruction.isNotBlank() && text.isEmpty())
        val signature = JSONArray(listOf(chat, due, title, text, instruction)).toString()
        require(signature.length <= 65_536)
        val version = checkNotNull(currentVersion())
        val token = UUID.randomUUID()
        val row = lock.withLock {
            val old = get(id)
            if (old != null) {
                require(old.getString("signature") == signature && old.getString("version") == version) { "Conflicting schedule id" }
                if (old.getString("status") != "preparing" || old.getString("work") in preparing) {
                    return JSONObject().put("message", receipt(old))
                }
            }
            require(due - System.currentTimeMillis() in 1_000L..TimeUnit.DAYS.toMillis(30))
            if (old == null) require(prefs.all.size < 1024) { "Scheduled message quota exceeded" }
            val entry = JSONObject().put("id", id).put("work", token.toString()).put("version", version)
                .put("chatId", chat).put("timestamp", due).put("signature", signature).put("status", "preparing")
                .put("text", text).put("error", JSONObject.NULL).put("notificationError", JSONObject.NULL)
                .put("notificationAttempted", false).put("notificationRegistered", false)
            save(entry)
            preparing.add(token.toString())
            entry
        }
        try {
            val prepared = if (instruction != null) generate(instruction) else ChatMessage(sender = "ai", content = text)
            require(prepared.content.isNotBlank() && prepared.content.length <= 65_536)
            return lock.withLock {
                val current = checkNotNull(get(id))
                if (current.getString("status") == "cancelled") return@withLock JSONObject().put("message", receipt(current))
                check(current.getString("work") == token.toString() && currentVersion() == version)
                val delay = due - System.currentTimeMillis()
                check(delay > 0) { "Missed scheduled time" }
                val request = OneTimeWorkRequestBuilder<ToolPkgDeliveryWorker>().setId(token)
                    .setInputData(workDataOf("owner" to owner, "key" to id)).setInitialDelay(delay, TimeUnit.MILLISECONDS).build()
                row.put("text", prepared.content).put("role", prepared.roleName).put("provider", prepared.provider)
                    .put("model", prepared.modelName).put("input", prepared.inputTokens).put("output", prepared.outputTokens)
                    .put("cached", prepared.cachedInputTokens).put("sent", prepared.sentAt).put("duration", prepared.outputDurationMs)
                    .put("wait", prepared.waitDurationMs).put("completed", prepared.completedAt).put("status", "scheduled")
                save(row)
                WorkManager.getInstance(context).enqueue(request).result.get()
                JSONObject().put("message", receipt(row))
            }
        } catch (e: Exception) {
            withContext(kotlinx.coroutines.NonCancellable) {
                lock.withLock {
                    val stored = get(id)
                    if (stored != null && stored.getString("work") == token.toString() && stored.getString("status") != "cancelled") {
                        save(stored.put("status", "failed").put("error", e.javaClass.simpleName))
                    }
                }
            }
            throw e
        } finally { preparing.remove(token.toString()) }
    }

    suspend fun deliver(id: String, work: UUID): Boolean = lock.withLock {
        val row = get(id) ?: return@withLock true
        if (row.getString("status") !in setOf("scheduled", "delivering") || row.getString("work") != work.toString()) return@withLock true
        if (row.getString("version") != currentVersion()) {
            save(row.put("status", "invalidated"))
            return@withLock true
        }
        val timestamp = row.getLong("timestamp")
        if (timestamp > System.currentTimeMillis()) return@withLock false
        save(row.put("status", "delivering"))
        try {
            val message = ChatMessage(sender = "ai", content = row.getString("text"), timestamp = timestamp,
                roleName = row.getString("role"), provider = row.getString("provider"), modelName = row.getString("model"),
                inputTokens = row.getLong("input"), outputTokens = row.getLong("output"), cachedInputTokens = row.getLong("cached"),
                sentAt = row.getLong("sent"), outputDurationMs = row.getLong("duration"), waitDurationMs = row.getLong("wait"),
                completedAt = row.getLong("completed"))
            val delivery = commitPrepared(context, row.getString("chatId"), message, true)
            for (k in listOf("notificationAttempted", "notificationRegistered", "notificationError")) row.put(k, delivery.get(k))
            save(row.put("status", "delivered"))
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { save(row.put("status", "failed").put("error", e.javaClass.simpleName)) }
        true
    }
}

internal class ToolPkgDeliveryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val owner = requireNotNull(inputData.getString("owner"))
        val key = requireNotNull(inputData.getString("key"))
        if (ToolPkgSchedule(applicationContext, owner).deliver(key, id)) Result.success() else Result.retry()
    }
}
