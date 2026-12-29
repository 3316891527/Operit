package com.ai.assistance.operit.core.extensions.toolpkg

import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgApiContract
import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgApiVersion
import com.ai.assistance.operit.core.tools.packTool.runtime.PackageManager
import com.ai.assistance.operit.core.tools.packTool.metadata.TOOLPKG_EVENT_CHAT_INPUT
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgContainerRuntime
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.chat.input.ChatInputEvents
import com.ai.assistance.operit.core.chat.input.ChatInputHook
import com.ai.assistance.operit.core.chat.input.ChatInputHookContext
import com.ai.assistance.operit.core.chat.input.ChatInputHookRegistry
import com.ai.assistance.operit.core.chat.input.ChatInputHookResult
import com.ai.assistance.operit.core.chat.input.ChatInputSubmitActions
import com.ai.assistance.operit.util.logging.AppLogger
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val TAG = "ToolPkgChatInputHookBridge"

internal object ToolPkgChatInputHookBridge {
    private val installed = AtomicBoolean(false)
    @Volatile
    private var hooks: List<ToolPkgChatInputHookRegistration> = emptyList()
    private val runtimeChangeListener =
        PackageManager.ToolPkgRuntimeChangeListener { activeContainers ->
            syncToolPkgRegistrations(activeContainers)
        }

    private object Bridge : ChatInputHook {
        override val id: String = "builtin.toolpkg.chat-input-hook-bridge"

        override suspend fun onEvent(context: ChatInputHookContext): ChatInputHookResult? {
            return dispatchChatInputHooks(context)
        }
    }

    fun register() {
        if (!installed.compareAndSet(false, true)) {
            return
        }
        ChatInputHookRegistry.register(Bridge)

        val manager = toolPkgPackageManager()
        manager.addToolPkgRuntimeChangeListener(runtimeChangeListener)
        syncToolPkgRegistrations(manager.getEnabledToolPkgContainerRuntimes())
    }

    private suspend fun dispatchChatInputHooks(
        context: ChatInputHookContext
    ): ChatInputHookResult? {
        val activeHooks = hooks
        if (activeHooks.isEmpty()) {
            return null
        }

        return withContext(Dispatchers.IO) {
            val manager = toolPkgPackageManager()
            val budget = ToolPkgHookExecutionBudget.create()
            var current = context
            var timeoutNoticeMessage: String? = null
            for (hook in activeHooks) {
                val timeoutMillis = budget.remainingMillis()
                if (timeoutMillis == null) {
                    budget.logDeadlineReached(
                        tag = TAG,
                        stage = current.eventName,
                        containerPackageName = hook.containerPackageName,
                        hookId = hook.hookId
                    )
                    if (current.eventName == ChatInputEvents.SUBMIT_REQUESTED) {
                        timeoutNoticeMessage =
                            context.context.getString(
                                R.string.toolpkg_hook_timeout_continue_sending_with_plugin,
                                "${hook.containerPackageName}:${hook.hookId}"
                            )
                    }
                    break
                }
                val result =
                    manager.runToolPkgMainHook(
                        containerPackageName = hook.containerPackageName,
                        functionName = hook.functionName,
                        event = TOOLPKG_EVENT_CHAT_INPUT,
                        eventName = current.eventName,
                        pluginId = hook.hookId,
                        inlineFunctionSource = hook.functionSource,
                        eventPayload = buildChatInputEventPayload(current, hook.isV2),
                        timeoutMillis = timeoutMillis
                    )
                if (
                    budget.logTimeoutIfPresent(
                        result = result,
                        tag = TAG,
                        stage = current.eventName,
                        containerPackageName = hook.containerPackageName,
                        hookId = hook.hookId
                    )
                ) {
                    if (current.eventName == ChatInputEvents.SUBMIT_REQUESTED) {
                        timeoutNoticeMessage =
                            context.context.getString(
                                R.string.toolpkg_hook_timeout_continue_sending_with_plugin,
                                "${hook.containerPackageName}:${hook.hookId}"
                            )
                    }
                    break
                }
                val decoded =
                    result.getOrElse { error ->
                        AppLogger.e(
                            TAG,
                            "ToolPkg chat input hook failed: ${hook.containerPackageName}:${hook.hookId}",
                            error
                        )
                        null
                    }?.let { raw ->
                        runCatching { decodeToolPkgHookResult(raw) }
                            .getOrElse { error ->
                                AppLogger.e(
                                    TAG,
                                    "ToolPkg chat input hook decode failed: ${hook.containerPackageName}:${hook.hookId}",
                                    error
                                )
                                null
                            }
                }

                val parsed = parseChatInputHookResult(decoded)
                if (parsed == null) {
                    continue
                }
                if (current.eventName != ChatInputEvents.SUBMIT_REQUESTED) {
                    continue
                }
                when (parsed.action) {
                    ChatInputSubmitActions.BLOCK,
                    ChatInputSubmitActions.CONSUME -> return@withContext parsed
                    ChatInputSubmitActions.REPLACE -> {
                        val replacement = parsed.text ?: current.text
                        current =
                            current.copy(
                                text = replacement,
                                selectionStart = replacement.length,
                                selectionEnd = replacement.length
                            )
                    }
                }
            }

            if (current.eventName == ChatInputEvents.SUBMIT_REQUESTED) {
                ChatInputHookResult(
                    action = ChatInputSubmitActions.ALLOW,
                    text = current.text,
                    noticeMessage = timeoutNoticeMessage
                )
            } else {
                null
            }
        }
    }

