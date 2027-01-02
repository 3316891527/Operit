package com.ai.assistance.operit.core.agent

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class SubagentTaskProjectionTest {
    private val running = treeTask("worker", status = SubagentStatus.RUNNING).copy(assistantTimestamp = 12L)

    @Test fun checkpointAndMetadataOnlyWritesKeepOnlyTheCurrentSegment() {
        val first = running.forTaskList(running, "第一段")
        val pending = SubagentMessage(role = "user", content = "补充", executionId = first.executionId, pending = true)
        val waiting = first.copy(status = SubagentStatus.WAITING, pendingInputs = listOf(pending))
            .forTaskList(running)
        assertEquals("第一段", waiting.currentOutput)
        assertEquals(listOf(pending), waiting.pendingInputs)
        val resumed = waiting.copy(status = SubagentStatus.RUNNING).forTaskList(waiting)
        assertEquals("第一段", resumed.currentOutput)
        assertEquals("更新", resumed.forTaskList(resumed, "更新").currentOutput)
        assertEquals("", resumed.forTaskList(resumed, "").currentOutput)
    }

    @Test fun newSegmentAndNewExecutionCannotInheritOldText() {
        val first = running.forTaskList(running, "第一段")
        val next = first.copy(assistantTimestamp = 16L)
        assertEquals("", next.forTaskList(first).currentOutput)
        assertEquals("新段", next.forTaskList(first, "新段").currentOutput)
        assertEquals("", first.copy(executionId = "another").forTaskList(first).currentOutput)
        assertEquals("", first.forTaskList().currentOutput)
    }

    @Test fun queuedAndTerminalTasksReleaseOutputEvenWithFinalCheckpoint() {
        val first = running.forTaskList(running, "片段")
        for (status in listOf(SubagentStatus.QUEUED, SubagentStatus.COMPLETED, SubagentStatus.FAILED,
            SubagentStatus.CANCELLED, SubagentStatus.INTERRUPTED)) {
            val next = first.copy(status = status, archived = status == SubagentStatus.COMPLETED)
            assertNull(next.liveTimestamp)
            assertEquals("", next.forTaskList(first, "封存").currentOutput)
        }
    }

    @Test fun snapshotStillOmitsTranscriptAndLiveTextButKeepsUnreadInput() {
        val pending = SubagentMessage(role = "user", content = "补充", executionId = running.executionId, pending = true)
        val task = running.copy(pendingInputs = listOf(pending), currentOutput = "正在生成")
        val json = Json { encodeDefaults = true }
        val encoded = json.encodeToString(task)
        val fields = json.parseToJsonElement(encoded).jsonObject
        assertFalse("messages" in fields)
        assertFalse("currentOutput" in fields)
        assertEquals(task.copy(currentOutput = ""), json.decodeFromString<SubagentTask>(encoded))
    }
}
