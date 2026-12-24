package com.ai.assistance.operit.ui.features.conversation.chat.waifu

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.rendering.CustomXmlRenderer
import com.ai.assistance.operit.util.markdown.MarkdownNodeStable
import com.ai.assistance.operit.util.markdown.MarkdownProcessorType
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WaifuProxyToolAndroidTest {
    @get:Rule val compose = createComposeRule()

    private fun xml(value: String) = MarkdownNodeStable(MarkdownProcessorType.XML_BLOCK, value, emptyList())

    @Test fun expandedCardTracksTargetThroughResultAndRollback() {
        val prefix = """<tool name="package_proxy"><param name="tool_name">demo:read"""
        val request = xml(prefix + "</param></tool>")
        val result = xml("""<tool_result name="package_proxy" status="error"><content>失败详情</content></tool_result>""")
        val nodes = mutableStateOf(listOf(xml(prefix)))
        compose.setContent {
            MaterialTheme {
                val call = waifuProcessItems(nodes.value, true).items.single() as WaifuProcessItem.Tool
                WaifuProcessToolCard(call, nodes.value, MaterialTheme.colorScheme.primary, false, "test")
            }
        }
        compose.onNodeWithText("package_proxy").performClick()
        compose.runOnIdle { nodes.value = listOf(request) }
        compose.onAllNodes(hasText("demo:read"), useUnmergedTree = true).assertCountEquals(2)
        compose.runOnIdle { nodes.value = listOf(request, result) }
        compose.onNodeWithText("package_proxy").assertDoesNotExist()
        compose.onAllNodes(hasText("demo:read"), useUnmergedTree = true).assertCountEquals(2)
        compose.runOnIdle { nodes.value = listOf(xml(prefix)) }
        compose.onAllNodes(hasText("package_proxy"), useUnmergedTree = true).assertCountEquals(2)
    }

    @Test fun mixedHistoryXmlUsesTheSameProxyName() {
        val renderer = CustomXmlRenderer(waifuProcessMode = true)
        compose.setContent {
            MaterialTheme {
                renderer.RenderXmlContent(
                    xmlContent = """<tool name="proxy"><param name="tool_name">demo:write</param></tool>""",
                    modifier = Modifier, textColor = MaterialTheme.colorScheme.primary, xmlStream = null, renderInstanceKey = "test",
                )
            }
        }
        compose.onNodeWithText("demo:write").assertExists()
        compose.onNodeWithText("proxy").assertDoesNotExist()
    }
}
