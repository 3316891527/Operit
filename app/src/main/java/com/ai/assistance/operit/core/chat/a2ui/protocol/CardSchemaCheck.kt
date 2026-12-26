package com.ai.assistance.operit.core.chat.a2ui.protocol

import java.util.ServiceLoader
import kotlinx.serialization.json.JsonObject

internal class CardSchemaFailure(val component: String, val field: String) :
    IllegalArgumentException("Renderer schema mismatch: $component.$field")

/** 在应用和独立 JVM 中都要求恰好一个真实目录校验器，不能因未创建页面而跳过验证。 */
internal fun interface CardSchemaCheck {
    fun validate(graph: Map<String, JsonObject>)

    companion object {
        val renderer by lazy {
            ServiceLoader.load(CardSchemaCheck::class.java, CardSchemaCheck::class.java.classLoader).single()
        }
    }
}
