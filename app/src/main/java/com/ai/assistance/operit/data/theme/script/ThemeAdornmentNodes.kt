package com.ai.assistance.operit.data.theme.script

import com.ai.assistance.operit.data.theme.script.authoring.ThemeContractException
import com.ai.assistance.operit.data.theme.script.authoring.ThemeJsonPath
import com.ai.assistance.operit.data.theme.script.authoring.ThemeSourceSchema
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.floatOrNull

/** 根节点单独持有锚点。模板与可见树共用结构，绑定前后的文字值具有不同类型。 */
internal sealed interface AdornmentItem<out T> { val id: String }
internal typealias AdornmentTemplate = AdornmentItem<List<AdornmentPart>>

internal data class AdornmentText<out T>(
    override val id: String, val style: AdornmentStyle, val value: T,
) : AdornmentItem<T>

internal data class AdornmentGroup<out T>(
    override val id: String,
    val row: Boolean,
    val spacing: Float,
    val alignItems: String,
    val padding: ThemeScriptInsets,
    val paint: AdornmentPaint,
    val children: List<AdornmentItem<T>>,
) : AdornmentItem<T>

internal data class AdornmentSpace(override val id: String, val size: Float) : AdornmentItem<Nothing>

internal data class AdornmentPaint(
    val fill: String?, val gradient: ThemeGradient?, val stroke: String?, val strokeWidth: Float,
    val radius: Float, val opacity: Float,
)

internal enum class AdornmentGeometry(val wire: String) {
    Rect("rect"), Ellipse("ellipse"), Circle("circle"), Path("path"),
}

/** 仅在明确声明 matchParent 的交叉轴上允许尺寸为空，主轴始终有确定的 dp 值。 */
internal data class AdornmentGraphic(
    override val id: String,
    val geometry: AdornmentGeometry,
    val width: Float?,
    val height: Float?,
    val paint: AdornmentPaint,
    val path: AdornmentPath?,
) : AdornmentItem<Nothing> {
    val matchesParent: Boolean get() = width == null || height == null
}

internal fun AdornmentTemplate.walk(visit: (AdornmentTemplate) -> Unit) {
    visit(this)
    if (this is AdornmentGroup) children.forEach { it.walk(visit) }
}

/** 同一次声明共享节点预算和路径规范化缓存；同级 ID 只在各自容器内去重。 */
internal class AdornmentTreeReader {
    private var remaining = ThemeMessageAdornments.MAX_TREE_NODES
    private val paths = mutableMapOf<String, String>()

    fun roots(array: JsonArray): List<MessageAdornment> {
        val ids = mutableSetOf<String>()
        return array.mapIndexed { index, value ->
            val (id, f) = identify(value, emptyList(), index, ids)
            val name = f.string("target")
            val target = AdornmentTarget.entries.firstOrNull { it.wire == name }
                ?: f.fail("target", "Expected userAvatar, aiAvatar, userMessage or aiMessage")
            val positions = if (target.avatar) vertical else vertical + setOf("innerSide", "outerSide")
            val position = f.choice("position", positions)
            val alignment = f.choice("alignment", if (position in vertical) horizontalAlign else verticalAlign, "center")
            val offset = f.child("offset").apply { only("x", "y") }
            return@mapIndexed MessageAdornment(
                target, position, alignment, f.float("gap", 0f, 0, 32),
                offset.float("x", 0f, -24, 24), offset.float("y", 0f, -24, 24),
                read(id, f, target, parentRow = null, depth = 0),
            )
        }
    }

    private fun identify(value: JsonElement, path: ThemeJsonPath, index: Int, ids: MutableSet<String>): Pair<String, AdornmentFields> {
        val at = AdornmentFields(value, path + index.toString())
        if (--remaining < 0) at.fail("id", "At most ${ThemeMessageAdornments.MAX_TREE_NODES} adornment nodes in total")
        val id = at.string("id")
        if (!idPattern.matches(id) || !ids.add(id)) at.fail("id", "Expected a unique sibling id matching ${idPattern.pattern}")
        return id to AdornmentFields(value, path + id)
    }

