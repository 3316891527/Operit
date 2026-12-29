package com.ai.assistance.operit.ui.common.composedsl

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgComposeDslNode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ToolPkgComposeDslSizeAndroidTest {
    @get:Rule val compose = createComposeRule()

    @Test fun scrollAreaCanGrowPastPackedRangeAndShrinkAgain() {
        val height = mutableStateOf(64)
        var measuredHeight = -1
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2.25f)) {
                MaterialTheme {
                    val label = ToolPkgComposeDslNode("Text", mapOf("text" to "面板"), emptyList())
                    val panel = ToolPkgComposeDslNode("ScrollArea",
                        mapOf("height" to height.value, "fillMaxWidth" to true, "axis" to "vertical"), listOf(label))
                    RenderToolPkgComposeDslNode(panel, Modifier.width(180.dp).heightIn(max = 160.dp)
                        .onSizeChanged { measuredHeight = it.height })
                }
            }
        }
        compose.runOnIdle { assertEquals(144, measuredHeight); height.value = 183142 }
        compose.onNodeWithText("面板").assertIsDisplayed()
        compose.runOnIdle { assertEquals(360, measuredHeight); height.value = 80 }
        compose.runOnIdle { assertEquals(180, measuredHeight) }
    }
}
