package com.ai.assistance.operit.ui.features.conversation.workspace.markdown

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ai.assistance.operit.ui.features.conversation.workspace.OpenFileInfo
import com.ai.assistance.operit.ui.features.conversation.workspace.editor.EditorSession
import com.ai.assistance.operit.ui.features.conversation.workspace.links.WorkspaceFileLink
import com.ai.assistance.operit.util.markdown.MarkdownProcessorType
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkspaceMarkdownPreviewAndroidTest {
    @get:Rule val compose = createComposeRule()

    @Test fun locatingANestedHeadingFindsItsOffscreenContainer() = runBlocking {
        val session = EditorSession("# Home\n\n> ## Nested\n\n```md\n# False\n```\n")
        val document = prepareWorkspaceMarkdownDocument(session.document.snapshot())
        val index = checkNotNull(document.findNestedItem("nested"))
        assertTrue(document.nodes[index].content.contains("## Nested"))
        assertEquals(null, document.findNestedItem("false"))
    }

    @Test fun previewUsesThePreparedVersionAndReflectsUnsavedChanges() {
        val session = EditorSession("# 原标题\n")
        val observed = AtomicReference<WorkspaceMarkdownDocument?>()
        var preview by mutableStateOf(false)
        compose.setContent {
            val prepared by rememberWorkspaceMarkdownDocument(session, preview, active = true)
            SideEffect { observed.set(prepared) }
        }
        compose.waitUntil(10_000) { observed.get() != null }
        val prepared = checkNotNull(observed.get())
        compose.runOnIdle { preview = true }
        compose.runOnIdle {
            assertSame(prepared, observed.get())
            preview = false
            session.document.setText("# 未保存标题\n")
            session.status = session.status.copy(revision = session.document.version)
            preview = true
        }
        compose.waitUntil(10_000) { observed.get()?.headings?.singleOrNull()?.title == "未保存标题" }
        compose.runOnIdle {
            assertTrue(checkNotNull(observed.get()).matches(session.document.snapshot()))
        }
    }

    @Test fun directoryCanJumpToAHeadingOutsideTheInitialViewport() {
        val text = buildString {
            append("# 开始\n\n")
            repeat(100) { append("正文 $it\n\n---\n\n") }
            append("# 末尾标题\n\n段落。\n\n" + "行\n\n---\n\n".repeat(20))
        }
        val session = EditorSession(text)
        val file = OpenFileInfo(path = "/sdcard/example.md", content = text, lastModified = 0L)
        var outline by mutableStateOf(false)
        val prepared = AtomicReference<WorkspaceMarkdownDocument?>()
        compose.setContent {
            val document by rememberWorkspaceMarkdownDocument(session, previewRequested = true, active = true)
            SideEffect { prepared.set(document) }
            MaterialTheme {
                WorkspaceMarkdownPreview(file, document, onFileLink = {}, outlineVisible = outline, onOutlineDismiss = { outline = false })
            }
        }
        compose.waitUntil(10_000) { prepared.get() != null }
        assertEquals(listOf("开始", "末尾标题"), checkNotNull(prepared.get()).headings.map { it.title })
        val scroll = compose.onNode(hasScrollAction())
        assertEquals(0f, scroll.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value(), 0f)
        compose.runOnIdle { outline = true }
        compose.onNodeWithText("末尾标题").performClick()
        // 目录退场后只剩预览列表，滚动语义包含新的首项索引。
        compose.waitForIdle()
        assertTrue(scroll.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value() > 0f)
    }

    @Test fun linkJumpsToAnExplicitAnchorOutsideTheViewport() {
        val source = buildString {
            append("[查看制作步骤](#Quick+%E5%BC%80%E5%A7%8B)\n\n")
            repeat(100) { append("段落 $it\n\n---\n\n") }
            append("<a id=\"Quick+开始\"></a>\n\n## 第一次制作\n\n")
            repeat(30) { append("示例 $it\n\n---\n\n") }
        }
        val session = EditorSession(source)
        val file = OpenFileInfo(path = "/sdcard/guide.md", content = source, lastModified = 0L)
        val document = runBlocking { prepareWorkspaceMarkdownDocument(session.document.snapshot()) }
        val anchorIndex = checkNotNull(document.anchors["Quick+开始"])
        assertEquals(MarkdownProcessorType.ANCHOR, document.nodes[anchorIndex].type)
        assertTrue(document.nodes.none { it.type == MarkdownProcessorType.XML_BLOCK })
        compose.setContent {
            MaterialTheme { WorkspaceMarkdownPreview(file, document, onFileLink = {}) }
        }
        compose.onNodeWithContentDescription("查看制作步骤", substring = true).performTouchInput {
            click(Offset(12f, centerY))
        }
        compose.onNodeWithContentDescription("第一次制作", substring = true).assertIsDisplayed()
    }

    @Test fun detailsToggleReflowsFollowingContentAndRendersAClickableLink() {
        val source = """
            <details>
            <summary>源码核对入口</summary>

            [工程与模型](starter/README.md)

            </details>

            ## 独立动作按钮容器
        """.trimIndent()
        val session = EditorSession(source)
        val file = OpenFileInfo(path = "/sdcard/guide.md", content = source, lastModified = 0L)
        val document = runBlocking { prepareWorkspaceMarkdownDocument(session.document.snapshot()) }
        val clickedFile = AtomicReference<WorkspaceFileLink?>()
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                WorkspaceMarkdownPreview(file, document, onFileLink = clickedFile::set)
            }
        }
        val following = compose.onNodeWithContentDescription("独立动作按钮容器", substring = true)
        val title = compose.onNodeWithText("源码核对入口")
        val link = compose.onNodeWithContentDescription("工程与模型", substring = true)
        val collapsedTop = following.fetchSemanticsNode().boundsInRoot.top
        link.assertDoesNotExist()
        title.performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithContentDescription("工程与模型", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(following.fetchSemanticsNode().boundsInRoot.top > collapsedTop)
        link.performTouchInput { click(Offset(12f, centerY)) }
        compose.runOnIdle { assertEquals("/sdcard/starter/README.md", clickedFile.get()?.path) }
        title.performClick()
        link.assertDoesNotExist()
        assertEquals(collapsedTop, following.fetchSemanticsNode().boundsInRoot.top, 0f)
    }

}
