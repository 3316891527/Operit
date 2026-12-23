package com.ai.assistance.operit.ui.features.management.settings.screens.theme.workbench

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ai.assistance.operit.data.preferences.ThemePreferenceSnapshot
import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import com.ai.assistance.operit.data.preferences.UserPreferencesManager
import com.ai.assistance.operit.data.preferences.layout.ChatLayoutSettings
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.ThemeEditorSession
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WideBubbleSwitchAndroidTest {
    @get:Rule val compose = createComposeRule()

    @Test fun switchingTabsAndRestoringOneSideDoNotToggleTheOtherSide() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val editor = ThemeEditorSession(
            UserPreferencesManager.getInstance(context), ThemePreferenceValues.defaultVisual(), "", ChatLayoutSettings(),
        )
        val user = mutableStateOf(true)
        compose.setContent {
            MaterialTheme {
                ThemeWideBubbleSwitch(user.value, editor.values.collectAsState().value, editor::setBoolean)
            }
        }
        fun checkSides(userWide: Boolean, aiWide: Boolean) {
            compose.runOnIdle {
                val theme = ThemePreferenceSnapshot("test", values = editor.currentValues)
                assertEquals(userWide, theme.bubbleUserWideLayoutEnabled)
                assertEquals(aiWide, theme.bubbleAiWideLayoutEnabled)
            }
        }
        checkSides(false, false)
        compose.onNode(isToggleable()).assertIsOff().performClick()
        checkSides(true, false)
        compose.runOnIdle { user.value = false }
        compose.onNode(isToggleable()).assertIsOff().performClick()
        checkSides(true, true)
        compose.runOnIdle { editor.restoreSetting("bubble_user_wide_layout_enabled") }
        compose.onNode(isToggleable()).assertIsOn()
        checkSides(false, true)
        compose.runOnIdle { user.value = true }
        compose.onNode(isToggleable()).assertIsOff()
    }
}
