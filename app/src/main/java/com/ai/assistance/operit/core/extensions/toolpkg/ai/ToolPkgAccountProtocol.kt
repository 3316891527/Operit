package com.ai.assistance.operit.core.extensions.toolpkg.ai

import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgProviderAuth
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgProviderExtras
import java.net.URI
import org.json.JSONObject

/** 不把缺失或刚被撤销的认证方式当成普通密钥。无声明的老包仍由原密钥池处理。 */
internal fun ToolPkgProviderExtras.method(selected: String?): ToolPkgProviderAuth? =
    if (selected == null) authMethods.firstOrNull() else authMethods.singleOrNull { it.id == selected }

internal val ToolPkgProviderAuth.browserLogin: Boolean
    get() = kind == "oauth" || kind == "device_code"

internal data class AccountTarget(
    val profile: String, val owner: String, val provider: String, val endpoint: String,
    val methodId: String, val kind: String,
) {
    fun payload(): JSONObject = JSONObject().put("providerId", provider).put("endpoint", endpoint)
        .put("authMethodId", methodId)

    fun auth(grant: JSONObject?): JSONObject = JSONObject().put("authMethodId", methodId).apply {
        if (grant != null) {
            requireBound(grant)
            put("accountLabel", grant.opt("accountLabel"))
            put("pluginData", grant.optJSONObject("pluginData"))
        }
    }

    fun requireBound(grant: JSONObject) {
        check(grant.opt("profile") == profile && grant.opt("owner") == owner && grant.opt("kind") == kind &&
            grant.opt("providerId") == provider && grant.opt("endpoint") == endpoint &&
            grant.opt("authMethodId") == methodId) { "Provider account target changed" }
    }

    // 只保存认证契约的返回字段，不把原始回调、临时状态或整段返回值写入凭据库。
    fun authorized(result: JSONObject, now: Long, previous: JSONObject? = null): JSONObject {
        previous?.let(::requireBound)
        require(result.opt("status") == "authorized") { "Provider did not authorize this account" }
        val token = result.opt("accessToken")
        require(token is String && token.isNotBlank() && token.none(Char::isISOControl))
        return payload().put("profile", profile).put("owner", owner).put("kind", kind)
            .put("accessToken", token).apply {
                if (!result.isNull("expiresAtMillis")) {
                    val expiry = result.opt("expiresAtMillis")
                    require(expiry is Number && expiry.toLong() > now)
                    put("expiresAtMillis", expiry.toLong())
                }
                for (key in listOf("refreshToken", "accountLabel", "pluginData")) {
                    val value = if (result.has(key)) result.opt(key) else previous?.opt(key)
                    if (value == null || value === JSONObject.NULL) continue
                    require(if (key == "pluginData") value is JSONObject else value is String)
                    put(key, value)
                }
            }
    }
}

/** 授权状态只留在发起操作的页面内存中。计时使用经过时间，不依赖用户修改后的系统时间。 */
internal class ProviderLogin(
    val target: AccountTarget,
    private val nonce: String,
    start: JSONObject,
    now: Long,
) {
    val url = requireNotNull(start.opt("url") as? String).also { value ->
        require(value.isNotBlank() && '\\' !in value)
        val site = URI(value)
        require(site.scheme.equals("https", true) && !site.host.isNullOrBlank() && site.rawUserInfo == null)
    }
    val instructions = start.opt("instructions") as? String
    val userCode = start.opt("userCode") as? String
    private val state = start.opt("state") as? String
    private val deadline = now + start.optLong("expiresInSeconds", 600L).also { require(it > 0) }.coerceAtMost(1800L) * 1000L
    private val interval = start.optLong("intervalSeconds", 5L).coerceIn(1L, 1800L) * 1000L
    private var nextAttempt = now

    fun checkSession(current: AccountTarget, expected: String?, now: Long) {
        check(current == target && expected == nonce && now < deadline) { "Provider sign-in expired" }
    }

    fun completion(current: AccountTarget, expected: String?, now: Long, code: String?): JSONObject {
        checkSession(current, expected, now)
        check(now >= nextAttempt) { "Provider sign-in is still pending" }
        require(code == null || code.length <= 16384)
        nextAttempt = now + interval
        return target.payload().put("state", state).put("code", code?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
    }
}
