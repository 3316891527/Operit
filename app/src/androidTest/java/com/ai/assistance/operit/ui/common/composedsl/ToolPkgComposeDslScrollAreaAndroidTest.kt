package com.ai.assistance.operit.ui.common.composedsl

import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgComposeDslNode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ToolPkgComposeDslScrollAreaAndroidTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun oversizedHeightUsesParentViewportAndKeepsContentScrollable() {
        compose.setContent {
            MaterialTheme {
                // 保留真机报错中的像素尺寸，覆盖不同密度的测试设备。
                val requestedHeight = with(LocalDensity.current) { 396_766.toDp().value }
                RenderToolPkgComposeDslNode(
                    node = ToolPkgComposeDslNode(
                        type = "ScrollArea",
                        props = mapOf("fillMaxWidth" to true, "height" to requestedHeight),
                        children = listOf(
                            ToolPkgComposeDslNode("Spacer", mapOf("height" to 240), emptyList()),
                            ToolPkgComposeDslNode("Text", mapOf("text" to "滚动区域底部"), emptyList()),
                        ),
                    ),
                    modifier = Modifier.size(width = 200.dp, height = 160.dp),
                )
            }
        }
        compose.onNode(hasScrollAction()).assertHeightIsEqualTo(160.dp)
        compose.onNodeWithText("滚动区域底部")
            .assertIsNotDisplayed()
            .performScrollTo()
            .assertIsDisplayed()
    }
}
