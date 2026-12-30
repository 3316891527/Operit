package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.ai.assistance.operit.data.theme.script.*
import com.ai.assistance.operit.data.theme.studio.ThemeStudioDraft
import com.ai.assistance.operit.data.theme.studio.ThemeStudioSourceBuffer
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class StudioPreviewTest {
    private val sample = ThemeStudioDraft(ThemeScriptBundle(ThemeScriptManifest(1, "assets/example.js"), ThemeScriptDefaults.SOURCE, emptyMap()))
    private val env = StudioRenderEnvironment("T", ThemePreferenceValues(), ThemeScriptViewport(360f, 720f, 2f, 1f), "agent")
    private fun scene(text: String) = StudioScene.from(Json.parseToJsonElement(text).jsonObject)
    private val plan = StudioPreviewPlan("owner", "P", env, scene("""{"scene":"chat","focus":"aiMessage","time_ms":800}"""),
        listOf("light", "dark"), listOf(StudioPreviewSide("R0", "before", sample), StudioPreviewSide("R1", "after", sample)), "both")

    @Test fun beforeAndAfterUseIdenticalConditions() {
        val frames = plan.frames()
        assertEquals(listOf("before", "after", "before", "after"), frames.map { it.first })
        assertEquals(listOf("light", "light", "dark", "dark"), frames.map { it.second.mode })
        assertEquals(listOf("R0", "R1", "R0", "R1"), frames.map { it.second.revision })
        assertTrue(frames.all { it.second.options?.time == 800 && it.second.environmentId == env.id })
    }
    @Test fun aiMessageFocusMatchesTheAdvertisedExpandedState() {
        for (id in listOf("chat", "pages")) {
            val description = StudioScene.describe(id)
            assertTrue(JsonPrimitive("aiMessage") in description.getValue("focus").jsonArray)
            assertEquals(listOf(JsonPrimitive("expanded")), description.getValue("states").jsonObject.getValue("aiMessage").jsonArray)
            val page = if (id == "pages") ",\"page_id\":\"page.aiChat\"" else ""
            assertTrue(scene("""{"scene":"$id"$page,"focus":"aiMessage","state":"expanded","crop":"focus"}""").crop)
        }
        for (id in listOf("assistantMessage", "aiAvatar")) {
            assertThrows(StudioFailure::class.java) { scene("""{"scene":"chat","focus":"$id"}""") }
        }
    }
    @Test fun pendingComparisonRejectsEntireGroup() {
        val pending = sample.copy(sources = mapOf("theme.json" to ThemeStudioSourceBuffer("", "{", true)))
        val bad = plan.copy(sides = listOf(plan.sides.first().copy(draft = pending), plan.sides.last()))
        val error = assertThrows(StudioFailure::class.java) { bad.frames() }
        assertEquals("SOURCE_PENDING", error.code); assertEquals("R0", error.details.text("revision"))
    }
    @Test fun noRealObjectsOrSilentlyIgnoredOptions() {
        for (args in listOf("""{"scene":"pages","page_id":"page.memorySpaceDetail"}""", """{"scene":"navigation","popup":"modelMenu"}""",
            """{"scene":"components","focus":"aiMessage"}""", """{"scene":"chat","crop":"focus"}""",
            """{"scene":"chat","focus":"composer","state":"unknown"}""", """{"scene":"chat","max_edge_px":1600}""")) {
            assertThrows(StudioFailure::class.java) { scene(args) }
        }
        assertEquals("page.aiChat", scene("""{"scene":"pages","page_id":"page.aiChat"}""").page)
        assertTrue(scene("""{"scene":"components","focus":"button","state":"disabled","crop":"focus"}""").crop)
    }
    @Test fun focusRectRemainsInsideDeliveredImage() {
        assertEquals(StudioArea(6, 9, 20, 17), StudioArea(12, 18, 40, 34).scale(100, 100, 50, 50))
        assertEquals(StudioArea(0, 0, 1, 1), StudioArea(99, 99, 1, 1).scale(100, 100, 1, 1))
    }
    @Test fun previewReceiptCannotBeReusedAcrossRoleRevisionOrViewport() {
        val token = StudioPreviewReceipts.remember(plan)
        StudioPreviewReceipts.verify(token, "owner", "P", "R1", env.id)
        for (change in listOf(plan.copy(owner = "other"), plan.copy(project = "other"), plan.copy(sides = plan.sides.take(1)),
            plan.copy(env = env.copy(targetRevision = "T-new")), plan.copy(env = env.copy(inputStyle = "classic")))) {
            val failure = assertThrows(StudioFailure::class.java) {
                StudioPreviewReceipts.verify(token, change.owner, change.project, change.revision, change.env.id)
            }
            assertEquals("PREVIEW_STALE", failure.code)
        }
    }
}
