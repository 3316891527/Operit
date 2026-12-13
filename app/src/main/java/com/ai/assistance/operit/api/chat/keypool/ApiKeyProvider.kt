package com.ai.assistance.operit.api.chat.keypool

import com.ai.assistance.operit.api.chat.keypool.*
import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.config.model.ModelConfigData
import com.ai.assistance.operit.data.model.ApiKeyAttemptRecordEntity
import com.ai.assistance.operit.data.preferences.ModelConfigManager
import com.ai.assistance.operit.data.stats.ApiKeyAttemptRepository
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * API密钥提供程序接口
 * 抽象了API密钥的获取逻辑，以支持单个密钥和密钥池轮询。
 */
interface ApiKeyProvider {
    /** 获取当前可用的API Key */
    suspend fun getApiKey(): String

    /** 获取当前会参与轮询的API Key数量 */
    suspend fun getCandidateKeyCount(): Int

    fun createRequestSession(model: String, stream: Boolean): ApiKeyRequestSession {
        return PassthroughApiKeyRequestSession { getApiKey() }
    }
}

suspend fun <T> ApiKeyProvider.withRequestSession(
    model: String,
    stream: Boolean,
    block: suspend () -> T,
): T {
    val session = createRequestSession(model, stream)
    return withContext(ApiKeyRequestElement(session)) { block() }
}

/**
 * 单密钥保留原条目身份；未设置或不可用时不提供凭据。
 */
class SingleApiKeyProvider private constructor(
    private val apiKey: String,
    private val keyId: String,
    private val keyName: String,
) : ApiKeyProvider {
    constructor(apiKey: String) : this(apiKey, "single", "")
    internal constructor(key: ApiKeyInfo?) : this(key?.key.orEmpty(), key?.id.orEmpty(), key?.name.orEmpty())

    override suspend fun getApiKey(): String {
        val session = currentApiKeySession()
        if (session != null) {
            return session.nextKey().key
        }
        return apiKey
    }

    override suspend fun getCandidateKeyCount(): Int = if (apiKey.isNotBlank()) 1 else 0

    override fun createRequestSession(model: String, stream: Boolean): ApiKeyRequestSession {
        return SingleApiKeyRequestSession(apiKey = apiKey, keyId = keyId, keyName = keyName)
    }
}

private class SingleApiKeyRequestSession(
    private val apiKey: String,
    private val keyId: String,
    private val keyName: String,
) : ApiKeyRequestSession {
    private var summary = ApiKeyTriedSummary()
    private var httpAttempts = 0
    private var sameKeyAttempts = 0
    private val maxAttempts = ApiKeyRetryPlanner.maxHttpAttempts(candidateCount = 1, poolMode = false)

    override suspend fun nextKey(): ApiKeySelection {
        return ApiKeySelection(
            key = apiKey,
            keyId = keyId,
            name = keyName,
            candidateCount = if (apiKey.isNotBlank()) 1 else 0,
        )
    }

    override suspend fun reportOutcome(report: ApiKeyAttemptReport) {
        httpAttempts = maxOf(httpAttempts, report.attemptIndex)
        if (report.success) {
            sameKeyAttempts = 0
            return
        }
        sameKeyAttempts += 1
        summary = summary.plus(report.errorClass)
    }

    override suspend fun maxAttempts(): Int = maxAttempts

    override fun triedSummary(): ApiKeyTriedSummary = summary

    override suspend fun decideRetry(errorClass: ApiKeyErrorClass, retryAfterMs: Long?): ApiKeyRetryDecision {
        return ApiKeyRetryPlanner.decide(
            errorClass = errorClass,
            sameKeyAttempts = sameKeyAttempts,
            remainingCandidatesAfterExclude = 0,
            httpAttemptsIncludingThis = httpAttempts,
            maxHttpAttempts = maxAttempts,
            retryAfterMs = retryAfterMs,
        )
    }

}

/**
 * 多API Key提供程序，实现密钥的轮询和状态管理。
 * @param configId 配置ID
 * @param modelConfigManager 用于读取和更新模型配置的管理器
 */
