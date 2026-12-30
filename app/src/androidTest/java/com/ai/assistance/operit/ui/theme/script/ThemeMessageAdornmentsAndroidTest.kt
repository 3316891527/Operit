package com.ai.assistance.operit.ui.theme.script

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ai.assistance.operit.core.theme.studio.ThemeScriptFailure
import com.ai.assistance.operit.core.theme.studio.ThemeScriptResolver
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.ai.assistance.operit.data.theme.script.*
import com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.adornments.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZoneId
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class ThemeMessageAdornmentsAndroidTest {
    @get:Rule val compose = createComposeRule()

    private fun evaluate(body: String) = runBlocking {
        val source = """
            module.exports = { apiVersion: 1, render: c => c.appearance, message: {
                textDecorators() { return []; }, adornments(context, msg) { $body }
            }};
        """.trimIndent()
        val bundle = ThemeScriptBundle(ThemeScriptManifest(1, "assets/main.js"), source, emptyMap())
        val input = ThemeScriptContext(
            mode = "dark", viewport = ThemeScriptViewport.fromPixels(1080, 1920, 3f, 1f),
            colors = mapOf("onSurface" to "#FFEFEFEF"),
            settings = ThemeScriptSettings(emptyMap(), emptyMap(), emptyMap(), emptyMap()),
        )
        ThemeScriptResolver.resolve(bundle, input)
    }

    @Test fun oneQuickJsTemplateBindsMultipleRecordsAndStatesAfterEngineClose() {
        val result = evaluate("""
            if (!Object.isFrozen(context) || !Object.isFrozen(msg)) throw Error("非只读");
            if ("content" in msg || "draft" in msg || "thinking" in msg || "toolName" in msg) throw Error("暴露原文");
            return [{id:"activity",type:"text",target:"aiAvatar",position:"bottom",
                text:msg.aiState({idle: msg.text`${'$'}{msg.roleName} · ${'$'}{msg.totalTokens}`, writing:"输入中"})}];
        """)
        assertSame(ThemeTextDecorators.Empty, result.textDecorators)
        val label = result.adornments.nodes.single().content as AdornmentText
        fun text(name: String, count: Long, state: String) = label.resolveText(
            ChatMessage("ai", timestamp = 1L, roleName = name, outputTokens = count),
            AdornmentStatus(ai = state), { 0L }, { ZoneId.of("UTC") },
        )
        assertEquals("甲 · 20", text("甲", 20, "idle"))
        assertEquals("乙 · 12", text("乙", 12, "idle"))
        assertEquals("输入中", text("乙", 12, "writing"))
        assertNull(text("甲", 20, "processing"))
    }

    @Test fun nativeBindingsRejectCoercionAndReportTheInvalidTemplateField() {
        fun rejected(text: String) = assertThrows(ThemeScriptFailure::class.java) {
            evaluate("return [{id:'clock',type:'text',target:'aiMessage',position:'outerSide',text:$text}];")
        }
        rejected("'角色：' + msg.roleName")
        rejected("`${'$'}{msg.roleName}`")
        rejected("[{source:'roleName'}]")
        val problem = rejected("msg.currentTime('HH:mm','Mars/Home')").diagnostic
        assertTrue(problem.file.endsWith("message.adornments(context, msg)"))
        assertEquals(listOf("clock", "text", "0", "timeZone"), problem.path)
    }

    @Test fun twoOutsideLabelsMirrorAndAlignToTheBubbleWithoutOwningItsClick() {
        val template = evaluate("""
            return ["user", "ai"].flatMap(side => ["innerSide", "outerSide"].map(position => ({
                id: side + position, type:"text", target: side + "Message", position,
                alignment:"bottom", gap:4, text: side + (position === "innerSide" ? "中" : "外")
            })));
        """).adornments
        val direction = mutableStateOf(LayoutDirection.Ltr)
        var clicks = 0
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(
                    LocalLayoutDirection provides direction.value,
                    LocalThemeScriptState provides ThemeScriptState.Ready(
                        ThemeScriptAppearance(apiVersion = 1), emptyMap(), ThemeTextDecorators.Empty, template,
                    ),
                    LocalAdornmentStatus provides AdornmentStatus(),
                ) {
                    Column(Modifier.width(248.dp)) {
                        for (sender in listOf("user", "ai")) {
                            AdornedBubbleBox(ChatMessage(sender, timestamp = 1L)) {
                                Box(Modifier.size(90.dp, 52.dp).testTag(sender).clickable { clicks++ })
                            }
                        }
                    }
                }
            }
        }
        for (rtl in listOf(false, true)) {
            compose.runOnIdle { direction.value = if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr }
            for (sender in listOf("user", "ai")) {
                val bubble = compose.onNodeWithTag(sender).fetchSemanticsNode().boundsInRoot
                val inner = compose.onNodeWithText(sender + "中").assertHasNoClickAction().fetchSemanticsNode().boundsInRoot
                val outer = compose.onNodeWithText(sender + "外").assertHasNoClickAction().fetchSemanticsNode().boundsInRoot
                if ((sender == "user") != rtl) assertTrue(inner.right < bubble.left && outer.left > bubble.right)
                else assertTrue(outer.right < bubble.left && inner.left > bubble.right)
                assertTrue(abs(inner.bottom - bubble.bottom) <= 1f && abs(outer.bottom - bubble.bottom) <= 1f)
                compose.onNodeWithTag(sender).performClick()
            }
        }
        compose.runOnIdle { assertEquals(4, clicks) }
    }

    @Test fun avatarLabelIsOutsideTheAvatarAndMissingBranchReservesNoGap() {
        val template = evaluate("""
            return [{id:"draft",type:"text",target:"userAvatar",position:"bottom",gap:6,
                text:msg.userState({draft:"未发"})}];
        """).adornments
        val state = mutableStateOf(AdornmentStatus(user = "draft"))
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(
                    LocalThemeScriptState provides ThemeScriptState.Ready(
                        ThemeScriptAppearance(apiVersion = 1), emptyMap(), ThemeTextDecorators.Empty, template,
                    ),
                    LocalAdornmentStatus provides state.value,
                ) {
                    Box(Modifier.testTag("column")) {
                        AdornedAvatar(ChatMessage("user", timestamp = 1L)) {
                            Box(Modifier.size(32.dp).testTag("avatar"))
                        }
                    }
                }
            }
        }
        val avatar = compose.onNodeWithTag("avatar").fetchSemanticsNode().boundsInRoot
        val label = compose.onNodeWithText("未发").assertHasNoClickAction().fetchSemanticsNode().boundsInRoot
        assertTrue(label.top > avatar.bottom)
        compose.runOnIdle { state.value = AdornmentStatus() }
        compose.onNodeWithText("未发").assertDoesNotExist()
        assertEquals(avatar.size, compose.onNodeWithTag("column").fetchSemanticsNode().boundsInRoot.size)
    }
}
