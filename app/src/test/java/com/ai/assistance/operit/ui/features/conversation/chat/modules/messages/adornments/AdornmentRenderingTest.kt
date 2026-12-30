package com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.adornments

import com.ai.assistance.operit.data.theme.script.AdornmentText
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.InputProcessingState
import com.ai.assistance.operit.data.theme.script.ThemeMessageAdornments
import com.ai.assistance.operit.util.markdown.MarkdownNodeStable
import com.ai.assistance.operit.util.markdown.MarkdownProcessorType
import java.time.ZoneId
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class AdornmentRenderingTest {
    private fun label(parts: String, target: String = "aiMessage") = ThemeMessageAdornments.decode(
        """[{"id":"label","target":"$target","type":"text","position":"bottom","text":[$parts]}]""",
    ).nodes.single().content as AdornmentText

    private val first = ChatMessage("user", timestamp = 1_000, sentAt = 2_000)
    private val second = ChatMessage(
        "ai", content = "答复", timestamp = 3_000, sentAt = 2_000, completedAt = 5_000,
        roleName = "霁月", provider = "服务", modelName = "模型", inputTokens = 120, outputTokens = 60,
        cachedInputTokens = 30, waitDurationMs = 250, outputDurationMs = 1500,
    )
    private val utc = ZoneId.of("UTC")

    @Test fun identityAndMetricsBelongToTheRecordNotTheCurrentlySelectedRole() {
        val node = label("""{"source":"roleName"}," · ",{"source":"totalTokens"}," / ",{"source":"tps"}," TPS"""")
        fun render(message: ChatMessage) = node.resolveText(message, AdornmentStatus(), { error("不读时钟") }, { error("不读时区") })
        assertEquals("霁月 · 180 / 40.0 TPS", render(second))
        assertEquals("青岚 · 180 / 40.0 TPS", render(second.copy(roleName = "青岚")))
        assertNull(render(second.copy(outputDurationMs = 0)))
        assertNull(render(second.copy(inputTokens = Long.MAX_VALUE)))
        assertNull(render(first))
        assertEquals("答复", second.content)
    }

    @Test fun statisticsDoNotDoubleCountCacheOrInventUnknownValues() {
        val expected = mapOf(
            "provider" to "服务", "modelName" to "模型", "inputTokens" to "120", "outputTokens" to "60",
            "cachedInputTokens" to "30", "cacheHitRate" to "25.00%", "totalTokens" to "180",
            "waitDuration" to "250ms", "outputDuration" to "1.50s", "tps" to "40.0",
        )
        for ((key, value) in expected) {
            val node = label("""{"source":"$key"}""")
            assertEquals(key, value, node.resolveText(second, AdornmentStatus(), { 0 }, { utc }))
            assertNull(key, node.resolveText(first, AdornmentStatus(), { 0 }, { utc }))
        }
    }

    @Test fun oldMessagesUsePersistedClocksAndOnlyCurrentTimeChanges() {
        val fields = listOf("messageTime", "sentAt", "completedAt", "currentTime").joinToString(",\"/\",") {
            """{"source":"$it","format":"HH:mm:ss","timeZone":"Asia/Shanghai"}"""
        }
        val times = label(fields)
        fun show(now: Long) = times.resolveText(second, AdornmentStatus(), { now }, { error("不读系统时区") })
        assertEquals("08:00:03/08:00:02/08:00:05/08:00:10", show(10_000))
        assertEquals("08:00:03/08:00:02/08:00:05/08:00:11", show(11_000))
        assertNull(times.resolveText(first, AdornmentStatus(), { 10_000 }, { utc }))
        val iso = label("""{"source":"completedAt","format":"iso"}""")
        assertEquals("1970-01-01T00:00:05Z", iso.resolveText(second, AdornmentStatus(), { 0 }, { utc }))
    }

    @Test fun archivedRecordsCanBeDecoratedAfterReloadWithoutChangingPersistence() {
        val source = Json.encodeToString(ChatMessage.serializer(), second)
        val loaded = Json.decodeFromString(ChatMessage.serializer(), source)
        val node = label("""{"source":"roleName"}," · ",{"source":"totalTokens"}," · ",{"source":"completedAt","format":"HH:mm:ss"}""")
        assertEquals("霁月 · 180 · 00:00:05", node.resolveText(loaded, AdornmentStatus(), { 0 }, { utc }))
        assertEquals(source, Json.encodeToString(ChatMessage.serializer(), loaded))
    }

    @Test fun currentTimeReadsOnlyThePrecisionOfTheSelectedBranch() {
        val node = label("""{"source":"aiState","values":{"idle":[{"source":"currentTime"}],"writing":[{"source":"currentTime","format":"HH:mm:ss"}]}}""")
        fun display(ai: String, expected: Long) = node.resolveText(second, AdornmentStatus(ai = ai), { step ->
            assertEquals(expected, step)
            63_000L
        }, { utc })
        assertEquals("00:01", display("idle", 60_000L))
        assertEquals("00:01:03", display("writing", 1_000L))
    }

    @Test fun branchesAreLazyAndMissingFieldsSuppressTheEntireLabel() {
        val node = label(""""状态：",{"source":"aiState","values":{"idle":[{"source":"currentTime"}],"writing":[{"source":"roleName"},"输入中"]}}""")
        fun show(ai: String) = node.resolveText(second, AdornmentStatus(ai = ai), { error("未选中的时钟不应被读") }, { utc })
        assertEquals("状态：霁月输入中", show("writing"))
        assertNull(show("thinking"))
        assertEquals("状态：00:01", node.resolveText(second, AdornmentStatus(), { 60_000 }, { utc }))
        val receipt = label("""{"source":"replyState","values":{"sent":["已发"],"read":["已读"]}}""", "userAvatar")
        assertNull(receipt.resolveText(first, AdornmentStatus(), { 0 }, { utc }))
        assertEquals("已读", receipt.resolveText(first, AdornmentStatus(reply = "read"), { 0 }, { utc }))
    }

    @Test fun replyUsesSameRequestNotAdjacencyCompletionOrVariant() {
        fun status(vararg records: ChatMessage, tail: Boolean = true, started: Long? = null): String? {
            val history = AdornmentHistory.index(listOf(first) + records)
            return AdornmentTimeline(history, tail, -1, started, AdornmentInput(), "idle").status(0, first).reply
        }
        assertEquals("sent", status())
        assertEquals("sent", status(second.copy(content = "")))
        assertEquals("read", status(second.copy(content = ""), started = first.sentAt))
        assertEquals("read", status(second, tail = false))
        assertNull(status(second.copy(sentAt = 3_000)))
        assertNull(status(first.copy(timestamp = 2_000), second))
        assertNull(status(tail = false))
        assertNull(status(second.copy(isVariantPreview = true), tail = false))
        val other = AdornmentHistory.index(listOf(first.copy(sentAt = 0), second))
        assertNull(AdornmentTimeline(other, true, -1, null, AdornmentInput(), "idle").status(0, first.copy(sentAt = 0)).reply)
    }

    @Test fun onlyLiveTailRespondsToDraftQueueAndActiveRequest() {
        val user = first.copy(timestamp = 6_000, sentAt = 7_000)
        val ai = second.copy(timestamp = 8_000, sentAt = 7_000, content = "")
        val index = AdornmentHistory.index(listOf(first, second, user, ai))
        val view = AdornmentTimeline(index, true, 3, null, AdornmentInput(AdornmentPhase.Connecting, request = 7_000), "connecting")
        assertEquals("idle", view.status(0, first).user)
        assertEquals("idle", view.status(1, second).ai)
        assertEquals("connecting", view.status(3, ai).ai)
        assertEquals("sending", view.status(2, user).user)
        assertEquals("idle", view.copy(atTail = false).status(2, user).user)
        assertEquals("idle", view.copy(input = view.input.copy(request = 8_000)).status(2, user).user)
        assertEquals("draft", view.copy(input = AdornmentInput(draft = true)).status(2, user).user)
        assertEquals("queued", view.copy(input = AdornmentInput(queued = true)).status(2, user).user)
    }

    @Test fun phaseUsesStructuredDataNeverStatusText() {
        val phase = AdornmentPhase.from(InputProcessingState.Receiving("这不是正文"))
        fun xml(text: String) = MarkdownNodeStable(MarkdownProcessorType.XML_BLOCK, text, emptyList())
        assertEquals("thinking", aiActivity(phase, xml("<think>尚未结束")))
        assertEquals("processing", aiActivity(phase, xml("<think>结束</think>")))
        assertEquals("processing", aiActivity(phase, xml("<tool name='隐藏'>")))
        assertEquals("writing", aiActivity(phase, MarkdownNodeStable(MarkdownProcessorType.PLAIN_TEXT, "<think>", emptyList())))
        assertEquals("executingTool", aiActivity(AdornmentPhase.from(InputProcessingState.ToolProgress("隐藏", .5f)), null))
        assertEquals("processingToolResult", aiActivity(AdornmentPhase.from(InputProcessingState.ProcessingToolResult("隐藏")), null))
        assertEquals("executingPlan", aiActivity(AdornmentPhase.from(InputProcessingState.ExecutingPlan("隐藏")), null))
        assertEquals("summarizing", aiActivity(AdornmentPhase.from(InputProcessingState.Summarizing("隐藏")), null))
        assertEquals("idle", aiActivity(AdornmentPhase.from(InputProcessingState.Error("隐藏")), null))
    }
}
