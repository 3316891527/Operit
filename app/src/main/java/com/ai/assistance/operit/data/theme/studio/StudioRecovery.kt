package com.ai.assistance.operit.data.theme.studio

import com.ai.assistance.operit.data.resources.theme.ThemeScriptArchive

/** 无法建立设计模型时只编辑归档中的真实文件；虚拟外观视图要等清单通过校验后再生成。 */
internal class StudioRecovery(private val original: StudioDocument) {
    private val archive = original.archive
    val files = setOf("manifest.json", archive.entry)
    private fun originalText(file: String) = when (file) {
        "manifest.json" -> archive.manifestText
        archive.entry -> archive.source
        else -> error("Not an archive source")
    }

    fun text(file: String): String = original.sources[file]?.takeIf { it.pending }?.text ?: originalText(file)

    /** 切换文件和暂存不提交模型。撤销到载入时的原文后保留原缓冲的同步标记。 */
    fun draft(file: String, edits: Map<String, String>): StudioDocument {
        val buffers = original.sources.toMutableMap()
        for ((name, value) in edits) {
            if (value != text(name)) buffers[name] = ThemeStudioSourceBuffer(originalText(name), value, pending = true)
        }
        return original.copy(sourceFile = file, sources = buffers)
    }

    /** 修复清单不能顺带启用另一份未同步的脚本。仅当原入口本身为空时，才必须同时修好入口。 */
    fun inputs(): Set<String> = if (archive.source.isBlank()) files else setOf("manifest.json")

    fun candidate(edits: Map<String, String>): ThemeScriptArchive = archive.copy(
        manifestText = edits.getValue("manifest.json"),
        source = if (archive.source.isBlank()) edits.getValue(archive.entry) else archive.source,
    )
}
