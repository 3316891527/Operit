package com.ai.assistance.operit.data.theme.script

import com.ai.assistance.operit.data.theme.script.authoring.ThemeContractException
import com.ai.assistance.operit.data.theme.script.authoring.ThemeSourceCapabilities
import com.ai.assistance.operit.data.theme.script.authoring.ThemeSourceCompletions
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class ThemeComposerAppearanceTest {
    private val manifest = ThemeScriptManifest(1, "assets/main.js", mapOf("paper" to "assets/paper.png", "doc" to "assets/doc.svg"))
    private fun decode(id: String, fields: String) = ThemeScriptContract.decodeResult(
        """{"apiVersion":1,"surfaces":{"$id":{$fields}}}""", manifest,
    )

    private fun rejects(id: String, fields: String, vararg path: String) {
        val error = assertThrows(ThemeContractException::class.java) { decode(id, fields) }
        assertEquals(listOf("surfaces", id) + path, error.path)
    }

    @Test fun defaultsKeepLegacyBehaviorAndOldOutput() {
        val surface = ThemeScriptSurface()
        assertEquals(45f, surface.menuIndicator.rotationFor("composer.attachment"), 0f)
        assertEquals(0f, surface.menuIndicator.rotationFor("composer.settings"), 0f)
        val encoded = ThemeScriptContract.json.encodeToString(surface)
        assertFalse(encoded.contains("menuIndicator"))
        assertFalse(encoded.contains("\"chip\""))
        assertFalse(ATTACHMENT_FILE_ICON_ID in ThemeScriptContract.actionButtonIds)
        assertFalse(ATTACHMENT_FILE_ICON_ID in ThemeScriptContract.surfaceIds)
        assertFalse(ATTACHMENT_CHIP_ID in ThemeScriptContract.actionButtonIds)
        assertTrue(ATTACHMENT_FILE_ICON_ID in ThemeScriptContract.iconIds)
    }

    @Test fun fileLabelSupportsMaterialAndIconWithoutBecomingAButton() {
        val text = """{
          "apiVersion":1,
          "surfaces":{"composer.attachment.chip":{
            "shape":{"type":"cut","radius":5},"chip":{"labelMaxWidth":160},
            "textStyle":{"weight":650,"scale":1.25},
            "layers":[{"type":"nineSlice","asset":"paper","slices":{"start":5,"end":5}}]
          }},
          "icons":{"composer.attachment.chip.file":{"asset":"doc","size":18,"useContentTint":true}}
        }"""
        val theme = ThemeScriptContract.decodeResult(text, manifest)
        val chip = theme.surfaces.getValue(ATTACHMENT_CHIP_ID)
        assertEquals(160f, requireNotNull(chip.chip).labelMaxWidth, 0f)
        assertEquals("paper", chip.layers.single().asset)
        assertEquals(650, chip.textStyle.weight)
        assertEquals("doc", theme.icons.getValue(ATTACHMENT_FILE_ICON_ID).asset)
        val saved = ThemeScriptContract.json.encodeToString(manifest.copy(appearance = theme))
        assertEquals(theme, ThemeScriptContract.decodeManifest(saved).appearance)
    }

    @Test fun independentButtonSettingsSurviveModeResolutionAndPressedState() {
        val source = """{
            "apiVersion":1,
            "surfaces":{
                "composer.attachment":{"menuIndicator":{"rotationDegrees":0,"ring":{"width":0}}},
                "composer.settings":{"menuIndicator":{"rotationDegrees":-90,"ring":{"width":1.5,"startColor":"#CC119955","endColor":"#00119955"}}}
            },
            "modes":{"dark":{"surfaces":{"composer.attachment":{"menuIndicator":{"rotationDegrees":-45}}}}}
        }"""
        val appearance = ThemeScriptContract.decodeResult(source, manifest)
        val light = appearance.forMode("light").surfaces.getValue("composer.attachment").menuIndicator
        assertEquals(0f, light.rotationFor("composer.attachment"), 0f)
        assertEquals(0f, requireNotNull(light?.ring).width, 0f)
        val dark = appearance.forMode("dark")
        val attach = dark.surfaces.getValue("composer.attachment").menuIndicator
        assertEquals(-45f, attach.rotationFor("composer.attachment"), 0f)
        assertNull(attach?.ring)
        val settings = dark.surfaces.getValue("composer.settings").forState("pressed").menuIndicator
        assertEquals(-90f, settings.rotationFor("composer.settings"), 0f)
        assertEquals("#00119955", settings?.ring?.endColor)
        assertEquals(appearance, ThemeScriptContract.decodeResult(ThemeScriptContract.json.encodeToString(appearance), manifest))
    }

    @Test fun onlyMenuButtonsAndTheFileSurfaceAcceptTheirOwnOptions() {
        for (id in listOf("iconButton", "composer.send", "attachmentMenu", ATTACHMENT_CHIP_ID)) {
            rejects(id, """"menuIndicator":{"rotationDegrees":45}""", "menuIndicator")
        }
        rejects("composer.attachment", """"chip":{}""", "chip")
        rejects(ATTACHMENT_CHIP_ID, """"shape":{"type":"circle"}""", "shape", "type")
        rejects(ATTACHMENT_CHIP_ID, """"layers":[{"type":"image","asset":"paper","placement":"foreground"}]""", "layers", "0", "placement")
        rejects(ATTACHMENT_CHIP_ID, """"states":{"pressed":{}}""", "states")
    }

    @Test fun rangeLimitsAndColorRulesAreValidatedAtTheField() {
        val id = "composer.attachment"
        for (angle in listOf(-180, 0, 180)) decode(id, """"menuIndicator":{"rotationDegrees":$angle}""")
        for (width in listOf(48, 240)) decode(ATTACHMENT_CHIP_ID, """"chip":{"labelMaxWidth":$width}""")
        decode(id, """"menuIndicator":{"ring":{"width":4,"startColor":"#00000000"}}""")
        for (angle in listOf(-181, 181)) rejects(id, """"menuIndicator":{"rotationDegrees":$angle}""", "menuIndicator", "rotationDegrees")
        for (width in listOf(-1, 5)) rejects(id, """"menuIndicator":{"ring":{"width":$width}}""", "menuIndicator", "ring", "width")
        rejects(id, """"menuIndicator":{"ring":{}}""", "menuIndicator", "ring", "width")
        rejects(id, """"menuIndicator":{"ring":{"width":1,"startColor":"red"}}""", "menuIndicator", "ring", "startColor")
        rejects(id, """"menuIndicator":{"ring":{"width":1,"endColor":"#ffffff"}}""", "menuIndicator", "ring", "endColor")
        for (width in listOf(47, 241)) rejects(ATTACHMENT_CHIP_ID, """"chip":{"labelMaxWidth":$width}""", "chip", "labelMaxWidth")
    }

    @Test fun suggestionsAndInspectorDescriptorsExposeOnlyTheExpectedControls() {
        fun fields(id: String): Set<String> {
            val source = """{"apiVersion":1,"surfaces":{"$id":{ }}}"""
            return ThemeSourceCompletions.suggest("theme.json", source, source.indexOf(' '), emptyMap()).map { it.label }.toSet()
        }
        assertTrue("chip" in fields(ATTACHMENT_CHIP_ID))
        assertFalse("menuIndicator" in fields(ATTACHMENT_CHIP_ID))
        assertFalse("chip" in fields("composer.attachment"))
        assertFalse("menuIndicator" in fields("iconButton"))
        composerMenuButtons.values.forEach { assertTrue("menuIndicator" in fields(it)) }
        val ids = ThemeSourceCapabilities.fields().map { it.id }
        assertTrue(ids.any { it.endsWith(".menuIndicator.ring.width") })
        assertTrue(ids.any { it.endsWith(".chip.labelMaxWidth") })
    }
}
