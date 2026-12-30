package com.ai.assistance.operit.ui.features.management.settings.screens.theme.studio

import com.ai.assistance.operit.data.theme.script.ThemeScriptContract
import org.junit.Assert.*
import org.junit.Test

class ThemeStudioCatalogTest {
    @Test
    fun typographyPaletteAndIconsDoNotOfferLayersOrStates() {
        val targets = ThemeStudioTargets.filter { it.kind in setOf(StudioKind.Typography, StudioKind.Palette, StudioKind.Icon) }
        assertEquals(3, targets.size)
        targets.forEach { assertEquals(it.id, listOf(StudioProperty.Appearance), it.properties) }
    }

    @Test
    fun fileChipHasOneEditorWithoutAnIndependentActionOrFileIconEntry() {
        val file = ThemeStudioTargets.single { it.id == "composer.attachment.chip" }
        assertEquals(StudioGroup.Input, file.group)
        assertEquals(StudioScene.Chat, file.scene)
        assertEquals(listOf(StudioProperty.Appearance, StudioProperty.Layers), file.properties)
        assertTrue(file.supports(StudioSurfaceControl.Typography))
        assertTrue(file.supports(StudioSurfaceControl.Padding))
        assertTrue(file.supports(StudioSurfaceControl.Shape))
        assertFalse(ThemeStudioTargets.any { it.id == "composer.attachment.chip.file" })
        assertEquals(12, ThemeStudioButtonIcons.size)
        assertFalse(file.requiresAgentPreview)
        assertTrue(ThemeStudioTargets.single { it.id == "composer.settings" }.requiresAgentPreview)
        assertFalse(ThemeStudioTargets.single { it.id == "composer.attachment" }.requiresAgentPreview)
    }

    @Test
    fun onlyChatPopupMenusOfferPositionEditing() {
        val surfaces = ThemeStudioTargets.filter { it.kind == StudioKind.Surface }
        assertEquals(ThemeScriptContract.popupSurfaceIds, surfaces.filter { it.supports(StudioSurfaceControl.PopupOffset) }.map { it.id }.toSet())
        surfaces.filter { it.id in ThemeScriptContract.popupSurfaceIds }.forEach {
            assertTrue(it.supports(StudioSurfaceControl.Shape))
            assertTrue(it.supports(StudioSurfaceControl.Stroke))
            assertTrue(it.supports(StudioSurfaceControl.Padding))
            assertEquals(StudioScene.Components, it.scene)
        }
    }

    @Test
    fun catalogCoversActiveSurfacesAndOnlyInteractiveTargetsOfferStateEditing() {
        assertEquals(ThemeScriptContract.surfaceIds - setOf("page.tokenConfig", "page.help"), ThemeStudioSurfaceIds)
        assertEquals(ThemeStudioSurfaceIds, ThemeStudioTargets.filter { it.kind == StudioKind.Surface }.map { it.id }.toSet())
        assertEquals(ThemeStudioSurfaceIds, ThemeStudioSurfaceControls.keys)
        assertEquals(ThemeScriptContract.iconIds - ThemeScriptContract.actionButtonIds - "composer.attachment.chip.file", ThemeStudioTargets.filter { it.kind == StudioKind.Icon }.map { it.id }.toSet())
        ThemeStudioTargets.filter { it.kind == StudioKind.Surface }.forEach { assertTrue(it.id, StudioProperty.Layers in it.properties) }
        assertEquals(setOf("button", "iconButton", "navigationItem") + ThemeScriptContract.actionButtonIds, ThemeStudioTargets.filter { StudioProperty.States in it.properties }.map { it.id }.toSet())
        assertEquals(listOf("pressed", "focused", "disabled"), ThemeStudioTargets.first { it.id == "button" }.states)
        assertEquals(listOf("selected"), ThemeStudioTargets.first { it.id == "navigationItem" }.states)
    }
    @Test
    fun actionButtonsExposeCompleteContainerControlsAndIndependentStates() {
        assertEquals(ThemeScriptContract.actionButtonIds, ThemeStudioButtonIcons.map { it.id }.toSet())
        ThemeStudioButtonIcons.forEach { target ->
            assertEquals(StudioKind.Surface, target.kind)
            assertEquals(listOf(StudioProperty.Appearance, StudioProperty.Layers, StudioProperty.States), target.properties)
            assertEquals(listOf("pressed", "focused", "selected", "disabled"), target.states)
            listOf(StudioSurfaceControl.ContentColor, StudioSurfaceControl.Shape, StudioSurfaceControl.Stroke, StudioSurfaceControl.Padding).forEach { assertTrue(target.supports(it)) }
        }
        assertEquals(ThemeStudioTargets.size, ThemeStudioTargets.map { it.id }.toSet().size)
    }

    @Test
    fun pageBackgroundsHaveLayersWithoutContainerGeometryOrInteractionStates() {
        val ids = com.ai.assistance.operit.data.theme.script.ThemeStyleTargets.pageIds
        val pages = ThemeStudioTargets.filter { it.id in ids }
        assertEquals(ids, pages.map { it.id }.toSet())
        pages.forEach { target ->
            assertEquals(StudioGroup.Global, target.group)
            assertEquals(StudioScene.Pages, target.scene)
            assertEquals(listOf(StudioProperty.Appearance, StudioProperty.Layers), target.properties)
            assertTrue(ThemeStudioSurfaceControls.getValue(target.id).isEmpty())
        }
    }

    @Test
    fun rootPickerKeepsOneBackgroundEntryWithoutLosingPageEditors() {
        val pages = com.ai.assistance.operit.data.theme.script.ThemeStyleTargets.pageIds
        // 已移除的页面不再进入工作室目录和预览。
        assertEquals(63, pages.size)
        assertFalse("已移除的 HTML 打包页不应继续注册", "page.htmlPackager" in pages)
        assertFalse("已移除的余额页不应继续注册", "page.tokenConfig" in pages)
        assertFalse("已移除的手册页不应继续注册", "page.help" in pages)
        assertFalse(ThemeStudioTargets.any { it.id in ThemeScriptContract.retiredPageIds })
        assertTrue(ThemeStudioRootTargets.none { it.id in pages })
        assertEquals(listOf("background"), ThemeStudioRootTargets.filter { it.isBackground }.map { it.id })
        ThemeStudioTargets.filter { it.id in pages }.forEach {
            assertEquals("background", it.rootTarget.id)
            assertTrue(StudioProperty.Layers in it.properties)
        }
        assertEquals(pages, ThemeStudioPagePreviewTargets.keys)
    }

}
