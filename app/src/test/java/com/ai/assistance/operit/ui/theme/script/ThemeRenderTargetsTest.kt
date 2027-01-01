package com.ai.assistance.operit.ui.theme.script

import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import com.ai.assistance.operit.data.theme.script.ThemeAppearanceIcon
import com.ai.assistance.operit.data.theme.script.ThemeAppearanceMode
import com.ai.assistance.operit.data.theme.script.ThemeAppearancePalette
import com.ai.assistance.operit.data.theme.script.ThemeAppearanceShape
import com.ai.assistance.operit.data.theme.script.ThemeAppearanceText
import com.ai.assistance.operit.data.theme.script.ThemeScriptAppearance
import com.ai.assistance.operit.data.theme.script.ThemeScriptLayer
import com.ai.assistance.operit.data.theme.script.ThemeScriptSurface
import com.ai.assistance.operit.data.theme.script.ThemeTextDecorators
import com.ai.assistance.operit.data.theme.script.forMode
import org.junit.Assert.*
import org.junit.Test

class ThemeRenderTargetsTest {
    private fun ready(vararg entries: Pair<String, ThemeScriptSurface>) = ThemeScriptState.Ready(
        ThemeScriptAppearance(1, surfaces = mapOf(*entries)), emptyMap(), ThemeTextDecorators.Empty,
    )

    @Test fun changingOneBubbleOnlyInvalidatesReadersOfThatBubble() {
        val targets = ThemeRenderTargets(ready("aiMessage" to ThemeScriptSurface(shape = ThemeAppearanceShape(radius = 8f))))
        val changed = mutableListOf<String>()
        val observer = SnapshotStateObserver { it() }
        val notify: (String) -> Unit = { changed.add(it) }
        observer.start()
        try {
            for (id in listOf("aiMessage", "userMessage", "composer", "page.aiChat", "appBar")) {
                observer.observeReads(id, notify) { targets.surface(id) }
            }
            observer.observeReads("icon", notify) { targets.icon("composer.send") }
            observer.observeReads("text", notify) { targets.textStyle("chat.title") }
            observer.observeReads("global", notify) { targets.typography; targets.palette; targets.adornments }
            targets.publish(ready("aiMessage" to ThemeScriptSurface(shape = ThemeAppearanceShape(radius = 12f))))
            Snapshot.sendApplyNotifications()
            assertEquals(listOf("aiMessage"), changed)
            assertEquals(12f, requireNotNull(targets.surface("aiMessage")?.shape).radius, 0f)
        } finally { observer.stop() }
    }

    @Test fun inheritedButtonsTrackOverridesRemovalAndSessionBoundaries() {
        val inherited = ThemeScriptSurface(opacity = 0.5f)
        val explicit = ThemeScriptSurface(opacity = 0.7f)
        val targets = ThemeRenderTargets(ThemeScriptState.Loading)
        val separate = ThemeRenderTargets(ThemeScriptState.Loading)
        assertNull(targets.surface("composer.send"))
        targets.publish(ready("iconButton" to inherited))
        assertEquals(inherited, targets.surface("composer.send"))
        targets.publish(ready("iconButton" to inherited, "composer.send" to explicit))
        assertEquals(explicit, targets.surface("composer.send"))
        assertEquals(inherited, targets.surface("composer.stop"))
        assertNull(separate.surface("composer.send"))
        targets.publish(ready("iconButton" to inherited))
        assertEquals(inherited, targets.surface("composer.send"))
        targets.publish(ThemeScriptState.Failed("测试错误"))
        assertNull(targets.surface("composer.send"))
        assertNull(targets.palette)
        assertEquals("测试错误", targets.failure?.message)
        targets.publish(ready("composer.send" to explicit))
        assertNull(targets.failure)
        assertEquals(explicit, targets.surface("composer.send"))
    }

    @Test fun textTargetsAndGlobalColorsFollowIndependentChanges() {
        val targets = ThemeRenderTargets(ready())
        assertNull(targets.textStyle("settings.title"))
        val text = ThemeAppearanceText(color = "#ABCDEF")
        val appearance = ThemeScriptAppearance(1, typography = text, textStyles = mapOf("settings.title" to text))
        targets.publish(ready().copy(appearance = appearance))
        assertEquals(text, targets.textStyle("settings.title"))
        assertEquals(text.color, targets.textColor)
        assertNull(targets.textStyle("chat.title"))
        targets.publish(ready())
        assertNull(targets.textStyle("settings.title"))
        assertFalse(targets.hasTextStyles)
        assertNull(targets.textColor)
    }

    @Test fun staticStylesReuseNativeTypographyAndNeedNoInteractionCollection() {
        val native = Typography()
        val colors = lightColorScheme()
        assertSame(native, applyThemeTypography(native, ThemeAppearanceText()))
        assertSame(colors, applyThemePalette(colors, ThemeAppearancePalette(), false))
        assertFalse(ThemeScriptSurface(shape = ThemeAppearanceShape()).observesInput())
        assertTrue(ThemeScriptSurface(layers = listOf(ThemeScriptLayer("image", asset = "example", state = "pressed"))).observesInput())
    }

    @Test fun selectedAssetsIncludeStateLayersAndDecoratorFontsButExcludeInactiveMode() {
        val decorators = ThemeTextDecorators.decode(
            """[{"name":"speech","type":"aiMessage","match":{"source":"hi","flags":""},"style":{"family":"asset:dialogue"}}]""",
            mapOf("dialogue" to "assets/dialogue.ttf"),
        )
        val appearance = ThemeScriptAppearance(1,
            typography = ThemeAppearanceText(family = "asset:global"),
            icons = mapOf("composer.send" to ThemeAppearanceIcon("send")),
            textStyles = mapOf("chat.title" to ThemeAppearanceText(family = "asset:title")),
            surfaces = mapOf("composer" to ThemeScriptSurface(
                textStyle = ThemeAppearanceText(family = "asset:composerText"),
                layers = listOf(ThemeScriptLayer("image", asset = "image", state = "pressed"),
                    ThemeScriptLayer("nineSlice", asset = "image")),
            )),
            modes = mapOf("dark" to ThemeAppearanceMode(icons = mapOf("composer.send" to ThemeAppearanceIcon("night")))),
        )
        val shared = setOf("global", "composerText", "title", "image", "dialogue")
        assertEquals(shared + "send", appearance.forMode("light").usedAssets(decorators))
        assertEquals(shared + "night", appearance.forMode("dark").usedAssets(decorators))
        assertTrue(ThemeScriptAppearance(1).usedAssets(ThemeTextDecorators.Empty).isEmpty())
    }
}
