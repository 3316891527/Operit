package com.ai.assistance.operit.core.chat.a2ui.protocol

import kotlinx.serialization.json.JsonObject

/** 校验规则只依赖输入，不读取活动卡片。 */
internal object CardLiveRules {
    fun isLive(surface: String) = surface.matches(Regex("(live|await_live)_[0-9a-f]{32}"))
    fun surface(reference: String) = "live_${reference.replace("-", "")}"
    fun userData(data: JsonObject) = JsonObject(data.filterKeys { it != "agent" })
    fun protectedPath(path: String) = path == "/" || path == "/agent" || path.startsWith("/agent/")
}
