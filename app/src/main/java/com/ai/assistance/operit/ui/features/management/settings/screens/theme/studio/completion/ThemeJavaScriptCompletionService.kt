package com.ai.assistance.operit.ui.features.management.settings.screens.theme.studio.completion

import com.ai.assistance.operit.data.theme.script.AdornmentSource
import com.ai.assistance.operit.data.theme.script.authoring.ThemeSourceCapability
import com.ai.assistance.operit.ui.features.conversation.workspace.editor.completion.CompletionItem
import com.ai.assistance.operit.ui.features.conversation.workspace.editor.completion.CompletionItemKind
import com.ai.assistance.operit.ui.features.conversation.workspace.editor.completion.CompletionTextEdit

/** 主题脚本的嵌入式补全服务：词法、当前文件作用域和确定的成员，不实现 LSP 或模块类型检查。 */
internal class ThemeJavaScriptCompletionService(private val capabilities: () -> List<ThemeSourceCapability>) {
    private data class Candidate(val name: String, val detail: String, val kind: CompletionItemKind, val insertion: String = name)
    private sealed class Shape {
        data class Contract(val path: String) : Shape()
        object MessageBindings : Shape()
        data class Builtin(val name: String) : Shape()
        data class Literal(val index: Int) : Shape()
    }

    fun complete(source: String, position: Int): List<CompletionItem> {
        if (position !in 0..source.length) return emptyList()
        val lexing = ThemeJavaScriptLexing(source)
        if (!lexing.isCode(position)) return emptyList()
        val tokens = lexing.tokens
        if (tokens.any { it.kind == JsTokenKind.NUMBER && position > it.start && position <= it.end }) return emptyList()
        val current = tokens.firstOrNull {
            it.kind == JsTokenKind.IDENTIFIER && position > it.start && position <= it.end
        } ?: tokens.firstOrNull { it.kind == JsTokenKind.IDENTIFIER && position == it.start }
        val start = current?.start ?: position
        val end = current?.end ?: position
        val original = source.substring(start, end)
        // 词中点击以整个标识符作为约束，不能把 c|onst 当成只输入了 c。
        val prefix = if (position < end) original else source.substring(start, position)
        val previous = tokens.indexOfLast { it.end <= start }
        val index = ThemeJavaScriptSymbols(tokens, source)
        val visible = index.visible(position)
        val candidates = if (tokens.getOrNull(previous)?.text in setOf(".", "?.")) {
            val path = receiver(tokens, previous - 1)
            val shape = resolvePath(path, visible, index, position, 0)
            members(shape, index)
        } else {
            val locals = visible.filter { index.isAvailable(it, position) }.map {
                Candidate(it.name, if (it.parameter) "函数参数" else "当前作用域声明", it.kind)
            }
            val shadowed = visible.map { it.name }.toSet()
            val nodes = if (visible.any { it.messageBindings }) nodeKeys(index, previous, current) else emptyList()
            nodes + exportEntries(index, previous, current) + locals +
                keywords.filter { it !in shadowed }.map { Candidate(it, "JavaScript 关键字", CompletionItemKind.KEYWORD) } +
                globals.filter { it !in shadowed }.map { Candidate(it, "主题脚本可用的 JavaScript 对象", CompletionItemKind.VARIABLE) }
        }
        return candidates.asSequence()
            .filter { it.name.startsWith(prefix) && it.insertion != original }
            .distinctBy { it.name }
            .map { candidate ->
                val selection = start + candidate.insertion.length
                CompletionItem(candidate.name, candidate.insertion, candidate.detail, candidate.kind,
                    CompletionTextEdit(source, start, end, selection, selection))
            }.toList()
    }

