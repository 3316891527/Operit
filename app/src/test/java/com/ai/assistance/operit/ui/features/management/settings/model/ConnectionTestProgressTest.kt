package com.ai.assistance.operit.ui.features.management.settings.model

import com.ai.assistance.operit.api.chat.model.ModelConnectionTestItem
import com.ai.assistance.operit.api.chat.model.ModelConnectionTestOutcome.FAILED
import com.ai.assistance.operit.api.chat.model.ModelConnectionTestOutcome.PASSED
import com.ai.assistance.operit.api.chat.model.ModelConnectionTestOutcome.UNVERIFIED
import com.ai.assistance.operit.api.chat.model.ModelConnectionTestType.AUDIO
import com.ai.assistance.operit.api.chat.model.ModelConnectionTestType.CHAT
import com.ai.assistance.operit.api.chat.model.ModelConnectionTestType.IMAGE
import com.ai.assistance.operit.api.chat.model.ModelConnectionTestType.TOOL_CALL
import com.ai.assistance.operit.api.chat.model.ModelConnectionTestType.VIDEO
import com.ai.assistance.operit.data.config.model.ModelConfigData
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionTestProgressTest {
    private val config = ModelConfigData(
        id = "custom", name = "自定义配置", modelName = "model-1",
        enableToolCall = true, enableDirectImageProcessing = true,
        enableDirectAudioProcessing = true, enableDirectVideoProcessing = true,
    )
    private val initial = ConnectionTestProgress(config)

    @Test fun mainChatIdWinsAcrossReordersAndIsNotBorrowedByAnotherProfile() {
        val main = config.copy(modelName = "first, actual, third", modelOrder = listOf("third", "first", "actual"))
        val binding = FunctionConfigMapping(configId = main.id, modelIndex = 0, modelId = "actual")
        assertEquals(1, main.connectionTargetIndex(binding))
        assertEquals(2, main.copy(modelName = "third, first, actual").connectionTargetIndex(binding))
        assertNull(main.copy(id = "other").connectionTargetIndex(binding))
    }

    @Test fun invalidBindingNeverProbesTheFirstModel() {
        val legacy = FunctionConfigMapping(configId = config.id, modelIndex = 1)
        val main = config.copy(modelName = "first, second")
        assertEquals(1, main.connectionTargetIndex(legacy))
        assertNull(main.connectionTargetIndex(legacy.copy(modelId = "removed", modelIndex = 0)))
        assertNull(main.connectionTargetIndex(legacy.copy(modelIndex = 2)))
        assertNull(main.copy(modelName = "").connectionTargetIndex(legacy.copy(modelIndex = 0)))
    }

    @Test fun newProfileHasNoModelsAndOnlyTokenSummaryEnabled() {
        val fresh = ModelConfigData(id = "new", name = "新建")
        assertTrue(fresh.modelName.isEmpty())
        assertTrue(fresh.modelOrder.isEmpty())
        assertEquals(500f, fresh.contextLength, 0f)
        assertEquals(1000f, fresh.maxContextLength, 0f)
        assertTrue(fresh.enableSummary)
        assertFalse(fresh.enableSummaryByMessageCount)
        assertEquals(0.7f, fresh.summaryTokenThreshold, 0f)
    }

    @Test fun planFollowsOnlyEnabledProbesInExecutionOrder() {
        val optional = listOf(TOOL_CALL, IMAGE, AUDIO, VIDEO)
        for (mask in 0..15) {
            val enabled = optional.filterIndexed { index, _ -> mask and (1 shl index) != 0 }
            val state = ConnectionTestProgress(config.copy(
                enableToolCall = TOOL_CALL in enabled,
                enableDirectImageProcessing = IMAGE in enabled,
                enableDirectAudioProcessing = AUDIO in enabled,
                enableDirectVideoProcessing = VIDEO in enabled,
                enableStreamOutput = true, enablePersistentClock = true,
            ))
            assertEquals(listOf(CHAT) + enabled, state.plan)
            assertEquals(config.name, state.configName)
            assertEquals(CHAT, state.active)
            assertEquals(0, state.passed)
        }
    }

    @Test fun fastReportRevealsOneResultAtATimeWithoutLeakingFinalStatus() {
        val all = initial.plan.map { ModelConnectionTestItem(it, PASSED) }
        val report = initial.copy(results = all, finished = true)
        for (index in all.indices) {
            val frame = report.visible(index)
            assertEquals(all.take(index), frame.results)
            assertEquals(index, frame.passed)
            assertEquals(all[index].type, frame.active)
            assertEquals(1, frame.plan.count { it == frame.active })
            assertFalse(frame.finished)
            assertEquals(ConnectionSummary.RUNNING, frame.summary)
        }
        val last = report.visible(all.size)
        assertNull(last.active)
        assertEquals(all.size, last.passed)
        assertEquals(ConnectionSummary.PASSED, last.summary)
        assertTrue(last.finished)
    }

    @Test fun slowResponsesNeverAdvanceJustBecauseTimeElapsed() {
        assertEquals(initial, initial.visible(1))
        val first = initial.copy(results = listOf(ModelConnectionTestItem(CHAT, PASSED)))
        assertEquals(CHAT, first.visible(0).active)
        val waiting = first.visible(2)
        assertEquals(TOOL_CALL, waiting.active)
        assertEquals(1, waiting.passed)
        assertEquals(ConnectionSummary.RUNNING, waiting.summary)
        assertEquals(first, waiting)
    }

    @Test fun onlyVerifiedItemsCountAndDetailsStayOnTheirOwnRow() {
        val state = ConnectionTestProgress(config.copy(enableDirectVideoProcessing = false))
        val results = listOf(
            ModelConnectionTestItem(CHAT, PASSED),
            ModelConnectionTestItem(TOOL_CALL, FAILED, "HTTP 400"),
            ModelConnectionTestItem(IMAGE, UNVERIFIED),
            ModelConnectionTestItem(AUDIO, PASSED),
        )
        val report = state.copy(results = results, finished = true)
        assertEquals(IMAGE, report.visible(2).active)
        assertEquals(1, report.visible(3).passed)
        assertEquals("HTTP 400", report.visible(3).results[1].error)
        assertEquals(UNVERIFIED, report.visible(3).results[2].outcome)
        assertEquals(ConnectionSummary.PARTIAL, report.summary)
        assertEquals(2, report.passed)
        assertNull(report.active)
    }

    @Test fun unverifiedDoesNotHideFailureWhenNothingPassed() {
        val failed = ModelConnectionTestItem(CHAT, FAILED, "连接失败")
        val unknown = ModelConnectionTestItem(IMAGE, UNVERIFIED)
        val report = ConnectionTestProgress(config.name, listOf(CHAT, IMAGE), listOf(failed, unknown), true)
        assertEquals(ConnectionSummary.FAILED, report.summary)
        assertEquals(0, report.passed)
        val media = ConnectionTestProgress(config.name, listOf(IMAGE), listOf(unknown), true)
        assertEquals(ConnectionSummary.UNVERIFIED, media.summary)
        assertEquals(0, media.passed)
    }

    @Test fun saveFailureDoesNotInventAChatResult() {
        val error = initial.copy(finished = true, error = "保存失败").visible(0)
        assertEquals("保存失败", error.error)
        assertEquals(ConnectionSummary.FAILED, error.summary)
        assertTrue(error.results.isEmpty())
        assertNull(error.active)
    }

    @Test fun interruptedReportStopsAtTheLastRealResult() {
        val state = initial.copy(
            results = listOf(ModelConnectionTestItem(CHAT, PASSED)),
            finished = true, error = "测试中断",
        )
        assertNull(state.visible(0).error)
        assertEquals(ConnectionSummary.RUNNING, state.visible(0).summary)
        assertEquals(ConnectionSummary.FAILED, state.visible(1).summary)
        assertEquals(1, state.passed)
        assertNull(state.active)
    }

    @Test fun nextAttemptStartsWithNewNameAndNoOldResults() {
        val previous = initial.copy(results = listOf(ModelConnectionTestItem(CHAT, FAILED)), finished = true)
        val next = ConnectionTestProgress(config.copy(name = "新配置", enableToolCall = false))
        assertEquals("新配置", next.configName)
        assertEquals(listOf(CHAT, IMAGE, AUDIO, VIDEO), next.plan)
        assertEquals(CHAT, next.active)
        assertTrue(next.results.isEmpty())
        assertFalse(next.finished)
        assertEquals(ConnectionSummary.FAILED, previous.summary)
    }
}