class MultiApiKeyProvider private constructor(
    private val configId: String,
    private val modelConfigManager: ModelConfigManager,
    private val providerId: String?,
    private val endpoint: String?,
) : ApiKeyProvider {
    constructor(configId: String, modelConfigManager: ModelConfigManager) :
        this(configId, modelConfigManager, null, null)

    internal constructor(config: ModelConfigData, manager: ModelConfigManager) :
        this(config.id, manager, config.apiProviderTypeId, config.apiEndpoint.trim())

    internal fun matches(config: ModelConfigData): Boolean =
        configId == config.id && providerId == config.apiProviderTypeId && endpoint == config.apiEndpoint.trim()

    // 旧服务保留创建时的目标。配置被替换后，旧请求及其重试不得取走新目标的密钥。
    private suspend fun readSource(): ModelConfigData {
        val current = modelConfigManager.requireModelConfig(configId)
        check(providerId == null || matches(current)) { "Model connection changed" }
        return current
    }

    private val mutex = Mutex()
    private val attemptRepository by lazy {
        ApiKeyAttemptRepository.getInstance(modelConfigManager.appContext)
    }

    override suspend fun getApiKey(): String {
        val session = currentApiKeySession()
        if (session != null) {
            return session.nextKey().key
        }
        return mutex.withLock { pickWithoutSession().key }
    }

    override suspend fun getCandidateKeyCount(): Int {
        val session = currentApiKeySession()
        if (session != null) {
            return session.maxAttempts().coerceAtLeast(0)
        }
        return mutex.withLock {
            val config = readSource()
            ApiKeyPoolSelector.candidateCount(
                pool = config.apiKeys,
                excludedIds = emptySet(),
                nowMs = System.currentTimeMillis(),
                model = "",
                cooldownUntilMs = { keyId, model ->
                    ApiKeyCooldownStore.cooldownUntilMs(configId, keyId, model)
                },
            )
        }
    }

    override fun createRequestSession(model: String, stream: Boolean): ApiKeyRequestSession {
        return MultiApiKeyRequestSession(
            configId = configId,
            model = model,
            stream = stream,
            modelConfigManager = modelConfigManager,
            readSource = ::readSource,
            mutex = mutex,
            attemptRepository = attemptRepository,
        )
    }

    private suspend fun pickWithoutSession(): ApiKeySelection {
        val config = readSource()
        return when (
            val pick =
                ApiKeyPoolSelector.select(
                    pool = config.apiKeys,
                    currentIndex = config.currentKeyIndex,
                    excludedIds = emptySet(),
                    nowMs = System.currentTimeMillis(),
                    model = "",
                    cooldownUntilMs = { keyId, model ->
                        ApiKeyCooldownStore.cooldownUntilMs(configId, keyId, model)
                    },
                )
        ) {
            is ApiKeyPick.Selected -> {
                modelConfigManager.advanceKeyIndex(config, pick.nextIndex)
                ApiKeySelection(pick.key, pick.id, pick.name, pick.candidateCount)
            }
            is ApiKeyPick.Exhausted -> throw exhausted(
                pick.reason, config, modelConfigManager.appContext,
            )
        }
    }

    companion object {
        internal fun exhausted(
            reason: String,
            config: ModelConfigData,
            context: Context,
            model: String = "",
            excludedIds: Set<String> = emptySet(),
            summary: ApiKeyTriedSummary = ApiKeyTriedSummary(),
        ): ApiKeyPoolExhaustedException {
            val earliestRetryAt = if (reason == "all_cooling_or_excluded") {
                ApiKeyPoolSelector.earliestCooldownUntilMs(
                    pool = config.apiKeys,
                    excludedIds = excludedIds,
                    nowMs = System.currentTimeMillis(),
                    model = model,
                    cooldownUntilMs = { keyId, modelName ->
                        ApiKeyCooldownStore.cooldownUntilMs(config.id, keyId, modelName)
                    },
                )
            } else null
            val message = when {
                reason == "no_available_marks" ->
                    context.getString(R.string.api_key_pool_no_available_marks, config.name)
                earliestRetryAt != null -> {
                    val seconds = ((earliestRetryAt - System.currentTimeMillis() + 999L) / 1000L)
                        .coerceAtLeast(1L)
                    context.getString(R.string.api_key_pool_all_cooling, config.name, seconds)
                }
                reason == "all_cooling_or_excluded" ->
                    context.getString(R.string.api_key_pool_already_tried, config.name)
                else -> context.getString(R.string.api_key_pool_no_enabled_keys, config.name)
            }
            return ApiKeyPoolExhaustedException(message, summary)
        }
    }
}

