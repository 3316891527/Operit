package com.ai.assistance.operit.ui.features.management.settings.screens.theme.studio

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ai.assistance.operit.core.theme.studio.*
import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.ai.assistance.operit.data.theme.script.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StudioCaptureHostTest {
    @get:Rule val compose = createComposeRule()
    private val queue = StudioCaptureQueue<StudioFrameInput, Bitmap> { it.recycle() }

    private fun sample(revision: String, color: String): StudioFrameInput {
        val manifest = ThemeScriptContract.decodeManifest("""{"apiVersion":1,"entry":"assets/main.js",
            "appearance":{"apiVersion":1,"surfaces":{"background":{"fillColor":"$color"}}}}""")
        return StudioFrameInput(revision, "target", "env", ThemeScriptBundle(manifest, ThemeScriptDefaults.SOURCE, emptyMap()),
            ThemePreferenceValues.defaultVisual().withString("custom_user_avatar_uri", "content://not-a-sample/avatar"),
            ThemeScriptViewport(360f, 720f, 1f, 1f), "light", "classic", "chat")
    }

    private fun attach() {
        compose.setContent {
            Box {
                StudioCaptureHost(queue)
                Box(Modifier.fillMaxSize().background(Color.Magenta))
            }
        }
        compose.waitUntil(5000) { queue.available }
    }

    @Test fun recordsOnlyReadySampleForRequestedRevision() {
        attach()
        for ((revision, fill) in listOf("R1" to "#224466", "R2" to "#773322")) {
            val input = sample(revision, fill)
            assertNull(input.isolatedValues().string("custom_user_avatar_uri"))
            val frame = runBlocking { queue.capture(input, 15000) { true } }
            try {
                assertEquals(360, frame.width); assertEquals(720, frame.height)
                assertEquals(android.graphics.Color.parseColor(fill), frame.getPixel(8, 64))
                assertTrue((0 until frame.width step 5).any { x ->
                    (0 until frame.height step 5).any { y -> frame.getPixel(x, y) != frame.getPixel(8, 64) }
                })
            } finally { frame.recycle() }
        }
    }

    @Test fun focusIsMeasuredWithinTheSyntheticFrame() {
        attach()
        val scene = com.ai.assistance.operit.core.theme.studio.StudioScene("components", null,
            "button", "disabled", null, true, 0, 320)
        val input = sample("R2", "#112233").copy(scene = "components", options = scene)
        val frame = runBlocking { queue.capture(input, 15000) { true } }
        try {
            val area = requireNotNull(input.area)
            assertTrue(area.x >= 0 && area.y >= 0 && area.width > 0 && area.height > 0)
            assertTrue(area.x + area.width <= frame.width && area.y + area.height <= frame.height)
        } finally { frame.recycle() }
    }

    @Test fun invalidScriptDoesNotYieldFrame() {
        attach()
        val input = sample("R3", "#112233")
        val invalid = input.copy(bundle = input.bundle.copy(source = "module.exports = {"))
        val failure = assertThrows(StudioFailure::class.java) {
            runBlocking { queue.capture(invalid, 15000) { true } }
        }
        assertEquals("RESULT_INVALID", failure.code)
        assertEquals("R3", failure.details.text("revision"))
        assertNotNull(failure.details["diagnostics"])
        assertNull(queue.pending.value)
    }
}
