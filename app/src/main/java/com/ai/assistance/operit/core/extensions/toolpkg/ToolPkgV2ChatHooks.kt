package com.ai.assistance.operit.core.extensions.toolpkg

import android.content.Context
import com.ai.assistance.operit.core.chat.protocol.MessageSectionCodec
import com.ai.assistance.operit.core.tools.javascript.extractJsExecutionErrorMessage
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgContainerRuntime
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgDeferredHook
import com.ai.assistance.operit.data.model.ChatHistory
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.MessageSection
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.*

internal object ToolPkgV2ChatHooks {
    private const val LIFECYCLE = "registerChatLifecycleHook"
    private const val TRANSFORM = "registerMessageTransformHook"
    private const val RESPONSE = "registerChatResponseHook"
    private val observers = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var active = emptyMap<String, List<Binding>>()

    val hasLifecycle: Boolean get() = LIFECYCLE in active
    val hasTransforms: Boolean get() = TRANSFORM in active

    fun sync(containers: List<ToolPkgContainerRuntime>) {
        active = containers.flatMap { owner ->
            owner.extensions.deferred.filter { it.kind in setOf(LIFECYCLE, TRANSFORM, RESPONSE) }
                .map { Binding(owner, it) }
        }.groupBy { it.hook.kind }
    }

    private class Binding(val owner: ToolPkgContainerRuntime, val hook: ToolPkgDeferredHook) {
        suspend fun invoke(
            event: String, payload: Map<String, Any?>, budget: ToolPkgHookExecutionBudget = ToolPkgHookExecutionBudget.create(),
        ): Any? = withContext(Dispatchers.IO) {
            val manager = toolPkgPackageManager()
            check(manager.getEnabledToolPkgContainerRuntimes().any { it === owner }) { "Plugin changed during chat event" }
            val family = when (hook.kind) {
                LIFECYCLE -> "toolpkg_chat_lifecycle"
                TRANSFORM -> "toolpkg_message_transform"
                RESPONSE -> "chat_response"
                else -> error("Unknown chat hook")
            }
            val result = manager.runToolPkgMainHook(
                containerPackageName = owner.packageName,
                functionName = hook.handler.function,
                event = family,
                eventName = event,
                pluginId = hook.id,
                inlineFunctionSource = hook.handler.source,
                eventPayload = payload,
                timeoutMillis = checkNotNull(budget.remainingMillis()) { "Chat hook deadline reached" },
            ).getOrThrow()
            check(extractJsExecutionErrorMessage(result) == null) { "Chat hook failed: ${owner.packageName}:${hook.id}" }
            check(manager.getEnabledToolPkgContainerRuntimes().any { it === owner }) { "Plugin changed during chat event" }
            result
        }
    }

    /** 先收齐所有返回值，按真实包身份写入与 Tools.Chat 共用的命名空间，不接受回调指定所有者。 */
    suspend fun create(context: Context, draft: ChatHistory, insert: suspend () -> Unit) {
        val hooks = active[LIFECYCLE] ?: return insert()
        val budget = ToolPkgHookExecutionBudget.create()
        val payload = mapOf(
            "eventName" to "before_create", "creationKind" to "new",
            "chat" to mapOf("id" to draft.id, "title" to draft.title, "workspaceId" to null, "parentChatId" to draft.parentChatId),
            "sourceChatId" to null, "sourceMessageTimestamp" to null, "input" to null, "sourceExtension" to null,
        )
        val entries = hooks.mapNotNull { binding ->
            val value = lifecycleExtension(binding.invoke("before_create", payload, budget), false)
            value?.let { binding.owner.packageName to it.toString() }
        }
        withContext(Dispatchers.IO) {
            val saved = mutableListOf<android.content.SharedPreferences>()
            try {
                for ((owner, value) in entries) {
                    val file = context.getSharedPreferences("toolpkg-v2-chat-$owner", Context.MODE_PRIVATE)
                    check(!file.contains(draft.id))
                    saved.add(file)
                    check(file.edit().putString(draft.id, value).commit())
                }
                currentCoroutineContext().ensureActive()
                withContext(NonCancellable) { insert() }
            } catch (failure: Throwable) {
                saved.forEach { it.edit().remove(draft.id).commit() }
                throw failure
            }
        }
    }

    suspend fun beforeTruncate(chatId: String, timestamp: Long) {
        val hooks = active[LIFECYCLE] ?: return
        val budget = ToolPkgHookExecutionBudget.create()
        require(timestamp > 0)
        val payload = mapOf("eventName" to "before_history_truncate", "chatId" to chatId,
            "firstDeletedMessageTimestamp" to timestamp)
        for (binding in hooks) lifecycleExtension(binding.invoke("before_history_truncate", payload, budget), true)
    }

