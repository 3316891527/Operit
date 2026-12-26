package com.ai.assistance.operit.ui.features.conversation.chat.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ai.assistance.operit.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MessageSpeechControlsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun stopIsAlwaysAvailableAndCollapseOnlyChangesPresentation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val paused = mutableStateOf(false)
        var stopped = 0
        compose.setContent {
            MaterialTheme {
                MessageSpeechControls(0.dp, "角色", "朗读片段", paused.value, !paused.value,
                    onToggle = { paused.value = !paused.value }, onStop = { stopped++ })
            }
        }
        fun action(id: Int) = compose.onNodeWithContentDescription(context.getString(id))
        action(R.string.stop_reading).assertIsDisplayed().performClick()
        action(R.string.pause_reading).performClick()
        action(R.string.common_collapse).performClick()
        action(R.string.stop_reading).assertDoesNotExist()
        action(R.string.common_expand).performClick()
        action(R.string.resume_reading).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, stopped) }
    }
}
