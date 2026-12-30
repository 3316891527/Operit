package com.ai.assistance.operit.data.theme.script

import com.ai.assistance.operit.data.theme.script.authoring.ThemeSourceSchema
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import org.junit.Assert.*
import org.junit.Test

class ThemePageBackgroundsTest {
    @Test
    fun independentPagePaintWinsAndAnEmptyPageFollowsTheChat() {
        val paint = ThemeScriptSurface(fillColor = "#123456")
        assertEquals("page.packages", pageBackgroundSource("page.packages", paint, paint))
        assertEquals(CHAT_PAGE_BACKGROUND_ID, pageBackgroundSource("page.packages", ThemeScriptSurface(), paint))
        assertNull(pageBackgroundSource("page.packages", null, null))
        assertNull(pageBackgroundSource(CHAT_PAGE_BACKGROUND_ID, ThemeScriptSurface(), ThemeScriptSurface()))
    }

    @Test
    fun independentLayersRemainValidPagePaint() {
        val page = ThemeScriptSurface(layers = listOf(ThemeScriptLayer("rect", color = "#123456")))
        assertEquals("page.packages", pageBackgroundSource("page.packages", page, ThemeScriptSurface(fillColor = "#654321")))
    }

    @Test
    fun bulkFollowRemovesAllPageOverridesInEveryModeAndPreservesChatAndOtherComponents() {
        val paint = ThemeScriptSurface(fillColor = "#123456")
        val surfaces = (ThemeStyleTargets.pageIds + setOf("background", "button")).associateWith { paint }
        val appearance = ThemeScriptAppearance(1, surfaces = surfaces,
            modes = mapOf("light" to ThemeAppearanceMode(surfaces = surfaces), "dark" to ThemeAppearanceMode(surfaces = surfaces)))
        val result = appearance.followChatBackgrounds()
        assertEquals(setOf(CHAT_PAGE_BACKGROUND_ID, "background", "button"), result.surfaces.keys)
        result.modes.values.forEach { assertEquals(result.surfaces, it.surfaces) }
        assertEquals(surfaces, appearance.surfaces)
        assertEquals(result, result.followChatBackgrounds())
    }
    @Test
    fun everyPageRetainsIndependentGradientsInBothModesAfterJsonRoundTrip() {
        val gradient = ThemeGradient(stops = listOf(ThemeGradientStop(0f, "#123456"), ThemeGradientStop(1f, "#654321")))
        val surfaces = ThemeStyleTargets.pageIds.associateWith { ThemeScriptSurface(fillGradient = gradient) }
        val before = ThemeScriptAppearance(1, modes = mapOf("light" to ThemeAppearanceMode(surfaces = surfaces), "dark" to ThemeAppearanceMode(surfaces = surfaces)))
        val json = ThemeScriptContract.json
        val after = json.decodeFromString<ThemeScriptAppearance>(json.encodeToString(before))
        ThemeScriptContract.validate(after, ThemeScriptManifest(1, "assets/main.js"))
        listOf("light", "dark").forEach { mode ->
            val active = after.forMode(mode)
            ThemeStyleTargets.pageIds.forEach { id ->
                val page = active.surfaces.getValue(id)
                assertEquals(gradient, page.fillGradient)
                assertEquals(id, pageBackgroundSource(id, page, active.surfaces[CHAT_PAGE_BACKGROUND_ID]))
            }
        }
    }

    @Test
    fun retiredPagesRemainReadableInResultsAndManifests() {
        for (id in listOf("page.tokenConfig", "page.help")) {
            assertRetiredPageReadable(id)
            assertFalse(id in ThemeSourceSchema.allowedKeys(listOf("surfaces")).orEmpty())
            assertFalse(id in ThemeSourceSchema.allowedKeys(listOf("modes", "dark", "surfaces")).orEmpty())
        }
    }

    private fun assertRetiredPageReadable(id: String) {
        val source = """{
            "apiVersion":1,
            "surfaces":{"$id":{"fillColor":"#123456","backgroundBlur":6}},
            "modes":{"dark":{"surfaces":{"$id":{"fillColor":"#654321","backgroundBlur":4}}}}
        }"""
        val manifest = ThemeScriptManifest(1, "assets/main.js")
        val appearance = ThemeScriptContract.decodeResult(source, manifest)
        val imported = ThemeScriptContract.decodeManifest(
            """{"apiVersion":1,"entry":"assets/main.js","appearance":$source}"""
        )
        assertEquals(appearance, imported.appearance)
        assertEquals("#123456", appearance.surfaces.getValue(id).fillColor)
        assertEquals(6f, appearance.surfaces.getValue(id).backgroundBlur, 0f)
        assertEquals(4f, appearance.forMode("dark").surfaces.getValue(id).backgroundBlur, 0f)
        val restored = ThemeScriptContract.decodeResult(ThemeScriptContract.json.encodeToString(appearance), manifest)
        assertEquals(appearance, restored)
        assertFalse(id in ThemeStyleTargets.pageIds)
    }
}
