package com.ai.assistance.operit.core.tools.packTool.parser

import com.ai.assistance.operit.core.tools.ToolPackage
import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgApiCompatibility
import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgApiContract
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject

private val scriptMetadataJson = Json { ignoreUnknownKeys = true }

/** 归档版本由加载器验证。子包不能靠自己声明二代绕过一代容器的必填检查。 */
private fun JSONObject.optionalToolDescriptions(container: ToolPkgApiContract?): Boolean {
    if (container != null && !container.isV2) return false
    if (!has("api_version")) return container?.isV2 == true
    val declared = getString("api_version")
    val contract = ToolPkgApiContract.identify(ToolPkgApiCompatibility.requireSupported(declared))
    return contract.isV2
}

/** 只修改本次解码的元数据，不改变插件源码及一代共用的序列化模型。 */
internal fun decodeScriptPackageMetadata(metadata: JSONObject, container: ToolPkgApiContract?): ToolPackage {
    val optional = metadata.optionalToolDescriptions(container)
    fun prepareTools(tools: JSONArray?) {
        if (tools == null) return
        for (index in 0 until tools.length()) {
            val tool = tools.getJSONObject(index)
            // JS 函数的完整脚本在反序列化后绑定，声明本身不必重复携带源码。
            if (!tool.has("script")) tool.put("script", "")
            if (!optional) continue
            if (!tool.has("description")) tool.put("description", "")
            val parameters = tool.optJSONArray("parameters") ?: continue
            for (paramIndex in 0 until parameters.length()) {
                val param = parameters.getJSONObject(paramIndex)
                if (!param.has("description")) param.put("description", "")
            }
        }
    }
    prepareTools(metadata.optJSONArray("tools"))
    metadata.optJSONArray("states")?.let { states ->
        for (index in 0 until states.length()) {
            prepareTools(states.getJSONObject(index).optJSONArray("tools"))
        }
    }
    return scriptMetadataJson.decodeFromString<ToolPackage>(metadata.toString())
}