private class MultiApiKeyRequestSession(
    private val configId: String,
    private val model: String,
    private val stream: Boolean,
    private val modelConfigManager: ModelConfigManager,
    private val readSource: suspend () -> ModelConfigData,
    private val mutex: Mutex,
    private val attemptRepository: ApiKeyAttemptRepository,
) : ApiKeyRequestSession {
    override var poolMode: Boolean = false
        private set
    private val excludedIds = linkedSetOf<String>()
    private var current: ApiKeySelection? = null
    private var sameKeyAttempts = 0
    private var httpAttempts = 0
    private var summary = ApiKeyTriedSummary()
    private var cachedMaxAttempts: Int? = null
    private var initialCandidateCount: Int = 1

    override suspend fun nextKey(): ApiKeySelection {
        return mutex.withLock {
            val config = readSource()
            val keepCurrent = current?.takeIf { selection ->
                selection.keyId.isNotBlank() &&
                    selection.keyId !in excludedIds &&
                    sameKeyAttempts in 1 until 2 &&
                    ApiKeyFormatValidator.usableKeys(config).any { it.id == selection.keyId && it.key == selection.key }
            }
            if (keepCurrent != null) {
                return@withLock keepCurrent
            }

            hydrateWindowIfNeeded()
            val nowMs = System.currentTimeMillis()
            val failover = excludedIds.isNotEmpty()
            val scores = scoreMap(config, nowMs)
            val pick =
                ApiKeyPoolSelector.select(
                    pool = config.apiKeys,
                    currentIndex = config.currentKeyIndex,
                    excludedIds = excludedIds,
                    nowMs = nowMs,
                    model = model,
                    cooldownUntilMs = { keyId, modelName ->
                        ApiKeyCooldownStore.cooldownUntilMs(configId, keyId, modelName)
                    },
                    stickyKeyId = ApiKeyStickyStore.get(configId, model, nowMs),
                    scores = scores,
                    failover = failover,
                )
            val selection =
                when (pick) {
                    is ApiKeyPick.Selected -> {
                        modelConfigManager.advanceKeyIndex(config, pick.nextIndex)
                        ApiKeySelection(
                            key = pick.key,
                            keyId = pick.id,
                            name = pick.name,
                            candidateCount = pick.candidateCount,
                            stickyHit = pick.stickyHit,
                        )
                    }
                    is ApiKeyPick.Exhausted -> {
                        throw MultiApiKeyProvider.exhausted(
                            pick.reason, config, modelConfigManager.appContext,
                            model = model, excludedIds = excludedIds, summary = summary,
                        )
                    }
                }
            poolMode = config.usesApiKeyPool
            resolveAttemptBudgetLocked(config)
            current = selection
            sameKeyAttempts = 0
            selection
        }
    }

    override suspend fun reportOutcome(report: ApiKeyAttemptReport) {
        val selection = current
        httpAttempts = maxOf(httpAttempts, report.attemptIndex)
        val nowMs = System.currentTimeMillis()
        val modelName = report.model.ifBlank { model }
        if (report.success) {
            sameKeyAttempts = 0
            if (selection != null && selection.keyId.isNotBlank()) {
                ApiKeyCooldownStore.clearForModel(configId, selection.keyId, modelName)
                ApiKeyStickyStore.pin(configId, modelName, selection.keyId, nowMs)
                ApiKeyWindowStore.record(
                    configId = configId,
                    keyId = selection.keyId,
                    model = modelName,
                    success = true,
                    ttftMs = report.ttftMs,
                    tokensPerSec = report.tokensPerSec,
                    occurredAtMs = nowMs,
                )
            }
            persist(report, selection)
            return
        }
        sameKeyAttempts += 1
        summary = summary.plus(report.errorClass)
        if (selection != null && selection.keyId.isNotBlank()) {
            ApiKeyCooldownStore.apply(
                configId = configId,
                keyId = selection.keyId,
                model = modelName,
                errorClass = report.errorClass,
                retryAfterMs = report.retryAfterMs,
                nowMs = nowMs,
            )
            ApiKeyWindowStore.record(
                configId = configId,
                keyId = selection.keyId,
                model = modelName,
                success = false,
                ttftMs = null,
                tokensPerSec = null,
                occurredAtMs = nowMs,
            )
            val remainingAfterThisKey =
                (initialCandidateCount - excludedIds.size - 1).coerceAtLeast(0)
            if (
                ApiKeyRetryPlanner.switchesKeyImmediately(
                    report.errorClass,
                    remainingAfterThisKey,
                ) || sameKeyAttempts >= 2
            ) {
                ApiKeyStickyStore.unpin(configId, modelName, selection.keyId)
                excludedIds += selection.keyId
                current = null
                sameKeyAttempts = 0
            }
        }
        persist(report, selection)
    }

    override suspend fun maxAttempts(): Int {
        return mutex.withLock {
            val config = readSource()
            resolveAttemptBudgetLocked(config)
        }
    }

    override fun triedSummary(): ApiKeyTriedSummary = summary

    override suspend fun decideRetry(errorClass: ApiKeyErrorClass, retryAfterMs: Long?): ApiKeyRetryDecision {
        val maxHttpAttempts = maxAttempts()
        val currentStillUsable =
            current != null && current!!.keyId.isNotBlank() && current!!.keyId !in excludedIds
        val remainingAfterExclude =
            (initialCandidateCount - excludedIds.size).coerceAtLeast(0)
        return ApiKeyRetryPlanner.decide(
            errorClass = errorClass,
            sameKeyAttempts = if (currentStillUsable) sameKeyAttempts else 2,
            remainingCandidatesAfterExclude = remainingAfterExclude,
            httpAttemptsIncludingThis = httpAttempts,
            maxHttpAttempts = maxHttpAttempts,
            retryAfterMs = retryAfterMs,
        )
    }

    private fun resolveAttemptBudgetLocked(
        config: com.ai.assistance.operit.data.config.model.ModelConfigData,
    ): Int {
        cachedMaxAttempts?.let { return it }
        val nowMs = System.currentTimeMillis()
        val count =
            ApiKeyPoolSelector.candidateCount(
                pool = config.apiKeys,
                excludedIds = excludedIds,
                nowMs = nowMs,
                model = model,
                cooldownUntilMs = { keyId, modelName ->
                    ApiKeyCooldownStore.cooldownUntilMs(configId, keyId, modelName)
                },
            ).coerceAtLeast(1)
        initialCandidateCount = count
        val attempts = ApiKeyRetryPlanner.maxHttpAttempts(count, poolMode = config.usesApiKeyPool)
        cachedMaxAttempts = attempts
        AppLogger.d(
            "ApiKeyProvider",
            "Config $configId: key pool attempt budget=$attempts for $count candidate(s)"
        )
        return attempts
    }

    private var windowHydrated = false

    private suspend fun hydrateWindowIfNeeded() {
        if (windowHydrated) return
        windowHydrated = true
        try {
            val sinceMs = System.currentTimeMillis() - ApiKeyWindowStore.WINDOW_MS
            val records = attemptRepository.recentForConfig(configId, sinceMs)
            ApiKeyWindowStore.hydrate(configId, records)
        } catch (e: Exception) {
            AppLogger.w("ApiKeyProvider", "hydrate key window failed", e)
        }
    }

    private fun scoreMap(
        config: com.ai.assistance.operit.data.config.model.ModelConfigData,
        nowMs: Long,
    ): Map<String, ApiKeyScore> {
        val keyIds = config.apiKeys.map { it.id }.filter { it.isNotBlank() }
        if (keyIds.isEmpty()) return emptyMap()
        return ApiKeyScoreCalculator.scores(
            ApiKeyWindowStore.stats(configId, model, keyIds, nowMs)
        ).associateBy { it.keyId }
    }

    private suspend fun persist(report: ApiKeyAttemptReport, selection: ApiKeySelection?) {
        val keyId = selection?.keyId.orEmpty()
        if (keyId.isBlank()) return
        attemptRepository.recordQuietly(
            ApiKeyAttemptRecordEntity(
                occurredAtMs = System.currentTimeMillis(),
                configId = configId,
                keyId = keyId,
                model = report.model.ifBlank { model },
                success = report.success,
                errorClass = report.errorClass.name,
                httpStatus = report.httpStatus,
                ttftMs = report.ttftMs,
                tokensPerSec = report.tokensPerSec,
                inputTokens = report.inputTokens,
                outputTokens = report.outputTokens,
                cachedInputTokens = report.cachedInputTokens,
                attemptIndex = report.attemptIndex,
                stickyHit = selection?.stickyHit == true,
                stream = report.stream,
            )
        )
    }
}

