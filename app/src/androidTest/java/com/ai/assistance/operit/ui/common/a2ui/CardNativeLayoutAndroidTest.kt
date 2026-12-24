package com.ai.assistance.operit.ui.common.a2ui

import com.ai.assistance.operit.core.chat.a2ui.protocol.CardExpress

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CardNativeLayoutAndroidTest {
    @get:Rule val compose = createComposeRule()

    private fun render(express: String, ready: String) {
        val source = CardExpress.compile(express.trimIndent())
        compose.setContent { MaterialTheme { A2uiCard(source, closed = true, streaming = false, blockIndex = 0) } }
        awaitText(ready)
    }

    private fun awaitText(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun stackPlacesBadgeBelowTitleWithinFrame() {
        render("""
            root = Stack(children=[Frame(minWidth=140,minHeight=96,child=Text(text="标题")),Layer(align="bottomEnd",child=Badge(text="状态"))])
        """, "状态")
        val title = compose.onNodeWithText("标题").fetchSemanticsNode().boundsInRoot
        val badge = compose.onNodeWithText("状态").fetchSemanticsNode().boundsInRoot
        assertTrue(badge.top > title.bottom)
    }

    @Test fun triggerHasOneAccessibleTargetAndOpensTheCorrectRepeatedBody() {
        render("""
            ${'$'}/list = [{id:"a",name:"甲",body:"甲详情"},{id:"b",name:"乙",body:"乙详情"}]
            root = Repeat(items=${'$'}/list,key="id",child=Popover(label=item(field="name"),trigger=Badge(text="查看"),child=Text(text=item(field="body"))))
        """, "查看")
        compose.onNode(hasContentDescription("乙") and hasClickAction()).assertHeightIsAtLeast(48.dp).performClick()
        awaitText("乙详情")
        compose.onNodeWithText("甲详情").assertDoesNotExist()
    }

    @Test fun tableCellRetainsLocalButtonEvent() {
        render("""
            ${'$'}/value = "未选"
            btn = Button(child=Text(text="选择"),action=Event(name="local_action",context={op:"set",path:"/value",value:"已选"}))
            root = Table(columns=["状态","操作"],columnWidths=[96,112],maxHeight=96,children=[TableRow(children=[Text(text=${'$'}/value),btn])])
        """, "未选")
        compose.onNodeWithText("选择").assertIsEnabled().performClick()
        awaitText("已选")
    }
}
