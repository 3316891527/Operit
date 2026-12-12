package com.ai.assistance.operit.api.chat.protocol.openai.tool

import com.ai.assistance.operit.core.chat.protocol.ChatMarkupRegex
import com.ai.assistance.operit.core.chat.protocol.XmlEscaper
import com.ai.assistance.operit.core.tools.prompt.ToolPrompt
import com.ai.assistance.operit.util.logging.AppLogger
import org.json.JSONArray
import org.json.JSONObject

internal object OpenAIToolCodec {
    /**
     * 从ToolPrompt列表构建Tool Call的JSON Schema定义
     */
    fun buildToolDefinitions(toolPrompts: List<ToolPrompt>): JSONArray {
        val tools = JSONArray()

        for (tool in toolPrompts) {
            tools.put(JSONObject().apply {
                put("type", "function")
                put("function", JSONObject().apply {
                    put("name", tool.name)
                    // 组合description和details作为完整描述
                    val fullDescription = if (tool.details.isNotEmpty()) {
                        "${tool.description}\n${tool.details}"
                    } else {
                        tool.description
                    }
                    put("description", fullDescription)

                    // 只使用结构化参数
                    val parametersSchema =
                        buildSchemaFromStructured(tool.parametersStructured ?: emptyList())
                    put("parameters", parametersSchema)
                })
            })
        }

        return tools
    }

    /**
     * 从结构化参数构建JSON Schema
     */
    private fun buildSchemaFromStructured(params: List<com.ai.assistance.operit.core.tools.prompt.ToolParameterSchema>): JSONObject {
        val schema = JSONObject().apply {
            put("type", "object")
        }

        val properties = JSONObject()
        val required = JSONArray()

        for (param in params) {
            properties.put(param.name, JSONObject().apply {
                put("type", param.type)
                put("description", param.description)
                if (param.default != null) {
                    put("default", param.default)
                }
            })

            if (param.required) {
                required.put(param.name)
            }
        }

        schema.put("properties", properties)
        // OpenAI-compatible validators expect `required` to keep its array type even when empty.
        schema.put("required", required)

        return schema
    }

    /**
     * 将API返回的tool_calls转换为XML格式
     * 这样上层代码无需修改，继续使用XML解析逻辑
     * @param toolCalls tool_calls JSON数组
     * @param isStreaming 是否为流式响应（流式响应中tool_calls是增量的）
     */
    fun convertToolCallsToXml(toolCalls: JSONArray, _isStreaming: Boolean = false): String {
        val xml = StringBuilder()

        for (i in 0 until toolCalls.length()) {
            val toolCall = toolCalls.getJSONObject(i)
            val function = toolCall.optJSONObject("function") ?: continue

            // 流式响应中，name和arguments可能不在同一个delta中
            val name = function.optString("name", "")
            if (name.isEmpty()) {
                // 如果没有name，说明这是增量更新，跳过
                continue
            }

            val argumentsJson = function.optString("arguments", "")

            // 解析参数JSON
            val params = if (argumentsJson.isNotEmpty()) {
                try {
                    JSONObject(argumentsJson)
                } catch (e: Exception) {
                    AppLogger.w("OpenAIProvider", "Invalid tool arguments: name=$name argsLen=${argumentsJson.length}")
                    null
                }
            } else {
                JSONObject()
            }

            // 构建XML格式
            val toolTagName = ChatMarkupRegex.generateRandomToolTagName()
            xml.append("\n<$toolTagName name=\"$name\">")

            // 添加所有参数
            val keys = params?.keys()
            while (keys != null && keys.hasNext()) {
                val key = keys.next()
                val value = requireNotNull(params).get(key)
                // 必须对值进行XML转义，否则会破坏XML结构
                val escapedValue = XmlEscaper.escape(value.toString())
                xml.append("\n<param name=\"$key\">$escapedValue</param>")
            }

            if (params == null) {
                xml.append("\n<param name=\"_raw_arguments\">")
                    .append(XmlEscaper.escape(argumentsJson)).append("</param>")
            }
            xml.append("\n</$toolTagName>\n")
        }

        return xml.toString()
    }

    private fun sanitizeToolCallId(raw: String): String {
        val cleaned = raw.filter { it.isLetterOrDigit() }
        if (cleaned.isEmpty()) {
            return "call00000"
        }
        if (cleaned.length == 9) {
            return cleaned
        }
        if (cleaned.length > 9) {
            return cleaned.takeLast(9)
        }

        val filler = stableIdHashPart(raw)
        return (cleaned + filler + "000000000").take(9)
    }

    fun generatedShortToolCallId(seed: String, ordinal: Int): String {
        return sanitizeToolCallId("${stableIdHashPart(seed)}_$ordinal")
    }

    private fun stableIdHashPart(raw: String): String {
        val hash = raw.hashCode()
        val positive = if (hash == Int.MIN_VALUE) 0 else kotlin.math.abs(hash)
        var base = positive.toString(36)
        base = base.filter { it.isLetterOrDigit() }.lowercase()
        return if (base.isEmpty()) "0" else base
    }
}
