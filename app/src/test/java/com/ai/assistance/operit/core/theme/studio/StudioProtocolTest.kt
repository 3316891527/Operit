package com.ai.assistance.operit.core.theme.studio

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class StudioProtocolTest {
    @Test fun everyActionUsesItsOwnPublishedRequest() {
        assertEquals(32, StudioProtocol.actions.size)
        StudioProtocol.actions.keys.forEach { action ->
            val args = StudioProtocol.help(action).getValue("example").jsonObject.getValue("args").jsonArray
            assertEquals("theme_studio", args[0].jsonPrimitive.content)
            assertEquals(action, args[1].jsonPrimitive.content)
            val raw = args.getOrNull(2)?.jsonPrimitive?.content ?: "{}"
            assertEquals(Json.parseToJsonElement(raw), StudioProtocol.decode(action, raw))
        }
    }

    @Test fun preservesSourceExactly() {
        val source = "  --json\r\n\tconst a = '\\n';\n\n// 星🌙\r\n "
        val body = buildJsonObject {
            put("project_id", "P"); put("expected_revision", "R"); put("request_id", "N")
            put("file", "assets/app.js"); put("text", source); put("keep_invalid", false)
        }
        assertEquals(body, StudioProtocol.decode("source_write", body.toString()))
    }

    @Test fun strictObjectsAndReservedFields() {
        for (raw in listOf("{}{}", "", "[]", "{limit:1}", "{\"limit\":1,}", "{\"limit\":1,\"lim\\u0069t\":2}",
            "{\"limit\":\"2\"}", "{\"limit\":1e999}", "{\"limit\":true}", "{\"limit\":51}", "{\"query\":}",
            "{\"path\":[-1]}", "{\"topic\":\"not_known\"}", "{\"__operit_package_chat_id\":\"C\"}")) {
            assertThrows(raw, StudioFailure::class.java) { StudioProtocol.decode("inspect", raw) }
        }
        assertEquals("UNKNOWN_FIELD", assertThrows(StudioFailure::class.java) {
            StudioProtocol.decode("inspect", """{"confirmed":true}""")
        }.code)
    }

    @Test fun batchDoesNotOpenAnotherCommandChannel() {
        val prefix = """{"project_id":"P","expected_revision":"R","request_id":"N","steps":["""
        for (step in listOf(
            """{"action":"project_apply","params":{}}""",
            """{"action":"batch_edit","params":{"steps":[]}}""",
            """{"action":"source_write","params":{"file":"assets/../secret.js","text":"x"}}""",
            """{"action":"source_patch","params":{"file":"theme.json","edits":[{"op":"set","path":[],"value":{"__operit_x":1}}]}}""",
            """{"action":"source_write","params":{"file":"theme.json","text":"x","from":{"kind":"attachment","id":"A"}}}""",
        )) assertThrows(step, StudioFailure::class.java) { StudioProtocol.decode("batch_edit", "$prefix$step]}") }
    }

    @Test fun conditionalFieldsAndExclusiveSources() {
        assertThrows(StudioFailure::class.java) { StudioProtocol.decode("project_open", """{"from":"blank","target_type":"group","request_id":"N"}""") }
        assertThrows(StudioFailure::class.java) { StudioProtocol.decode("asset_view", """{"project_id":"P","asset_ids":["A","B"]}""") }
        assertThrows(StudioFailure::class.java) { StudioProtocol.decode("project_list", """{"target_id":"C"}""") }
        assertThrows(StudioFailure::class.java) { StudioProtocol.decode("project_apply", """{"project_id":"P","expected_revision":"R","request_id":"N","confirmed":true}""") }
    }
}
