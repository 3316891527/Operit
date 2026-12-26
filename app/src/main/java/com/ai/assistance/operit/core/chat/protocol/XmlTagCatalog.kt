package com.ai.assistance.operit.core.chat.protocol

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** 分段器与渲染器共享顺序和标签匹配规则，脚本只提供数据。 */
internal interface XmlTagHandler {
    val id: String
    fun supports(tagName: String): Boolean
}

internal interface ScriptXmlHandler : XmlTagHandler {
    suspend fun resolve(context: Context, xmlContent: String, tagName: String): ScriptXmlContent?
}

internal sealed interface ScriptXmlContent {
    data class Text(val text: String) : ScriptXmlContent
    data class ComposeDslScreen(
        val containerPackageName: String, val screenPath: String,
        val state: Map<String, Any?>, val memo: Map<String, Any?>, val moduleSpec: Map<String, Any?>?,
    ) : ScriptXmlContent
}

internal object VoiceMessageTag : XmlTagHandler {
    override val id = "builtin.voice-message"
    override fun supports(tagName: String) = tagName.equals("voice_bar", ignoreCase = true)
}

internal object XmlTagCatalog {
    @Volatile private var handlers: List<XmlTagHandler> = listOf(VoiceMessageTag)
    private val version = MutableStateFlow(0)
    val changeVersion = version.asStateFlow()

    @Synchronized fun register(handler: XmlTagHandler) {
        handlers = handlers.filterNot { it.id == handler.id } + handler
        notifyChanged()
    }

    @Synchronized fun unregister(id: String) {
        val next = handlers.filterNot { it.id == id }
        if (next.size == handlers.size) return
        handlers = next
        notifyChanged()
    }

    fun notifyChanged() = version.update { it + 1 }
    fun match(tagName: String) = handlers.firstOrNull { it.supports(tagName) }
    fun supports(tagName: String) = tagName.isNotBlank() && match(tagName.trim()) != null
}
