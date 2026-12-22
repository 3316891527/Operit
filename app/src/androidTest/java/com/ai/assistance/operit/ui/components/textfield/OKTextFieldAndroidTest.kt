package com.ai.assistance.operit.ui.components.textfield

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ai.assistance.operit.ui.theme.script.text.ResolvedThemeTextStroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalFoundationApi::class)
@RunWith(AndroidJUnit4::class)
class OKTextFieldAndroidTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun emptyLabelFloatsOnFocusAndReturnsOnlyAfterClearingAndLeaving() {
        val draft = mutableStateOf("")
        compose.setContent {
            MaterialTheme {
                Column {
                    OKTextField(
                        draft.value, { draft.value = it }, Modifier.testTag("first"),
                        label = { Text("名称", Modifier.testTag("label")) },
                        placeholder = { Text("示例", Modifier.testTag("hint")) }, singleLine = true,
                    )
                    OKTextField("", {}, Modifier.testTag("next"), singleLine = true)
                }
            }
        }
        fun labelTop(): Float {
            val label = compose.onNodeWithTag("label", useUnmergedTree = true).fetchSemanticsNode()
            return label.boundsInRoot.top - compose.onNodeWithTag("first").fetchSemanticsNode().boundsInRoot.top
        }
        val resting = labelTop()
        compose.onNodeWithTag("first").performClick().assertIsFocused()
        compose.onNodeWithTag("hint", useUnmergedTree = true).assertIsDisplayed()
        val floating = labelTop()
        assertTrue(floating < resting)
        compose.onNodeWithTag("first").performTextInput("个人配置")
        compose.onNodeWithTag("next").performClick()
        assertEquals(floating, labelTop(), 1f)
        compose.onNodeWithTag("hint", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("first").performClick().performTextClearance()
        assertEquals(floating, labelTop(), 1f)
        compose.onNodeWithTag("next").performClick()
        assertEquals(resting, labelTop(), 1f)
    }

    @Test
    fun changingAppearanceKeepsValueSelectionAndPasswordSemantics() {
        val dark = mutableStateOf(false)
        val draft = mutableStateOf(TextFieldValue("sample", selection = TextRange(1, 4)))
        compose.setContent {
            MaterialTheme(colorScheme = if (dark.value) darkColorScheme() else lightColorScheme()) {
                OKTextField(
                    value = draft.value, onValueChange = { draft.value = it }, modifier = Modifier.testTag("key"),
                    label = { Text("密钥") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    textStroke = if (dark.value) ResolvedThemeTextStroke(Color.Black, 0.5f) else null,
                )
            }
        }
        val password = SemanticsMatcher.keyIsDefined(SemanticsProperties.Password)
        compose.onNodeWithTag("key").assert(password)
        compose.runOnIdle { dark.value = true }
        compose.onNodeWithTag("key").assert(password)
        compose.runOnIdle {
            assertEquals("sample", draft.value.text)
            assertEquals(TextRange(1, 4), draft.value.selection)
        }
    }

    @Test
    fun stateBasedFieldRetainsMultilineDraftAcrossValidation() {
        val draft = TextFieldState()
        val invalid = mutableStateOf(false)
        compose.setContent {
            MaterialTheme {
                OKTextField(
                    state = draft, modifier = Modifier.testTag("prompt"),
                    label = { Text("提示词") }, lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 4),
                    isError = invalid.value,
                    supportingText = if (invalid.value) { { Text("请检查内容", Modifier.testTag("message")) } } else null,
                )
            }
        }
        compose.onNodeWithTag("prompt").performClick().performTextInput("第一行\n第二行")
        compose.runOnIdle { invalid.value = true }
        compose.onNodeWithTag("prompt").assertIsFocused().assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
        compose.onNodeWithTag("message", useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle { assertEquals("第一行\n第二行", draft.text.toString()) }
    }

    @Test
    fun defaultsKeepRestingBorderTransparentAndUseLocalThemeForFocusAndError() {
        val dark = mutableStateOf(false)
        compose.setContent {
            MaterialTheme(colorScheme = if (dark.value) darkColorScheme() else lightColorScheme()) {
                val colors = OKTextFieldDefaults.colors()
                assertEquals(Color.Transparent, colors.unfocusedIndicatorColor)
                assertEquals(Color.Transparent, colors.disabledIndicatorColor)
                assertEquals(MaterialTheme.colorScheme.primary, colors.focusedIndicatorColor)
                assertEquals(MaterialTheme.colorScheme.error, colors.errorIndicatorColor)
                assertTrue(colors.unfocusedContainerColor.alpha > 0f)
                OKTextField("已停用", {}, Modifier.testTag("disabled"), enabled = false)
            }
        }
        compose.onNodeWithTag("disabled").assertIsNotEnabled()
        compose.runOnIdle { dark.value = true }
        compose.onNodeWithTag("disabled").assertIsNotEnabled()
    }
}
