package com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.rendering

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.conversation.chat.waifu.WaifuProcessItem
import com.ai.assistance.operit.ui.features.conversation.chat.waifu.WaifuProcessToolCard
import com.ai.assistance.operit.util.markdown.MarkdownNodeStable
import com.ai.assistance.operit.util.markdown.MarkdownProcessorType
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ToolArgumentProgressAndroidTest {
    @get:Rule val compose = createComposeRule()
    private fun label(bytes: Long) = InstrumentationRegistry.getInstrumentation().targetContext
        .getString(R.string.tool_call_param_bytes, bytes)

    @Test fun shortReadShowsBytesThenRestoresPath() {
        val renderer = CustomXmlRenderer(enableDialogs = false)
        val opening = """<tool_demo name="read_file"><param name="path">a"""
        val content = mutableStateOf(opening)
        compose.setContent {
            MaterialTheme {
                renderer.RenderXmlContent(content.value, Modifier, MaterialTheme.colorScheme.onSurface, null, "read")
            }
        }
        compose.onNode(hasContentDescription(label(1), substring = true)).assertExists()
        compose.runOnIdle { content.value = opening + "中" }
        compose.onNode(hasContentDescription(label(4), substring = true)).assertExists()
        compose.runOnIdle { content.value = opening + "中</param></tool_demo>" }
        compose.onNode(hasContentDescription(label(4), substring = true)).assertDoesNotExist()
        compose.onNode(hasContentDescription("a中", substring = true)).assertExists()
    }

    @Test fun waifuProxyUsesTheSamePendingPayloadAndClearsItAtCompletion() {
        val prefix = """<tool name="package_proxy"><param name="tool_name">super_admin:terminal</param><param name="params">"""
        val body = "{\"command\":\"echo "
        val content = mutableStateOf(prefix + body)
        compose.setContent {
            MaterialTheme {
                val node = MarkdownNodeStable(MarkdownProcessorType.XML_BLOCK, content.value, emptyList())
                WaifuProcessToolCard(WaifuProcessItem.Tool(0, null), listOf(node), MaterialTheme.colorScheme.onSurface, false, "proxy")
            }
        }
        val bytes = body.toByteArray().size.toLong()
        compose.onNodeWithText(label(bytes)).assertExists()
        compose.runOnIdle { content.value += "文" }
        compose.onNodeWithText(label(bytes + 3)).assertExists()
        compose.runOnIdle { content.value += "\"}</param></tool>" }
        compose.onNodeWithText(label(bytes + 3)).assertDoesNotExist()
        compose.onNodeWithText("super_admin:terminal").assertExists()
    }
}
