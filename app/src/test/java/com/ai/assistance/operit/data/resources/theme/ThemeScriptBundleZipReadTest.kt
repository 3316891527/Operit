package com.ai.assistance.operit.data.resources.theme

import com.ai.assistance.operit.data.theme.script.ThemeResourceLimit
import com.ai.assistance.operit.data.theme.script.ThemeResourceLimitException
import com.ai.assistance.operit.data.theme.script.ThemeScriptContract
import com.ai.assistance.operit.data.theme.script.ThemeScriptManifest
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ThemeScriptBundleZipReadTest {
    @get:Rule val directory = TemporaryFolder()

    @Test
    fun restoresStoredAndDeflatedEntriesByteForByte() {
        val stored = "assets/stored.ttf"
        val deflated = "assets/deflated.ttf"
        val manifest = manifest(mapOf("stored" to stored, "deflated" to deflated))
        val asset = ByteArray(16_391) { it.toByte() }.apply {
            // 单测覆盖资源束读取，字体头沿用生产校验识别的 TrueType 签名。
            this[0] = 0
            this[1] = 1
            this[2] = 0
            this[3] = 0
        }
        val file = archive(manifest) {
            putBytes(stored, asset, stored = true)
            putBytes(deflated, asset)
        }

        val restored = ThemeScriptBundleStore.read(file)
        assertEquals(manifest, restored.manifest)
        assertEquals(source, restored.source)
        assertEquals(setOf(stored, deflated), restored.assets.keys)
        assertArrayEquals(asset, restored.assets.getValue(stored))
        assertArrayEquals(asset, restored.assets.getValue(deflated))
    }

    @Test
    fun rejectsOversizedEntryAndCanStillReadOnlyTheManifest() {
        val path = "assets/font.ttf"
        val manifest = manifest(mapOf("font" to path))
        val size = ThemeScriptContract.MAX_ASSET_BYTES + 1
        val file = archive(manifest) { putZeros(path, size) }
        assertEquals(manifest, ThemeScriptBundleStore.readManifest(file))

        val error = assertThrows(ThemeResourceLimitException::class.java) { ThemeScriptBundleStore.read(file) }
        assertEquals(ThemeResourceLimit.AssetBytes, error.budget)
        assertEquals(path, error.resource)
        assertEquals(size.toLong(), error.incoming)
        assertFalse(error.incomingIsLowerBound)
    }

    @Test
    fun preflightsTotalUncompressedSizeBeforeReadingEarlierAssets() {
        val assetSize = ThemeScriptContract.MAX_ASSET_BYTES
        val assets = (1..ThemeScriptContract.MAX_BUNDLE_BYTES / assetSize).associate { "font$it" to "assets/font$it.ttf" }
        val file = archive(manifest(assets)) {
            for (path in assets.values) putZeros(path, assetSize)
        }

        val error = assertThrows(ThemeResourceLimitException::class.java) { ThemeScriptBundleStore.read(file) }
        assertEquals(ThemeResourceLimit.BundleBytes, error.budget)
        assertEquals(assets.values.last(), error.resource)
        assertEquals(assetSize.toLong(), error.incoming)
        assertEquals(ThemeScriptContract.MAX_BUNDLE_BYTES + source.toByteArray().size.toLong(), error.used + error.incoming)
        assertFalse(error.incomingIsLowerBound)
    }

    private val source = "module.exports = { apiVersion: 1, render: () => ({ apiVersion: 1 }) };"

    private fun manifest(assets: Map<String, String>) = ThemeScriptManifest(1, "assets/theme.js", assets)

    private fun archive(manifest: ThemeScriptManifest, assets: ZipOutputStream.() -> Unit): File {
        val file = directory.newFile("theme_script_test.zip")
        ZipOutputStream(file.outputStream()).use { zip ->
            val json = ThemeScriptContract.json.encodeToString(ThemeScriptManifest.serializer(), manifest)
            zip.putBytes("manifest.json", json.toByteArray())
            zip.putBytes(manifest.entry, source.toByteArray())
            zip.assets()
        }
        return file
    }

    private fun ZipOutputStream.putBytes(path: String, bytes: ByteArray, stored: Boolean = false) {
        val entry = ZipEntry(path)
        if (stored) {
            entry.method = ZipEntry.STORED
            entry.size = bytes.size.toLong()
            entry.crc = CRC32().apply { update(bytes) }.value
        }
        putNextEntry(entry)
        write(bytes)
        closeEntry()
    }

    private fun ZipOutputStream.putZeros(path: String, size: Int) {
        val buffer = ByteArray(8192)
        putNextEntry(ZipEntry(path))
        var remaining = size
        while (remaining > 0) {
            val count = minOf(remaining, buffer.size)
            write(buffer, 0, count)
            remaining -= count
        }
        closeEntry()
    }
}
