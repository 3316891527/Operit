package com.ai.assistance.operit.data.config.model

import java.io.IOException
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.ByteString.Companion.encodeUtf8
import org.json.JSONObject

internal enum class WalletProtocol(val path: String, val label: String) {
    SUB2API("/v1/usage", "Sub2API"),
    NEW_API("/api/usage/token", "New API / One API"),
    CREDIT_GRANTS("/v1/dashboard/billing/credit_grants", "OpenAI Billing · Credit Grants"),
}

internal val ModelConfigData.selectedWallet: WalletProtocol?
    get() = WalletProtocol.values().firstOrNull { it.name == walletProtocol }

private val ModelConfigData.walletKey
    get() = apiKeys.firstOrNull { it.isEnabled && it.key.isNotBlank() }

// 仅供本机在内存中区分查询目标，目录和缓存不保存凭据。
internal fun ModelConfigData.walletIdentity(): String? {
    if (selectedWallet == null) return null
    val first = walletKey ?: return null
    return listOf(id, apiProviderTypeId, apiEndpoint, walletProtocol, first.id, first.key, customHeaders)
        .joinToString("\u0000").encodeUtf8().sha256().hex()
}

internal data class WalletAmount(val value: BigDecimal, val unit: String) {
    val positive get() = value.signum() > 0
    fun display(): String {
        // 仅显示时四舍五入；圆点仍按账户原始正负判断，避免把负零显示成欠费。
        val number = value.setScale(2, RoundingMode.HALF_UP)
        val prefix = if (unit == "USD") "$" else "$unit "
        return (if (number.signum() < 0) "−" else "") + prefix + number.abs().toPlainString()
    }
}

internal object ProviderWallet {
    private val quotaPerDollar = BigDecimal(500000)

    // 独立短请求：禁止重定向、自动重试和跨域携带凭据。仅用户点击后发起。
    private val client by lazy {
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).callTimeout(15, TimeUnit.SECONDS).build()
    }
    private fun JSONObject.amount(name: String): BigDecimal? {
        if (isNull(name)) return null
        val value = get(name).toString().takeIf { it.length <= 48 }?.toBigDecimalOrNull()
        require(value != null && value.scale() in -16..24)
        return value
    }
    // 无账户字段时明确返回未提供，不能把滚动窗口或每把密钥的限额算成钱。
    fun parse(protocol: WalletProtocol, root: JSONObject): WalletAmount? {
        val data = root.optJSONObject("data") ?: root
        for (part in listOf(root, data)) {
            require(part.isNull("error"))
            require(!part.has("success") || part.getBoolean("success"))
            require(!part.has("isValid") || part.getBoolean("isValid"))
        }
        return when (protocol) {
            WalletProtocol.SUB2API -> {
                val wallet = data.amount("balance") ?: if (data.optString("mode") == "unrestricted") data.amount("remaining") else null
                if (wallet == null) return null
                val unit = data.optString("unit", "USD").trim().uppercase()
                // 非货币单位（如 TOKEN）不是账户金额。
                if (!unit.matches(Regex("[A-Z]{3}")) || unit == "XXX") return null
                WalletAmount(wallet, unit)
            }
            WalletProtocol.NEW_API -> data.optJSONObject("user_quota")?.amount("total_available")?.let {
                WalletAmount(it.divide(quotaPerDollar), "USD")
            }
            WalletProtocol.CREDIT_GRANTS -> {
                // 密钥额度接口也叫 total_available。只接受明确的 Credit Grants 结构。
                val grants = data.optString("object") == "credit_summary" || data.has("grants") ||
                    (data.has("total_granted") && data.has("total_used"))
                if (!grants) return null
                data.amount("total_available")?.let { WalletAmount(it, "USD") }
            }
        }
    }
    // 只向当前 HTTPS 主机发送用户明确选定的账户查询，不转发对话请求头、查询参数或片段。
    internal fun request(config: ModelConfigData): Request {
        val protocol = requireNotNull(config.selectedWallet)
        val endpoint = config.apiEndpoint.trim().toHttpUrl()
        require(endpoint.isHttps && endpoint.username.isEmpty() && endpoint.password.isEmpty())
        val credential = requireNotNull(config.walletKey).key.trim()
        val url = endpoint.newBuilder().encodedPath(protocol.path).query(null).fragment(null).build()
        return Request.Builder().url(url).get()
            .header("Authorization", "Bearer $credential")
            .header("Accept", "application/json")
            .build()
    }

    suspend fun query(config: ModelConfigData): WalletAmount? = withContext(Dispatchers.IO) {
        val protocol = requireNotNull(config.selectedWallet)
        client.newCall(request(config)).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val source = requireNotNull(response.body).source()
            require(!source.request(512L * 1024 + 1))
            parse(protocol, JSONObject(source.readUtf8()))
        }
    }
}
