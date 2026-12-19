package com.ai.assistance.operit.api.chat.protocol.openai.responses.astra

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockCompatibilityTest {
    private fun persistent() = JSONObject(
        """{"reasoning":{"summary":"auto","experimental":{"persistent":{"deadline":"24h"}}},"include":["reasoning.encrypted_content"]}"""
    )

    @Test
    fun switchesOnlyOnceAndKeepsSiblingFieldsAndNonClockTools() {
        val protocol = ClockCompatibility
        val root = persistent()
        root.getJSONObject("reasoning").getJSONObject("experimental").put("other", true)
        root.put("tools", org.json.JSONArray("""[{"type":"function","name":"clock"},{"type":"clock"},{"type":"video_read"}]"""))
        val error = JSONObject().put("error", JSONObject().put("message", "Unsupported tool type: \"clock\"")).toString()
        assertTrue(protocol.switchIfRejected(root, 400, error))
        assertFalse(protocol.switchIfRejected(root, 400, error))
        val reasoning = root.getJSONObject("reasoning")
        assertEquals("disabled", reasoning.getString("effort"))
        assertEquals("auto", reasoning.getString("summary"))
        assertTrue(reasoning.getJSONObject("experimental").getBoolean("other"))
        assertFalse(reasoning.getJSONObject("experimental").has("persistent"))
        assertEquals("reasoning.encrypted_content", root.getJSONArray("include").getString(0))
        val tools = root.getJSONArray("tools")
        assertEquals(2, tools.length())
        assertEquals("function", tools.getJSONObject(0).getString("type"))
        assertEquals("video_read", tools.getJSONObject(1).getString("type"))
    }

    @Test
    fun missingHostedClockSwitchesAndFixedEffortIsNotRewritten() {
        val error = """Include a hosted clock ({"type":"clock"}) in tools when using persistent reasoning."""
        val request = persistent()
        assertTrue(ClockCompatibility.isPersistent(request))
        assertTrue(ClockCompatibility.switchIfRejected(request, 400, error))
        assertFalse(ClockCompatibility.isPersistent(request))
        assertEquals("disabled", request.getJSONObject("reasoning").getString("effort"))
        val fixed = JSONObject("""{"reasoning":{"effort":"max"}}""")
        assertFalse(ClockCompatibility.useCodex(fixed))
        assertEquals("max", fixed.getJSONObject("reasoning").getString("effort"))
    }

    @Test
    fun onlyExplicitEffortRejectionInvalidatesTheRoute() {
        val error = """{"error":{"param":"reasoning.effort","message":"Unsupported value: 'disabled'"}}"""
        assertTrue(ClockCompatibility.rejectsDisabled(400, error))
        assertFalse(ClockCompatibility.rejectsDisabled(503, error))
        assertFalse(ClockCompatibility.rejectsDisabled(400, "Unsupported tool type: video_read"))
    }

    @Test
    fun unrelatedErrorsNeverSwitch() {
        val protocol = ClockCompatibility
        val message = "Unsupported tool type: clock"
        assertFalse(protocol.switchIfRejected(persistent(), 429, message))
        assertFalse(protocol.switchIfRejected(JSONObject(), 400, message))
        assertFalse(protocol.switchIfRejected(persistent(), 400, "Unsupported tool type: video_read"))
        assertFalse(protocol.switchIfRejected(persistent(), 400, "Unsupported tool type: clockwork"))
        assertTrue(protocol.switchIfRejected(persistent(), 400, message))
    }
}