    suspend fun beforePersist(chatId: String, message: ChatMessage): ChatMessage {
        val hooks = active[TRANSFORM] ?: return message
        val budget = ToolPkgHookExecutionBudget.create()
        val sections = message.resolvedSections()
        val changed = sections.mapIndexed { index, section ->
            val original = when (section) {
                is MessageSection.Text -> section.content
                is MessageSection.Thinking -> section.content
                else -> return@mapIndexed section
            }
            var text = original
            for (binding in hooks) {
                val payload = mapOf("chatId" to chatId, "timestamp" to message.timestamp, "sender" to message.sender,
                    "partId" to "${message.timestamp}:$index", "kind" to if (section is MessageSection.Text) "markdown" else "thinking",
                    "text" to text, "depth" to 0, "isEdit" to false)
                transformReplacement(binding.invoke("before_persist", payload, budget))?.let { text = it }
            }
            when {
                original == text -> section
                section is MessageSection.Text -> MessageSection.Text(text)
                else -> MessageSection.Thinking(text)
            }
        }
        if (changed == sections) return message
        val content = MessageSectionCodec.render(changed)
        // 文本替换不能引入可执行部件或吞掉原来的工具、协议片段。
        fun structure(parts: List<MessageSection>) = parts.filterNot { it is MessageSection.Text }
            .map { if (it is MessageSection.Thinking) it.type else MessageSectionCodec.render(listOf(it)) }
        require(structure(MessageSectionCodec.parse(content)) == structure(sections)) { "Transform changed message structure" }
        return message.copy(content = content, sections = changed)
    }

    fun observe(chatId: String, timestamp: Long, variant: Int): Observation? {
        val hooks = active[RESPONSE] ?: return null
        val boxes = hooks.map { binding ->
            val box = ResponseMailbox()
            observers.launch {
                try {
                    box.run { event, content ->
                        binding.invoke(event, mapOf("chatId" to chatId, "messageTimestamp" to timestamp,
                            "variantIndex" to variant, "parts" to responseParts(timestamp, content, event == "snapshot")))
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // 观察者不拥有回合，朗读失败不能导致原生回答丢失。
                    AppLogger.w("ToolPkgResponse", "${binding.owner.packageName}:${binding.hook.id} ${e.javaClass.simpleName}")
                } finally { box.end(null) }
            }
            box
        }
        return Observation(boxes)
    }

    internal class Observation(private val boxes: List<ResponseMailbox>) {
        private var lastFrame = 0L
        fun snapshot(revision: Boolean = false, text: () -> String) {
            val now = System.nanoTime()
            if (!revision && lastFrame != 0L && now - lastFrame < 100_000_000L) return
            lastFrame = now
            val copy = text()
            boxes.forEach { it.offer(copy) }
        }
        fun end(completed: String?) = boxes.forEach { it.end(completed) }
    }

    internal fun messageParts(message: ChatMessage): List<Map<String, Any?>> =
        if (message.contentStream == null) sectionParts(message.timestamp, message.resolvedSections(), false)
        else responseParts(message.timestamp, message.content, true)

    internal fun responseParts(timestamp: Long, text: String, streaming: Boolean): List<Map<String, Any?>> {
        if (text.isEmpty()) return emptyList()
        val sections = if (streaming) MessageSectionCodec.parseForDisplay(text) else MessageSectionCodec.parse(text)
        return sectionParts(timestamp, sections, streaming)
    }

    private fun sectionParts(timestamp: Long, sections: List<MessageSection>, streaming: Boolean): List<Map<String, Any?>> {
        return sections.mapIndexedNotNull { index, section ->
            val (kind, value) = when (section) {
                is MessageSection.Text -> "markdown" to section.content
                is MessageSection.Thinking -> "thinking" to section.content
                is MessageSection.ToolCall -> "tool_call" to section.raw
                is MessageSection.ToolResult -> "tool_result" to section.content
                is MessageSection.Status -> "status" to section.raw
                is MessageSection.Search, is MessageSection.Protocol -> return@mapIndexedNotNull null
            }
            val tool = when (section) {
                is MessageSection.ToolCall -> section.name
                is MessageSection.ToolResult -> section.name
                else -> null
            }
            mapOf("partId" to "$timestamp:$index", "sequence" to index, "kind" to kind, "content" to value,
                "toolCallId" to null, "toolName" to tool, "attributes" to emptyMap<String, String>(),
                "providerData" to mapOf("responsesReasoning" to emptyList<String>(), "responsesOutputItems" to emptyList<String>()),
                "incomplete" to (streaming && index == sections.lastIndex))
        }
    }
}