    private fun read(id: String, f: AdornmentFields, target: AdornmentTarget, parentRow: Boolean?, depth: Int): AdornmentTemplate {
        val common = if (parentRow == null) anchored else child
        return when (val type = f.string("type")) {
            "text" -> {
                f.only(*common, "style", "text")
                ThemeMessageAdornments.text(id, target, f)
            }
            "spacer" -> {
                if (parentRow == null) f.fail("type", "A spacer requires a row or column")
                f.only(*common, "size")
                AdornmentSpace(id, f.dimension("size", 0f, 64f))
            }
            "shape" -> graphic(id, f, common, parentRow)
            "row", "column" -> {
                f.only(*common, "spacing", "alignItems", "padding", "style", "children")
                if (depth >= ThemeMessageAdornments.MAX_GROUP_DEPTH) f.fail("type", "At most three nested containers")
                val row = type == "row"
                val children = f.obj["children"] as? JsonArray ?: f.fail("children", "Expected an array of children")
                if (children.size > ThemeMessageAdornments.MAX_CHILDREN) f.fail("children", "At most 12 direct children")
                val ids = mutableSetOf<String>()
                val items = children.mapIndexed { index, value ->
                    val (childId, fields) = identify(value, f.path + "children", index, ids)
                    read(childId, fields, target, row, depth + 1)
                }
                val insets = f.child("padding")
                ThemeSourceSchema.check(insets.obj, ThemeScriptInsets.serializer().descriptor, emptyMap(), insets.path)
                AdornmentGroup(
                    id, row, f.float("spacing", 0f, 0, 32),
                    f.choice("alignItems", if (row) verticalAlign else horizontalAlign, "center"),
                    ThemeScriptContract.json.decodeFromJsonElement(ThemeScriptInsets.serializer(), insets.obj),
                    paint(f.child("style"), geometry = null), items,
                )
            }
            else -> f.fail("type", "Expected text, shape, row, column or spacer")
        }
    }

    private fun graphic(id: String, f: AdornmentFields, common: Array<String>, parentRow: Boolean?): AdornmentGraphic {
        val name = f.string("shape")
        val geometry = AdornmentGeometry.entries.firstOrNull { it.wire == name }
            ?: f.fail("shape", "Expected rect, ellipse, circle or path")
        val paint = paint(f.child("style"), geometry)
        if (geometry == AdornmentGeometry.Circle) {
            f.only(*common, "shape", "style", "size")
            val size = f.dimension("size", 0.5f, 128f)
            return AdornmentGraphic(id, geometry, size, size, paint, null)
        }
        val path = if (geometry == AdornmentGeometry.Path) {
            f.only(*common, "shape", "style", "width", "height", "viewport", "pathData")
            val data = f.string("pathData")
            val viewport = f.child("viewport").apply { only("width", "height") }
            fun extent(key: String): Float {
                if ("viewport" !in f.obj) return 24f
                val value = viewport.number(key).floatOrNull
                if (value == null || !value.isFinite() || value <= 0f || !(1f / value).isFinite()) {
                    viewport.fail(key, "Expected a finite positive viewport size")
                }
                return value
            }
            val normalized = paths.getOrPut(data) { AdornmentPathReader(data, f.path + "pathData").read() }
            AdornmentPath(normalized, extent("width"), extent("height"))
        } else {
            f.only(*common, "shape", "style", "width", "height")
            null
        }
        fun dimension(key: String, max: Float, match: Boolean): Float? {
            if (f.obj[key] != JsonPrimitive("matchParent")) return f.dimension(key, 0.5f, max)
            if (!match) f.fail(key, "matchParent requires the cross axis of a direct row or column parent")
            return null
        }
        return AdornmentGraphic(id, geometry, dimension("width", 256f, parentRow == false),
            dimension("height", 128f, parentRow == true), paint, path)
    }

    private fun paint(f: AdornmentFields, geometry: AdornmentGeometry?): AdornmentPaint {
        val group = geometry == null
        val colorKey = if (group) "fillColor" else "color"
        val gradientKey = if (group) "fillGradient" else "gradient"
        f.only(colorKey, gradientKey, "strokeWidth", "strokeColor", "radius", "opacity")
        if ("radius" in f.obj && !group && geometry != AdornmentGeometry.Rect) f.fail("radius", "Only rectangles have corners")
        val fill = f.color(colorKey)
        val gradient = f.obj[gradientKey]?.let { value ->
            if (fill != null) f.fail(gradientKey, "$colorKey and $gradientKey are mutually exclusive")
            val at = f.path + gradientKey
            ThemeSourceSchema.check(value, ThemeGradient.serializer().descriptor, emptyMap(), at)
            ThemeScriptContract.json.decodeFromJsonElement(ThemeGradient.serializer(), value).also {
                ThemeScriptContract.validateGradient(it, at)
            }
        }
        val stroke = f.color("strokeColor")
        val width = f.float("strokeWidth", if (stroke == null) 0f else 1f, 0, 16)
        if (width > 0f && stroke == null) f.fail("strokeColor", "A stroke requires a color")
        if (!group && fill == null && gradient == null && width == 0f) {
            throw ThemeContractException(f.path, "A shape requires a fill or a visible stroke")
        }
        return AdornmentPaint(fill, gradient, stroke, width, f.float("radius", 0f, 0, 64), f.float("opacity", 1f, 0, 1))
    }

    private companion object {
        val idPattern = Regex("[A-Za-z][A-Za-z0-9_-]{0,63}")
        val vertical = setOf("top", "bottom")
        val horizontalAlign = setOf("start", "center", "end")
        val verticalAlign = setOf("top", "center", "bottom")
        val child = arrayOf("type", "id")
        val anchored = child + arrayOf("target", "position", "alignment", "gap", "offset")
    }
}