    private fun syncToolPkgRegistrations(activeContainers: List<ToolPkgContainerRuntime>) {
        hooks =
            activeContainers.flatMap { runtime ->
                runtime.chatInputHooks.map { hook ->
                    ToolPkgChatInputHookRegistration(
                        containerPackageName = runtime.packageName,
                        isV2 = ToolPkgApiContract.find(ToolPkgApiVersion.parse(runtime.apiVersion))?.isV2 == true,
                        hookId = hook.id,
                        functionName = hook.function,
                        functionSource = hook.functionSource
                    )
                }
            }.sortedByToolPkgLoadOrder(
                activeContainers = activeContainers,
                containerPackageName = ToolPkgChatInputHookRegistration::containerPackageName,
                registrationId = ToolPkgChatInputHookRegistration::hookId
            )
    }

    internal fun buildChatInputEventPayload(context: ChatInputHookContext, isV2: Boolean): Map<String, Any?> =
        buildMap {
            put("chatId", context.chatId)
            put("text", context.text)
            put("selectionStart", context.selectionStart)
            put("selectionEnd", context.selectionEnd)
            put("hasAttachments", context.hasAttachments)
            put("attachmentCount", context.attachmentCount)
            put("isProcessing", context.isProcessing)
            put("inputStyle", context.inputStyle)
            put("source", context.source)
            put("submitSource", context.submitSource)
            if (isV2) {
                put("runtime", context.runtime)
                put("notifyReply", context.notifyReply)
                put("replyToMessageTimestamp", context.replyToMessageTimestamp)
                put("attachments", context.submittedAttachments?.map { file ->
                    mapOf("filePath" to file.filePath, "fileName" to file.fileName, "mimeType" to file.mimeType,
                        "fileSize" to file.fileSize, "content" to file.content, "nodeId" to null, "vfsPath" to null)
                })
            }
        }

    private fun parseChatInputHookResult(decoded: Any?): ChatInputHookResult? {
        return when (decoded) {
            null -> null
            is String -> {
                if (decoded.isBlank()) {
                    null
                } else {
                    ChatInputHookResult(
                        action = ChatInputSubmitActions.REPLACE,
                        text = decoded
                    )
                }
            }
            is JSONObject -> parseChatInputHookResult(jsonObjectToMap(decoded))
            is Map<*, *> -> {
                val actionValue = decoded["action"]?.toString()?.trim()?.lowercase()
                val textValue = decoded["text"]?.toString()
                val action =
                    when (actionValue) {
                        ChatInputSubmitActions.BLOCK -> ChatInputSubmitActions.BLOCK
                        ChatInputSubmitActions.CONSUME -> ChatInputSubmitActions.CONSUME
                        ChatInputSubmitActions.REPLACE -> ChatInputSubmitActions.REPLACE
                        ChatInputSubmitActions.ALLOW -> ChatInputSubmitActions.ALLOW
                        "" -> if (decoded.containsKey("text")) ChatInputSubmitActions.REPLACE else return null
                        null -> if (decoded.containsKey("text")) ChatInputSubmitActions.REPLACE else return null
                        else -> return null
                    }
                val metadata =
                    (decoded["metadata"] as? Map<*, *>)
                        ?.mapNotNull { (key, value) ->
                            key?.toString()?.let { it to value }
                        }
                        ?.toMap()
                        ?: emptyMap()
                ChatInputHookResult(
                    action = action,
                    text = textValue,
                    message = decoded["message"]?.toString(),
                    clearInput = decoded["clearInput"] == true,
                    metadata = metadata
                )
            }
            else -> null
        }
    }
}
