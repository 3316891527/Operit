package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.data.theme.script.ThemeScriptManifest

/**
 * 每个展示会话至多保存上一份已校验的输出，不保留 JS 实例。清单、资源声明或模式变化后
 * 必须按新环境重新校验；同一环境中各部分独立比较，避免重复解析相同路径和编译正则。
 */
internal class ThemeEvaluationSession {
    internal class Last(
        val manifest: ThemeScriptManifest,
        val mode: String,
        val appearanceJson: String,
        val decoratorsJson: String,
        val adornmentsJson: String,
        val result: ThemeScriptEvaluation,
    )

    private var last: Last? = null

    fun previous(manifest: ThemeScriptManifest, mode: String): Last? =
        last?.takeIf { it.manifest === manifest && it.mode == mode }

    fun commit(next: Last) { last = next }
}
