package com.ai.assistance.operit.ui.common.a2ui

import com.ai.assistance.operit.core.chat.a2ui.protocol.A2uiProtocol
import com.ai.assistance.operit.core.chat.a2ui.protocol.CardAuthoringCatalog
import com.ai.assistance.operit.core.chat.a2ui.protocol.CardExpress
import com.ai.assistance.operit.core.chat.a2ui.protocol.CardRepeat
import com.ai.assistance.operit.core.chat.a2ui.protocol.CardRowState

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class CardNativeLayoutTest {
    private fun parse(source: String) = A2uiProtocol.parse(CardExpress.compile(source.trimIndent()), true)
    private fun reject(source: String) {
        assertThrows(source, CardExpress.Failure::class.java) { CardExpress.compile(source.trimIndent()) }
    }

    @Test fun allNineAlignmentsMatchTheGuideAndMirrorStartEnd() {
        val tokens = CardAuthoringCatalog.enums.getValue("Layer.align")
        assertEquals(9, tokens.size)
        val positions = mutableSetOf<IntOffset>()
        for (token in tokens) {
            parse("""root = Stack(children=[Layer(align="$token",child=Text(text="A"))])""")
            val align = cardLayerAlignment(token)
            val child = IntSize(20, 10)
            val parent = IntSize(120, 90)
            val ltr = align.align(child, parent, LayoutDirection.Ltr)
            val rtl = align.align(child, parent, LayoutDirection.Rtl)
            assertEquals(IntOffset(100 - ltr.x, ltr.y), rtl)
            positions.add(ltr)
        }
        assertEquals(9, positions.size)
        assertEquals(IntOffset(100, 0), cardLayerAlignment("topEnd").align(IntSize(20, 10), IntSize(120, 90), LayoutDirection.Ltr))
    }

    @Test fun stackRespectsLayerOrderAndParents() {
        val graph = parse("""
            base = Text(text="Base")
            tag = Layer(align="bottomEnd",child=Badge(text="Hot"))
            root = Stack(children=[base,tag])
        """).componentsBySurface.getValue("card")
        assertEquals(listOf("base", "tag"), A2uiProtocol.references(graph.getValue("root")))
        reject("""root = Layer(align="center",child=Text(text="A"))""")
        reject("""root = Stack(children=[Layer(align="right",child=Text(text="A"))])""")
        reject("""
            tag = Layer(align="center",child=Text(text="A"))
            root = Column(children=[Stack(children=[tag]),tag])
        """)
    }

    @Test fun customTriggerRestrictsOnlyTheTriggerTree() {
        parse("""root = Popover(label="Old",child=Text(text="Body"))""")
        val action = """Button(child=Text(text="Go"),action=Event(name="ai_submit"))"""
        parse("""root = Popover(label="New",trigger=Stack(children=[Badge(text="i")]),child=$action)""")
        reject("""root = Popover(label="New",trigger=Panel(child=$action),child=Text(text="Body"))""")
        reject("""root = Popover(label="New",trigger=Badge(text="i"),child=Popover(label="More",child=Text(text="A")))""")
        reject("""root = Pressable(label="Bad",action=Event(name="ai_submit"),child=Stack(children=[Layer(align="center",child=$action)]))""")
    }

    @Test fun rawProtocolChecksTriggerEdgesAndStaticReferences() {
        val document = CardExpress.compile("""
            info = Badge(text="i")
            root = Popover(label="New",trigger=info,child=Text(text="Body"))
        """.trimIndent())
        for (replacement in listOf("\"root\"", "\"absent\"", "{\"path\":\"/x\"}", "42")) {
            val broken = document.replace("\"trigger\":\"info\"", "\"trigger\":$replacement")
            assertNotEquals(document, broken)
            assertEquals(JsonPrimitive(false), A2uiProtocol.validationReport(broken)["valid"])
        }
    }

    @Test fun repeatRewritesTriggerAndPreservesPerRowStateAfterReorder() {
        val batch = parse("""
            ${'$'}/items = [{id:"a"},{id:"b"}]
            tip = Popover(label="Details",trigger=Badge(text=item_state(field="caption",default="Info")),child=Text(text=item(field="id")))
            root = Repeat(items=${'$'}/items,key="id",child=Table(columns=["Item"],children=[TableRow(children=[tip])]))
        """)
        val graph = batch.componentsBySurface.getValue("card")
        val initial = CardRowState.prepare(graph, CardRepeat.initialData(batch.lines, "card"))
        val path = CardRowState.path("root", "a", "caption")
        val edited = CardRepeat.put(initial, path, JsonPrimitive("Changed"))
        val swapped = CardRepeat.put(edited, "/items", JsonArray(initial.getValue("items").jsonArray.reversed()))
        fun captions(data: JsonObject): Map<String, String> {
            val expanded = CardRepeat.expand(graph, data)
            A2uiProtocol.validateExpanded(expanded, data)
            return expanded.values.filter { it["component"] == JsonPrimitive("Popover") }.associate { p ->
                val trigger = expanded.getValue(p.getValue("trigger").jsonPrimitive.content)
                val body = expanded.getValue(p.getValue("child").jsonPrimitive.content)
                body.getValue("text").jsonPrimitive.content to CardRepeat.evaluate(trigger.getValue("text"), data).jsonPrimitive.content
            }
        }
        assertEquals(mapOf("a" to "Info", "b" to "Info"), captions(initial))
        assertEquals(mapOf("b" to "Info", "a" to "Changed"), captions(swapped))
    }

    @Test fun tablePreservesDataRowsAndRequiresExactlyOneBody() {
        parse("""root = Table(columns=["x"],rows=[[1],[2]])""")
        parse("""root = Table(columns=["x"],children=[])""")
        reject("""root = Table(columns=["x"])""")
        reject("""root = Table(columns=["x"],children=[],rows=[])""")
        reject("""root = Table(columns=["x"],children=[Text(text="A")])""")
        reject("""root = Table(columns=["x"],children=[TableRow(children=[])])""")
        reject("""root = TableRow(children=[Text(text="A")])""")
        reject("""root = Table(columns=["x"],columnWidths=[63],children=[])""")
    }

    @Test fun componentRowsRetainExistingLimitsAndAcceptActions() {
        val row = """TableRow(children=[Badge(text="Ok"),Button(child=Text(text="Go"),action=Event(name="ai_submit"))])"""
        parse("""root = Table(columns=["x","y"],columnWidths=[64,480],maxHeight=80,children=[$row])""")
        fun table(n: Int) = """root = Table(columns=["x"],children=[${List(n) { "TableRow(children=[Text(text=\"$it\")])" }.joinToString()}])"""
        parse(table(32))
        reject(table(33))
    }
}
