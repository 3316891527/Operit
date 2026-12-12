package com.ai.assistance.operit.api.chat.provider.local

import com.ai.assistance.mnn.MNNLlmSession
import com.ai.assistance.operit.data.config.model.ModelParameter
import com.ai.assistance.operit.data.config.model.ParameterValueType
import com.ai.assistance.operit.util.logging.AppLogger
import org.json.JSONArray
import org.json.JSONObject

internal object MnnModelParameters {
    private const val TAG = "MNNProvider"
    /**
     * 应用模型参数到 MNN Session
     * MNN 支持的采样参数：temperature, topP, topK, minP, penalty, tfsZ, typical, nGram 等
     *
     * 参数映射说明：
     * - temperature: 温度参数，控制输出随机性
     * - top_p -> topP: Top-P 采样（核采样）
     * - top_k -> topK: Top-K 采样
     * - min_p -> minP: Min-P 采样
     * - repetition_penalty/presence_penalty/frequency_penalty -> penalty: 重复惩罚
     * - 自定义参数: 直接传递（如 tfsZ, typical, nGram 等）
     */
    fun applyModelParameters(session: MNNLlmSession, parameters: List<ModelParameter<*>>) {
        try {
            // 构建配置 JSON（只包含启用的参数）
            val configMap = mutableMapOf<String, Any>()

            parameters.filter { it.isEnabled }.forEach { param ->
                when (param.apiName.lowercase()) {
                    "temperature" -> {
                        (param.currentValue as? Number)?.toFloat()?.let {
                            configMap["temperature"] = it
                        }
                    }
                    "top_p", "topp" -> {
                        (param.currentValue as? Number)?.toFloat()?.let {
                            configMap["topP"] = it  // MNN 使用 topP 而不是 top_p
                        }
                    }
                    "top_k", "topk" -> {
                        (param.currentValue as? Number)?.toInt()?.let {
                            configMap["topK"] = it  // MNN 使用 topK 而不是 top_k
                        }
                    }
                    "min_p", "minp" -> {
                        (param.currentValue as? Number)?.toFloat()?.let {
                            configMap["minP"] = it
                        }
                    }
                    "presence_penalty", "frequency_penalty", "repetition_penalty" -> {
                        // MNN 使用统一的 penalty 参数
                        (param.currentValue as? Number)?.toFloat()?.let {
                            configMap["penalty"] = it
                        }
                    }
                    "max_tokens", "max_new_tokens" -> {
                        // max_tokens 在 generateStream 中单独处理，这里不设置
                        // 但 MNN 也支持 maxNewTokens 配置
                        (param.currentValue as? Number)?.toInt()?.let {
                            configMap["max_new_tokens"] = it
                        }
                    }
                    // MNN 高级采样参数
                    "tfsz", "tfs_z" -> {
                        (param.currentValue as? Number)?.toFloat()?.let {
                            configMap["tfsZ"] = it
                        }
                    }
                    "typical" -> {
                        (param.currentValue as? Number)?.toFloat()?.let {
                            configMap["typical"] = it
                        }
                    }
                    "n_gram", "ngram" -> {
                        (param.currentValue as? Number)?.toInt()?.let {
                            configMap["n_gram"] = it
                        }
                    }
                    "ngram_factor" -> {
                        (param.currentValue as? Number)?.toFloat()?.let {
                            configMap["ngram_factor"] = it
                        }
                    }
                    else -> {
                        // 对于自定义参数，尝试直接传递
                        if (param.isCustom) {
                            when (param.valueType) {
                                ParameterValueType.INT -> {
                                    (param.currentValue as? Number)?.toInt()?.let {
                                        configMap[param.apiName] = it
                                    }
                                }
                                ParameterValueType.FLOAT -> {
                                    (param.currentValue as? Number)?.toFloat()?.let {
                                        configMap[param.apiName] = it
                                    }
                                }
                                ParameterValueType.BOOLEAN -> {
                                    (param.currentValue as? Boolean)?.let {
                                        configMap[param.apiName] = it
                                    }
                                }
                                ParameterValueType.STRING -> {
                                    configMap[param.apiName] = param.currentValue.toString()
                                }
                                ParameterValueType.OBJECT -> {
                                    val raw = param.currentValue.toString().trim()
                                    val parsed: Any? = try {
                                        when {
                                            raw.startsWith("{") -> JSONObject(raw)
                                            raw.startsWith("[") -> JSONArray(raw)
                                            else -> null
                                        }
                                    } catch (e: Exception) {
                                        AppLogger.w(TAG, "自定义OBJECT参数解析失败: ${param.apiName}", e)
                                        null
                                    }
                                    if (parsed != null) {
                                        configMap[param.apiName] = parsed
                                    } else {
                                        // 解析失败时回退为字符串，避免崩溃
                                        configMap[param.apiName] = raw
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (configMap.isNotEmpty()) {
                // 将 Map 转换为 JSON 字符串
                val configJson = buildString {
                    append("{")
                    configMap.entries.forEachIndexed { index, entry ->
                        if (index > 0) append(",")
                        append("\"${entry.key}\":")
                        when (val value = entry.value) {
                            is JSONObject -> append(value.toString())
                            is JSONArray -> append(value.toString())
                            is String -> append("\"$value\"")
                            is Number -> append(value)
                            is Boolean -> append(value)
                            else -> append("\"$value\"")
                        }
                    }
                    append("}")
                }

                AppLogger.d(TAG, "应用模型参数: $configJson")
                val success = session.setConfig(configJson)
                if (!success) {
                    AppLogger.w(TAG, "部分模型参数设置失败")
                }
            } else {
                AppLogger.d(TAG, "没有启用的模型参数需要应用")
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "应用模型参数时出错", e)
        }
    }
}
