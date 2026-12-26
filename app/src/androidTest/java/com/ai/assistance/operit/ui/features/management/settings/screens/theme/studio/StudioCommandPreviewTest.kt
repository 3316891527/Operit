package com.ai.assistance.operit.ui.features.management.settings.screens.theme.studio

import android.graphics.BitmapFactory
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ai.assistance.operit.core.theme.studio.*
import com.ai.assistance.operit.core.tools.StudioResultData
import com.ai.assistance.operit.core.tools.commands.PlatformCommandDispatcher
import com.ai.assistance.operit.core.tools.commands.PlatformCommandExecutor
import com.ai.assistance.operit.core.tools.commands.studio.StudioCommands
import com.ai.assistance.operit.core.tools.protocol.AITool
import com.ai.assistance.operit.core.tools.protocol.ToolParameter
import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import com.ai.assistance.operit.data.preferences.scriptSettings
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.ai.assistance.operit.data.theme.script.*
import com.ai.assistance.operit.data.theme.studio.*
import com.ai.assistance.operit.ui.theme.script.StudioScriptRuntimeImpl
import java.io.File
import java.util.UUID
import kotlinx.serialization.json.*
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 通过真实 CLI 和 QuickJS 绘制合成样例，不绑定设备中任何已保存角色。 */
@RunWith(AndroidJUnit4::class)
class StudioCommandPreviewTest {
    @get:Rule val compose = createComposeRule()

    @Test fun commandRoundTripResolvesDarkOverrideAndDeliversOnlyTheRequestedCrop() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "studio-test-${UUID.randomUUID()}")
        val turn = StudioMediaTurn("preview-chat", "sample", false, true)
        val values = ThemePreferenceValues.defaultVisual()
        val env = StudioEnvironment(turn.chatId, turn.cardId, StudioCommands.available, false, true,
            emptySet(), { values.scriptSettings() }, StudioNativePreview.scenes)
        val host = object : StudioProjectHost {
            override suspend fun resolve(type: String, id: String?) = StudioBinding("card", "sample", "T1", "absent", false)
            override fun source(input: JsonObject) = error("No external files")
            override fun open(target: StudioBinding, params: JsonObject) = ThemeStudioDraft(ThemeScriptBundle(
                ThemeScriptManifest(1, "assets/main.js"), ThemeScriptDefaults.SOURCE, emptyMap()))
        }
        val assets = AndroidStudioAssets(context, StudioInputs(context) { false }, turn)
        val engine = StudioScriptRuntimeImpl(File(root, "fonts"))
        val debug = StudioDebug(StudioAnalysis(engine, assets)) { target, args ->
            StudioRenderEnvironment.select(target, values, args) { ThemeScriptViewport(360f, 720f, 1f, 1f) }
        }
        val owner = fingerprint(turn.chatId, "sample")
        val dispatcher = PlatformCommandDispatcher(emptyList(), { false }, { true }, { tool ->
            StudioCommands.execute(tool, env) {
                StudioProjects(StudioVault(root, owner), host, owner, assets, debug, AndroidStudioPreview(root, turn))
            }
        }, "denied")
        val executor = PlatformCommandExecutor(dispatcher::execute, { emptyList() }, { null }, { true }, "/skills")
        fun invoke(name: String, args: JsonObject): JsonObject {
            val array = JSONArray(listOf("theme_studio", name, args.toString()))
            val result = executor.execute(AITool("execute_cli_command", listOf(ToolParameter("args", array.toString()))))
            assertTrue(result.error, result.success)
            return (result.result as StudioResultData).body
        }
        compose.setContent { Box { StudioCaptureHost() } }
        compose.waitUntil(5000) { StudioNativePreview.queue.available }
        try {
            val opened = invoke("project_open", buildJsonObject { put("from", "blank"); put("request_id", "make") })
            val project = opened.getValue("project_id")
            val edited = invoke("source_write", buildJsonObject {
                put("project_id", project); put("expected_revision", opened.getValue("revision")); put("request_id", "write")
                put("file", "assets/main.js")
                put("text", """module.exports={apiVersion:1,render(c){return {apiVersion:1,surfaces:{button:{fillColor:c.mode==='dark'?'#103050':'#F0F2F4'}}}}};""")
            })
            val current = buildJsonObject { put("project_id", project); put("expected_revision", edited.getValue("revision")) }
            val report = invoke("validate", current)
            assertTrue(report.flag("valid")); assertEquals(2, report.getValue("checked_modes").jsonArray.size)
            val resolved = invoke("resolve", JsonObject(current + buildJsonObject {
                put("mode", "dark"); putJsonArray("path") { add("surfaces"); add("button"); add("fillColor") }
            }))
            assertEquals("#103050", resolved.text("resolved")); assertTrue(resolved.flag("changed_by_script"))
            val preview = invoke("preview", JsonObject(current + buildJsonObject {
                put("scene", "components"); put("focus", "button"); put("crop", "focus"); put("delivery", "chat")
                put("compare_to", opened.getValue("revision")); putJsonArray("modes") { add("dark") }
            }))
            val frames = preview.getValue("frames").jsonArray.map { it.jsonObject }
            assertEquals(listOf("before", "after"), frames.map { it.text("side") })
            for (frame in frames) {
                val id = checkNotNull(frame.text("image_id"))
                assertNull(StudioImageStore.preview("other-chat", id))
                assertNull(StudioImageStore.aspectRatio("other-chat", id))
                assertEquals(StudioImageStore.Lookup.OtherChat, StudioImageStore.lookup("other-chat", id))
                val file = checkNotNull(StudioImageStore.preview(turn.chatId, id))
                val image = checkNotNull(BitmapFactory.decodeFile(file.path))
                try {
                    assertEquals(listOf(0, 0, image.width, image.height), frame.getValue("rect_px").jsonArray.map { it.jsonPrimitive.int })
                    assertTrue(image.width in 1..360 && image.height in 1 until 720)
                    assertEquals(image.width.toFloat() / image.height,
                        checkNotNull(StudioImageStore.aspectRatio(turn.chatId, id)), .001f)
                } finally { image.recycle() }
            }
            val output = checkNotNull(turn.finish("{}", 64000) { true })
            assertEquals(frames.size, output.cards.size)
            output.cards.forEachIndexed { index, source ->
                val info = checkNotNull(StudioImageStore.cardInfo(turn.chatId, source))
                assertEquals(frames[index].text("image_id"), info.reference)
                assertNull(StudioImageStore.cardInfo("other-chat", source))
                assertNull(StudioImageStore.cardInfo(turn.chatId, source + "!"))
            }
        } finally { turn.close(); root.deleteRecursively() }
    }
}
