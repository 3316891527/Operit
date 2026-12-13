package com.ai.assistance.operit.api.chat.keypool

import android.content.Context
import com.ai.assistance.operit.api.chat.keypool.ApiKeyAvailabilityStatus
import com.ai.assistance.operit.api.chat.keypool.ApiKeyInfo
import com.ai.assistance.operit.data.config.model.ModelConfigData
import com.ai.assistance.operit.data.config.model.getModelByIndex
import com.ai.assistance.operit.data.preferences.ModelConfigManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.ai.assistance.operit.api.chat.AIServiceFactory

data class ApiKeyPoolTestState(
    val totalToTest: Int = 0,
    val tested: Int = 0,
    val available: Int = 0,
    val unavailable: Int = 0,
    val running: Boolean = false,
    val paused: Boolean = false,
    val lastError: String? = null
)

class ApiKeyPoolAvailabilityTester(
    private val configId: String,
    private val configManager: ModelConfigManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(ApiKeyPoolTestState())
    val state: StateFlow<ApiKeyPoolTestState> = _state.asStateFlow()

    private val jobLock = Any()
    @Volatile private var job: Job? = null

    fun pause() {
        job?.cancel()
    }

    suspend fun pauseAndJoin() {
        job?.cancelAndJoin()
    }

    fun close() {
        scope.cancel()
    }

    fun isRunning(): Boolean = job?.isCompleted == false

    fun startOrResume(
        context: Context,
        baseConfig: ModelConfigData,
        useMultipleApiKeys: Boolean,
        apiKeyPool: List<ApiKeyInfo>,
        concurrency: Int,
        onPoolUpdated: (List<ApiKeyInfo>) -> Unit,
    ) = start(context, baseConfig, apiKeyPool, concurrency, onPoolUpdated) { keys ->
        configManager.updateApiKeyPoolSettings(configId, useMultipleApiKeys, keys)
    }

    internal fun startOrResume(
        context: Context,
        baseConfig: ModelConfigData,
        apiKeys: List<ApiKeyInfo>,
        concurrency: Int,
        onPoolUpdated: (List<ApiKeyInfo>) -> Unit,
    ) = start(context, baseConfig, apiKeys, concurrency, onPoolUpdated)

    private fun start(
        context: Context,
        baseConfig: ModelConfigData,
        apiKeys: List<ApiKeyInfo>,
        concurrency: Int,
        onPoolUpdated: (List<ApiKeyInfo>) -> Unit,
        persistLegacyResult: (suspend (List<ApiKeyInfo>) -> Unit)? = null,
    ) = synchronized(jobLock) {
        if (isRunning()) return@synchronized
        val keysToTest = apiKeys.filter {
            it.isEnabled && it.key.isNotBlank() && it.availabilityStatus == ApiKeyAvailabilityStatus.UNTESTED
        }
        _state.value = ApiKeyPoolTestState(totalToTest = keysToTest.size, running = keysToTest.isNotEmpty())
        if (keysToTest.isEmpty()) return@synchronized

        val launched = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val channel = Channel<ApiKeyInfo>(Channel.UNLIMITED)
                keysToTest.forEach { channel.trySend(it) }
                channel.close()

                var workingPool = apiKeys
                val poolUpdateMutex = Mutex()
                coroutineScope {
                    repeat(concurrency.coerceIn(1, keysToTest.size)) {
                        launch {
                            for (key in channel) {
                                val available = testSingleKey(context, baseConfig, key)
                                val status = if (available) ApiKeyAvailabilityStatus.AVAILABLE
                                    else ApiKeyAvailabilityStatus.UNAVAILABLE
                                poolUpdateMutex.withLock {
                                    workingPool = workingPool.map { existing ->
                                        if (existing.id == key.id && existing.key == key.key) {
                                            existing.copy(availabilityStatus = status)
                                        } else existing
                                    }
                                    withContext(Dispatchers.Main) { onPoolUpdated(workingPool) }
                                    // 新界面只更新草稿；旧调用保留既有保存行为。
                                    persistLegacyResult?.invoke(workingPool)
                                    _state.update { current ->
                                        current.copy(
                                            tested = current.tested + 1,
                                            available = current.available + if (available) 1 else 0,
                                            unavailable = current.unavailable + if (available) 0 else 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                _state.update { it.copy(running = false, paused = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(running = false, lastError = e::class.java.simpleName) }
            }
        }
        job = launched
        // 启动前被取消也会调用完成回调；旧任务不能覆盖下一轮状态。
        launched.invokeOnCompletion { cause ->
            synchronized(jobLock) {
                if (job === launched) {
                    _state.update { current ->
                        if (current.running) current.copy(running = false, paused = cause is CancellationException)
                        else current
                    }
                    job = null
                }
            }
        }
        launched.start()
        Unit
    }

    private suspend fun testSingleKey(
        context: Context,
        baseConfig: ModelConfigData,
        key: ApiKeyInfo,
    ): Boolean = try {
        val modelNameToTest = getModelByIndex(baseConfig.modelName, 0)
        val configForTest = baseConfig.copy(modelName = modelNameToTest).withApiKeys(listOf(key))
        val service = AIServiceFactory.createService(configForTest, configManager, context)
        try {
            service.testConnection(context).getOrThrow()
            true
        } finally {
            service.release()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }
}
