package com.ai.assistance.operit.data.theme.script

import com.ai.assistance.operit.data.theme.script.authoring.ThemeContractException
import org.junit.Assert.*
import org.junit.Test

class ThemeAdornmentNodesTest {
    private val anchor = """"target":"aiMessage","position":"bottom""""
    private val fill = """"style":{"color":"#FFFFFF"}"""
    private fun leaf(id: String = "txt", extra: String = "") = """{"type":"text","id":"$id","text":["x"]$extra}"""
    private fun row(children: String, id: String = "line") = """{"id":"$id","type":"row","children":[$children]}"""
    private fun root(node: String) = node.dropLast(1) + ",$anchor}"
    private fun decode(node: String) = ThemeMessageAdornments.decode("[${root(node)}]").nodes.single().content
    private fun reject(field: String, node: String) {
        val ex = assertThrows(ThemeContractException::class.java) { decode(node) }
        assertEquals(ex.message, field, ex.path.last())
    }

    @Test fun childrenHaveSiblingIdentityButNoIndependentAnchor() {
        val group = decode(row(row(leaf(), "a") + "," + row(leaf(), "b"))) as AdornmentGroup
        assertEquals(listOf("a", "b"), group.children.map { it.id })
        reject("id", row(leaf() + "," + leaf()))
        reject("offset", row(leaf(extra = """, "offset":{"x":3}""")))
        reject("target", row(root(leaf())))
        reject("children", leaf(extra = """, "children":[]"""))
        reject("alignItems", row(leaf()).dropLast(1) + ",\"alignItems\":\"start\"}")
        reject("type", row(row(row(row(leaf())))))
        assertTrue(decode(row(row(row(leaf())))) is AdornmentGroup)
    }

    @Test fun budgetIsSharedAcrossTheReturnedRoots() {
        fun tree(n: Int) = (0..3).joinToString(",", "[", "]") { outer ->
            root(row(List(if (outer == 3) n else 11) { leaf("x$it") }.joinToString(","), "g$outer"))
        }
        assertEquals(4, ThemeMessageAdornments.decode(tree(11)).nodes.size)
        assertThrows(ThemeContractException::class.java) { ThemeMessageAdornments.decode(tree(12)) }
        reject("children", row(List(13) { leaf("x$it") }.joinToString(",")))
    }

    @Test fun nestedSelectorsSubscribeAndUseTheOuterMessageSide() {
        val node = row(row("""{"id":"state","type":"text","text":[{"source":"aiState","values":{"writing":["写"],"idle":[{"source":"currentTime","format":"HH:mm:ss"}]}}]}"""))
        val decoded = ThemeMessageAdornments.decode("[${root(node)}]")
        assertTrue(decoded.needsAi && decoded.systemZone)
        assertEquals(1000L, decoded.tickMillis)
        val error = assertThrows(ThemeContractException::class.java) {
            ThemeMessageAdornments.decode("[${root(node).replace("aiMessage", "userAvatar")}]")
        }
        assertEquals(listOf("line", "children", "line", "children", "state", "text", "0", "source"), error.path)
    }

    @Test fun spacerRequiresAParentAndCannotCarryPaint() {
        val space = """{"id":"s","type":"spacer","size":8}"""
        reject("type", space)
        assertTrue((decode(row(space)) as AdornmentGroup).children.single() is AdornmentSpace)
        reject("style", row(space.dropLast(1) + ",$fill}"))
        reject("size", row(space.replace("8", "65")))
    }

    @Test fun onlyDirectCrossAxisShapesCanMatchParent() {
        val horizontal = """{"id":"bar","type":"shape","shape":"rect","width":"matchParent","height":0.5,$fill}"""
        val vertical = horizontal.replace("\"width\"", "\"h\"").replace("\"height\"", "\"width\"").replace("\"h\"", "\"height\"")
        fun column(body: String) = row(body).replaceFirst("\"row\"", "\"column\"")
        reject("width", horizontal)
        reject("width", row(horizontal))
        reject("height", column(vertical))
        assertTrue(((decode(column(horizontal)) as AdornmentGroup).children.single() as AdornmentGraphic).matchesParent)
        assertTrue(((decode(row(vertical)) as AdornmentGroup).children.single() as AdornmentGraphic).matchesParent)
        reject("width", column(row(horizontal)))
    }

    @Test fun circlesAndContainerPaintValidateTheSameGradientAndInsetsAsTheHost() {
        val ring = """{"id":"dot","type":"shape","shape":"circle","size":8,"style":{"strokeColor":"#80FFAA00","strokeWidth":2}}"""
        val dot = decode(ring) as AdornmentGraphic
        assertEquals(dot.width, dot.height)
        assertNull(dot.paint.fill)
        assertEquals(2f, dot.paint.strokeWidth, 0f)
        reject("style", ring.substringBefore(",\"style\"") + "}")
        reject("size", ring.replace("\"size\":8", "\"size\":0"))
        val gradient = """{"stops":[{"color":"#AA22CC","offset":0},{"color":"#1100AA","offset":1}]}"""
        val group = row(ring).dropLast(1) + """, "style":{"radius":8,"fillGradient":$gradient},"padding":{"start":4}}"""
        val badge = decode(group) as AdornmentGroup
        assertEquals(4f, badge.padding.start, 0f)
        assertEquals(2, badge.paint.gradient?.stops?.size)
        reject("fillGradient", group.replace("\"radius\"", "\"fillColor\":\"#ABCDEF\",\"radius\""))
        reject("offset", group.replace("\"offset\":1", "\"offset\":0.7"))
        reject("start", group.replace("\"start\":4", "\"start\":-1"))
    }

    private fun path(data: String, extra: String = "") =
        """{"id":"art","type":"shape","shape":"path","pathData":"$data","width":16,"height":18,$fill$extra}"""

    @Test fun pathSupportsCompactCoordinatesArcsAndSubpathsWithoutDedicatedQuotas() {
        val commands = "m.1-.3 5e-1 1 H9v3 a2 3 0 0110 8 Q2 3 4 5 t3 4 c0 1 2 3 4 5 S6 7 8 9Z M1 1L3 4z"
        val graphic = decode(path(commands)) as AdornmentGraphic
        val parsed = requireNotNull(graphic.path)
        assertEquals(24f, parsed.viewportWidth, 0f)
        assertTrue(parsed.data.contains("l 0.5 1.0"))
        assertTrue(parsed.data.contains("a 2.0 3.0 0.0 0 1 10.0 8.0"))
        val long = "M0 0" + " L1 2".repeat(1500)
        val item = decode(path(long, """, "viewport":{"width":32,"height":20}""")) as AdornmentGraphic
        assertEquals(1500, requireNotNull(item.path).data.count { it == 'L' })
    }

    @Test fun invalidPathIsRejectedAtTheNodeNotDuringDraw() {
        for (bad in listOf("", "L0 1", "M0", "M0 0 Z1", "M0 0 L3,", "M1 2 X0", "M1e1000 2", "M0 1Q2 3", "M0 0 A2 2 0 3 1 4 5")) {
            reject("pathData", row(path(bad)))
        }
        reject("height", path("M0 1", """, "viewport":{"width":4,"height":0}"""))
    }
}
