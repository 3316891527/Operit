package com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.timeline

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.preferences.ToolCollapseMode
import com.ai.assistance.operit.ui.common.markdown.MarkdownGroupedItem
import com.ai.assistance.operit.util.stream.MutableSharedStreamImpl
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StaticTimelineMemoryAndroidTest {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun overlappingHistoryKeepsSplitKeysAndExpansionWhileVariantsStayIsolated() {
        val older = ChatMessage(sender = "user", timestamp = 100L, content = "更早的消息")
        val newer = ChatMessage(sender = "user", timestamp = 300L, content = "更新的消息")
        val detailed = ChatMessage(
            sender = "ai",
            timestamp = 200L,
            content = "<tool name=\"read_file\"><param name=\"path\">test.txt</param></tool>\n" +
                "<tool_result name=\"read_file\"><content>${"长结果".repeat(12_000)}</content></tool_result>\n" +
                "原回答的尾段。",
        )
        val candidate = detailed.copy(content = "候选答案。", sections = emptyList(), selectedVariantIndex = 1)
        val history = mutableStateOf(listOf(detailed, newer))
        val rendered = AtomicReference<List<ChatTimelineEntry>>(emptyList())
        composeRule.setContent {
            MaterialTheme {
                val entries = rememberChatTimelineEntries(history.value, "history", true, true, ToolCollapseMode.ALL)
                SideEffect { rendered.set(entries) }
            }
        }
        fun currentSlices(): List<ChatMessageSlice> = rendered.get().mapNotNull { it.slice }
        fun awaitAnswer(text: String) {
            composeRule.waitUntil(20_000) {
                currentSlices().firstOrNull()?.renderNodes?.any { text in it.content } == true
            }
        }
        awaitAnswer("原回答的尾段")
        val initialKey = rendered.get().first().key
        val renderer = currentSlices().first().grouper
        val originalNodes = currentSlices().first().renderNodes
        lateinit var groupKey: String
        composeRule.runOnIdle {
            assertNull(currentSlices().first().streamingState)
            assertTrue(currentSlices().first().split)
            groupKey = renderer.group(originalNodes, "history")
                .filterIsInstance<MarkdownGroupedItem.Group>().single().stableKey
            renderer.expansionOverrides[groupKey] = false
        }
        val collapsedCount = composeRule.runOnIdle { currentSlices().size }
        composeRule.runOnIdle { renderer.expansionOverrides[groupKey] = true }
        composeRule.waitUntil(20_000) { currentSlices().size > collapsedCount }
        val expandedKeys = rendered.get().filter { it.slice != null }.map { it.key }

        composeRule.runOnIdle { history.value = listOf(older, detailed) }
        composeRule.runOnIdle {
            val entries = rendered.get()
            assertEquals(listOf(0, 1), entries.map { it.messageIndex }.distinct())
            assertEquals(expandedKeys, entries.filter { it.slice != null }.map { it.key })
            assertSame(originalNodes, currentSlices().first().renderNodes)
            assertEquals(true, currentSlices().first().grouper.expansionOverrides[groupKey])
            history.value = listOf(older, candidate)
        }
        awaitAnswer("候选答案")
        composeRule.runOnIdle {
            val entry = rendered.get().last()
            assertNotEquals(initialKey, entry.key)
            val slice = requireNotNull(entry.slice)
            assertNull(slice.streamingState)
            assertTrue(slice.grouper.expansionOverrides.isEmpty())
            assertTrue(slice.renderNodes.none { "原回答的尾段" in it.content })
        }
    }

    @Test
    fun finishingStreamKeepsLastFrameUntilStaticNodesAreReady() {
        val source = MutableSharedStreamImpl<String>(replay = Int.MAX_VALUE)
        val message = ChatMessage(sender = "ai", timestamp = 100L, contentStream = source)
        val history = mutableStateOf(listOf(message))
        val rendered = AtomicReference<ChatMessageSlice?>()
        val finishingFrames = mutableListOf<String?>()
        composeRule.setContent {
            MaterialTheme {
                val entries = rememberChatTimelineEntries(history.value, "stream", true, true, ToolCollapseMode.ALL)
                val slice = entries.firstOrNull()?.slice
                val finishing = history.value.single().contentStream == null
                SideEffect {
                    rendered.set(slice)
                    if (finishing) {
                        assertNull(slice?.streamingState)
                        finishingFrames += slice?.renderNodes?.joinToString("") { it.content }
                    }
                }
            }
        }
        try {
            composeRule.waitUntil(20_000) { source.subscriptionCount > 0 }
            runBlocking { source.emit("流式正文已经显示。\n") }
            composeRule.waitUntil(20_000) {
                rendered.get()?.renderNodes?.any { "流式正文" in it.content } == true
            }
            composeRule.runOnIdle {
                checkNotNull(rendered.get()?.streamingState)
                history.value = listOf(message.copy(content = "定稿正文。", contentStream = null))
            }
            composeRule.waitUntil(20_000) {
                rendered.get()?.renderNodes?.any { "定稿正文" in it.content } == true && source.subscriptionCount == 0
            }
            composeRule.runOnIdle {
                assertTrue(finishingFrames.firstOrNull()?.contains("流式正文") == true)
                assertTrue(finishingFrames.all { !it.isNullOrBlank() })
                assertTrue(finishingFrames.last()?.contains("定稿正文") == true)
            }
        } finally {
            source.close()
        }
    }
}