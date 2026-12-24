package com.ai.assistance.operit.ui.common.a2ui

import java.net.URI
import java.security.MessageDigest
import kotlinx.serialization.json.*

/** 校验卡片结构与行为，重复模板展开后按原生渲染器的契约再次检查。 */
internal object A2uiProtocol {
    const val CATALOG = "https://operit.ai/a2ui/catalog/v1"
    const val MAX_STATE = 32_768
    const val MARKER = "_operit_ready"
    val actions = setOf("local_action", "ai_submit", "tool_action", "open_url", "copy")
    val components = setOf(
        "Text", "Icon", "Html", "Row", "Column", "Card", "Divider", "Button", "List",
        "TextField", "CheckBox", "ChoicePicker", "Slider",
        "Heading", "Header", "InfoRow", "Display", "Badge", "Grid", "Stack", "Layer", "Progress", "Table", "TableRow", "Code", "Switch",
        "Panel", "Scroll", "Popover", "Vector", "Repeat", "Frame", "Pressable", "Tooltip", "Stepper", "Formula", "Flow",
        "RadioGroup", "Select", "DatePicker", "TextArea", "Form", "Expandable",
        "Segmented", "Tabs", "Carousel", "Conditional", "Chart", "RichText",
        "Image", "Video", "Audio", "Link", "File", "Product", "Place", "Map", "Draft",
    )
    private val idPattern = Regex("[A-Za-z0-9_-]{1,80}")
    private val json = Json { isLenient = false }

    data class Batch(
        val lines: List<String>,
        val surfaceIds: Set<String>,
        val complete: Boolean,
        val componentsBySurface: Map<String, Map<String, JsonObject>>,
    )

