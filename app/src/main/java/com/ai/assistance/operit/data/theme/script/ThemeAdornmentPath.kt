package com.ai.assistance.operit.data.theme.script

import com.ai.assistance.operit.data.theme.script.authoring.ThemeContractException
import com.ai.assistance.operit.data.theme.script.authoring.ThemeJsonPath

/** 只描述局部矢量坐标，不持有平台画布。视口宽高与组件的 dp 尺寸彼此独立。 */
internal data class AdornmentPath(val data: String, val viewportWidth: Float, val viewportHeight: Float)

/**
 * 向量解析器会忽略部分残缺的参数，声明阶段先检查每组参数和弧线标志。
 * 将紧邻的标志、坐标和隐式重复命令展开为明确的路径数据。仅使用外层脚本和结果预算。
 */
internal class AdornmentPathReader(private val source: String, private val path: ThemeJsonPath) {
    private var cursor = 0

    private fun invalid(reason: String): Nothing = throw ThemeContractException(path, "$reason at pathData[$cursor]")

    private fun whitespace() {
        while (cursor < source.length && source[cursor].isWhitespace()) cursor++
    }

    private fun separator() {
        whitespace()
        if (source.getOrNull(cursor) == ',') {
            cursor++
            whitespace()
        }
    }

    private fun number(flag: Boolean, radius: Boolean): String {
        if (flag) {
            val value = source.getOrNull(cursor)
            if (value != '0' && value != '1') invalid("Arc flags must be 0 or 1")
            cursor++
            return value.toString()
        }
        val token = numeric.matchAt(source, cursor)?.value ?: invalid("Expected a coordinate")
        val value = token.toFloatOrNull()
        if (value == null || !value.isFinite()) invalid("Expected a finite coordinate")
        if (radius && value < 0f) invalid("Negative arc radius")
        cursor += token.length
        return value.toString()
    }

    fun read(): String = buildString {
        whitespace()
        if (source.getOrNull(cursor)?.uppercaseChar() != 'M') invalid("Expected initial M or m")
        while (cursor < source.length) {
            var command = source[cursor++]
            val code = command.uppercaseChar()
            val arity = when (code) {
                'M', 'L', 'T' -> 2
                'H', 'V' -> 1
                'C' -> 6
                'S', 'Q' -> 4
                'A' -> 7
                'Z' -> 0
                else -> invalid("Unknown path command '$command'")
            }
            whitespace()
            if (arity == 0) {
                append(command)
                continue
            }
            do {
                append(command)
                repeat(arity) { index ->
                    if (index > 0) separator()
                    append(' ').append(number(code == 'A' && index in 3..4, code == 'A' && index < 2))
                }
                // 同一移动命令的第二个坐标对起表示直线，不能再次开启子路径。
                if (command == 'M') command = 'L' else if (command == 'm') command = 'l'
                whitespace()
                if (cursor == source.length || source[cursor].isLetter()) break
                separator()
            } while (true)
        }
    }

    private companion object {
        val numeric = Regex("""[+-]?(?:[0-9]+(?:\.[0-9]*)?|\.[0-9]+)(?:[eE][+-]?[0-9]+)?""")
    }
}
