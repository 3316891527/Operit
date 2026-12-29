package com.ai.assistance.operit.ui.common.composedsl

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgComposeDslNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ToolPkgComposeDslControlsAndroidTest {
    @get:Rule val compose = createComposeRule()

    private fun action(id: String) = mapOf("__actionId" to id)
    private fun text(value: String) = ToolPkgComposeDslNode("Text", mapOf("text" to value), emptyList())

    @Test fun submitReadsLocalEditorBeforeTheScriptEcho() {
        val events = mutableListOf<Pair<String, Any?>>()
        val field = ToolPkgComposeDslNode(
            "TextField",
            mapOf("value" to "", "onValueChange" to action("edit"), "onSubmitted" to action("submit"),
                "singleLine" to true, "imeAction" to "search"),
            emptyList(), mapOf("label" to listOf(text("名称")))
        )
        compose.setContent {
            MaterialTheme {
                RenderToolPkgComposeDslNode(field, onAction = { id, value -> events.add(id to value) },
                    onTextInputAction = { id, value -> events.add(id to value) })
            }
        }
        val editor = compose.onNode(hasSetTextAction())
        editor.performClick()
        editor.performTextReplacement("汉字🙂")
        editor.performImeAction()
        compose.runOnIdle { assertEquals(listOf("edit" to "汉字🙂", "submit" to "汉字🙂"), events) }
    }

    @Test fun scrollPastStaticHeaderAndInvokeLastMaterializedRow() {
        val range = mutableStateOf(0 until 12)
        val clicked = mutableListOf<String>()
        compose.setContent {
            val rows = range.value
            val viewport = mapOf("itemCount" to 10000, "staticItemCount" to 1, "firstIndex" to rows.first,
                "itemExtent" to 48, "onRangeChanged" to action("range"))
            val items = rows.map { index ->
                ToolPkgComposeDslNode("InkWell", mapOf("onClick" to action("row:$index")), listOf(text("第 $index 行")))
            }
            val list = ToolPkgComposeDslNode("LazyColumn", mapOf("viewport" to viewport), listOf(text("表头")) + items)
            MaterialTheme {
                RenderToolPkgComposeDslNode(list, Modifier.width(240.dp).height(144.dp), onAction = { id, value ->
                    if (id == "range") {
                        val request = value as Map<*, *>
                        range.value = (request["firstIndex"] as Int) until (request["lastIndex"] as Int)
                    } else clicked.add(id)
                })
            }
        }
        compose.onNodeWithText("表头").assertIsDisplayed()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(10000)
        compose.waitUntil(5000) { 9999 in range.value }
        compose.onNodeWithText("第 9999 行").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertTrue(range.value.first > 9900)
            assertEquals(listOf("row:9999"), clicked)
        }
    }
}