    /** 只在附加组件返回数组或 children 数组的对象键位置补全，不把绑定当成普通 JS 对象。 */
    private fun nodeKeys(index: ThemeJavaScriptSymbols, previous: Int, current: JsToken?): List<Candidate> {
        val tokens = index.tokens
        fun token(at: Int) = tokens.getOrNull(at)?.text
        if (token(previous) !in setOf("{", ",") || token(previous + if (current == null) 1 else 2) !in setOf(null, "}", ",")) {
            return emptyList()
        }
        fun enclosing(from: Int): Int? {
            var at = from
            while (at >= 0) {
                when (token(at)) {
                    "}", "]", ")" -> at = index.pairs[at] ?: return null
                    "{", "[", "(" -> return at
                }
                at--
            }
            return null
        }
        val open = enclosing(previous) ?: return emptyList()
        if (token(open) != "{") return emptyList()
        val style = token(open - 1) == ":" && token(open - 2) == "style"
        val node = if (style) enclosing(open - 1) ?: return emptyList() else open
        val array = enclosing(node - 1) ?: return emptyList()
        if (token(node) != "{" || token(array) != "[") return emptyList()
        val child = token(array - 1) == ":" && token(array - 2) == "children"
        if (!child && token(array - 1) !in setOf("return", "=>")) return emptyList()
        val fields = literalMembers(node, index)
        val declared = if (style) literalMembers(open, index) else fields
        fun literal(key: String) = fields[key]?.let { tokens.getOrNull(it) }
            ?.takeIf { it.kind == JsTokenKind.STRING }?.text?.drop(1)?.dropLast(1)
        val kind = literal("type")
        val shape = literal("shape")
        return buildList {
            fun field(name: String, hint: String, value: String = "") {
                if (name !in declared) add(Candidate(name, hint, CompletionItemKind.PROPERTY, "$name: $value"))
            }
            if (style) {
                when (kind) {
                    "row", "column" -> {
                        if ("fillGradient" !in declared) field("fillColor", "容器填充色")
                        if ("fillColor" !in declared) field("fillGradient", "容器渐变")
                    }
                    "shape" -> {
                        if ("gradient" !in declared) field("color", "图形填充色")
                        if ("color" !in declared) field("gradient", "图形渐变")
                    }
                    "text" -> {
                        for (key in listOf("color", "weight", "fontSize", "letterSpacing", "fontStyle", "opacity")) field(key, "文字样式")
                        return@buildList
                    }
                    else -> return@buildList
                }
                if (kind != "shape" || shape == "rect") field("radius", "圆角半径 dp")
                field("strokeColor", "描边颜色")
                field("strokeWidth", "描边宽度 dp")
                field("opacity", "不透明度 0..1")
                return@buildList
            }
            field("id", "同级唯一的组件标识")
            field("type", if (child) "text、shape、row、column、spacer" else "text、shape、row、column")
            if (!child) {
                field("target", "userMessage、aiMessage、userAvatar、aiAvatar")
                field("position", "头像上下，消息还支持 innerSide、outerSide")
                field("alignment", "整个节点相对锚点的对齐方式")
                field("gap", "与锚点的间距 dp")
                field("offset", "整体偏移 dp", "{ x: 0, y: 0 }")
            }
            if (kind != "spacer") field("style", "组件样式", "{}")
            when (kind) {
                "row", "column" -> {
                    field("children", "同级组件数组", "[]")
                    field("alignItems", if (kind == "row") "top、center、bottom" else "start、center、end")
                    field("spacing", "可见子节点的间距 dp")
                    field("padding", "内边距 start、top、end、bottom", "{}")
                }
                "text" -> field("text", "文字、绑定或标签模板")
                "spacer" -> if (child) field("size", "沿排列方向占位 dp")
                "shape" -> {
                    field("shape", "rect、ellipse、circle、path")
                    if (shape == "circle") field("size", "直径 dp") else {
                        field("width", "宽度 dp；在 column 内可用 matchParent")
                        field("height", "高度 dp；在 row 内可用 matchParent")
                    }
                    if (shape == "path") {
                        field("pathData", "SVG 路径数据")
                        field("viewport", "局部坐标系", "{ width: 24, height: 24 }")
                    }
                }
            }
        }
    }

