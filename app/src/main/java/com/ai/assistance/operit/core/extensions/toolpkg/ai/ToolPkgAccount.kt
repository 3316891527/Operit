package com.ai.assistance.operit.core.extensions.toolpkg.ai

import android.os.SystemClock
import com.ai.assistance.operit.core.extensions.toolpkg.ToolPkgAiProviderRegistration
import com.ai.assistance.operit.core.extensions.toolpkg.ToolPkgAiProviderRegistry
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgProviderAuth
import com.ai.assistance.operit.data.config.model.ModelConfigData
import com.ai.assistance.operit.data.preferences.ModelConfigManager
import com.ai.assistance.operit.data.preferences.ToolPkgAccountStore
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** 登录页和实际模型请求使用相同的认证目标。仅在插件回调边界短暂构建授权数据。 */
internal class ToolPkgAccount(
    private val manager: ModelConfigManager,
    private val config: ModelConfigData,
    private val provider: ToolPkgAiProviderRegistration,
    private val method: ToolPkgProviderAuth,
) {
    private val target = AccountTarget(config.id, provider.containerPackageName, provider.providerId,
        config.apiEndpoint, method.id, method.kind)
    private val lock = locks[config.id.hashCode().mod(locks.size)]
    private val service by lazy { ToolPkgJsAiProviderService(config, provider) }
    private var session: String? = null

    private suspend fun checkCurrent() {
        currentCoroutineContext().ensureActive()
        val saved = manager.requireModelConfig(config.id)
        check(saved.apiProviderTypeId == config.apiProviderTypeId && saved.apiEndpoint == target.endpoint &&
            saved.toolPkgAuthMethodId == config.toolPkgAuthMethodId && saved.toolPkgGrantId == config.toolPkgGrantId &&
            provider.providerId.equals(saved.apiProviderTypeId, true) &&
            provider.extras?.method(saved.toolPkgAuthMethodId) == method &&
            ToolPkgAiProviderRegistry.get(provider.providerId) === provider) { "Provider settings changed" }
    }

    private suspend fun invoke(action: String, payload: JSONObject): JSONObject {
        checkCurrent()
        val handler = checkNotNull(method.callbacks[action]) { "Authentication callback not declared" }
        val result = try {
            service.runAccountHook(handler, "auth_$action", payload)
        } finally {
            service.release()
        }
        checkCurrent()
        return result
    }

    suspend fun start(): ProviderLogin {
        check(method.browserLogin && "complete" in method.callbacks)
        checkCurrent()
        val id = UUID.randomUUID().toString()
        session = id
        pending[config.id] = id
        return try {
            val result = invoke("start", target.payload())
            check(pending[config.id] == id)
            ProviderLogin(target, id, result, SystemClock.elapsedRealtime())
        } catch (e: Exception) {
            pending.remove(config.id, id)
            throw e
        }
    }

    fun cancel() {
        session?.let { pending.remove(config.id, it) }
        session = null
    }

    suspend fun complete(login: ProviderLogin, code: String?): Boolean = lock.withLock {
        check(session != null && session == pending[config.id]) { "Provider sign-in expired" }
        val input = login.completion(target, pending[config.id], SystemClock.elapsedRealtime(), code)
        val result = invoke("complete", input)
        login.checkSession(target, pending[config.id], SystemClock.elapsedRealtime())
        if (result.opt("status") == "pending") return@withLock false
        val grant = target.authorized(result, System.currentTimeMillis())
        val ref = UUID.randomUUID().toString()
        // 先写入新引用，再在配置事务内校验旧目标，撤销、过期和重复完成均不能覆盖新账号。
        try {
            ToolPkgAccountStore.write(manager.appContext, config.id, ref, grant)
            checkCurrent()
            login.checkSession(target, pending[config.id], SystemClock.elapsedRealtime())
            check(pending.remove(config.id, checkNotNull(session)))
            manager.updateToolPkgAccount(config, method.id, ref)
        } catch (e: Exception) {
            withContext(NonCancellable) {
                if (runCatching { manager.requireModelConfig(config.id).toolPkgGrantId }.getOrNull() != ref) {
                    ToolPkgAccountStore.remove(manager.appContext, config.id, ref)
                }
            }
            throw e
        }
        true
    }

    suspend fun select(next: ToolPkgProviderAuth) = lock.withLock {
        require(next in checkNotNull(provider.extras).authMethods)
        checkCurrent()
        pending.remove(config.id)
        manager.updateToolPkgAccount(config, next.id, null)
    }

    private suspend fun read(): JSONObject? {
        val ref = config.toolPkgGrantId ?: return null
        return ToolPkgAccountStore.read(manager.appContext, config.id, ref)?.also(target::requireBound)
    }

    suspend fun label(): String? {
        checkCurrent()
        val account = read() ?: return null
        if (account.optLong("expiresAtMillis", Long.MAX_VALUE) <= System.currentTimeMillis() &&
            (account.isNull("refreshToken") || "refresh" !in method.callbacks)) return null
        return (account.opt("accountLabel") as? String).orEmpty()
    }

    suspend fun credentials(): JSONObject = lock.withLock {
        checkCurrent()
        val old = checkNotNull(read()) { "Provider sign-in required" }
        if (old.optLong("expiresAtMillis", Long.MAX_VALUE) > System.currentTimeMillis()) return@withLock old
        val refresh = old.opt("refreshToken") as? String
        check(!refresh.isNullOrBlank() && "refresh" in method.callbacks) { "Provider sign-in expired" }
        val payload = target.payload().put("refreshToken", refresh).put("auth", target.auth(old))
        val updated = target.authorized(invoke("refresh", payload), System.currentTimeMillis(), old)
        val ref = checkNotNull(config.toolPkgGrantId)
        ToolPkgAccountStore.write(manager.appContext, config.id, ref, updated)
        checkCurrent()
        updated
    }

    private companion object {
        // 同一连接的刷新与注销串行，不为已删除的连接永久保留锁。
        val locks = Array(32) { Mutex() }
        val pending = ConcurrentHashMap<String, String>()
    }
}
