package com.ai.assistance.operit.api.chat.protocol.anthropic.tool

import com.ai.assistance.operit.api.chat.protocol.StructuredToolCallBridge
import com.ai.assistance.operit.core.chat.protocol.ToolCallMarkup
import com.ai.assistance.operit.core.tools.prompt.ToolPrompt
import com.ai.assistance.operit.util.logging.AppLogger
import org.json.JSONArray
import org.json.JSONObject

internal class ClaudeToolCodec(private val enableToolCall: Boolean) {
    /**
     * XML转义/反转义工具
     */
    private fun sanitizeToolCallId(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            if ((ch in 'a'..'z') || (ch in 'A'..'Z') || (ch in '0'..'9') || ch == '_' || ch == '-') {
                sb.append(ch)
            } else {
                sb.append('_')
            }
        }
        var out = sb.toString().replace(Regex("_+"), "_")
        out = out.trim('_')
        return if (out.isEmpty()) "toolu" else out
    }

    fun stableIdHashPart(raw: String): String {
        val hash = raw.hashCode()
        val positive = if (hash == Int.MIN_VALUE) 0 else kotlin.math.abs(hash)
        var base = positive.toString(36)
        base = base.filter { it.isLetterOrDigit() }.lowercase()
        return if (base.isEmpty()) "0" else base
    }

    /**
     * 解析XML格式的tool调用，转换为Claude Tool格式
     * @return Pair<文本内容, tool_use数组>
     */
    fun parseXmlToolCalls(content: String): Pair<String, JSONArray?> {
        if (!enableToolCall) return Pair(content, null)

        val matches = ToolCallMarkup.findCalls(content)

        if (!matches.any()) {
            return Pair(content, null)
        }

        val toolUses = JSONArray()
        val textContent = ToolCallMarkup.removeCalls(content, matches)
        var callIndex = 0

        matches.forEach { match ->
            val toolName = match.groupValues[2]
            val toolBody = match.groupValues[3]
            val input = StructuredToolCallBridge.parseXmlToolParameters(toolName, toolBody)

            // 构建tool_use对象（Claude格式）
            val toolNamePart = sanitizeToolCallId(toolName)
            val hashPart = stableIdHashPart("${toolName}:${input}")
            val callId = sanitizeToolCallId("toolu_${toolNamePart}_${hashPart}_$callIndex")
            toolUses.put(JSONObject().apply {
                put("type", "tool_use")
                put("id", callId)
                put("name", toolName)
                put("input", input)
            })

            callIndex++
            AppLogger.d("AIService", "XML→ClaudeToolUse: $toolName -> ID: $callId")
        }

        return Pair(textContent.trim(), toolUses)
    }

    /**
     * 解析XML格式的tool_result，转换为Claude Tool Result格式
     * @return Pair<文本内容, tool_result数组>
     */
    fun parseXmlToolResults(content: String): Pair<String, List<Pair<String, String>>?> {
        if (!enableToolCall) return Pair(content, null)
        val (textContent, results) = StructuredToolCallBridge.parseXmlToolResultsPairs(content)
        results?.forEach { (resultName, resultContent) ->
            AppLogger.d("AIService", "解析Claude tool_result $resultName, content length=${resultContent.length}")
        }
        return Pair(textContent, results)
    }

    /**
     * 从ToolPrompt列表构建Claude格式的Tool Definitions
     */
    fun buildToolDefinitionsForClaude(toolPrompts: List<ToolPrompt>): JSONArray {
        val tools = JSONArray()

        for (tool in toolPrompts) {
            tools.put(JSONObject().apply {
                put("name", tool.name)
                // 组合description和details作为完整描述
                val fullDescription = if (tool.details.isNotEmpty()) {
                    "${tool.description}\n${tool.details}"
                } else {
                    tool.description
                }
                put("description", fullDescription)

                // 使用结构化参数构建input_schema
                val inputSchema = buildSchemaFromStructured(tool.parametersStructured ?: emptyList())
                put("input_schema", inputSchema)
            })
        }

        return tools
    }

    /**
     * 从结构化参数构建JSON Schema（Claude格式）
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
        if (required.length() > 0) {
            schema.put("required", required)
        }

        return schema
    }

}
