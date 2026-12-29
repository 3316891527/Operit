package com.ai.assistance.operit.core.extensions.toolpkg

import com.google.re2j.Pattern
import org.json.JSONArray
import org.json.JSONObject

/** 只处理展示用文本。使用线性正则引擎，限制程序、替换和输出，不能生成工具调用。 */
internal class ToolPkgTextProgram {
    private class Rule(val pattern: Pattern, val replacement: String, val all: Boolean, val kinds: List<String>, val trim: List<String>)
    private val rules = mutableListOf<Rule>()
    fun append(program: ToolPkgTextProgram) {
        require(rules.size + program.rules.size <= 128)
        rules.addAll(program.rules)
    }
    fun apply(kind: String, input: String): String {
        var text = input
        for (rule in rules) {
            if (kind !in rule.kinds) continue
            val match = rule.pattern.matcher(text)
            val out = StringBuilder()
            var last = 0
            while (match.find()) {
                require(match.start() < match.end())
                out.append(text, last, match.start())
                var remaining = LIMIT - out.length - rule.replacement.length
                val value = references.replace(rule.replacement) { token ->
                    val key = token.value.drop(1)
                    if (key == "$") "$" else {
                        val index = if (key.startsWith('<')) rule.pattern.namedGroups()[key.drop(1).dropLast(1)] else key.toIntOrNull()
                        var capture = if (index != null && index in 0..match.groupCount()) match.group(index).orEmpty() else ""
                        rule.trim.forEach { capture = capture.replace(it, "") }
                        remaining -= capture.length
                        require(remaining >= 0)
                        capture
                    }
                }
                require(out.length + value.length <= LIMIT)
                out.append(value)
                last = match.end()
                if (!rule.all) break
            }
            if (last > 0) {
                require(out.length + text.length - last <= LIMIT)
                text = out.append(text, last, text.length).toString()
            }
        }
        return text
    }
    companion object {
        private const val LIMIT = 2_000_000
        private val references = Regex("\\$(?:\\$|[0-9]+|<[^>]+>)")
        private fun JSONArray.strings(): List<String> = List(length()) { getString(it) }
        fun compileBatch(batch: JSONObject, size: Int): List<ToolPkgTextProgram> {
            val programs = batch.getJSONArray("programs")
            val indexes = batch.getJSONArray("messagePrograms")
            require(indexes.length() == size && programs.length() <= 256)
            val compiled = List(programs.length()) { i ->
                val items = programs.getJSONObject(i).getJSONArray("rules")
                require(items.length() <= 64)
                val program = ToolPkgTextProgram()
                for (j in 0 until items.length()) {
                    val item = items.getJSONObject(j)
                    val kinds = item.getJSONArray("kinds").strings()
                    require(kinds.isNotEmpty() && kinds.all { it == "markdown" || it == "thinking" })
                    val flags = item.getString("flags")
                    require(flags.all { it in "guims" } && flags.toSet().size == flags.length)
                    val mask = (if ('i' in flags) Pattern.CASE_INSENSITIVE else 0) or
                        (if ('s' in flags) Pattern.DOTALL else 0) or (if ('m' in flags) Pattern.MULTILINE else 0)
                    val source = item.getString("pattern")
                    val replacement = item.getString("replacement")
                    val trims = item.getJSONArray("trimStrings").strings()
                    require(source.length <= 2048 && replacement.length <= 4096 && trims.size <= 32)
                    val pattern = Pattern.compile(source, mask)
                    require(pattern.programSize() <= 8192 && !pattern.matcher("").find())
                    program.rules += Rule(pattern, replacement, 'g' in flags, kinds, trims)
                }
                program
            }
            return List(size) { compiled[indexes.getInt(it)] }
        }
    }
}
