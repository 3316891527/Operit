package com.ai.assistance.operit.core.tools

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** SDK 收原对象；聊天文本中的源码不能被解释为图片引用或宿主标签。 */
@Serializable
internal data class StudioResultData(val body: JsonObject) : ToolResultData() {
    override fun toString(): String = body.toString().replace("<", "\\u003c")
}
