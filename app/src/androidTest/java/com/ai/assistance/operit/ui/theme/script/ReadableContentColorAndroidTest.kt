package com.ai.assistance.operit.ui.theme.script

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgComposeDslNode
import com.ai.assistance.operit.data.preferences.ThemePreferenceSnapshot
import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import com.ai.assistance.operit.data.theme.script.ThemeScriptAppearance
import com.ai.assistance.operit.data.theme.script.ThemeScriptSurface
import com.ai.assistance.operit.data.theme.script.ThemeScriptViewport
import com.ai.assistance.operit.data.theme.script.ThemeTextDecorators
import com.ai.assistance.operit.ui.common.composedsl.RenderToolPkgComposeDslNode
import com.ai.assistance.operit.ui.theme.OperitDarkColorScheme
import com.ai.assistance.operit.ui.theme.OperitLightColorScheme
import com.ai.assistance.operit.ui.theme.script.text.ThemeText
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ReadableContentColorAndroidTest {
    @get:Rule val compose = createComposeRule()

    private fun assertColor(label: String, expected: Color) {
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(label, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        assertEquals(label, expected, results.single().layoutInput.style.color)
    }

    @Test fun transparentRootUsesActivePaletteAndPreservesExplicitColors() {
        val palette = mutableStateOf(OperitDarkColorScheme)
        val snapshot = ThemePreferenceSnapshot(source = "content-test", values = ThemePreferenceValues.defaultVisual())
        compose.setContent {
            CompositionLocalProvider(LocalContentColor provides Color.Black) {
                MaterialTheme(colorScheme = palette.value) {
                    ThemeScriptHost(snapshot, viewport = ThemeScriptViewport.fromPixels(360, 640, 1f, 1f)) {
                        Surface(color = Color.Transparent) {
                            Column {
                                ThemeText("普通标题", style = MaterialTheme.typography.titleSmall)
                                ThemeText("警告", color = MaterialTheme.colorScheme.error)
                                Surface(color = MaterialTheme.colorScheme.primary) { ThemeText("控件") }
                            }
                        }
                    }
                }
            }
        }
        assertColor("普通标题", OperitDarkColorScheme.onBackground)
        assertColor("警告", OperitDarkColorScheme.error)
        assertColor("控件", OperitDarkColorScheme.onPrimary)
        compose.runOnIdle { palette.value = OperitLightColorScheme }
        assertColor("普通标题", OperitLightColorScheme.onBackground)
        assertColor("控件", OperitLightColorScheme.onPrimary)
    }

    @Test fun backgroundScriptKeepsItsOwnContentColor() {
        val appearance = ThemeScriptAppearance(1, surfaces = mapOf(
            "background" to ThemeScriptSurface(contentColor = "#FFEEDDCC"),
        ))
        val state = ThemeScriptState.Ready(appearance, emptyMap(), ThemeTextDecorators.Empty)
        compose.setContent {
            CompositionLocalProvider(LocalThemeScriptState provides state) {
                Surface(color = Color.Transparent, contentColor = themeScriptContentColor("background", Color.White)) {
                    ThemeText("脚本正文")
                }
            }
        }
        assertColor("脚本正文", Color(0xFFEEDDCC))
    }

    @Test fun pluginScaffoldAndSurfacePreserveParentAndExplicitForegrounds() {
        fun label(text: String) = ToolPkgComposeDslNode("Text", mapOf("text" to text), emptyList())
        fun surface(text: String, props: Map<String, Any?> = emptyMap()) =
            ToolPkgComposeDslNode("Surface", props, listOf(label(text)))
        val column = ToolPkgComposeDslNode("Column", emptyMap(), listOf(
            surface("继承"),
            surface("配对", mapOf("color" to OperitDarkColorScheme.primary)),
            surface("明确指定", mapOf("contentColor" to Color.Cyan)),
        ))
        compose.setContent {
            MaterialTheme(colorScheme = OperitDarkColorScheme) {
                CompositionLocalProvider(LocalContentColor provides Color.Yellow) {
                    RenderToolPkgComposeDslNode(ToolPkgComposeDslNode("Scaffold", emptyMap(), listOf(column)))
                }
            }
        }
        assertColor("继承", Color.Yellow)
        assertColor("配对", OperitDarkColorScheme.onPrimary)
        assertColor("明确指定", Color.Cyan)
    }
}
