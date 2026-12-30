package com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.adornments

import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.theme.script.AdornmentGraphic
import com.ai.assistance.operit.data.theme.script.AdornmentGroup
import com.ai.assistance.operit.data.theme.script.AdornmentText
import com.ai.assistance.operit.data.theme.script.ThemeMessageAdornments
import org.junit.Assert.*
import org.junit.Test

class AdornmentTreeTest {
    private val text = """{"type":"text","id":"t","text":[{"source":"aiState","values":{"writing":["写"]}}]}"""
    private val spacer = """{"type":"spacer","id":"s","size":4}"""
    private val line = """{"type":"shape","id":"line","shape":"rect","width":"matchParent","height":2,"style":{"color":"#AABBCC"}}"""
    private val divider = """{"type":"shape","id":"line","shape":"rect","height":"matchParent","width":1,"style":{"color":"#AABBCC"}}"""
    private val dot = """{"type":"shape","id":"dot","shape":"circle","size":8,"style":{"color":"#123456"}}"""

    private fun visible(body: String, type: String = "column", ai: String = "writing"): AdornmentGroup<String>? {
        val root = ThemeMessageAdornments.decode("""[{
            "id":"badge","type":"$type","spacing":3,"target":"aiAvatar","position":"bottom","gap":6,
            "style":{"fillColor":"#112233"},"padding":{"start":2},"children":[$body]
        }]""").nodes.single().content
        val message = ChatMessage("ai", timestamp = 1L)
        return root.bindVisible { item ->
            item.resolveText(message, AdornmentStatus(ai = ai), { error("无需时钟") }, { error("无需时区") })
        } as AdornmentGroup?
    }

    @Test fun emptyNestedContentCollapsesWithItsPaddingGapSpacerAndRule() {
        val nested = """{"type":"row","id":"a","children":[$text,$divider]}"""
        assertNull(visible("$nested,$line,$spacer", ai = "idle"))
        assertNull(visible(spacer))
        assertNull(visible(line))
        assertNull(visible(""))
        val active = requireNotNull(visible("$nested,$line,$spacer"))
        assertEquals(3, active.children.size)
        val row = active.children.first() as AdornmentGroup
        assertEquals("写", (row.children.first() as AdornmentText).value)
    }

    @Test fun fixedDotDoesNotDependOnMissingText() {
        val group = requireNotNull(visible("$text,$dot", ai = "processing"))
        assertTrue(group.children.single() is AdornmentGraphic)
        val result = group.measureGroup(80, 3, Float::toInt) { _, _, _ -> GroupSize(8, 8) }
        assertEquals(GroupSize(8, 8), result.size)
    }

    @Test fun adaptiveWidthUsesContentNotTheIncomingLimitAndKeepsDeclarationOrder() {
        val group = requireNotNull(visible("$line,$text,$dot"))
        val calls = mutableListOf<Int>()
        val result = group.measureGroup(Int.MAX_VALUE, 3, Float::toInt) { index, remaining, cross ->
            calls += index
            when (index) {
                0 -> { assertEquals(30, cross); GroupSize(remaining, requireNotNull(cross)) }
                1 -> { assertNull(cross); assertEquals(Int.MAX_VALUE, remaining); GroupSize(12, 30) }
                else -> GroupSize(8, 8)
            }
        }
        assertEquals(listOf(1, 2, 0), calls)
        assertEquals(GroupSize(28, 30), result.size)
        assertArrayEquals(intArrayOf(0, 5, 20), result.mainOffsets)
        assertArrayEquals(intArrayOf(0, 0, 11), result.crossOffsets)
    }

    @Test fun adaptiveHeightMatchesTallestSiblingAndSpacerConsumesOnlyItsOwnAxis() {
        val group = requireNotNull(visible("$dot,$divider,$spacer,$text", "row"))
        val result = group.measureGroup(150, 2, Float::toInt) { index, available, cross ->
            when (index) {
                0 -> GroupSize(8, 8)
                1 -> { assertEquals(19, cross); GroupSize(available, requireNotNull(cross)) }
                2 -> GroupSize(available, 0)
                else -> { assertEquals(131, available); GroupSize(36, 19) }
            }
        }
        assertEquals(GroupSize(55, 19), result.size)
        assertArrayEquals(intArrayOf(0, 10, 13, 19), result.mainOffsets)
        assertEquals(5, result.crossOffsets.first())
    }

    @Test fun widthBudgetNeverBecomesNegativeEvenInSmallSlots() {
        val group = requireNotNull(visible("$text,$divider,$spacer,$dot", "row"))
        for (limit in 0..180) {
            val calls = IntArray(4)
            val result = group.measureGroup(limit, 4, Float::toInt) { i, available, cross ->
                assertTrue(available >= 0)
                calls[i]++
                GroupSize(minOf(available, 50), cross ?: 14)
            }
            assertTrue(result.size.main in 0..limit)
            assertTrue(calls.all { it == 1 })
        }
    }
}
