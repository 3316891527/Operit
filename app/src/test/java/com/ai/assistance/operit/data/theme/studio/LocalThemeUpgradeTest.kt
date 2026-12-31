package com.ai.assistance.operit.data.theme.studio

import com.ai.assistance.operit.data.resources.theme.ThemeScriptArchive
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundleStore
import com.ai.assistance.operit.data.theme.script.ThemeScriptContract
import com.ai.assistance.operit.data.theme.script.authoring.ThemeContractException
import com.ai.assistance.operit.data.theme.script.authoring.ThemeJsonDocument
import com.ai.assistance.operit.util.logging.AppLogger
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalThemeUpgradeTest {
    @get:Rule val folder = TemporaryFolder()
    private val appearance = """{"apiVersion":1,"surfaces":{"assistantAvatar":{}},"modes":{"dark":{"surfaces":{"assistantMessage":{"messageWidth":0.8}}},"light":{"surfaces":{"page.defaultAssistantGuide":{}}}}}"""
    private val manifest = """{"apiVersion":1,"entry":"assets/main.js","studio":{"name":"🌟 assistantMessage"},"appearance":$appearance,"assets":{"assistantMessage":"assets/font.ttf"}}"""
    private val archive = ThemeScriptArchive(manifest, "assets/main.js", "// assistantAvatar\nmodule.exports = {};",
        mapOf("assets/font.ttf" to ByteArray(16).apply { this[1] = 1 }))
    private val file get() = File(folder.root, "draft.zip")

    private var previousSystemLog = true
    private var previousFileLogging = true

    // 迁移拒绝写回时会记录异常。普通 JVM 没有 Android 日志实现，也不应写入应用日志。
    @Before
    fun isolateLogging() {
        previousSystemLog = AppLogger.enableSystemLog
        previousFileLogging = AppLogger.enableFileLogging
        AppLogger.enableSystemLog = false
        AppLogger.enableFileLogging = false
    }

    @After
    fun restoreLogging() {
        AppLogger.enableSystemLog = previousSystemLog
        AppLogger.enableFileLogging = previousFileLogging
    }

    @Test fun onlyLocalKeysChangeAndBackupIsByteExact() {
        val draft = StudioDocument(archive, archive.entry, mapOf(
            "theme.json" to ThemeStudioSourceBuffer(appearance, "\n$appearance\n"),
            "manifest.json" to ThemeStudioSourceBuffer(manifest, manifest),
            archive.entry to ThemeStudioSourceBuffer(archive.source, archive.source),
        ))
        ThemeStudioDraftStore.writeDocument(file, draft)
        val before = file.readBytes()
        val old = StudioDraftAccess.version(file)
        assertThrows(ThemeContractException::class.java) { ThemeStudioDraftStore.read(file) }
        val (version, document) = runBlocking { StudioDraftAccess.loadDocument(file) }
        assertNotEquals(old, version)
        assertEquals(version, StudioDraftAccess.version(file))
        assertArrayEquals(before, File(folder.root, "theme-upgrade-backups/$old.zip").readBytes())
        val next = requireNotNull(document)
        assertEquals(draft.sourceFile, next.sourceFile)
        val model = next.checked().bundle.manifest
        assertEquals(setOf("aiAvatar"), model.appearance.surfaces.keys)
        assertEquals(.8f, model.appearance.modes.getValue("dark").surfaces.getValue("aiMessage").messageWidth, .001f)
        assertEquals(setOf("page.defaultAiGuide"), model.appearance.modes.getValue("light").surfaces.keys)
        assertEquals("🌟 assistantMessage", model.studio.name)
        assertEquals(setOf("assistantMessage"), model.assets.keys)
        assertEquals(archive.source, next.archive.source)
        assertArrayEquals(archive.assets.values.single(), next.archive.assets.values.single())
        assertEquals("\n" + next.sources.getValue("theme.json").canonical + "\n", next.sources.getValue("theme.json").text)
        assertEquals(next.archive.manifestText, next.sources.getValue("manifest.json").text)
        assertEquals(version, runBlocking { StudioDraftAccess.loadDocument(file).first })
        assertEquals(1, File(folder.root, "theme-upgrade-backups").listFiles()!!.size)
        assertThrows(ThemeContractException::class.java) { ThemeScriptContract.decodeManifest(manifest) }
    }

    @Test fun appliedBundleRetainsItsOriginalReference() {
        val active = ThemeScriptBundleStore.createArchive(folder.root, archive)
        val original = active.readBytes()
        LocalThemeUpgrade.migrateApplied(active)
        val first = active.readBytes()
        assertEquals(setOf("aiAvatar"), ThemeScriptBundleStore.read(active).manifest.appearance.surfaces.keys)
        assertArrayEquals(original, File(folder.root, "theme-upgrade-backups").listFiles()!!.single().readBytes())
        LocalThemeUpgrade.migrateApplied(active)
        assertArrayEquals(first, active.readBytes())
    }

    @Test fun conflictsAndPendingTextNeverPartiallyReplaceTheOriginal() {
        val collision = manifest.replace("\"assistantAvatar\":{}", "\"assistantAvatar\":{}, \"aiAvatar\":{}")
        val pending = ThemeStudioSourceBuffer(appearance, "{", pending = true)
        for (doc in listOf(StudioDocument(archive.copy(manifestText = collision)),
            StudioDocument(archive, sources = mapOf("theme.json" to pending)))) {
            ThemeStudioDraftStore.writeDocument(file, doc)
            val before = file.readBytes()
            val (version, opened) = runBlocking { StudioDraftAccess.loadDocument(file) }
            assertTrue(doc.sameContent(requireNotNull(opened)))
            assertArrayEquals(before, file.readBytes())
            val edit = doc.copy(sourceFile = "manifest.json", sources = doc.sources + ("manifest.json" to pending))
            runBlocking { StudioDraftAccess.saveDocument(file, version, edit) }
            assertTrue(edit.sameContent(ThemeStudioDraftStore.readDocument(file)))
        }
        assertFalse(File(folder.root, "theme-upgrade-backups").exists())
    }

    @Test fun unknownKeyIsSelectedInsteadOfTheObjectValue() {
        val text = """{"apiVersion":1,"surfaces":{"bad.target":{"layers":[]}}}"""
        val error = assertThrows(ThemeContractException::class.java) {
            ThemeScriptContract.decodeResult(text, ThemeScriptContract.decodeManifest("""{"apiVersion":1,"entry":"assets/main.js"}"""))
        }
        val issue = ThemeJsonDocument.parse(text).diagnostic("theme.json", error)
        assertEquals("\"bad.target\"", text.substring(requireNotNull(issue.start), requireNotNull(issue.end)))
        assertEquals(text, LocalThemeUpgrade.rewrite(text, false))
        assertNull(LocalThemeUpgrade.rewrite("""{"surfaces":{"assistantAvatar":{},"assistantAvatar":{}}}""", false))
    }

    @Test fun flatDraftMigratesBeforeFirstSaveAndUsesNewRevision() {
        val oldFile = ThemeScriptBundleStore.createArchive(folder.root, archive)
        assertTrue(oldFile.renameTo(file))
        val initial = file.readBytes()
        val oldVersion = StudioDraftAccess.version(file)
        val (revision, loaded) = runBlocking { StudioDraftAccess.loadDocument(file) }
        assertNotEquals(oldVersion, revision)
        val next = requireNotNull(loaded).checked().copy(sourceFile = archive.entry)
        val saved = runBlocking { StudioDraftAccess.save(file, revision, next) }
        assertEquals(saved, StudioDraftAccess.version(file))
        assertEquals(archive.entry, ThemeStudioDraftStore.read(file).sourceFile)
        assertArrayEquals(initial, File(folder.root, "theme-upgrade-backups/$oldVersion.zip").readBytes())
    }

    @Test fun damagedBackupOrStaleRevisionPreventsReplacement() {
        val draft = StudioDocument(archive)
        ThemeStudioDraftStore.writeDocument(file, draft)
        val bytes = file.readBytes()
        val old = StudioDraftAccess.version(file)
        val backup = File(folder.root, "theme-upgrade-backups/$old.zip")
        assertTrue(backup.parentFile!!.mkdirs())
        backup.writeText("不能覆盖")
        assertEquals(old, runBlocking { StudioDraftAccess.loadDocument(file).first })
        assertArrayEquals(bytes, file.readBytes())
        assertEquals("不能覆盖", backup.readText())
        backup.writeBytes(bytes)
        ThemeStudioDraftStore.writeDocument(file, draft.copy(sourceFile = archive.entry))
        val newer = file.readBytes()
        LocalThemeUpgrade.draft(file, old, draft)
        assertArrayEquals(newer, file.readBytes())
        assertArrayEquals(bytes, backup.readBytes())
    }

    @Test fun malformedAndUnrelatedErrorsLeaveOriginalBytesUntouched() {
        for (broken in listOf("{", manifest.replace("\"surfaces\"", "\"surfaecs\""),
            manifest.replace("assistantAvatar", "unknownAvatar"))) {
            ThemeStudioDraftStore.writeDocument(file, StudioDocument(archive.copy(manifestText = broken)))
            val initial = file.readBytes()
            val (_, opened) = runBlocking { StudioDraftAccess.loadDocument(file) }
            assertEquals(broken, requireNotNull(opened).archive.manifestText)
            assertArrayEquals(initial, file.readBytes())
            assertFalse(File(folder.root, "theme-upgrade-backups").exists())
        }
    }

    @Test fun recoveryKeepsOtherBuffersAndNeverExecutesPendingScript() {
        val pending = ThemeStudioSourceBuffer(appearance, "{", pending = true)
        val raw = StudioDocument(archive, sources = mapOf("theme.json" to pending))
        val repair = StudioRecovery(raw)
        val fixed = requireNotNull(LocalThemeUpgrade.rewrite(manifest, true))
        val edits = mapOf("manifest.json" to fixed, archive.entry to "module.exports = (")
        val draft = repair.draft(archive.entry, edits)
        assertEquals(setOf("manifest.json", archive.entry), repair.files)
        assertEquals(pending, draft.sources["theme.json"])
        assertEquals(archive.source, repair.candidate(edits).checkedBundle().source)
        assertEquals(manifest, draft.archive.manifestText)
        assertEquals(archive.source, draft.archive.source)
        assertTrue(draft.sources.getValue(archive.entry).pending)
        ThemeStudioDraftStore.writeDocument(file, draft)
        val opened = StudioRecovery(ThemeStudioDraftStore.readDocument(file))
        assertEquals(fixed, opened.text("manifest.json"))
        assertEquals(edits.getValue(archive.entry), opened.text(archive.entry))
        assertEquals(raw.sources, repair.draft(raw.sourceFile, repair.files.associateWith(repair::text)).sources)
    }

    @Test fun blankScriptAndInvalidManifestCanBeRepairedTogether() {
        val repair = StudioRecovery(StudioDocument(archive.copy(source = "")))
        assertEquals(repair.files, repair.inputs())
        val edits = mapOf("manifest.json" to requireNotNull(LocalThemeUpgrade.rewrite(manifest, true)), archive.entry to archive.source)
        assertEquals(archive.source, repair.candidate(edits).checkedBundle().source)
    }

    @Test fun escapedKeysAreRewrittenWithoutChangingTheirValuesOrOtherPaths() {
        val raw = """{"surfaces":{"\u0061ssistantAvatar":{"id":"assistantMessage"}},"assets":{"assistantMessage":{}}}"""
        assertEquals(raw.replace("\\u0061ssistantAvatar", "aiAvatar"), LocalThemeUpgrade.rewrite(raw, false))
        assertNull(LocalThemeUpgrade.rewrite("""{"surfaces":{"assistantAvatar":{},"\u0061iAvatar":{}}}""", false))
    }
}
