package com.ai.assistance.operit.ui.common.a2ui

import com.ai.assistance.operit.core.chat.a2ui.protocol.CardExpress

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CardSelectionAndroidTest {
    @get:Rule val compose = createComposeRule()

    private fun card(express: String, readyLabel: String) {
        val document = CardExpress.compile(express.trimIndent())
        compose.setContent {
            MaterialTheme { A2uiCard(document, closed = true, streaming = false, blockIndex = 0) }
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText(readyLabel).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun role(value: Role) = SemanticsMatcher.expectValue(SemanticsProperties.Role, value)

    @Test fun wholeRowsExposeOneActionAndIndependentBooleanBindings() {
        card("""
            ${'$'}/s = {raw:false,dark:true,locked:false}
            root = Column(children=[CheckBox(label="原图",value=${'$'}/s/raw),Switch(label="夜间",checked=${'$'}/s/dark),CheckBox(label="锁定",value=${'$'}/s/locked,disabled=true)])
        """, "原图")
        val raw = compose.onNode(hasText("原图") and role(Role.Checkbox))
        val dark = compose.onNode(hasText("夜间") and role(Role.Switch))
        raw.assertIsOff().assertHeightIsAtLeast(48.dp).performTouchInput { click(Offset(centerX * 1.7f, centerY)) }
        raw.assertIsOn()
        dark.assertIsOn().performClick().assertIsOff()
        raw.assertIsOn()
        compose.onNodeWithText("锁定").assertIsNotEnabled().assertIsOff()
        compose.onAllNodes(role(Role.Switch)).assertCountEquals(1)
    }

    @Test fun expandedSelectionSharesTheRadioValueAndClosesOnChoice() {
        card("""
            ${'$'}/s = {mode:"轻量"}
            root = Column(children=[RadioGroup(label="画质",options=["轻量","均衡"],value=${'$'}/s/mode),Select(label="选择器",options=["轻量","均衡"],value=${'$'}/s/mode)])
        """, "画质")
        compose.onNode(hasText("轻量") and role(Role.Button)).performClick()
        val choices = compose.onAllNodes(hasText("均衡") and role(Role.RadioButton))
        choices.assertCountEquals(2)
        choices[1].performClick()
        compose.onNode(hasText("均衡") and role(Role.RadioButton)).assertIsSelected()
        compose.onNode(hasText("均衡") and role(Role.Button)).assertIsDisplayed()
        compose.onAllNodes(role(Role.RadioButton)).assertCountEquals(2)
    }

    @Test fun pickerSendsOneChangeOnlyForANewChoice() {
        card("""
            ${'$'}/s = {mode:"轻量",changes:0}
            picker = ChoicePicker(label="精度",options=["轻量","精细"],value=${'$'}/s/mode,onChange=Event(name="local_action",context={op:"add",path:"/s/changes",value:1}))
            root = Column(children=[picker,Text(text=formatNumber(value=${'$'}/s/changes,decimals=0))])
        """, "精度")
        compose.onNodeWithText("0").assertExists()
        val fine = compose.onNode(hasText("精细") and role(Role.RadioButton))
        fine.performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("1").fetchSemanticsNodes().isNotEmpty() }
        fine.assertIsSelected().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("1").assertExists()
    }

    @Test fun segmentsWriteValuesAndTabsWriteChildIds() {
        card("""
            ${'$'}/s = {period:"周",tab:"first"}
            first = Text(text="第一页")
            second = Text(text="第二页")
            root = Column(children=[Segmented(label="周期",options=["日","周","月"],value=${'$'}/s/period),Tabs(label="详情",labels=["概览","备注"],children=[first,second],value=${'$'}/s/tab),Text(text=concat(values=[${'$'}/s/period," / ",${'$'}/s/tab]))])
        """, "第一页")
        compose.onNodeWithText("周").assertIsSelected()
        compose.onNode(hasText("月") and role(Role.RadioButton)).performClick().assertIsSelected()
        compose.onNode(hasText("备注") and role(Role.Tab)).performClick().assertIsSelected()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("月 / second").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("第二页").assertExists()
        compose.onNodeWithText("第一页").assertDoesNotExist()
    }

    @Test fun largeRtlLabelsRevealChangedSelectionWithoutEmittingInput() {
        val index = mutableIntStateOf(4)
        var writes = 0
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                    LocalDensity provides Density(LocalDensity.current.density, 1.8f),
                ) {
                    Box(Modifier.width(174.dp)) {
                        CardPillStrip(listOf("一月", "二月", "三月", "四月", "五月"), index.intValue, true, Role.Tab) { writes++ }
                    }
                }
            }
        }
        compose.onNodeWithText("五月").assertIsDisplayed().assertIsSelected()
        compose.runOnIdle { index.intValue = 0 }
        compose.onNodeWithText("一月").assertIsDisplayed().assertIsSelected()
        compose.runOnIdle { assertEquals(0, writes) }
    }

    @Test fun workbenchSliderRetainsStepCountAndNumericBinding() {
        card("""
            ${'$'}/brightness = 55
            root = Slider(label="亮度",min=0,max=100,steps=19,number=${'$'}/brightness)
        """, "亮度")
        val slider = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
        val info = slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        assertEquals(19, info.steps)
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(74f) }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("75").fetchSemanticsNodes().isNotEmpty() }
    }
}
