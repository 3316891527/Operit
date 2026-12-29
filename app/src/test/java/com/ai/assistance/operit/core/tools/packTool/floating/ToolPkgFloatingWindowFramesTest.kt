package com.ai.assistance.operit.core.tools.packTool.floating

import com.ai.assistance.operit.core.tools.packTool.runtime.ToolPkgRuntimeOwner
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgComposeDslParser
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgComposeDslRenderResult
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolPkgFloatingWindowFramesTest {
    private val owner = ToolPkgRuntimeOwner("demo")
    private fun frame(generation: Long, context: String = "window"): ToolPkgComposeDslRenderResult =
        checkNotNull(ToolPkgComposeDslParser.parseRenderResult(
            """{"tree":{"type":"Text","props":{"text":"$generation"}},"state":{"local":7,"empty":null},
                "__composeActions":{"contextId":"$context","generation":$generation,"counter":1}}"""
        ))

    @Test fun onlyInitialRenderSeedsStateAndOnlyExplicitFieldsReachTheLivePage() {
        val state = JSONObject("""{"local":0,"sprite":"","spriteKey":0}""")
        val seed = JSONObject(ToolPkgFloatingWindowFrames.initialOptions(state))
        assertEquals("", seed.getJSONObject("state").getString("sprite"))
        assertFalse(seed.has("__operit_host_state"))
        val first = frame(1)
        val frames = ToolPkgFloatingWindowFrames(owner, true, first)
        var merged = state
        fun update(json: String): JSONObject {
            val patch = JSONObject(json)
            merged = ToolPkgFloatingWindowController.shallowMerge(merged, patch)
            val options = frames.updateOptions(merged, patch)
            assertEquals(setOf("__operit_host_state"), options.keys)
            return JSONObject(options).getJSONObject("__operit_host_state")
        }
        val image = update("""{"sprite":"idle.gif","spriteKey":1}""")
        assertFalse(image.has("local"))
        assertEquals("idle.gif", image.getString("sprite"))
        val replay = update("""{"spriteKey":2}""")
        assertEquals(2, replay.getInt("spriteKey"))
        assertFalse(replay.has("sprite"))
        assertEquals("", update("""{"sprite":""}""").getString("sprite"))
        assertTrue(frames.actionOptions(first).isEmpty())
        assertTrue(frames.updateOptions(merged, JSONObject()).isEmpty())
    }

    @Test fun explicitRepeatsAndNullAreNotOmissionsAndNestedObjectsReplace() {
        val frames = ToolPkgFloatingWindowFrames(owner, true, frame(1))
        val before = JSONObject("""{"local":0,"nested":{"old":1},"label":"x"}""")
        val patch = JSONObject("""{"local":0,"nested":{"items":[false,0,null]},"label":null}""")
        val merged = ToolPkgFloatingWindowController.shallowMerge(before, patch)
        val host = JSONObject(frames.updateOptions(merged, patch)).getJSONObject("__operit_host_state")
        assertEquals(0, host.getInt("local"))
        assertEquals(JSONObject.NULL, host.get("label"))
        assertFalse(host.getJSONObject("nested").has("old"))
        assertEquals("[false,0,null]", host.getJSONObject("nested").getJSONArray("items").toString())
    }

    @Test fun legacyUpdateKeepsMergedInputAndActionSnapshot() {
        val first = frame(1)
        val frames = ToolPkgFloatingWindowFrames(owner, false, first)
        val state = JSONObject("""{"local":0,"label":"b"}""")
        val options = frames.updateOptions(state, JSONObject().put("label", "b"))
        assertEquals(setOf("state", "memo"), options.keys)
        assertEquals(0, JSONObject(options).getJSONObject("state").getInt("local"))
        val action = JSONObject(frames.actionOptions(first)).getJSONObject("state")
        assertEquals(7, action.getInt("local"))
        assertEquals(JSONObject.NULL, action.get("empty"))
    }

    @Test fun staleActionsErrorsAndOtherContextsCannotReplaceNewerContent() {
        val first = frame(1)
        val frames = ToolPkgFloatingWindowFrames(owner, true, first)
        val image = frame(3)
        assertTrue(frames.publish(image))
        assertFalse(frames.publish(frame(2)))
        assertFalse(frames.publish(frame(3)))
        assertFalse(frames.publish(frame(4, "reopened")))
        assertFalse(frames.publish(frame(5).copy(actionSnapshot = null)))
        frames.fail(first, "late")
        assertSame(image, frames.display.value.result)
        assertNull(frames.display.value.error)
        frames.fail(image, "current")
        assertEquals("current", frames.display.value.error)
        assertTrue(frames.publish(frame(6)))
        assertNull(frames.display.value.error)
    }

    @Test fun closeOrRevocationRejectsBothSuccessfulAndFailedReceipts() {
        val first = frame(1)
        val closed = ToolPkgFloatingWindowFrames(owner, true, first)
        val revoked = ToolPkgFloatingWindowFrames(owner, true, first)
        assertTrue(closed.close())
        assertFalse(closed.close())
        assertFalse(closed.publish(frame(2)))
        assertTrue(revoked.active)
        owner.revoke()
        for (session in listOf(closed, revoked)) {
            assertFalse(session.active)
            assertFalse(session.publish(frame(3)))
            session.fail(first, "late")
            assertSame(first, session.display.value.result)
            assertNull(session.display.value.error)
        }
        assertTrue(revoked.close())
    }

    @Test fun concurrentActionsAndHostUpdatesKeepTheHighestGeneration() {
        val frames = ToolPkgFloatingWindowFrames(owner, true, frame(1))
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(4)
        try {
            val jobs = (0..3).map { worker ->
                pool.submit {
                    start.await()
                    for (generation in (2L + worker)..257L step 4) frames.publish(frame(generation))
                }
            }
            start.countDown()
            jobs.forEach { it.get(10, TimeUnit.SECONDS) }
            assertEquals(257L, frames.display.value.result.actionSnapshot?.generation)
        } finally {
            pool.shutdownNow()
        }
    }
}
