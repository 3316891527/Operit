package com.ai.assistance.operit.api.chat.protocol.gemini.tool

import com.ai.assistance.operit.core.tools.prompt.ToolPrompt
import org.json.JSONArray
import org.json.JSONObject

/**
 * 从ToolPrompt列表构建Gemini格式的Function Declarations
 */
internal fun buildToolDefinitionsForGemini(toolPrompts: List<ToolPrompt>): JSONArray {
    val functionDeclarations = JSONArray()

    for (tool in toolPrompts) {
        functionDeclarations.put(JSONObject().apply {
            put("name", tool.name)
            // 组合description和details作为完整描述
            val fullDescription = if (tool.details.isNotEmpty()) {
                "${tool.description}\n${tool.details}"
            } else {
                tool.description
            }
            put("description", fullDescription)

            // 使用结构化参数构建schema
            val parametersSchema = buildSchemaFromStructured(tool.parametersStructured ?: emptyList())
            put("parameters", parametersSchema)
        })
    }

    return functionDeclarations
}

/**
 * 从结构化参数构建JSON Schema（Gemini格式）
 */
internal fun buildSchemaFromStructured(params: List<com.ai.assistance.operit.core.tools.prompt.ToolParameterSchema>): JSONObject {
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
