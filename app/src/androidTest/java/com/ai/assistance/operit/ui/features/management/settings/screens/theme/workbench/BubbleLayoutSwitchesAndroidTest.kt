package com.ai.assistance.operit.ui.features.management.settings.screens.theme.workbench

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.ThemePreferenceSnapshot
import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import com.ai.assistance.operit.data.preferences.UserPreferencesManager
import com.ai.assistance.operit.data.preferences.layout.ChatLayoutSettings
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.EditBlock
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.InlineEditor
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.ThemeEditorSession
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.blockOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BubbleLayoutSwitchesAndroidTest {
    @get:Rule val compose = createComposeRule()

    @Test fun switchingTabsAndRestoringOneSideDoNotToggleTheOtherSide() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val editor = ThemeEditorSession(
            UserPreferencesManager.getInstance(context), ThemePreferenceValues.defaultVisual(), "", ChatLayoutSettings(),
        )
        val page = InlineEditor(editor)
        fun open(key: String) {
            assertEquals(EditBlock.MESSAGE, blockOf(key))
            page.go(blockOf(key), key)
        }
        open("bubble_user_show_avatar")
        compose.setContent {
            MaterialTheme {
                Column {
                    ThemeBubbleLayoutSwitches(page.user, editor.values.collectAsState().value, editor::setBoolean)
                }
            }
        }
        val width = isToggleable() and hasText(context.getString(R.string.chat_style_bubble_wide_layout))
        val avatar = isToggleable() and hasText(context.getString(R.string.chat_style_bubble_show_avatar))
        fun checkSides(userAvatar: Boolean, aiAvatar: Boolean, userWide: Boolean, aiWide: Boolean) {
            compose.runOnIdle {
                val theme = ThemePreferenceSnapshot("test", values = editor.currentValues)
                assertEquals(userAvatar, theme.bubbleUserShowAvatar)
                assertEquals(aiAvatar, theme.bubbleAiShowAvatar)
                assertEquals(userWide, theme.bubbleUserWideLayoutEnabled)
                assertEquals(aiWide, theme.bubbleAiWideLayoutEnabled)
            }
        }
        checkSides(true, true, false, false)
        compose.onNode(avatar).assertIsOn().performClick()
        checkSides(false, true, false, false)
        compose.onNode(width).assertIsOff().performClick()
        checkSides(false, true, true, false)
        compose.runOnIdle { open("bubble_ai_show_avatar") }
        compose.onNode(avatar).assertIsOn().performClick()
        checkSides(false, false, true, false)
        compose.onNode(width).assertIsOff().performClick()
        checkSides(false, false, true, true)
        compose.runOnIdle { editor.restoreSetting("bubble_user_show_avatar") }
        compose.onNode(avatar).assertIsOff()
        checkSides(true, false, true, true)
        compose.runOnIdle { editor.restoreSetting("bubble_user_wide_layout_enabled") }
        compose.onNode(width).assertIsOn()
        checkSides(true, false, false, true)
        compose.runOnIdle { open("bubble_user_show_avatar") }
        compose.onNode(width).assertIsOff()
        compose.onNode(avatar).assertIsOn()
    }
}
