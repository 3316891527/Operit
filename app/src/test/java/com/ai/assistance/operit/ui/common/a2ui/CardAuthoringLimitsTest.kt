package com.ai.assistance.operit.ui.common.a2ui

import com.ai.assistance.operit.core.chat.a2ui.protocol.A2uiProtocol
import com.ai.assistance.operit.core.chat.a2ui.protocol.CardDataFunctions
import com.ai.assistance.operit.core.chat.a2ui.protocol.CardExpress
import com.ai.assistance.operit.core.chat.a2ui.protocol.CardFunctions
import com.ai.assistance.operit.core.chat.a2ui.protocol.CardRepeat
import com.ai.assistance.operit.core.chat.a2ui.runtime.CardReferenceExpander

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class CardAuthoringLimitsTest {
    private fun graph(source: String) = A2uiProtocol.parse(CardExpress.compile(source), true)
        .componentsBySurface.getValue("card")

    @Test fun wideCardsPreserveNamedChildrenAndSupportBulkRevision() {
        val names = List(600) { "child$it" }
        val source = names.joinToString("\n") { "$it=Text(text=\"$it\")" } +
            "\nroot=Column(children=[${names.joinToString()}])"
        val components = graph(source)
        assertEquals(names, A2uiProtocol.references(components.getValue("root")))
        assertEquals(601, CardRepeat.expand(components, buildJsonObject {}).size)
        val (revised, document) = CardExpress.revise(source, "root=Text(text=\"OK\")", names)
        assertEquals(document, CardExpress.compile(revised))
        assertEquals(setOf("root"), graph(revised).keys)
    }

    @Test fun nestedComponentsCanBeParsedRevisedAndExpandedWithoutRecursiveGraphWalks() {
        val depth = 1200
        val source = "root=" + "Panel(child=".repeat(depth) + "Text(text=\"叶\")" + ")".repeat(depth)
        val components = graph(source)
        assertEquals(depth + 1, components.size)
        assertEquals(depth + 1, CardRepeat.expand(components, buildJsonObject {}).size)
        val revision = CardExpress.revise("root=Text(text=\"old\")", source, emptyList())
        assertEquals(CardExpress.compile(source), revision.second)
    }

    @Test fun deepFunctionArgumentsEvaluateAndStillRejectUnknownFunctions() {
        val expression = "add(a=1,b=".repeat(64) + "0" + ")".repeat(64)
        val source = "root=Progress(number=$expression)"
        val number = graph(source).getValue("root").getValue("number")
        assertEquals(64.0, CardRepeat.evaluate(number, buildJsonObject {}).jsonPrimitive.double, 0.0)
        assertThrows(CardExpress.Failure::class.java) { CardExpress.compile(source.replace("b=0", "b=unknown()")) }
    }

    @Test fun longComputedStringsAndLargeExpressionsRemainIntact() {
        val values = List(4200) { "\"0123456789\"" }.joinToString(",")
        val node = graph("root=Text(text=stringTrim(text=concat(values=[$values])))").getValue("root")
        assertEquals("0123456789".repeat(4200), CardRepeat.evaluate(node.getValue("text"), buildJsonObject {}).jsonPrimitive.content)
        assertEquals("a".repeat(9000) + "b".repeat(9000), CardFunctions.evaluate("arrayJoin",
            mapOf("items" to listOf("a".repeat(9000), "b".repeat(9000)), "separator" to "")))
    }

    @Test fun largeObjectAndDeepStateStillRespectActualStateStorage() {
        val fields = List(160) { "field$it:$it" }.joinToString(",")
        val path = List(36) { "x" }.joinToString("/")
        val state = "{x:".repeat(36) + "{$fields}" + "}".repeat(36)
        val batch = A2uiProtocol.parse(CardExpress.compile("$/s=$state\nroot=Display(text=formatNumber(value=$/s/$path/field159))"), true)
        val data = CardRepeat.initialData(batch.lines, "card")
        assertEquals(data, A2uiProtocol.toJson(A2uiProtocol.toValue(data)))
        assertThrows(CardExpress.Failure::class.java) {
            CardExpress.compile("$/s=\"${"a".repeat(A2uiProtocol.MAX_STATE)}\"\nroot=Text(text=$/s)")
        }
    }

    @Test fun manyStateUpdatesAreNotAProtocolLineLimit() {
        val states = List(300) { "$/k$it=$it" }.joinToString("\n")
        val document = CardExpress.compile("$states\nroot=Display(text=formatNumber(value=$/k299))")
        assertEquals(302, A2uiProtocol.parse(document, true).lines.size)
    }

    @Test fun streamingReferencePreservesLargeDocumentAndRollback() {
        val document = CardExpress.compile("root=Text(text=\"${"x".repeat(540_000)}\")")
        val expander = CardReferenceExpander { document }
        expander.savepoint("begin")
        val reference = "```a2ui-ref\ncard-1\n```\n"
        val expected = "```a2ui\n$document\n```\n"
        assertEquals(expected, expander.push(reference))
        expander.rollback("begin")
        assertEquals(expected, expander.push(reference))
    }

    @Test fun sharedSubtreesStillEnforcePermissionsAndWebViewInstances() {
        val shared = """visual=Html(label="x",html="<p>x</p>")"""
        fun source(count: Int) = shared + "\nroot=Column(children=[" +
            List(count) { "Panel(child=visual)" }.joinToString() + "])"
        graph(source(4))
        assertThrows(CardExpress.Failure::class.java) { graph(source(5)) }
        val interactive = """
            value = Button(child=Text(text="button"),action=Event(name="ai_submit"))
            shared = Panel(child=value)
            root = Column(children=[shared,Pressable(label="nested",child=shared,action=Event(name="ai_submit"))])
        """.trimIndent()
        assertThrows(CardExpress.Failure::class.java) { graph(interactive) }
    }

    @Test fun cyclicValuesAndComponentsStillFailButSharedValuesAreLegal() {
        val cyclic = mutableListOf<Any>()
        cyclic.add(cyclic)
        assertNull(CardDataFunctions.safeValue(cyclic))
        assertThrows(IllegalArgumentException::class.java) { A2uiProtocol.toJson(cyclic) }
        val shared = listOf("x")
        assertEquals(2, A2uiProtocol.toJson(listOf(shared, shared)).jsonArray.size)
        val source = "root=Panel(child=other)\nother=Panel(child=root)"
        assertThrows(CardExpress.Failure::class.java) { CardExpress.compile(source) }
    }
}
