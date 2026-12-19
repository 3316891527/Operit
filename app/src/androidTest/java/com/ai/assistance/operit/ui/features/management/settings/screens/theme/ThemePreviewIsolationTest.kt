package com.ai.assistance.operit.ui.features.management.settings.screens.theme

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ai.assistance.operit.data.preferences.ThemePreferenceSnapshot
import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import com.ai.assistance.operit.data.preferences.layout.ChatLayoutSettings
import com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.LocalThemePreviewUserName
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.workbench.*
import com.ai.assistance.operit.ui.main.components.rememberNavigationDrawerAppearance
import com.ai.assistance.operit.ui.theme.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ThemePreviewIsolationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun twoFramesKeepTheirOwnNameLayoutAndForegroundUnderALightHost() {
        val base = ThemePreferenceValues.defaultVisual().withBoolean("use_system_theme", false)
        val draft = base.withString("theme_mode", "dark")
            .withBoolean("use_custom_navigation_drawer_background_color", true)
            .withInt("custom_navigation_drawer_background_color", 0xff101010.toInt())
            .withBoolean("use_custom_navigation_drawer_accent_color", true)
            .withInt("custom_navigation_drawer_accent_color", 0xff162133.toInt())
        val results = mutableMapOf<String, List<Any?>>()
        compose.setContent {
            CompositionLocalProvider(
                LocalContentColor provides Color.Black,
                LocalThemePreferenceSnapshot provides ThemePreferenceSnapshot("test", values = draft),
            ) {
                Column {
                    for ((name, values) in listOf("saved" to base, "draft" to draft)) {
                        val spacing = if (name == "saved") 1f else 4f
                        ThemePreviewFrame(values, Modifier.size(200.dp, 96.dp), name,
                            ChatLayoutSettings(aiMarkdownLetterSpacing = spacing)) {
                            ProvideAiMarkdownTextLayoutSettings {
                                val drawer = rememberNavigationDrawerAppearance()
                                val state = listOf(LocalThemePreviewUserName.current,
                                    LocalAiMarkdownTextLayoutSettings.current.letterSpacingSp,
                                    LocalContentColor.current == MaterialTheme.colorScheme.onBackground,
                                    LocalContentColor.current.luminance() > .5f,
                                    drawer.itemColor, drawer.selectedContentColor, LocalIsThemePagePreview.current)
                                SideEffect { results[name] = state }
                            }
                        }
                    }
                }
            }
        }
        compose.runOnIdle {
            assertEquals(listOf("saved", 1f, true, false), results.getValue("saved").take(4))
            assertEquals(listOf("draft", 4f, true, true, Color.White, Color.White, true), results.getValue("draft"))
        }
    }

    @Test fun overlayRoutesActualChildBoundsAndDoesNotInvokeBusinessClicks() {
        val jumps = mutableListOf<String>()
        var businessClicks = 0
        val jump: (String) -> Unit = { jumps.add(it) }
        compose.setContent {
            CompositionLocalProvider(LocalSampleJump provides jump) {
                ReadOnlySample("input_style", "sample") {
                    Box(Modifier.size(180.dp, 96.dp).clickable { businessClicks++ }) {
                        Box(Modifier.size(48.dp).align(androidx.compose.ui.Alignment.Center)
                            .previewTarget("layout:BUTTON").clickable { businessClicks++ })
                    }
                }
            }
        }
        val sample = compose.onNodeWithContentDescription("sample")
        sample.performTouchInput { click(center) }
        sample.performTouchInput { click(androidx.compose.ui.geometry.Offset(10f, 10f)) }
        sample.performClick()
        compose.runOnIdle {
            assertEquals(0, businessClicks)
            assertEquals(listOf("layout:BUTTON", "input_style", "input_style"), jumps)
        }
    }
}