internal class PassthroughApiKeyRequestSession(
    private val fetchKey: suspend () -> String,
) : ApiKeyRequestSession {
    private var summary = ApiKeyTriedSummary()
    private var httpAttempts = 0
    private var sameKeyAttempts = 0
    private val maxAttempts = ApiKeyRetryPlanner.maxHttpAttempts(1, poolMode = false)

    override suspend fun nextKey(): ApiKeySelection {
        val key = fetchKey()
        return ApiKeySelection(
            key = key,
            keyId = "passthrough",
            name = "",
            candidateCount = if (key.isNotBlank()) 1 else 0,
        )
    }

    override suspend fun reportOutcome(report: ApiKeyAttemptReport) {
        httpAttempts = maxOf(httpAttempts, report.attemptIndex)
        if (report.success) {
            sameKeyAttempts = 0
            return
        }
        sameKeyAttempts += 1
        summary = summary.plus(report.errorClass)
    }

    override suspend fun maxAttempts(): Int = maxAttempts

    override fun triedSummary(): ApiKeyTriedSummary = summary

    override suspend fun decideRetry(errorClass: ApiKeyErrorClass, retryAfterMs: Long?): ApiKeyRetryDecision {
        return ApiKeyRetryPlanner.decide(
            errorClass = errorClass,
            sameKeyAttempts = sameKeyAttempts,
            remainingCandidatesAfterExclude = 0,
            httpAttemptsIncludingThis = httpAttempts,
            maxHttpAttempts = maxAttempts,
            retryAfterMs = retryAfterMs,
        )
    }
}
