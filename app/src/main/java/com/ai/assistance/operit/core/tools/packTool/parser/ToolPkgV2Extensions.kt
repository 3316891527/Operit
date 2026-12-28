package com.ai.assistance.operit.core.tools.packTool.parser

import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgApiContract
import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgManifestRequirement
import org.json.JSONObject

/** 先保存宿主可验证的声明。没有对应消费者的扩展不向一代 Hook 投递。 */
internal data class ToolPkgComposerSlot(
    val id: String,
    val screen: String,
    val screenExport: String?,
    val order: Int,
    val keepAlive: Boolean
)

internal data class ToolPkgExtensionHandler(val function: String, val source: String?)
internal data class ToolPkgDeferredHook(
    val kind: String,
    val id: String,
    val handler: ToolPkgExtensionHandler,
    val options: String
)
internal data class ToolPkgV2Extensions(
    val slots: List<ToolPkgComposerSlot> = emptyList(),
    val publicApis: Map<String, ToolPkgExtensionHandler> = emptyMap(),
    val deferred: List<ToolPkgDeferredHook> = emptyList()
)

internal data class ToolPkgProviderAuth(
    val id: String, val kind: String, val label: String, val labels: Map<String, String>,
    val callbacks: Map<String, ToolPkgExtensionHandler>
)
internal data class ToolPkgProviderExtras(
    val displayNames: Map<String, String>, val category: String?, val defaultEndpoint: String?,
    val endpoints: Map<String, String>, val authMethods: List<ToolPkgProviderAuth>,
    val usage: ToolPkgExtensionHandler?, val checkin: ToolPkgExtensionHandler?
) {
    // 当前配置页不能完成自定义登录。禁止把这类账号作为普通 API Key 模型发送。
    val requiresAuthHost: Boolean get() = authMethods.any { it.kind != "api_key" || it.callbacks.isNotEmpty() }
}

private fun JSONObject.text(key: String): String {
    val value = get(key)
    require(value is String && value.isNotBlank() && value == value.trim()) { "Invalid $key" }
    return value
}
private fun JSONObject.handler() = ToolPkgExtensionHandler(text("function"), if (isNull("function_source")) null else text("function_source"))
private fun JSONObject.optionalHandler(key: String) = if (isNull(key)) null else getJSONObject(key).handler()
private fun JSONObject.translations(key: String): Map<String, String> {
    if (isNull(key)) return emptyMap()
    val fields = getJSONObject(key)
    return fields.keys().asSequence().associateWith { fields.text(it) }
}
private fun JSONObject.items(key: String): List<JSONObject> {
    if (isNull(key)) return emptyList()
    val array = getJSONArray(key)
    return List(array.length()) { array.getJSONObject(it) }
}

internal fun parseProviderExtras(item: JSONObject): ToolPkgProviderExtras {
    val category = if (item.isNull("category")) null else item.text("category")
    require(category == null || category in setOf("vendor", "relay", "local", "custom"))
    val methods = item.items("authMethods").map { method ->
        val kind = method.text("kind")
        require(kind in setOf("api_key", "none", "oauth", "device_code"))
        val handlers = listOf("start", "complete", "refresh").mapNotNull { name ->
            method.optionalHandler(name)?.let { name to it }
        }.toMap()
        ToolPkgProviderAuth(method.text("id"), kind, method.text("label"), method.translations("labels"), handlers)
    }
    require(methods.distinctBy { it.id }.size == methods.size) { "Duplicate provider auth method" }
    val endpoints = item.items("endpointOptions")
    val options = endpoints.associate { it.text("endpoint") to it.text("label") }
    require(options.size == endpoints.size) { "Duplicate provider endpoint" }
    return ToolPkgProviderExtras(item.translations("displayNames"), category,
        if (item.isNull("defaultEndpoint")) null else item.text("defaultEndpoint"), options,
        methods, item.optionalHandler("usage"), item.optionalHandler("checkin"))
}

internal fun parseV2Extensions(
    contract: ToolPkgApiContract,
    records: List<String>,
    screenExport: (JSONObject) -> String?
): ToolPkgV2Extensions {
    require(contract.isV2 || records.isEmpty()) { "Extension registration requires API 2" }
    val slots = mutableListOf<ToolPkgComposerSlot>()
    val apis = linkedMapOf<String, ToolPkgExtensionHandler>()
    val deferred = mutableListOf<ToolPkgDeferredHook>()
    val identities = mutableSetOf<Pair<String, String>>()
    for (raw in records) {
        val registration = JSONObject(raw)
        val kind = registration.text("kind")
        val item = registration.getJSONObject("definition")
        val id = item.text(when (kind) { "registerApi" -> "name"; "registerManifestExtension" -> "key"; else -> "id" })
        require(identities.add(kind to id)) { "Duplicate $kind: $id" }
        when (kind) {
            "registerChatComposerSlot" -> {
                require(item.text("slot") == "above_input")
                val order = if (item.has("order")) item.get("order") else 0
                val keepAlive = if (item.has("keepAlive")) item.get("keepAlive") else false
                require(order is Int && keepAlive is Boolean)
                slots += ToolPkgComposerSlot(id, item.text("screen"), screenExport(item), order, keepAlive)
            }
            "registerApi" -> apis[id] = item.handler()
            "registerChatLifecycleHook", "registerChatResponseHook", "registerCoreCommand", "registerHostEventHook",
            "registerManifestExtension", "registerMessageStreamTransform", "registerMessageTransformHook", "registerToolPermissionHook" -> {
                val handler = item.handler()
                item.remove("function")
                item.remove("function_source")
                deferred += ToolPkgDeferredHook(kind, id, handler, item.toString())
            }
            else -> throw IllegalArgumentException("Unknown registration: $kind")
        }
    }
    return ToolPkgV2Extensions(slots.sortedBy { it.order }, apis, deferred)
}

/** 声明文件、已启用容器与版本范围是三个不同的条件。仅解析已登记的公开方法。 */
internal fun resolveDependencyHandler(
    owner: String, requires: List<ToolPkgManifestRequirement>, target: String, version: String,
    extensions: ToolPkgV2Extensions, method: String
): ToolPkgExtensionHandler {
    if (target != owner) {
        val requirement = requires.singleOrNull { it.id == target } ?: throw SecurityException("Undeclared dependency")
        require(requirement.targetVersionFailure(version) == null) { "Incompatible dependency version" }
    }
    return extensions.publicApis[method] ?: throw UnsupportedOperationException("Unknown public method")
}
