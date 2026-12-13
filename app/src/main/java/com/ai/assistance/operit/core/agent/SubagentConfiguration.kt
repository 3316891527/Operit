package com.ai.assistance.operit.core.agent

import kotlinx.serialization.Serializable
import java.util.UUID

internal const val MAX_SUBAGENT_PRESETS = 32
internal const val MAX_SUBAGENT_MODELS = 64
internal const val MAX_SUBAGENT_SUPPLEMENTAL_PROMPT_LENGTH = 16_000


/** 提示词与模型池分开保存，主代理在一次委派中组合两者。 */
@Serializable
data class SubagentPreset(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val description: String,
    val systemPrompt: String,
    val enabled: Boolean = true,
)

@Serializable
data class SubagentModel(
    val id: String = UUID.randomUUID().toString(),
    val configId: String,
    val modelName: String,
    val capabilities: String,
    val limitations: String = "",
    val enabled: Boolean = true,
    val supplementalPrompt: String = "",
)

@Serializable
data class SubagentConfiguration(
    val presets: List<SubagentPreset> = emptyList(),
    val models: List<SubagentModel> = emptyList(),
    val autoArchiveCompleted: Boolean = true,
    val limits: SubagentLimits = SubagentLimits(),
)

/** 整份恢复不能逐项保存，否则重复身份会被覆盖，中途失败也会留下半份模型池。 */
internal fun SubagentConfiguration.validateBackup() {
    limits.validate()
    require(presets.size <= MAX_SUBAGENT_PRESETS && models.size <= MAX_SUBAGENT_MODELS)
    presets.forEach { it.validate() }
    models.forEach { it.validate() }
    require(presets.distinctBy { it.id }.size == presets.size)
    require(models.distinctBy { it.id }.size == models.size)
    require(models.distinctBy { it.configId to it.modelName }.size == models.size)
}

internal fun SubagentPreset.validate() {
    require(id.isNotBlank()) { "Missing preset identity" }
    require(name.isNotBlank() && name.length <= 60) { "Preset name must contain 1–60 characters" }
    require(description.isNotBlank() && description.length <= 1000) { "Preset purpose must contain 1–1000 characters" }
    require(systemPrompt.isNotBlank() && systemPrompt.length <= 16000) { "Preset instructions must contain 1–16000 characters" }
}

internal fun SubagentModel.validate() {
    require(id.isNotBlank() && configId.isNotBlank() && modelName.isNotBlank()) { "Missing model identity" }
    require(capabilities.isNotBlank() && capabilities.length <= 2000) { "Describe the model's suitable tasks in 1–2000 characters" }
    require(limitations.length <= 2000) { "Model limitations exceed 2000 characters" }
    require(supplementalPrompt.length <= MAX_SUBAGENT_SUPPLEMENTAL_PROMPT_LENGTH) {
        "Model supplemental prompt exceeds $MAX_SUBAGENT_SUPPLEMENTAL_PROMPT_LENGTH characters"
    }
}

/** 每次执行使用各自的模型和预设快照，模型指令不回写到全局预设。 */
internal fun composeSubagentSystemPrompt(
    preset: SubagentPreset,
    model: SubagentModel,
    executionInstructions: String,
): String = buildString {
    append(preset.systemPrompt)
    if (model.supplementalPrompt.isNotBlank()) {
        append("\n\n")
        append(model.supplementalPrompt)
    }
    append("\n\n")
    append(executionInstructions)
}
