package com.ai.assistance.operit.ui.common.a2ui

import androidx.test.platform.app.InstrumentationRegistry
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.chat.a2ui.protocol.CardExpress
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CardFormContentAndroidTest {
    @get:Rule val compose = createComposeRule()

    private fun render(express: String, ready: SemanticsMatcher) {
        val source = CardExpress.compile(express.trimIndent())
        compose.setContent { MaterialTheme { A2uiCard(source, closed = true, streaming = false, blockIndex = 0) } }
        compose.waitUntil(5_000) { compose.onAllNodes(ready).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun outsideLabelStillNamesEditableNodeAndPreservesDigits() {
        val field = hasContentDescription("编号") and hasSetTextAction()
        render("""
            ${'$'}/s = {id:"007"}
            root = Column(children=[TextField(label="编号",mask="digits",value=${'$'}/s/id),Text(text=${'$'}/s/id)])
        """, field)
        compose.onNode(field).performTextReplacement("00x")
        compose.onNode(field).assertTextContains("007")
        compose.onNode(field).performTextReplacement("0002")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("0002").fetchSemanticsNodes().size == 2 }
    }

    @Test fun disclosureKeepsFullTouchTargetAndDisabledDateStaysLocked() {
        val button = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)
        render("""
            ${'$'}/s = {open:false,day:"2026-12-24"}
            root = Expandable(label="安排",expanded=${'$'}/s/open,children=[DatePicker(label="日期",value=${'$'}/s/day,disabled=true)])
        """, hasText("安排") and button)
        val entry = compose.onNode(hasText("安排") and button)
        entry.assertHeightIsAtLeast(48.dp).performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("日期").fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasText("2026-12-24") and button).assertIsNotEnabled()
        entry.performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("日期").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun busyButtonKeepsItsLabelAndCannotSubmit() {
        render("""root = Button(child=Text(text="保存中"),variant="primary",loading=true,action=Event(name="ai_submit"))""",
            hasText("保存中"))
        compose.onNodeWithText("保存中").assertIsNotEnabled()
    }

    @Test fun wrappingDoesNotMutateCopiedSource() {
        val source = "  a  =  1\n    b = 2\n"
        var copied = ""
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalCardBrowse provides true) { CardCodeBlock(source, Modifier) { copied = it } }
            }
        }
        val toggle = SemanticsMatcher.keyIsDefined(SemanticsProperties.ToggleableState)
        compose.onNode(toggle).assertIsOff().performClick().assertIsOn()
        compose.onNode(hasClickAction() and !toggle).performClick()
        compose.runOnIdle { assertEquals(source, copied) }
    }

    @Test fun invalidImagesOnlyOfferDetailsAndMediaStartsWithSourcePrompt() {
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalCardBrowse provides true) {
                    Column {
                        CardResourceLink("文件", "说明", "invalid", true, true, Modifier) { error("无效链接") }
                        CardMedia("Audio", "https://example.org/a", "试听")
                        CardMedia("Image", "invalid", "无效图片")
                    }
                }
            }
        }
        compose.onNodeWithText("文件").assertHasNoClickAction()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        compose.onNode(hasText("试听") and hasText("example.org")).assertHasClickAction()
        compose.onAllNodes(hasClickAction()).assertCountEquals(2)
        compose.onNodeWithText(context.getString(R.string.image_load_failed)).performClick()
        compose.onNodeWithText(context.getString(R.string.a2ui_bad_url)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.a2ui_retry_media)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.common_close)).performClick()
    }

    @Test fun pressableCodeDoesNotInstallNestedActions() {
        render("""root = Pressable(label="查看",child=Code(text="print(1)"),action=Event(name="ai_submit"))""",
            hasText("print(1)"))
        compose.onAllNodes(hasClickAction()).assertCountEquals(1)
    }
}