    private fun exportEntries(index: ThemeJavaScriptSymbols, previous: Int, current: JsToken?): List<Candidate> {
        val tokens = index.tokens
        if (tokens.getOrNull(previous)?.text !in setOf("{", ",")) return emptyList()
        val next = tokens.getOrNull(previous + if (current == null) 1 else 2)?.text
        if (next !in setOf(null, "}", ",")) return emptyList()
        val open = tokens.indices.firstOrNull { at ->
            at <= previous && tokens.getOrNull(at - 4)?.text == "module" &&
                tokens.getOrNull(at - 5)?.text !in setOf(".", "?.") &&
                tokens.getOrNull(at - 3)?.text == "." && tokens.getOrNull(at - 2)?.text == "exports" &&
                tokens.getOrNull(at - 1)?.text == "=" && tokens[at].text == "{" &&
                index.visible(tokens[at - 4].start).none { it.name == "module" } &&
                previous < (index.pairs[at] ?: tokens.size)
        } ?: return emptyList()
        val exports = literalMembers(open, index)
        if (isPropertyStart(index, open, previous) && "message" !in exports) {
            return listOf(Candidate("message", "消息正文与附加文字规则入口", CompletionItemKind.PROPERTY,
                "message: { textDecorators(context) { return []; } }"))
        }
        val message = exports["message"] ?: return emptyList()
        if (tokens.getOrNull(message)?.text != "{" || !isPropertyStart(index, message, previous)) return emptyList()
        val declared = literalMembers(message, index)
        return buildList {
            if ("textDecorators" !in declared) add(Candidate("textDecorators", "同步返回聊天正文装饰规则", CompletionItemKind.METHOD,
                "textDecorators(context) { return []; }"))
            if ("adornments" !in declared) add(Candidate("adornments", "同步返回消息附加组件树", CompletionItemKind.METHOD,
                "adornments(context, msg) { return []; }"))
        }
    }

    private fun isPropertyStart(index: ThemeJavaScriptSymbols, open: Int, previous: Int): Boolean {
        if (previous < open || previous >= (index.pairs[open] ?: index.tokens.size)) return false
        var at = open + 1
        while (at < previous) {
            val token = index.tokens[at]
            at = if (token.text in setOf("(", "[", "{")) (index.pairs[at] ?: return false) + 1 else at + 1
        }
        return at == previous || previous == open
    }

    private fun receiver(tokens: List<JsToken>, last: Int): List<String> {
        val result = mutableListOf<String>()
        var index = last
        while (index >= 0) {
            val token = tokens[index]
            if (token.kind != JsTokenKind.IDENTIFIER) return emptyList()
            result.add(0, token.text)
            if (tokens.getOrNull(index - 1)?.text !in setOf(".", "?.")) return result
            index -= 2
        }
        return emptyList()
    }

    private fun resolvePath(path: List<String>, visible: List<JsSymbol>, index: ThemeJavaScriptSymbols, position: Int, depth: Int): Shape? {
        if (path.isEmpty() || depth > 8) return null
        val root = path.first()
        val symbol = visible.firstOrNull { it.name == root }
        var shape: Shape? = when {
            symbol != null && !index.isAvailable(symbol, position) -> null
            pathWritten(root, symbol, path.drop(1), index, position) -> null
            symbol?.initializer != null -> if (initializedBefore(symbol, index, position)) infer(symbol.initializer, index, depth + 1) else null
            symbol?.messageBindings == true -> Shape.MessageBindings
            symbol != null -> if (symbol.themeContext) Shape.Contract("context") else null
            root == "context" -> Shape.Contract("context")
            root in staticObjects -> Shape.Builtin(root)
            else -> null
        }
        for (member in path.drop(1)) shape = property(shape, member, index, depth + 1)
        return shape
    }

    private fun initializedBefore(symbol: JsSymbol, index: ThemeJavaScriptSymbols, position: Int): Boolean {
        val initializer = symbol.initializer ?: return false
        val token = index.tokens.getOrNull(initializer) ?: return false
        // var 只提升名字，声明之后且已完成的初始化值才能参与成员推导。
        if (symbol.declarationStart >= position || token.start >= position) return false
        val end = when (token.text) {
            "[", "{" -> index.pairs[initializer]?.let { index.tokens[it].end } ?: return false
            else -> token.end
        }
        return end <= position
    }

