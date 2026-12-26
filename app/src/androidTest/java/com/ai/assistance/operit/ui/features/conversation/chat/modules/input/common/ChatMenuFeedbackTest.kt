package com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.model.ThinkingQualityControl
import com.ai.assistance.operit.api.chat.model.ThinkingQualityMapping
import com.ai.assistance.operit.api.chat.model.ThinkingQualityOption
import com.ai.assistance.operit.api.chat.model.ThinkingQualityWireValue
import com.ai.assistance.operit.data.preferences.ThemePreferenceSnapshot
import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import com.ai.assistance.operit.core.tools.permissions.PermissionLevel
import com.ai.assistance.operit.ui.theme.LocalThemePreferenceSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 只记录 Compose 发出的反馈请求，不依赖真机振动器或系统强度设置。 */
internal class ChatTapRecorder : HapticFeedback {
    private val events = mutableListOf<HapticFeedbackType>()
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
        events.add(hapticFeedbackType)
    }

    fun assertTicks(count: Int) {
        assertEquals(List(count) { HapticFeedbackType.SegmentTick }, events)
    }
}

@RunWith(AndroidJUnit4::class)
class ChatMenuFeedbackTest {
    @get:Rule val compose = createComposeRule()
    private val taps = ChatTapRecorder()

    private fun render(content: @Composable () -> Unit) {
        val theme = ThemePreferenceSnapshot(source = "menu-test", values = ThemePreferenceValues.defaultVisual())
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalThemePreferenceSnapshot provides theme, LocalHapticFeedback provides taps) {
                    Column(Modifier.width(270.dp)) { content() }
                }
            }
        }
    }

    @Test fun permissionSegmentsAreAdjacentAndTickOnlyOnChange() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val selected = mutableStateOf(PermissionLevel.ASK)
        render { ToolPermissionSegments(selected.value) { selected.value = it } }
        val buttons = listOf(R.string.agent_menu_permission_disabled, R.string.permission_level_ask, R.string.permission_level_allow)
            .map { compose.onNodeWithText(context.getString(it)) }
        val bounds = buttons.map { it.fetchSemanticsNode().boundsInRoot }.sortedBy { it.left }
        val maxGap = context.resources.displayMetrics.density + 1f
        bounds.zipWithNext().forEach { (left, right) -> assertTrue(right.left - left.right <= maxGap) }
        buttons[1].assertIsSelected().performClick()
        compose.runOnIdle { taps.assertTicks(0) }
        buttons[2].performClick().assertIsSelected()
        buttons[0].performClick().assertIsSelected()
        compose.runOnIdle {
            assertEquals(PermissionLevel.FORBID, selected.value)
            taps.assertTicks(2)
        }
    }

    @Test fun thinkingTapAndDragEachTickOnceAndStateChangesStaySilent() {
        // 滑轨点亮时有持续的粒子动画，按帧推进以免空闲等待被装饰动画阻塞。
        compose.mainClock.autoAdvance = false
        val value = mutableStateOf("low")
        val options = listOf("low", "medium", "high").map {
            ThinkingQualityOption(it, it, ThinkingQualityWireValue.Text(it))
        }
        val mapping = ThinkingQualityMapping(ThinkingQualityControl.LEVELS, "reasoning", options)
        render {
            ThinkingQualitySlider("Level", mapping, true, {}, value.value, { value.value = it }, {})
        }
        compose.mainClock.advanceTimeBy(100)
        compose.runOnIdle { taps.assertTicks(0); value.value = "medium" }
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithContentDescription("Level: medium").performTouchInput { click(androidx.compose.ui.geometry.Offset(center.x * 1.9f, center.y)) }
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithContentDescription("Level: high").performTouchInput { click(androidx.compose.ui.geometry.Offset(center.x * 1.9f, center.y)) }
        compose.mainClock.advanceTimeBy(100)
        compose.runOnIdle { taps.assertTicks(2) }
        compose.onNodeWithContentDescription("Level: high").performTouchInput { swipeLeft() }
        compose.mainClock.advanceTimeBy(100)
        compose.runOnIdle { taps.assertTicks(3) }
    }
}