    fun fingerprint(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
            .joinToString("") { "%02x".format(it) }

    /** 与渲染端共用校验逻辑，不执行渲染、持久化或操作。 */
    fun validationReport(source: String): JsonObject = try {
        val batch = parse(source, true)
        buildJsonObject {
            put("valid", true)
            put("surfaces", batch.surfaceIds.size)
            put("message", "Protocol checks passed. This does not verify visual layout or arithmetic intent.")
        }
    } catch (e: Exception) {
        val line = diagnosticLine(e)
        val code = diagnosticCode(e)
        val column = if (code == "invalid_json") generateSequence<Throwable>(e) { it.cause }
            .take(8).filterIsInstance<kotlinx.serialization.SerializationException>()
            .mapNotNull { Regex("\\boffset (\\d+)").find(it.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull() }
            .firstOrNull()?.plus(1) else null
        val reason = if (code == "invalid_json")
            "Check closing braces, brackets, commas and quotes. Nested initial data is supported."
        else safeDiagnosticReason(e)
        buildJsonObject {
            put("valid", false)
            line?.let { put("line", it) }
            column?.let { put("column", it) }
            put("code", code)
            put("message", buildString {
                append(code)
                line?.let { append(" at line $it") }
                column?.let { append(", column $it") }
                append(": $reason")
            })
        }
    }

    // Only relay our fixed diagnostics, never parser excerpts or arbitrary model text.
    private fun safeDiagnosticReason(error: Exception): String {
        generateSequence<Throwable>(error) { it.cause }.take(8)
            .filterIsInstance<CardRendererSchema.Failure>().firstOrNull()?.let {
                return "Renderer schema mismatch: ${it.component}.${it.field}. Query a2ui_catalog."
            }
        val known = setOf(
            "Expected A2UI v0.9", "Card processing exhausted the thread stack",
            "Expected one A2UI event per line", "Invalid surface ID", "Unsupported catalog",
            "Duplicate or too many surfaces", "Use the app theme", "Create the surface first",
            "Invalid or duplicate component ID", "Unsupported component",
            "Initial data must not contain function calls", "Data model too large", "Unknown surface",
            "Unsupported A2UI event", "Missing root component", "Functions cannot change component structure",
            "Invalid weight", "Invalid slider range", "Invalid slider steps", "Grid columns must be 1 to 4",
            "Grid spans require explicit columns and one integer span per child",
            "Row weights need one integer 0..12 per child and at least one positive weight",
            "Use static child IDs", "Duplicate children", "Only event actions are allowed",
            "Unsupported action", "Table too large", "Invalid table rows", "Cyclic components",
            "Invalid data path", "Reserved or array-index data path",
            "Unsupported expression or reserved field",
            "Unsupported function property", "Unsupported local function", "Function args must be an object",
            "Invalid function arguments", "Incorrect return type", "Decimal places must be 0 to 6",
            "Unknown calculator key",
            "Invalid style token", "Style tokens must be literal", "Invalid layout size", "Invalid layout boolean",
            "Scroll needs a bounded height", "Vector needs a short accessibility label", "Vector needs 1-64 shapes",
            "Invalid vector shape", "Unsupported vector shape", "Unknown vector property", "Invalid vector tone",
            "Invalid vector fill", "Vector shape outside viewport", "Invalid vector points", "Invalid vector point count",
            "Invalid vector point", "Invalid vector text",
            "Popovers cannot be nested", "Invalid Popover trigger", "Invalid layout children",
            "Layer must be a direct Stack child", "TableRow must be a direct Table child",
            "Table requires exactly one of rows or children", "Table children must be matching TableRow components",
            "Popover trigger must be display-only",
            "Invalid date bounds", "Invalid or unsupported formula", "Invalid table column widths",
            "minLines must not exceed maxLines", "Invalid step index",
            "Repeat cannot be nested", "Repeat exceeds maxItems", "Repeat items must be an array",
            "Repeat items must be objects", "Repeat keys must be unique nonempty strings",
            "item is only available inside Repeat templates",
            "Html html must be a literal string", "Html css must be a literal string",
            "HTML cannot be empty",
            "Unsupported Html tag; use offline HTML/CSS without scripts, frames, images or links",
            "Unsupported Html attribute; event handlers and resource URLs are not supported",
            "Html inputs support only radio/checkbox visual toggles; use native fields for user data",
            "Use at most four Html visuals per card",
        )
        return generateSequence<Throwable>(error) { it.cause }.take(8)
            .mapNotNull { it.message?.takeIf(known::contains) }.firstOrNull()
            ?: "Invalid field type or missing required field/reference. Query a2ui_catalog and submit the complete document."
    }

    fun diagnosticLine(error: Exception): Int? =
        Regex("^Line (\\d+):").find(error.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull()

    fun diagnosticCode(error: Exception): String =
        if (generateSequence<Throwable>(error) { it.cause }.take(8).any { it is kotlinx.serialization.SerializationException })
            "invalid_json" else "invalid_card"

    // 第三方 JSON 编解码器可能使用线程栈。实际栈耗尽时只报告本卡失败，不预估深度。
    fun parse(source: String, closed: Boolean): Batch = try {
        parseDocument(source, closed)
    } catch (e: StackOverflowError) {
        throw IllegalArgumentException("Card processing exhausted the thread stack", e)
    }

    private fun parseDocument(source: String, closed: Boolean): Batch {
        val lines = source.lines().toMutableList()
        if (!closed && !source.endsWith('\n')) lines.removeLastOrNull()
        val completeLines = lines.filter { it.isNotBlank() }
        val surfaces = linkedMapOf<String, MutableMap<String, JsonObject>>()
        lines.withIndex().filter { it.value.isNotBlank() }.forEach { (index, line) ->
            try {
            val event = json.parseToJsonElement(line).jsonObject
            require(event["version"]?.jsonPrimitive?.content == "v0.9") { "Expected A2UI v0.9" }
            require(event.size == 2) { "Expected one A2UI event per line" }
            val kind = event.keys.single { it != "version" }
            val body = event[kind]!!.jsonObject
            val surfaceId = body["surfaceId"]?.jsonPrimitive?.content.orEmpty()
            require(idPattern.matches(surfaceId)) { "Invalid surface ID" }
            checkValue(body)
            when (kind) {
                "createSurface" -> {
                    require(body["catalogId"]?.jsonPrimitive?.content == CATALOG) { "Unsupported catalog" }
                    require(surfaceId !in surfaces && surfaces.size < 4) { "Duplicate or too many surfaces" }
                    require(body["theme"] == null) { "Use the app theme" }
                    surfaces[surfaceId] = linkedMapOf()
                }
                "updateComponents" -> {
                    val graph = requireNotNull(surfaces[surfaceId]) { "Create the surface first" }
                    val updates = body["components"]!!.jsonArray
                    val ids = mutableSetOf<String>()
                    updates.forEach { item ->
                        val component = item.jsonObject
                        require(!component.toString().contains(CardRowState.ROOT)) { "Reserved row state" }
                        val id = component["id"]?.jsonPrimitive?.content.orEmpty()
                        require(idPattern.matches(id) && ids.add(id)) { "Invalid or duplicate component ID" }
                        require(component["component"]?.jsonPrimitive?.content in components) {
                            "Unsupported component"
                        }
                        validateComponent(component)
                        graph[id] = component
                    }
                    validateGraph(graph, requireReferences = false)
                }
                "updateDataModel" -> {
                    require(!containsCall(body)) { "Initial data must not contain function calls" }
                    require(surfaceId in surfaces) { "Create the surface first" }
                    validatePath(body["path"]?.jsonPrimitive?.content ?: "/")
                    require(!body.toString().contains(CardRowState.ROOT)) { "Reserved row state" }
                    require(body["value"].toString().length <= MAX_STATE) { "Data model too large" }
                }
                "deleteSurface" -> require(surfaces.remove(surfaceId) != null) { "Unknown surface" }
                else -> error("Unsupported A2UI event")
            }
            } catch (e: Exception) {
                // Keep the line number for diagnostics without copying model output into logs.
                throw IllegalArgumentException("Line ${index + 1}: ${e.message?.take(160)}", e)
            }
        }
        if (closed) surfaces.forEach { (surface, graph) ->
            val it = graph
            require("root" in it) { "Missing root component" }
            validateGraph(it, requireReferences = true)
            val data = CardRowState.prepare(it, CardRepeat.initialData(completeLines, surface), CardLiveStore.isLive(surface))
            validateExpanded(CardRepeat.expand(it, data), data, strictInitial = true)
        }
        return Batch(completeLines, surfaces.keys.toSet(), closed, surfaces.mapValues { it.value.toMap() })
    }

    private fun validateComponent(c: JsonObject, validateDisplay: Boolean = true) {
        val kind = c["component"]?.jsonPrimitive?.content.orEmpty()
        c.forEach { (key, value) ->
            value.visitObjects { obj ->
                if ("event_value" in obj) require(key == "onChange" && obj.keys == setOf("event_value") &&
                    (obj["event_value"] as? JsonPrimitive)?.content in setOf("value", "previous", "index")) {
                    "event_value is only available in onChange context"
                }
            }
        }
        CardAuthoringCatalog.enums.forEach { (key, allowed) ->
            if (key.substringBefore('.') == kind) c[key.substringAfter('.')]?.let { value ->
                if (value is JsonPrimitive) require(value.isString && value.content in allowed) { "Invalid style token" }
                else require(!CardAuthoringCatalog.isStatic(kind, key.substringAfter('.'))) { "Style tokens must be literal" }
            }
        }
        CardAuthoringCatalog.ranges.forEach { (key, range) ->
            if (key.substringBefore('.') == kind) c[key.substringAfter('.')]?.let {
                require(it is JsonPrimitive && !it.isString && it.intOrNull in range) { "Invalid layout size" }
            }
        }
        if (kind == "Vector") CardVectorData.validateDefinition(c)
        if (kind == "Html") CardHtmlDocument.validateDefinition(c)
        if (kind == "Row") c["weights"]?.let { weights ->
            val refs = c["children"] as? JsonArray
            require("child" !in c && weights is JsonArray && refs != null && weights.size == refs.size &&
                weights.all { it is JsonPrimitive && !it.isString && it.intOrNull in 0..12 } &&
                weights.any { it.jsonPrimitive.int > 0 }) {
                "Row weights need one integer 0..12 per child and at least one positive weight"
            }
        }
        if (kind == "TextArea") require(
            (c["minLines"]?.jsonPrimitive?.int ?: 3) <= (c["maxLines"]?.jsonPrimitive?.int ?: 8)
        ) { "minLines must not exceed maxLines" }
        if (validateDisplay && kind == "Formula" && c["text"] is JsonPrimitive)
            require(validCardFormula(c.getValue("text").jsonPrimitive.content)) { "Invalid or unsupported formula" }
        if (validateDisplay && kind == "DatePicker" && listOf("minDate", "maxDate").all { c[it] == null || c[it] is JsonPrimitive })
            require(cardDateBounds(c["minDate"]?.jsonPrimitive?.content.orEmpty(),
                c["maxDate"]?.jsonPrimitive?.content.orEmpty()) != null) { "Invalid date bounds" }
        if (kind == "Frame") {
            fun n(key: String, fallback: Double) = c[key]?.jsonPrimitive?.double ?: fallback
            require(n("minWidth", 0.0) <= n("maxWidth", 960.0) &&
                n("minHeight", 0.0) <= n("maxHeight", 480.0)) { "Invalid layout size" }
            c["aspectRatio"]?.let {
                require(it is JsonPrimitive && !it.isString && it.doubleOrNull?.let { ratio -> ratio in 0.25..4.0 } == true) { "Invalid layout size" }
            }
        }
        for (key in listOf("wrap", "border")) c[key]?.let {
            require(it is JsonPrimitive && !it.isString && it.booleanOrNull != null) { "Invalid layout boolean" }
        }
        if (kind == "Scroll") require(c.containsKey("maxHeight")) { "Scroll needs a bounded height" }
        c.forEach { (key, value) ->
            if (key in setOf("id", "component", "child", "children", "trigger", "weight", "min", "max", "type", "columnCount", "columnSpans", "steps")) {
                require(!containsCall(value)) { "Functions cannot change component structure" }
            }
        }
        c["weight"]?.jsonPrimitive?.double?.let {
            require(it.isFinite() && it > 0 && it <= 100) { "Invalid weight" }
        }
        if (c["component"]?.jsonPrimitive?.content == "Slider") {
            val min = c["min"]?.jsonPrimitive?.double ?: 0.0
            val max = c["max"]?.jsonPrimitive?.double ?: 100.0
            require(min.isFinite() && max.isFinite() && min >= -1_000_000 &&
                max <= 1_000_000 && max > min) { "Invalid slider range" }
            c["steps"]?.let { require((it as? JsonPrimitive)?.intOrNull in 0..999) { "Invalid slider steps" } }
        }
        if (c["component"]?.jsonPrimitive?.content == "Grid") c["columnCount"]?.let {
            require((it as? JsonPrimitive)?.intOrNull in 1..4) { "Grid columns must be 1 to 4" }
        }
        if (c["component"]?.jsonPrimitive?.content == "Grid") c["columnSpans"]?.let { spans ->
            val count = (c["columnCount"] as? JsonPrimitive)?.intOrNull
            val refs = c["children"] as? JsonArray
            require(count != null && count in 1..4 && refs != null && spans is JsonArray &&
                spans.size == refs.size && spans.all {
                    it is JsonPrimitive && !it.isString && it.intOrNull in 1..count
                }) { "Grid spans require explicit columns and one integer span per child" }
        }
        c["children"]?.let {
            require(it is JsonArray && it.all { child -> child is JsonPrimitive && child.isString }) {
                "Use static child IDs"
            }
            require(it.distinct().size == it.size) { "Duplicate children" }
        }
        // 入口是引用，不是可以在运行时切换目标的动态字符串。
        c["trigger"]?.let {
            require(kind == "Popover" && it is JsonPrimitive && it.isString && idPattern.matches(it.content) &&
                c["child"] is JsonPrimitive && c["child"]!!.jsonPrimitive.isString && "label" in c && "children" !in c) {
                "Invalid Popover trigger"
            }
        }
        when (kind) {
            "Stack", "TableRow" -> require("children" in c && "child" !in c) { "Invalid layout children" }
            "Layer" -> require(c["child"] is JsonPrimitive && c["child"]!!.jsonPrimitive.isString &&
                "align" in c && "children" !in c) { "Invalid layout children" }
        }
        c["action"]?.jsonObject?.let {
            require(it.keys == setOf("event")) { "Only event actions are allowed" }
            require(it["event"]!!.jsonObject["name"]?.jsonPrimitive?.content in actions) { "Unsupported action" }
        }
        c["onChange"]?.let { action ->
            require(kind in CardAuthoringCatalog.changeComponents && action is JsonObject &&
                action.keys == setOf("event") &&
                (action["event"] as? JsonObject)?.get("name")?.jsonPrimitive?.content == "local_action") {
                "onChange only supports local_action"
            }
        }
        if (c["component"]?.jsonPrimitive?.content == "Table") {
            require(("rows" in c) != ("children" in c) && "child" !in c) { "Table requires exactly one of rows or children" }
            c["children"]?.let { require(it.jsonArray.size <= 32) { "Invalid table rows" } }
            val columns = c["columns"]!!.jsonArray
            require(columns.size in 1..8) { "Table too large" }
            c["columnWidths"]?.let { widths ->
                require(widths is JsonArray && widths.size == columns.size &&
                    widths.all { it is JsonPrimitive && !it.isString && it.intOrNull in 64..480 }) { "Invalid table column widths" }
            }
            // Bindings and calculations may occur in each cell or return whole rows.
            // Validate scalar cells after evaluation in validateExpanded, just like Chart
            // validates its evaluated series; inspecting raw expression objects rejects
            // otherwise valid tables before their initial data can be applied.
            (c["rows"] as? JsonArray)?.let { rows ->
                require(rows.size <= 32) { "Invalid table rows" }
            }
        }
    }

    private fun containsItem(value: JsonElement): Boolean {
        value.visitObjects { if ("item" in it || "item_state" in it) return true }
        return false
    }

    fun validateExpanded(graph: Map<String, JsonObject>, data: JsonObject) = validateExpanded(graph, data, false)

    fun validateExpanded(graph: Map<String, JsonObject>, data: JsonObject, strictInitial: Boolean) {
        graph.values.forEach { c ->
            checkValue(c)
            require(!containsItem(c)) { "item is only available inside Repeat templates" }
            validateComponent(c, validateDisplay = strictInitial)
            val kind = c.getValue("component").jsonPrimitive.content
            if (kind == "Vector") CardVectorData.parse(CardRepeat.evaluate(c, data).jsonObject)
            if (strictInitial && kind in setOf("DatePicker", "Formula"))
                validateComponent(CardRepeat.evaluate(c, data).jsonObject)
            if (kind == "Stepper") {
                val labels = CardRepeat.evaluate(c.getValue("labels"), data).jsonArray
                val current = CardRepeat.evaluate(c.getValue("current"), data).jsonPrimitive.double
                require(labels.size in 1..32 && current % 1.0 == 0.0 && current >= 0 && current < labels.size) { "Invalid step index" }
            }
            if (kind == "Chart") {
                val labels = c["labels"]?.let { CardRepeat.evaluate(it, data).jsonArray.map { v -> v.jsonPrimitive.content } }.orEmpty()
                cardChartSeries(A2uiProtocol.toValue(CardRepeat.evaluate(c.getValue("series"), data)), labels,
                    c.getValue("type").jsonPrimitive.content)
            }
            if (kind == "Map") cardMapMarkers(A2uiProtocol.toValue(CardRepeat.evaluate(c.getValue("markers"), data)))
            if (kind == "Flow") cardFlowSteps(A2uiProtocol.toValue(CardRepeat.evaluate(c.getValue("steps"), data)))
            if (kind == "Table" && "rows" in c) {
                val rows = CardRepeat.evaluate(c.getValue("rows"), data).jsonArray
                val count = c.getValue("columns").jsonArray.size
                require(rows.size <= 32 && rows.all { row ->
                    row is JsonArray && row.size == count && row.all { it is JsonPrimitive }
                }) { "Invalid table rows" }
            }
            CardAuthoringCatalog.components.getValue(kind).forEach { field ->
                if (field.type in setOf("child", "children", "action")) return@forEach
                val raw = c[field.name] ?: return@forEach
                val v = CardRepeat.evaluate(raw, data)
                if (field.name in setOf("labels", "columns", "options") && v is JsonArray)
                    require(v.all { it is JsonPrimitive && it.isString }) { "Invalid repeated string array" }
                require(when(field.type) {
                    "string" -> v is JsonPrimitive && v.isString
                    "number" -> v is JsonPrimitive && !v.isString && v.doubleOrNull?.isFinite() == true
                    "boolean" -> v is JsonPrimitive && !v.isString && v.booleanOrNull != null
                    "array" -> v is JsonArray
                    else -> false
                }) { "Invalid repeated ${field.name} value" }
            }
        }
        validateGraph(graph, true)
        // Also used by prepare_card: passing our protocol checks must not mask a
        // component payload that AndroidX will reject when the card is displayed.
        CardRendererSchema.validate(graph)
    }

    fun references(c: JsonObject): List<String> =
        c["children"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty() +
            listOfNotNull(c["child"]?.jsonPrimitive?.content, c["trigger"]?.jsonPrimitive?.content)

    private fun validateGraph(graph: Map<String, JsonObject>, requireReferences: Boolean) {
        // 自底向上汇总子树。共享子图只分析一次，WebView 实例仍按每条引用边累计。
        data class Summary(val html: Int, val popover: Boolean, val displayOnly: Boolean)
        val displayTypes = setOf("Text", "Icon", "Heading", "Header", "InfoRow", "Display", "Badge", "Progress",
            "Divider", "Code", "Vector", "Flow", "Row", "Column", "Grid", "Stack", "Layer", "Frame", "Panel", "Card", "Conditional", "List")
        val completed = mutableMapOf<String, Summary>()
        val active = mutableSetOf<String>()
        val visit = DeepRecursiveFunction<String, Summary> { id ->
            completed[id]?.let { return@DeepRecursiveFunction it }
            val node = graph[id]
            if (node == null) {
                require(!requireReferences) { "Missing child: $id" }
                return@DeepRecursiveFunction Summary(0, false, true)
            }
            require(active.add(id)) { "Cyclic components" }
            val kind = node.getValue("component").jsonPrimitive.content
            if (id == "root") {
                require(kind != "Layer") { "Layer must be a direct Stack child" }
                require(kind != "TableRow") { "TableRow must be a direct Table child" }
            }
            var html = if (kind == "Html") 1 else 0
            var popover = kind == "Popover"
            var displayOnly = kind in displayTypes
            references(node).forEach { childId ->
                val child = callRecursive(childId)
                // 共享子树命中缓存时，仍逐边检查父子关系和入口权限。
                graph[childId]?.let { target ->
                    val childKind = target.getValue("component").jsonPrimitive.content
                    if (childKind == "Layer") require(kind == "Stack") { "Layer must be a direct Stack child" }
                    if (childKind == "TableRow") require(kind == "Table") { "TableRow must be a direct Table child" }
                    if (kind == "Table") require(childKind == "TableRow" &&
                        target.getValue("children").jsonArray.size == node.getValue("columns").jsonArray.size) {
                        "Table children must be matching TableRow components"
                    }
                }
                if (node["trigger"]?.jsonPrimitive?.content == childId) require(child.displayOnly) {
                    "Popover trigger must be display-only"
                }
                html += child.html
                require(html <= 4) { "Use at most four Html visuals per card" }
                require(kind != "Popover" || !child.popover) { "Popovers cannot be nested" }
                require(kind != "Pressable" || child.displayOnly) { "Pressable content must not contain interactive controls" }
                popover = popover || child.popover
                displayOnly = displayOnly && child.displayOnly
            }
            active.remove(id)
            Summary(html, popover, displayOnly).also { completed[id] = it }
        }
        graph.keys.forEach { if (it !in completed) visit(it) }
    }

    fun validatePath(path: String) {
        require(path.startsWith("/") && path.length <= 256) { "Invalid data path" }
        require(path.split('/').none { it == MARKER || it.all(Char::isDigit) && it.isNotEmpty() }) {
            "Reserved or array-index data path"
        }
    }

    private fun containsCall(value: JsonElement): Boolean {
        value.visitObjects { if ("call" in it) return true }
        return false
    }

    private fun checkValue(value: JsonElement) {
        value.visitObjects { obj ->
            if ("call" in obj) CardFunctions.validate(obj)
            obj.forEach { (key, child) ->
                require(key.length <= 256 && key !in setOf(MARKER, "validationRegexp", "callableFrom")) {
                    "Unsupported expression or reserved field"
                }
                if (key == "path") validatePath(child.jsonPrimitive.content)
            }
        }
    }

    fun safeUrl(text: String): Boolean = runCatching {
        val uri = URI(text)
        text.length <= 2048 && uri.scheme in setOf("https", "http") &&
            !uri.host.isNullOrBlank() && uri.userInfo == null
    }.getOrDefault(false)

    fun toJson(value: Any?): JsonElement {
        // 只拒绝当前路径上的循环，允许多个字段引用同一份正常数据。
        if (value !is List<*> && value !is Map<*, *>) return scalar(value)
        val active = java.util.IdentityHashMap<Any, Boolean>()
        val convert = DeepRecursiveFunction<Any?, JsonElement> { item ->
            when (item) {
                is Map<*, *> -> {
                    require(active.put(item, true) == null) { "Cyclic state" }
                    val fields = item.entries.associate { (key, child) ->
                        require(key is String && key.length <= 256)
                        key to callRecursive(child)
                    }
                    active.remove(item)
                    JsonObject(fields)
                }
                is List<*> -> {
                    require(active.put(item, true) == null) { "Cyclic state" }
                    val items = item.map { callRecursive(it) }
                    active.remove(item)
                    JsonArray(items)
                }
                else -> scalar(item)
            }
        }
        return convert(value)
    }

    private fun scalar(value: Any?): JsonPrimitive = when (value) {
        null -> JsonNull
        is String -> JsonPrimitive(value)
        is Boolean -> JsonPrimitive(value)
        is Number -> { require(value.toDouble().isFinite()); JsonPrimitive(value) }
        else -> error("Unsupported state value")
    }

    fun toValue(value: JsonElement): Any? = decode(value)
    private val decode = DeepRecursiveFunction<JsonElement, Any?> { value ->
        when (value) {
            is JsonObject -> value.mapValues { callRecursive(it.value) }
            is JsonArray -> value.map { callRecursive(it) }
            JsonNull -> null
            is JsonPrimitive -> if (value.isString) value.content
                else value.booleanOrNull ?: value.longOrNull ?: value.double
        }
    }
}

/** 统一遍历嵌套表达式、事件和行模板；标量只由所属字段校验。 */
internal inline fun JsonElement.visitObjects(block: (JsonObject) -> Unit) {
    if (this is JsonPrimitive) return
    val pending = ArrayDeque<JsonElement>()
    pending.addLast(this)
    while (pending.isNotEmpty()) {
        when (val value = pending.removeLast()) {
            is JsonObject -> {
                block(value)
                value.values.forEach { if (it !is JsonPrimitive) pending.addLast(it) }
            }
            is JsonArray -> value.forEach { if (it !is JsonPrimitive) pending.addLast(it) }
            is JsonPrimitive -> Unit
        }
    }
}