    private fun pathWritten(root: String, symbol: JsSymbol?, path: List<String>, index: ThemeJavaScriptSymbols, position: Int): Boolean {
        val initialized = symbol?.initializer?.let { index.tokens.getOrNull(it)?.start } ?: symbol?.scope?.start ?: 0
        return index.tokens.indices.any { at ->
            val token = index.tokens[at]
            if (token.text != root || token.start <= initialized || token.start >= position ||
                index.tokens.getOrNull(at - 1)?.text in setOf(".", "?.") ||
                index.visible(token.start).firstOrNull { it.name == root } !== symbol) return@any false
            val written = mutableListOf<String?>()
            var next = at + 1
            while (next < index.tokens.size) {
                when (index.tokens[next].text) {
                    ".", "?." -> {
                        val member = index.tokens.getOrNull(next + 1) ?: return@any false
                        if (member.kind != JsTokenKind.IDENTIFIER) return@any false
                        written += member.text
                        next += 2
                    }
                    "[" -> {
                        val close = index.pairs[next] ?: return@any false
                        val key = index.tokens.getOrNull(next + 1)
                        // 明确的字符串键保留路径；动态下标可能改写任一同层成员。
                        written += if (close == next + 2 && key?.kind == JsTokenKind.STRING &&
                            key.text.first() != '`' && '\\' !in key.text) key.text.substring(1, key.text.length - 1) else null
                        next = close + 1
                    }
                    else -> break
                }
            }
            // 写入父路径只使该路径及其后代失效，兄弟成员仍使用自己的已知形状。
            if (written.size > path.size || written.indices.any { written[it] != null && written[it] != path[it] }) return@any false
            val operator = index.tokens.drop(next).take(4).joinToString("") { it.text }
            val prefix = index.tokens.getOrNull(at - 2)?.text.orEmpty() + index.tokens.getOrNull(at - 1)?.text.orEmpty()
            ((operator.startsWith("=") && !operator.startsWith("==") && !operator.startsWith("=>")) ||
                writeOperators.any { operator.startsWith(it) } || prefix in setOf("++", "--")) &&
                (index.tokens.getOrNull(next)?.start ?: position) < position
        }
    }

    private fun infer(at: Int, index: ThemeJavaScriptSymbols, depth: Int): Shape? {
        if (depth > 8) return null
        val token = index.tokens.getOrNull(at) ?: return null
        val after = index.pairs[at]?.takeIf { it > at }?.plus(1) ?: (at + 1)
        return when {
            token.text == "[" -> if (valueEnds(after, index)) Shape.Builtin("array") else null
            token.text == "{" -> if (valueEnds(after, index)) Shape.Literal(at) else null
            token.kind == JsTokenKind.STRING -> if (valueEnds(after, index)) Shape.Builtin("string") else null
            token.kind == JsTokenKind.NUMBER -> if (valueEnds(after, index)) Shape.Builtin("number") else null
            token.kind == JsTokenKind.IDENTIFIER -> {
                val path = mutableListOf(token.text)
                var next = at + 1
                while (index.tokens.getOrNull(next)?.text in setOf(".", "?.") && index.tokens.getOrNull(next + 1)?.kind == JsTokenKind.IDENTIFIER) {
                    path += index.tokens[next + 1].text
                    next += 2
                }
                // 调用或运算的返回类型未经推导，不冒充接收对象本身的类型。
                if (!valueEnds(next, index)) null
                else resolvePath(path, index.visible(token.start), index, token.start, depth + 1)
            }
            else -> null
        }
    }

    private fun valueEnds(at: Int, index: ThemeJavaScriptSymbols): Boolean =
        index.tokens.getOrNull(at)?.text in setOf(null, ",", ";", ")", "}", "in", "of") ||
            (index.lineBreakBefore(at) && index.tokens[at].kind == JsTokenKind.IDENTIFIER)

    private fun property(shape: Shape?, name: String, index: ThemeJavaScriptSymbols, depth: Int): Shape? = when (shape) {
        is Shape.Contract -> {
            val path = shape.path + "." + name
            if (capabilities().any { it.id == path }) Shape.Contract(path) else null
        }
        is Shape.Literal -> literalMembers(shape.index, index)[name]?.let { infer(it, index, depth + 1) }
        else -> null
    }

    private fun members(shape: Shape?, index: ThemeJavaScriptSymbols): List<Candidate> = when (shape) {
        is Shape.Contract -> {
            val parent = shape.path + "."
            capabilities().filter { field ->
                field.id.startsWith(parent) && field.id.removePrefix(parent).let {
                    '.' !in it && it != "*" && it != "[]"
                }
            }.map { Candidate(it.id.removePrefix(parent), it.detail, CompletionItemKind.PROPERTY) }
        }
        Shape.MessageBindings -> listOf(Candidate("text", "消息文字标签模板", CompletionItemKind.METHOD)) +
            AdornmentSource.entries.map { source ->
                val info = when {
                    source.time -> "时间绑定 (format, timeZone)"
                    source.states.isNotEmpty() -> "状态分支：" + source.states.joinToString()
                    else -> "只读消息展示绑定"
                }
                Candidate(source.wire, info, if (source.time || source.states.isNotEmpty()) CompletionItemKind.METHOD else CompletionItemKind.PROPERTY)
            }
        is Shape.Builtin -> builtinMembers.getValue(shape.name).map {
            Candidate(it, "JavaScript " + shape.name, if (it in valueProperties) CompletionItemKind.PROPERTY else CompletionItemKind.METHOD)
        }
        is Shape.Literal -> literalMembers(shape.index, index).keys.map { Candidate(it, "对象字面量属性", CompletionItemKind.PROPERTY) }
        null -> emptyList()
    }

