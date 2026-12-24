package com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.config.model.ModelConfigSelection
import com.ai.assistance.operit.data.config.model.ModelConfigSummary
import com.ai.assistance.operit.data.config.model.RequestCapability
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import com.ai.assistance.operit.data.preferences.ThemePreferenceSnapshot
import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import com.ai.assistance.operit.ui.theme.LocalThemePreferenceSnapshot
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.agent.AgentModelSelectorItem
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.classic.ClassicModelSelector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChatModelHintAndroidTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val allFive = RequestCapability.STREAM or RequestCapability.TOOLS or RequestCapability.IMAGE or
        RequestCapability.AUDIO or RequestCapability.VIDEO
    private val profile = ModelConfigSummary(
        "multi", "Multi", modelName = "first,second", defaultCapabilities = allFive, defaultContextK = 1005f,
        modelCapabilities = mapOf("second" to 0), modelContextsK = mapOf("second" to .5f),
    )
    private val current = FunctionConfigMapping("multi", 1, modelId = "first")

    private fun render(content: @Composable () -> Unit) {
        val theme = ThemePreferenceSnapshot("selector", values = ThemePreferenceValues.defaultVisual())
        compose.setContent {
            CompositionLocalProvider(
                LocalThemePreferenceSnapshot provides theme,
                LocalDensity provides Density(1f, 1f),
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                MaterialTheme { Column(Modifier.width(300.dp)) { content() } }
            }
        }
    }

    private fun window(label: String) = compose.onNodeWithContentDescription(
        context.getString(R.string.context_window, label), useUnmergedTree = true,
    )

    private fun separators() = compose.onAllNodesWithTag("chat.context.separator", useUnmergedTree = true)

    @Test fun iconsAreSpacedAndOnlyTheWindowHasASeparator() {
        val selected = mutableStateOf("first")
        render { ChatModelHint(profile, selected.value) }
        val icons = listOf(R.string.model_workspace_streaming, R.string.model_workspace_tool_call,
            R.string.model_workspace_images, R.string.model_workspace_audio, R.string.model_workspace_video)
        val bounds = icons.map { label ->
            val name = context.getString(label)
            compose.onNodeWithText(name).assertDoesNotExist()
            compose.onNodeWithContentDescription(name, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        }
        separators().assertCountEquals(1)
        val dot = separators()[0].fetchSemanticsNode().boundsInRoot
        val number = window("1005k").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        bounds.zipWithNext().forEach { (left, right) -> assertEquals(6f, right.left - left.right, 1f) }
        assertTrue(bounds.last().right < dot.left && dot.right < number.left)
        assertEquals(number.center.y, dot.center.y, 1f)
        compose.runOnIdle { selected.value = "second" }
        separators().assertCountEquals(0)
        window("512").assertIsDisplayed()
        window("1005k").assertDoesNotExist()
        icons.forEach { compose.onNodeWithContentDescription(context.getString(it), useUnmergedTree = true).assertDoesNotExist() }
    }

    @Test fun classicKeepsTheCurrentHintWhenCollapsedAndSelectsByModelRow() {
        val selected = mutableListOf<FunctionConfigMapping>()
        val catalog = ModelConfigSelection(allConfigs = listOf(profile))
        render { ClassicModelSelector(catalog, current, "first", true, onSelect = { selected.add(it) }) }
        window("1005k").assertIsDisplayed()
        window("512").assertIsDisplayed()
        separators().assertCountEquals(1)
        compose.onNodeWithText("Multi").performClick()
        window("1005k").assertIsDisplayed()
        window("512").assertDoesNotExist()
        compose.onNodeWithText("Multi").performClick()
        compose.onNodeWithText("second").performClick()
        compose.runOnIdle { assertEquals(listOf(FunctionConfigMapping("multi", 1, modelId = "second")), selected) }
    }

    @Test fun agentShowsHintsOnlyOnModelRows() {
        val single = ModelConfigSummary("solo", "Solo", modelName = "first", defaultContextK = 64f,
            defaultCapabilities = RequestCapability.IMAGE)
        val configs = listOf(profile, single)
        val choices = mutableListOf<Pair<String, Int>>()
        render {
            AgentModelSelectorItem(
                popupContainerColor = MaterialTheme.colorScheme.surface,
                configSummaries = configs, currentConfigMapping = current, selectedGroupName = "A",
                availableConfigs = configs, boundConfigGroupName = null,
                onSelectModel = { id, index -> choices.add(id to index) }, expanded = true,
                onExpandedChange = {}, allowCollapse = false, onManageClick = {}, onInfoClick = {},
            )
        }
        window("1005k").assertDoesNotExist()
        separators().assertCountEquals(1)
        window("64k").assertIsDisplayed()
        window("512").assertDoesNotExist()
        compose.onNodeWithText("Multi").performClick()
        window("1005k").assertIsDisplayed()
        window("64k").assertIsDisplayed()
        window("512").assertIsDisplayed()
        separators().assertCountEquals(2)
        compose.onNodeWithText("Multi").performClick()
        window("1005k").assertDoesNotExist()
        window("512").assertDoesNotExist()
        window("64k").assertIsDisplayed()
        separators().assertCountEquals(1)
        compose.onNodeWithText("Multi").performClick()
        compose.onNodeWithText("second").performClick()
        compose.onNodeWithText("Solo").performClick()
        compose.runOnIdle { assertEquals(listOf("multi" to 1, "solo" to 0), choices) }
    }
}
