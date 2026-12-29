package com.ai.assistance.operit.core.tools.packTool.uidsl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposeDslViewportTest {
    private val metadata = mapOf(
        "itemCount" to 10000, "firstIndex" to 100, "itemExtent" to 32.5,
        "staticItemCount" to 2, "variableExtent" to true, "onRangeChanged" to mapOf("__actionId" to "range")
    )

    @Test fun prefixAndWindowUseDifferentCoordinates() {
        val spec = requireNotNull(ComposeDslViewportSpec.parse(metadata, 12))
        assertEquals(10002, spec.size)
        assertEquals("range", spec.action)
        assertTrue(spec.variable)
        assertEquals(1, spec.childIndex(1))
        assertNull(spec.childIndex(101))
        assertEquals(2, spec.childIndex(102))
        assertEquals(11, spec.childIndex(111))
        assertNull(spec.childIndex(112))
        assertNull(spec.request(0, 2))
        assertNull(spec.request(105, 109))
        assertEquals(mapOf("firstIndex" to 0, "lastIndex" to 11), spec.request(0, 5))
        assertEquals(mapOf("firstIndex" to 9989, "lastIndex" to 10000), spec.request(9999, 10002))
    }

    @Test fun nativeParserKeepsStaticRowsAndTheNestedRangeAction() {
        val result = requireNotNull(ToolPkgComposeDslParser.parseRenderResult("""
            {"tree":{"type":"LazyColumn","props":{"viewport":{
              "firstIndex":3,"itemCount":12,"staticItemCount":1,"itemExtent":20,
              "onRangeChanged":{"__actionId":"window:1"}}},"children":[
              {"type":"Text","props":{"text":"header"}},
              {"type":"Button","props":{"onClick":{"__actionId":"row:3"}}}
            ]}}
        """.trimIndent()))
        val list = result.tree
        val spec = requireNotNull(ComposeDslViewportSpec.parse(list.props["viewport"], list.children.size))
        assertEquals("window:1", spec.action)
        assertEquals("header", list.children[requireNotNull(spec.childIndex(0))].props["text"])
        assertNull(spec.childIndex(3))
        val child = list.children[requireNotNull(spec.childIndex(4))]
        assertEquals("row:3", ToolPkgComposeDslParser.extractActionId(child.props["onClick"]))
    }

    @Test fun rangesStayBoundedAndDoNotRequestTheSameWindowForever() {
        for (count in listOf(0, 1, 5, 25, 100, Int.MAX_VALUE - 2)) {
            val base = requireNotNull(ComposeDslViewportSpec.parse(metadata + mapOf("itemCount" to count, "firstIndex" to 0), 2))
            for (end in listOf(2, 3, 12, 50, base.size)) {
                val start = (end - 8).coerceAtLeast(0)
                val request = base.request(start, end) ?: continue
                val left = request.getValue("firstIndex")
                val right = request.getValue("lastIndex")
                assertTrue(left >= 0 && left < right && right <= count)
                assertNull(base.copy(first = left, loaded = right - left).request(start, end))
            }
        }
    }

    @Test fun invalidWindowDoesNotProduceAnIndexOrAllocateRows() {
        for ((key, value) in listOf("itemCount" to Int.MAX_VALUE, "firstIndex" to 9999, "itemCount" to -1,
            "itemExtent" to Double.NaN, "itemExtent" to 0, "staticItemCount" to 13,
            "firstIndex" to 0.5, "onRangeChanged" to emptyMap<String, String>())) {
            assertNull(key, ComposeDslViewportSpec.parse(metadata + (key to value), 12))
        }
    }

    @Test fun dropFiltersUseStructuralValuesAndRespectExclusions() {
        val data = mapOf("rows" to listOf(1, 2))
        val equivalent = mapOf("rows" to listOf(1.0, 2L))
        val target = mapOf("acceptedTypes" to listOf("row"), "acceptedData" to listOf(data))
        assertTrue(acceptsComposeDrop(target, "row", equivalent))
        assertFalse(acceptsComposeDrop(target, "column", equivalent))
        assertFalse(acceptsComposeDrop(target, "row", listOf(1, 2)))
        assertFalse(acceptsComposeDrop(target + ("excludedData" to listOf(equivalent)), "row", data))
        assertFalse(acceptsComposeDrop(target + ("enabled" to false), "row", data))
    }
}