    private fun literalMembers(open: Int, index: ThemeJavaScriptSymbols): Map<String, Int> {
        val result = linkedMapOf<String, Int>()
        val end = index.pairs[open] ?: index.tokens.size
        var at = open + 1
        while (at < end) {
            val key = index.tokens[at]
            if (key.kind == JsTokenKind.IDENTIFIER) {
                when (index.tokens.getOrNull(at + 1)?.text) {
                    ":" -> result[key.text] = at + 2
                    "(" -> result[key.text] = at + 1
                    ",", "}" -> result[key.text] = at
                }
            }
            // 跳过整个属性值，嵌套对象的字段不能串到父对象。
            at++
            while (at < end && index.tokens[at].text != ",") {
                at = index.pairs[at]?.takeIf { it > at }?.plus(1) ?: (at + 1)
            }
            if (at < end) at++
        }
        return result
    }

    companion object {
        private val writeOperators = setOf("+=", "-=", "*=", "/=", "%=", "**=", "<<=", ">>=", ">>>=", "&=", "|=", "^=", "&&=", "||=", "??=", "++", "--")
        private val keywords = listOf("async", "await", "break", "case", "catch", "class", "const", "continue", "debugger", "default", "delete", "do", "else", "extends", "false", "finally", "for", "function", "if", "in", "instanceof", "let", "new", "null", "of", "return", "static", "super", "switch", "this", "throw", "true", "try", "typeof", "undefined", "var", "void", "while", "yield")
        private val staticObjects = setOf("Math", "JSON", "Object", "Array", "Number", "String", "module")
        private val globals = listOf("context", "module", "exports", "Math", "JSON", "Object", "Array", "String", "Number", "Boolean", "RegExp", "Date", "Map", "Set", "parseInt", "parseFloat", "isNaN", "isFinite", "NaN", "Infinity")
        private val valueProperties = setOf("length", "PI", "E", "LN2", "LN10", "SQRT2", "EPSILON", "MAX_VALUE", "MIN_VALUE", "NaN", "POSITIVE_INFINITY", "NEGATIVE_INFINITY", "exports")
        // 这里只列 ECMAScript 标准成员，不添加浏览器 DOM、虚构主题 API 或未注入的宿主对象。
        private val builtinMembers = mapOf(
            "Math" to listOf("abs", "ceil", "floor", "round", "trunc", "min", "max", "pow", "sqrt", "random", "sign", "sin", "cos", "tan", "log", "exp", "PI", "E", "LN2", "LN10", "SQRT2"),
            "JSON" to listOf("parse", "stringify"),
            "Object" to listOf("keys", "values", "entries", "assign", "create", "freeze", "isFrozen", "getOwnPropertyNames", "getOwnPropertyDescriptor", "defineProperty", "fromEntries"),
            "Array" to listOf("isArray", "from", "of"),
            "Number" to listOf("isFinite", "isInteger", "isNaN", "isSafeInteger", "parseFloat", "parseInt", "EPSILON", "MAX_VALUE", "MIN_VALUE", "NaN", "POSITIVE_INFINITY", "NEGATIVE_INFINITY"),
            "String" to listOf("fromCharCode", "fromCodePoint", "raw"),
            "array" to listOf("length", "push", "pop", "shift", "unshift", "slice", "splice", "map", "filter", "reduce", "forEach", "find", "findIndex", "some", "every", "includes", "indexOf", "join", "concat", "sort", "reverse"),
            "string" to listOf("length", "charAt", "charCodeAt", "includes", "indexOf", "lastIndexOf", "startsWith", "endsWith", "slice", "substring", "split", "replace", "toLowerCase", "toUpperCase", "trim", "repeat"),
            "number" to listOf("toFixed", "toPrecision", "toString"),
            "module" to listOf("exports"),
        )
    }
}
