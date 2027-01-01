package com.ai.assistance.operit.api.chat.provider.local

import android.content.Context
import android.os.Environment
import com.ai.assistance.mnn.MNNLlmSession
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.AIService
import com.ai.assistance.operit.api.chat.model.ModelListFetcher
import com.ai.assistance.operit.api.chat.protocol.StructuredToolCallBridge
import com.ai.assistance.operit.api.chat.runtime.local.LocalGenerationEnd
import com.ai.assistance.operit.api.chat.runtime.local.LocalUsageReporter
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.core.tools.prompt.ToolPrompt
import com.ai.assistance.operit.data.config.model.ApiProviderType
import com.ai.assistance.operit.data.config.model.ModelOption
import com.ai.assistance.operit.data.config.model.ModelParameter
import com.ai.assistance.operit.data.storage.LocalModelRuntimeRegistry
import com.ai.assistance.operit.data.storage.LocalModelUsageHandle
import com.ai.assistance.operit.util.logging.AppLogger
import com.ai.assistance.operit.util.stream.Stream
import com.ai.assistance.operit.util.stream.stream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * MNN本地推理引擎的AI服务实现
 * 使用 MNN 官方 LLM 引擎进行实际推理
 */
class MNNProvider(
    private val context: Context,
    private val modelName: String,  // 模型文件夹名称（如 "Qwen2-1.5B-Instruct-MNN"）
    private val forwardType: Int,
    private val threadCount: Int,
    private val providerType: ApiProviderType = ApiProviderType.MNN,
    private val enableToolCall: Boolean = false,
    private val supportsVision: Boolean = false,
    private val supportsAudio: Boolean = false,
    private val supportsVideo: Boolean = false
) : AIService {

    private val media = MnnMediaPreprocessor(context, supportsVision, supportsAudio, supportsVideo)

    companion object {
        private const val TAG = "MNNProvider"

        /**
         * 根据模型名称获取模型目录路径
         */
        fun getModelDir(_context: Context, modelName: String): String {
            val modelsDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "Operit/models/mnn"
            )
            return File(modelsDir, modelName).absolutePath
        }
    }

    // MNN LLM Session 实例
    private var llmSession: MNNLlmSession? = null
    private var modelUsageHandle: LocalModelUsageHandle? = null

    private var cachedModelMaxAllTokens: Int? = null

    // Token计数
    private var _inputTokenCount = 0L
    private var _outputTokenCount = 0L
    private var _cachedInputTokenCount = 0L

    @Volatile
    private var isCancelled = false

    override val inputTokenCount: Long
        get() = _inputTokenCount

    override val outputTokenCount: Long
        get() = _outputTokenCount

    override val cachedInputTokenCount: Long
        get() = _cachedInputTokenCount

    override val providerModel: String
        get() = "${providerType.name}:$modelName"

    override fun resetTokenCounts() {
        _inputTokenCount = 0L
        _outputTokenCount = 0L
        _cachedInputTokenCount = 0L
    }

    @Volatile
    private var outputStoppedByLimit = false

    override val outputTruncatedByLimit: Boolean
        get() = outputStoppedByLimit

    private fun requestedMaxTokens(parameters: List<ModelParameter<*>>): Int {
        val parameter = parameters.find {
            it.isEnabled && (it.id == "max_tokens" || it.apiName == "max_tokens")
        } ?: return -1
        return (parameter.currentValue as? Number)?.toInt() ?: -1
    }

    override fun cancelStreaming() {
        isCancelled = true

        // 调用底层 native 取消方法，立即中断推理
        llmSession?.cancel()

        AppLogger.d(TAG, "已取消MNN推理（已通知底层中断）")
    }

    private fun logLargeString(prefix: String, message: String) {
        val maxLogSize = 3000
        if (message.length <= maxLogSize) {
            AppLogger.d(TAG, "$prefix$message")
            return
        }

        val chunkCount = (message.length + maxLogSize - 1) / maxLogSize
        for (index in 0 until chunkCount) {
            val start = index * maxLogSize
            val end = minOf((index + 1) * maxLogSize, message.length)
            val chunk = message.substring(start, end)
            AppLogger.d(TAG, "$prefix Part ${index + 1}/$chunkCount: $chunk")
        }
    }

    private fun logFinalOutput(content: CharSequence, prefix: String = "Final MNN output: ") {
        val finalOutput = content.toString()
        if (finalOutput.isBlank()) {
            AppLogger.d(TAG, "${prefix.trimEnd()}[empty]")
            return
        }
        logLargeString(prefix, finalOutput)
    }

    /**
     * 初始化 MNN LLM 模型
     */
    private suspend fun initModel(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            if (llmSession == null) {
                AppLogger.d(TAG, "初始化MNN LLM模型: $modelName")

                // 获取模型目录
                val modelDir = getModelDir(context, modelName)
                AppLogger.d(TAG, "模型目录: $modelDir")

                // 检查目录是否存在
                val modelDirFile = File(modelDir)
                if (!modelDirFile.exists() || !modelDirFile.isDirectory) {
                    return@withContext Result.failure(
                        Exception(context.getString(R.string.mnn_model_dir_not_exist, modelDir))
                    )
                }

                // 检查配置文件是否存在
                val configFile = File(modelDir, "llm_config.json")
                if (!configFile.exists()) {
                    return@withContext Result.failure(
                        Exception(context.getString(R.string.mnn_config_not_exist, configFile.absolutePath))
                    )
                }

                // 将 forwardType 映射到 backend_type 字符串
                val backendType = when (forwardType) {
                    0 -> "cpu"
                    3 -> "opencl"
                    4 -> "auto"
                    6 -> "opengl"
                    7 -> "vulkan"
                    else -> {
                        AppLogger.w(TAG, "未知的 forwardType: $forwardType，使用默认 CPU")
                        "cpu"
                    }
                }

                AppLogger.d(TAG, "创建MNN LLM会话，后端: $backendType, 线程数: $threadCount")

                // Vulkan/OpenCL 后端需要 normal 内存模式以避免 Clone error
                // CPU 后端可以使用 low 内存模式
                val memoryMode = if (backendType in listOf("vulkan", "opencl", "opengl")) {
                    "normal"
                } else {
                    "low"
                }

                AppLogger.d(TAG, "内存模式: $memoryMode (后端: $backendType)")

                // 创建缓存目录（用于存放 mnn_cachefile.bin 等临时文件）
                val cacheDir = File(context.cacheDir, "mnn_cache")
                if (!cacheDir.exists()) {
                    val created = cacheDir.mkdirs()
                    AppLogger.d(TAG, "创建MNN缓存目录: $created")
                }
                AppLogger.d(TAG, "MNN缓存目录: ${cacheDir.absolutePath}")
                AppLogger.d(TAG, "缓存目录存在: ${cacheDir.exists()}, 可写: ${cacheDir.canWrite()}")

                // 创建 LLM Session（配置必须在创建时传入！）
                val usageHandle = LocalModelRuntimeRegistry.acquire(modelDirFile)
                    ?: return@withContext Result.failure(
                        Exception(context.getString(R.string.mnn_cannot_create_session))
                    )
                val createdSession =
                    try {
                        MNNLlmSession.create(
                            modelDir = modelDir,
                            backendType = backendType,
                            threadNum = threadCount,
                            precision = "low",
                            memory = memoryMode,
                            tmpPath = cacheDir.absolutePath,
                        )
                    } catch (error: Exception) {
                        usageHandle.close()
                        throw error
                    }

                if (createdSession == null) {
                    usageHandle.close()
                    return@withContext Result.failure(
                        Exception(context.getString(R.string.mnn_cannot_create_session))
                    )
                }
                llmSession = createdSession
                modelUsageHandle = usageHandle

                AppLogger.i(TAG, "MNN LLM模型初始化成功，后端: $backendType")
            }
            Result.success(Unit)
        } catch (e: Exception) {
            AppLogger.e(TAG, "初始化MNN LLM模型失败", e)
            Result.failure(e)
        }
    }

    /**
     * 使用 LLM Session 的实际 tokenizer 计算 Token 数
     */
    private suspend fun countTokens(text: String): Int = withContext(Dispatchers.IO) {
        try {
            val session = llmSession ?: return@withContext estimateTokens(text)
            session.countTokens(text)
        } catch (e: Exception) {
            AppLogger.w(TAG, "Token计数失败，使用估算", e)
            estimateTokens(text)
        }
    }

    private fun readModelMaxAllTokens(modelDir: String): Int {
        return try {
            val configFile = File(modelDir, "llm_config.json")
            if (!configFile.exists()) {
                2048
            } else {
                val json = JSONObject(configFile.readText())
                json.optInt("max_all_tokens", 2048)
            }
        } catch (_: Exception) {
            2048
        }
    }

    private fun trimHistoryToTokenBudget(
        session: MNNLlmSession,
        history: List<Pair<String, String>>,
        maxPromptTokens: Int
    ): List<Pair<String, String>> {
        if (history.isEmpty()) return history

        val systemPrefixCount = if (history.first().first == "system") 1 else 0

        val fullTokens = kotlin.runCatching { session.countTokensWithHistory(history) }.getOrDefault(Int.MAX_VALUE)
        if (fullTokens <= maxPromptTokens) return history

        if (history.size <= systemPrefixCount + 1) {
            if (systemPrefixCount == 1) {
                val withoutSystem = history.drop(1)
                val withoutSystemTokens = kotlin.runCatching { session.countTokensWithHistory(withoutSystem) }.getOrDefault(Int.MAX_VALUE)
                if (withoutSystemTokens <= maxPromptTokens) {
                    return withoutSystem
                }
            }
            return history
        }

        var low = systemPrefixCount
        var high = history.size - 1
        while (low < high) {
            val mid = (low + high) / 2
            val candidate = ArrayList<Pair<String, String>>(history.size - (mid - systemPrefixCount))
            if (systemPrefixCount == 1) {
                candidate.add(history[0])
            }
            for (i in mid until history.size) {
                candidate.add(history[i])
            }

            val tokens = kotlin.runCatching { session.countTokensWithHistory(candidate) }.getOrDefault(Int.MAX_VALUE)
            if (tokens > maxPromptTokens) {
                low = mid + 1
            } else {
                high = mid
            }
        }

        val trimmed = ArrayList<Pair<String, String>>(history.size - (low - systemPrefixCount))
        if (systemPrefixCount == 1) {
            trimmed.add(history[0])
        }
        for (i in low until history.size) {
            trimmed.add(history[i])
        }

        if (systemPrefixCount == 1) {
            val trimmedTokens = kotlin.runCatching { session.countTokensWithHistory(trimmed) }.getOrDefault(Int.MAX_VALUE)
            if (trimmedTokens > maxPromptTokens) {
                val withoutSystem = trimmed.drop(1)
                val withoutSystemTokens = kotlin.runCatching { session.countTokensWithHistory(withoutSystem) }.getOrDefault(Int.MAX_VALUE)
                if (withoutSystemTokens <= maxPromptTokens) {
                    return withoutSystem
                }
            }
        }

        return trimmed
    }

    private fun flattenTypedHistory(
        chatHistory: List<PromptTurn>,
        preserveThinkInHistory: Boolean
    ): List<Pair<String, String>> {
        return chatHistory.map { turn ->
            val role =
                when (turn.kind) {
                    PromptTurnKind.SYSTEM -> "system"
                    PromptTurnKind.USER,
                    PromptTurnKind.SUMMARY,
                    PromptTurnKind.TOOL_RESULT -> "user"
                    PromptTurnKind.ASSISTANT,
                    PromptTurnKind.TOOL_CALL -> "assistant"
                }
            val rawContent =
                if (!preserveThinkInHistory && turn.kind == PromptTurnKind.ASSISTANT) {
                    com.ai.assistance.operit.core.chat.context.ChatUtils.removeThinkingContent(turn.content)
                } else {
                    turn.content
                }
            val content =
                com.ai.assistance.operit.core.chat.context.ChatUtils.stripOpenAiResponsesProtocolMarkup(rawContent)
            role to content
        }
    }

    private fun shouldUseInternalToolCall(availableTools: List<ToolPrompt>?): Boolean {
        return enableToolCall && !availableTools.isNullOrEmpty()
    }

    private fun applyRequestJinjaContext(
        session: MNNLlmSession,
        enableThinking: Boolean,
        availableTools: List<ToolPrompt>?,
        useInternalToolCall: Boolean
    ) {
        val toolsArray =
            if (useInternalToolCall) {
                StructuredToolCallBridge.buildToolsArray(availableTools)
            } else {
                JSONArray()
            }

        val contextUpdate =
            JSONObject().apply {
                put("enable_thinking", enableThinking)
                put("tools", toolsArray)
            }

        val configUpdate =
            JSONObject().apply {
                put(
                    "jinja",
                    JSONObject().apply {
                        put("context", contextUpdate)
                    }
                )
            }

        if (!session.setConfig(configUpdate.toString())) {
            throw IllegalStateException("Failed to apply MNN jinja context")
        }

        AppLogger.d(
            TAG,
            "Applied MNN jinja context: thinking=$enableThinking, tools=${toolsArray.length()}"
        )
    }

    /**
     * 估算Token数（备用方法，假设平均4个字符为1个token）
     */
    private fun estimateTokens(text: String): Int {
        return (text.length / 4).coerceAtLeast(1)
    }

    /**
     * 构建完整的提示词（包含历史记录）
     */
    private fun buildPrompt(
        chatHistory: List<Pair<String, String>>
    ): String {
        val promptBuilder = StringBuilder()

        // 添加历史记录
        for ((role, content) in chatHistory) {
            when (role.lowercase()) {
                "user" -> promptBuilder.append(context.getString(R.string.mnn_user_prompt, content))
                "assistant" -> promptBuilder.append(context.getString(R.string.mnn_assistant_prompt, content))
                "system" -> promptBuilder.append(context.getString(R.string.mnn_system_prompt, content))
                else -> promptBuilder.append("$role: $content\n")
            }
        }

        promptBuilder.append(context.getString(R.string.mnn_assistant))

        return promptBuilder.toString()
    }

    override suspend fun sendMessage(
        context: Context,
        chatHistory: List<PromptTurn>,
        modelParameters: List<ModelParameter<*>>,
        enableThinking: Boolean,
        thinkingOptionId: String?,
        stream: Boolean,
        availableTools: List<ToolPrompt>?,
        preserveThinkInHistory: Boolean,
        onTokensUpdated: suspend (input: Long, cachedInput: Long, output: Long) -> Unit,
        onUsageReported: (suspend (com.ai.assistance.operit.data.stats.ProviderUsageSnapshot, attempt: Int) -> Unit)?,
        onNonFatalError: suspend (error: String) -> Unit,
        enableRetry: Boolean,
        recordTokenUsage: Boolean,
        onUsageFinalized: (suspend (attempt: Int?) -> Unit)?,
    ): Stream<String> = stream {
        isCancelled = false
        outputStoppedByLimit = false

        val requestTempFiles = mutableListOf<File>()

        try {
            // 初始化模型
            val initResult = initModel()
            if (initResult.isFailure) {
                // Let the caller render the specific initialization failure once.
                throw IOException(initResult.exceptionOrNull()?.message ?: "")
            }

            val session = llmSession ?: throw IOException(context.getString(R.string.mnn_session_not_initialized))

            // 应用模型参数（采样参数）
            MnnModelParameters.applyModelParameters(session, modelParameters)

            if (chatHistory.isEmpty()) {
                AppLogger.d(TAG, "消息为空，跳过处理")
                return@stream
            }

            val useInternalToolCall = shouldUseInternalToolCall(availableTools)
            val modelDir = getModelDir(context, modelName)
            val maxAllTokens = cachedModelMaxAllTokens ?: readModelMaxAllTokens(modelDir).also { cachedModelMaxAllTokens = it }

            val multimodalTurns = chatHistory.map { turn ->
                val processed = media.preprocessMultimodalText(
                    turn.content, modelDir, StructuredToolCallBridge.carriesUserAttachments(turn),
                )
                requestTempFiles.addAll(processed.tempFiles)
                turn.copy(content = processed.text)
            }

            applyRequestJinjaContext(session, enableThinking, availableTools, useInternalToolCall)

            val conversationHistory =
                if (useInternalToolCall) {
                    StructuredToolCallBridge.buildMnnChatHistory(multimodalTurns, preserveThinkInHistory)
                } else {
                    flattenTypedHistory(multimodalTurns, preserveThinkInHistory)
                }

            val requestedMaxNewTokens = requestedMaxTokens(modelParameters)
            val effectiveMaxNewTokens = if (requestedMaxNewTokens > 0) requestedMaxNewTokens else 16384
            val maxPromptTokens = (maxAllTokens - effectiveMaxNewTokens).coerceAtLeast(128)

            val safeHistory = trimHistoryToTokenBudget(session, conversationHistory, maxPromptTokens)

            _inputTokenCount =
                kotlin.runCatching { session.countTokensWithHistory(safeHistory).toLong() }
                    .getOrElse { error ->
                        if (useInternalToolCall) {
                            throw error
                        }
                        countTokens(buildPrompt(conversationHistory)).toLong()
                    }
            onTokensUpdated(_inputTokenCount, 0L, 0L)

            AppLogger.d(
                TAG,
                "开始MNN LLM推理，历史消息数: ${conversationHistory.size}, thinking模式: $enableThinking, toolCall=$useInternalToolCall"
            )

            var outputTokenCount = 0L
            val toolCallOutputBuffer = StringBuilder()
            val finalOutputBuffer = StringBuilder()
            val emitDirectly = !useInternalToolCall
            val usageReporter = LocalUsageReporter(
                com.ai.assistance.operit.data.stats.ProviderUsageNormalizer.SOURCE_MNN,
                onUsageReported,
            )
            val success = session.generateStream(safeHistory, effectiveMaxNewTokens) { token ->
                    if (isCancelled) {
                        false
                    } else {
                        outputTokenCount += 1L
                        _outputTokenCount = outputTokenCount

                        if (emitDirectly) {
                            finalOutputBuffer.append(token)
                            runBlocking { emit(token) }
                        } else {
                            toolCallOutputBuffer.append(token)
                        }

                        kotlin.runCatching {
                            kotlinx.coroutines.runBlocking {
                                onTokensUpdated(_inputTokenCount, 0L, _outputTokenCount)
                            }
                        }

                        true
                    }
                }

            if (!isCancelled && success && outputTokenCount >= effectiveMaxNewTokens) {
                outputStoppedByLimit = true
            }
            LocalGenerationEnd.end(
                cancelled = isCancelled,
                success = success,
                usageReporter = usageReporter,
                inputTokens = _inputTokenCount,
                outputTokens = _outputTokenCount,
                cancelMessage = context.getString(R.string.mnn_error_request_cancelled),
                emitToolResult = {
                    if (useInternalToolCall && toolCallOutputBuffer.isNotEmpty()) {
                        val converted =
                            StructuredToolCallBridge.convertToolCallPayloadToXml(
                                toolCallOutputBuffer.toString()
                            )
                        if (converted.isNotBlank()) {
                            finalOutputBuffer.append(converted)
                            emit(converted)
                        }
                    }
                },
                failWith = {
                    throw IOException(context.getString(R.string.mnn_reasoning_error))
                },
            )
            onUsageFinalized?.invoke(1)

            AppLogger.i(TAG, "MNN LLM推理完成，输出token数: $_outputTokenCount")
            logFinalOutput(finalOutputBuffer, "Final MNN output summary: ")

        } catch (e: CancellationException) {
            // 取消原样传播，不 emit 错误文本
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, "发送消息时出错", e)
            throw e
        } finally {
            requestTempFiles.forEach { file ->
                runCatching { file.delete() }
            }
        }
    }

    override suspend fun testConnection(context: Context): Result<String> = withContext(Dispatchers.IO) {
        try {
            // 检查模型名称
            if (modelName.isEmpty()) {
                return@withContext Result.failure(Exception(context.getString(R.string.mnn_model_not_configured)))
            }

            // 获取模型目录
            val modelDir = getModelDir(context, modelName)
            val modelDirFile = File(modelDir)

            if (!modelDirFile.exists() || !modelDirFile.isDirectory) {
                return@withContext Result.failure(
                    Exception(context.getString(R.string.mnn_model_dir_missing, modelDir))
                )
            }

            // 计算模型总大小
            val totalSize = modelDirFile.listFiles()?.sumOf { it.length() } ?: 0L

            // 检查关键文件是否存在
            val modelFile = File(modelDir, "llm.mnn")
            val weightFile = File(modelDir, "llm.mnn.weight")
            val configFile = File(modelDir, "llm_config.json")
            val tokenizerFile = File(modelDir, "tokenizer.txt")

            val fileStatus = buildString {
                appendLine(context.getString(R.string.mnn_file_status))
                appendLine("- llm.mnn: ${if (modelFile.exists()) "✓" else "✗"}")
                appendLine("- llm.mnn.weight: ${if (weightFile.exists()) "✓" else "✗"}")
                appendLine("- llm_config.json: ${if (configFile.exists()) "✓" else "✗"}")
                appendLine("- tokenizer.txt: ${if (tokenizerFile.exists()) "✓" else "✗"}")
            }

            // 尝试初始化模型
            val initResult = initModel()
            if (initResult.isFailure) {
                return@withContext Result.failure(
                    initResult.exceptionOrNull() ?: Exception(context.getString(R.string.mnn_init_failed))
                )
            }

            Result.success(context.getString(R.string.mnn_connection_success, modelName, modelDir, formatFileSize(totalSize), fileStatus))
        } catch (e: Exception) {
            AppLogger.e(TAG, "测试连接失败", e)
            Result.failure(e)
        }
    }

    /**
     * 应用硬件后端配置（backend_type 和 thread_num）
     * 将用户在 UI 中选择的 forwardType 和 threadCount 应用到 MNN Session
     *
     * forwardType 映射:
     * - 0 -> "cpu"
     * - 3 -> "opencl"
     * - 4 -> "auto"
     * - 6 -> "opengl"
     * - 7 -> "vulkan"
     */

    /**
     * 格式化文件大小
     */
    private fun formatFileSize(sizeBytes: Long): String {
        return when {
            sizeBytes < 1024 -> "$sizeBytes B"
            sizeBytes < 1024 * 1024 -> String.format("%.2f KB", sizeBytes / 1024.0)
            sizeBytes < 1024 * 1024 * 1024 -> String.format("%.2f MB", sizeBytes / (1024.0 * 1024.0))
            else -> String.format("%.2f GB", sizeBytes / (1024.0 * 1024.0 * 1024.0))
        }
    }

    override suspend fun calculateInputTokens(
        chatHistory: List<PromptTurn>,
        availableTools: List<ToolPrompt>?
    ): Long {
        val flattenedHistory = flattenTypedHistory(chatHistory, preserveThinkInHistory = false)
        val initResult = initModel()
        if (initResult.isFailure) {
            val prompt = buildPrompt(flattenedHistory)
            return countTokens(prompt).toLong()
        }
        val session = llmSession ?: run {
            val prompt = buildPrompt(flattenedHistory)
            return countTokens(prompt).toLong()
        }
        val modelDir = getModelDir(context, modelName)
        val maxAllTokens = cachedModelMaxAllTokens ?: readModelMaxAllTokens(modelDir).also { cachedModelMaxAllTokens = it }
        val maxPromptTokens = (maxAllTokens - 512).coerceAtLeast(128)
        val safeHistory = trimHistoryToTokenBudget(session, flattenedHistory, maxPromptTokens)
        return kotlin.runCatching { session.countTokensWithHistory(safeHistory).toLong() }
            .getOrElse {
                val prompt = buildPrompt(flattenedHistory)
                countTokens(prompt).toLong()
            }
    }

    override suspend fun getModelsList(context: Context): Result<List<ModelOption>> {
        // MNN使用本地模型，从固定目录读取已下载的模型
        return ModelListFetcher.getMnnLocalModels(context)
    }

    /**
     * 释放资源
     * 释放MNN模型占用的native内存和相关资源
     */
    override fun release() {
        try {
            llmSession?.release()
            AppLogger.d(TAG, "MNN LLM资源已释放")
        } catch (e: Exception) {
            AppLogger.e(TAG, "释放资源时出错", e)
        } finally {
            llmSession = null
            modelUsageHandle?.close()
            modelUsageHandle = null
        }
    }
}
