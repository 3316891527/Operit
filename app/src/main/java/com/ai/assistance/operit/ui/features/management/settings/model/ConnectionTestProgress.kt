package com.ai.assistance.operit.ui.features.management.settings.model

import com.ai.assistance.operit.api.chat.model.ModelConnectionTestItem
import com.ai.assistance.operit.api.chat.model.ModelConnectionTestOutcome
import com.ai.assistance.operit.api.chat.model.ModelConnectionTestType
import com.ai.assistance.operit.api.chat.model.connectionTestPlan
import com.ai.assistance.operit.data.config.model.ModelConfigData
import com.ai.assistance.operit.data.config.model.getModelList
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping

// 仅旧版无模型 ID 的绑定按索引解析。失效的显式绑定不能悄悄改测首项。
internal fun ModelConfigData.connectionTargetIndex(binding: FunctionConfigMapping): Int? {
    if (binding.configId != id) return null
    val models = getModelList(modelName)
    val index = binding.modelId?.takeIf { it.isNotBlank() }?.let(models::indexOf) ?: binding.modelIndex
    return index.takeIf { it in models.indices }
}

internal enum class ConnectionSummary { RUNNING, PASSED, PARTIAL, UNVERIFIED, FAILED }

internal data class ConnectionTestProgress(
    val configName: String,
    val plan: List<ModelConnectionTestType>,
    val results: List<ModelConnectionTestItem> = emptyList(),
    val finished: Boolean = false,
    val error: String? = null,
    val targetModel: String = "",
    val notice: String? = null,
) {
    constructor(config: ModelConfigData) : this(config.name, config.connectionTestPlan())

    val passed: Int get() = results.count { it.success }
    val active: ModelConnectionTestType? get() = if (finished) null else plan.getOrNull(results.size)

    val summary: ConnectionSummary
        get() = when {
            !finished -> ConnectionSummary.RUNNING
            error != null -> ConnectionSummary.FAILED
            plan.isNotEmpty() && passed == plan.size -> ConnectionSummary.PASSED
            passed > 0 -> ConnectionSummary.PARTIAL
            results.any { it.outcome == ModelConnectionTestOutcome.FAILED } -> ConnectionSummary.FAILED
            results.any { it.outcome == ModelConnectionTestOutcome.UNVERIFIED } -> ConnectionSummary.UNVERIFIED
            else -> ConnectionSummary.FAILED
        }

    // 极快的响应也按行揭示，标题、通过数和按钮使用同一份可见结果，不提前显示最终状态。
    fun visible(limit: Int): ConnectionTestProgress =
        if (limit >= results.size) this
        else copy(results = results.take(limit), finished = false, error = null)
}
