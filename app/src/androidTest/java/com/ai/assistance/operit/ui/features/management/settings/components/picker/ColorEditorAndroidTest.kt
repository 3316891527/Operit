package com.ai.assistance.operit.ui.features.management.settings.components.picker

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ai.assistance.operit.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ColorEditorAndroidTest {
    @get:Rule val compose = createComposeRule()
    private val saved = mutableListOf<Int>()
    private var dismissed = 0

    private fun render(start: Int, dark: Boolean = true): ColorEditorState {
        val editor = ColorEditorState(start)
        compose.setContent {
            MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                ColorEditorDialog(
                    title = "取色", editor = editor, onDismiss = { dismissed++ },
                    onSave = { saved.add(it) }, recentColors = listOf(0x8011244E.toInt()),
                )
            }
        }
        return editor
    }

    @Test fun bothRingsMoveAndUpdateVisibleRgbWithoutCommitting() {
        val editor = render(0x80FF0000.toInt())
        compose.onNodeWithText("RGB").performScrollTo().performClick()
        compose.onNodeWithTag("picker.hue").performScrollTo().performTouchInput {
            swipe(Offset(2f, centerY), center, durationMillis = 240)
        }
        compose.runOnIdle {
            assertEquals(180f, editor.color.hue, 1f)
            assertEquals(128, editor.color.alpha)
        }
        compose.onNodeWithTag("picker.sv").performScrollTo().performTouchInput {
            swipe(Offset(width * .9f, height * .1f), center, durationMillis = 240)
        }
        compose.runOnIdle {
            assertEquals(.5f, editor.color.saturation, .015f)
            assertEquals(.5f, editor.color.value, .015f)
            assertTrue(editor.color.red in 62..66)
            assertTrue(editor.color.blue in 126..130)
            assertEquals(128, editor.color.alpha)
            assertTrue(saved.isEmpty())
        }
        compose.onNodeWithTag("picker.field.Red").assertTextContains(editor.color.red.toString())
        compose.onNodeWithTag("picker.field.Green").assertTextContains(editor.color.green.toString())
        compose.onNodeWithTag("picker.field.Blue").assertTextContains(editor.color.blue.toString())
    }

    @Test fun typedRgbPreservesAlphaAndInvalidHexCannotSave() {
        val editor = render(0x8011244E.toInt(), dark = false)
        compose.onNodeWithText("RGB").performScrollTo().performClick()
        compose.onNodeWithTag("picker.field.Red").performScrollTo().performTextReplacement("255")
        compose.runOnIdle { assertEquals(0x80FF244E.toInt(), editor.color.argb) }
        compose.onNodeWithText("HEX").performScrollTo().performClick()
        val hex = compose.onNodeWithTag("picker.field.Hex")
        hex.performScrollTo().performTextReplacement("#FFZ")
        compose.onNodeWithTag("picker.save").assertIsNotEnabled()
        hex.performTextReplacement("#405570AC")
        compose.onNodeWithTag("picker.save").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf(0x405570AC), saved) }
    }

    @Test fun grayKeepsHueAndResetAndCancelNeverPersist() {
        val start = 0xFF5570AC.toInt()
        val editor = render(start)
        compose.runOnIdle {
            editor.edit(ColorChannel.Hue, "221.71")
            editor.edit(ColorChannel.Saturation, "0")
            editor.edit(ColorChannel.Value, "0")
            assertEquals(221.71f, editor.color.hue, .001f)
            editor.pickArgb(0x00FFFFFF)
            assertEquals(0x00FFFFFF, editor.color.argb)
            assertEquals(221.71f, editor.color.hue, .001f)
        }
        compose.onNodeWithTag("picker.reset").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(start, editor.color.argb) }
        val label = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.colorpicker_cancel)
        compose.onNodeWithText(label).performClick()
        compose.runOnIdle {
            assertEquals(1, dismissed)
            assertTrue(saved.isEmpty())
        }
    }
}
