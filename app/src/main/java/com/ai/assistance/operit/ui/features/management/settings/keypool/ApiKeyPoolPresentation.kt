package com.ai.assistance.operit.ui.features.management.settings.keypool

import com.ai.assistance.operit.api.chat.keypool.ApiKeyInfo

internal fun maskApiKey(key: String): String = if (key.length <= 4) "••••" else "•••• ${key.takeLast(4)}"

// 只匹配界面已显示的信息，不用搜索结果暴露隐藏的凭据或短密钥。
internal fun ApiKeyInfo.matchesKeyFilter(filter: String): Boolean {
    val query = filter.trim()
    return query.isEmpty() || keyDisplayName().contains(query, ignoreCase = true) ||
        (key.length > 4 && key.takeLast(4).contains(query, ignoreCase = true))
}

internal fun ApiKeyInfo.keyDisplayName(): String {
    val label = name.trim()
    // 旧配置或手工输入可能将凭据当作名称，名称栏也不能显示完整密钥。
    return if (key.isNotEmpty() && label.contains(key)) "" else label
}

internal fun List<ApiKeyInfo>.moveKey(fromId: String, toId: String): List<ApiKeyInfo> {
    val from = indexOfFirst { it.id == fromId }
    val to = indexOfFirst { it.id == toId }
    return if (from < 0 || to < 0 || from == to) this else toMutableList().apply { add(to, removeAt(from)) }
}

internal fun editKeyEntry(
    existing: ApiKeyInfo?,
    replacement: String,
    name: String,
    enabled: Boolean,
    newId: () -> String,
): ApiKeyInfo {
    val updatedSecret = replacement.trim()
    val label = name.trim()
    if (existing != null && (updatedSecret.isEmpty() || existing.key == updatedSecret)) {
        return existing.copy(name = label, isEnabled = enabled)
    }
    // 凭据更换使用新 ID，不继承旧凭据的测试标记、冷却或用量记录。
    return ApiKeyInfo(id = newId(), key = updatedSecret, name = label, isEnabled = enabled)
}
