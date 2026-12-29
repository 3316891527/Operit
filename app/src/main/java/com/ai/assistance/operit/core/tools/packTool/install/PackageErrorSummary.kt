package com.ai.assistance.operit.core.tools.packTool.install

private val exceptionPrefix = Regex("""^[\w$.]*(?:Exception|Error|Throwable)\s*:\s*""")
private val packageSourcePrefix = Regex("""^(?:/|content://|[A-Za-z]:[\\/])[^\r\n]*?\.(?:toolpkg|js|ts|hjson)(?:\.pending)?\s*:\s*""", RegexOption.IGNORE_CASE)
private val scriptLocation = Regex("""^[^:]*?\.js:\s+(?=[\w$.]+(?:Exception|Error):)""")
private val privateSource = Regex("""/(?:data/(?:user(?:_de)?/\d+|data)|storage/emulated/\d+/Android/data)/[^\r\n:]*?/([^/:\s]+\.(?:toolpkg|js|ts|hjson))\b""", RegexOption.IGNORE_CASE)
private val serialType = Regex("""\s+for type with serial name '[^']+'""")
private val stackLine = Regex("""^(?:at\s+\S+\(.*|Suppressed:.*|\.\.\.\s+\d+\s+more|[\w$.]+(?:Exception|Error))$""")

/** 只在展示边界剥离宿主包装、来源行和堆栈。保留原始错误语言和插件内相对路径。 */
internal fun packageErrorSummary(raw: String?): String? {
    for (line in raw.orEmpty().lineSequence()) {
        var text = line.trim()
        if (text.isEmpty() || stackLine.matches(text)) continue
        // 限制拆解层数，避免异常输入导致反复扫描长行。
        for (level in 0 until 8) {
            val next = text.removePrefix("Error importing package:")
                .removePrefix("Failed to load ToolPkg:")
                .removePrefix("Caused by:")
                .trimStart()
                .replaceFirst(packageSourcePrefix, "")
                .replaceFirst(scriptLocation, "")
                .replaceFirst(exceptionPrefix, "")
                .trimStart()
            if (next == text) break
            text = next
        }
        if (text.isEmpty() || text == "null" || text.startsWith("Source: ") || stackLine.matches(text)) continue
        return text.replaceFirst(serialType, "").replace(privateSource) { it.groupValues[1] }
    }
    return null
}
