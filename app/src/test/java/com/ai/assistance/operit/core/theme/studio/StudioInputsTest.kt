package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.data.theme.studio.StudioSandbox
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StudioInputsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun grantsExpireAndNeverUseAThumbnailOrLeakSourcePaths() {
        val name = "示例.gif"
        val original = "/storage/emulated/0/Download/attachment_123.gif"
        val id = checkNotNull(StudioOriginals.register("sample-chat", "card", original, name, 125, 3000))
        StudioOriginals.bindImage(id, "image-01")
        val listing = StudioOriginals.describe("sample-chat", "card", 3001)
        assertEquals(name, listing.single().jsonObject.text("name")); assertFalse(listing.toString().contains(original))
        assertEquals(original, StudioOriginals.lookup("sample-chat", "card", "image-01", true, 3002).first)
        assertEquals(original, StudioOriginals.lookup("sample-chat", "card", id, false, 3002).first)
        for ((chat, card) in listOf("other" to "card", "sample-chat" to "second")) {
            assertThrows(StudioFailure::class.java) { StudioOriginals.lookup(chat, card, id, false, 3003) }
        }
        assertThrows(StudioFailure::class.java) { StudioOriginals.lookup("sample-chat", "card", "thumbnail", true, 3004) }
        assertThrows(StudioFailure::class.java) { StudioOriginals.lookup("sample-chat", "card", id, false, 3_603_000) }
        assertNull(StudioOriginals.register(null, null, original, name, 125))
    }
    @Test fun sandboxReadsOnlyAuthorizedRegularDirectChildren() {
        val folder = temp.newFolder("mnt", "data")
        val sample = File(folder, "test file.txt").apply { writeText("hello") }
        val address = "sandbox:/mnt/data/test%20file.txt"
        val stream = StudioSandbox.open(temp.root, address) { it == "/mnt/data/test file.txt" }
        assertEquals("hello", stream.use { it.readBytes().decodeToString() })
        assertEquals("PERMISSION_DENIED", assertThrows(StudioFailure::class.java) {
            StudioSandbox.open(temp.root, address) { false }
        }.code)
        Files.createSymbolicLink(File(folder, "link").toPath(), sample.toPath())
        for (input in listOf("link", "%2Ehidden", "folder/test", "x%2Fy", "x%5Cy", "x#y", "x?query")) {
            assertThrows(StudioFailure::class.java) { StudioSandbox.open(temp.root, "sandbox:/mnt/data/$input") { true } }
        }
        assertEquals("/mnt/data/x%2Fy", StudioSandbox.path("sandbox:/mnt/data/x%252Fy"))
    }
    @Test fun liveSessionRegistrationDoesNotSurviveCloseOrAcceptAmbiguousSessions() = runBlocking {
        val registry = StudioEditors(Dispatchers.Unconfined)
        var calls = 0
        val role = object : StudioRoleEditor {
            override fun status() = StudioEditorStatus("s$calls", dirty = true)
            override fun stage(reference: String) { calls++ }
            override fun refresh(reference: String?) = Unit
        }
        val close = registry.register("group:1", role)
        assertEquals("s1", registry.stage("group:1", "s0", "test"))
        val second = registry.register("group:1", object : StudioRoleEditor by role {})
        fun errorCode() = try { runBlocking { registry.stage("group:1", "s0", "test") }; error("Expected failure") }
            catch (e: StudioFailure) { e.code }
        assertEquals("SESSION_UNAVAILABLE", errorCode()); second()
        assertEquals("SESSION_CONFLICT", errorCode()); close()
        assertEquals("SESSION_UNAVAILABLE", errorCode()); assertEquals(1, calls)
    }
}
