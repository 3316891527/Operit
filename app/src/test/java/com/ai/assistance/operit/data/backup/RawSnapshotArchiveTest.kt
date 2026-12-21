package com.ai.assistance.operit.data.backup

import androidx.datastore.preferences.PreferencesProto.PreferenceMap
import androidx.datastore.preferences.PreferencesProto.Value
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Paths
import java.nio.file.attribute.PosixFilePermissions
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RawSnapshotArchiveTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun legacySnapshotKeepsOriginalFlagsAndEmptyDirectorySemantics() {
        val archive = snapshot(
            "legacy.zip",
            """{"formatVersion":1,"packageName":"$SOURCE_PACKAGE","createdAt":1,"includes":["payload/files/","payload/external_files/","payload/resources/"]}""",
            mapOf(
                "payload/files/usr/legacy.txt" to "旧终端".toByteArray(),
                "payload/external_files/" to ByteArray(0),
                "payload/resources/theme.txt" to "旧资源".toByteArray(),
            ),
        )
        val workDir = temporary.newFolder("legacy")
        val manifest = extract(archive, workDir)

        assertTrue(manifest.includeTerminalData)
        assertTrue(manifest.includeLogs)
        assertFalse(manifest.hasTerminalArchive)
        assertEquals("旧终端", File(workDir, "payload/files/usr/legacy.txt").readText())
        assertEquals("旧资源", File(workDir, "payload/resources/theme.txt").readText())
        assertFalse(File(workDir, "payload/external_files").exists())
    }

    @Test
    fun terminalSnapshotRestoresExecutableAndLinksUnderNewFilesDirectory() {
        val source = temporary.newFolder("source-files").toPath()
        assumeTrue(Files.getFileStore(source).supportsFileAttributeView("posix"))
        val guest = "usr/var/lib/proot-distro/installed-rootfs/ubuntu"
        val script = Files.createDirectories(source.resolve("$guest/usr/bin")).resolve("sample")
        val mode = PosixFilePermissions.fromString("rwxr-x---")
        Files.write(script, "#!/bin/sh\nexit 0\n".toByteArray())
        Files.setPosixFilePermissions(script, mode)
        Files.createLink(script.resolveSibling("sample-hard"), script)
        val alternatives = Files.createDirectories(source.resolve("$guest/etc/alternatives"))
        Files.createSymbolicLink(alternatives.resolve("sample"), Paths.get("/usr/bin/sample"))
        val hostBin = Files.createDirectories(source.resolve("usr/bin"))
        Files.createSymbolicLink(hostBin.resolve("busybox"), Paths.get("/data/app/source/lib/libbusybox.so"))
        Files.createSymbolicLink(hostBin.resolve("awk"), hostBin.resolve("busybox"))
        Files.createSymbolicLink(hostBin.resolve("sudo"), Paths.get("/data/app/old-install/lib/arm64/libsudo.so"))
        Files.write(script.resolveSibling("sudo"), "guest".toByteArray())
        Files.createDirectory(source.resolve("tmp"))
        val tar = ByteArrayOutputStream().also { output ->
            RawSnapshotTerminalArchive.write(source.toFile(), SOURCE_PACKAGE, emptyList(), output) {}
        }.toByteArray()
        val archive = snapshot("terminal.zip", terminalManifest, mapOf("terminal.tar" to tar))
        val workDir = temporary.newFolder("new-install")

        assertTrue(extract(archive, workDir).hasTerminalArchive)
        val target = workDir.toPath().resolve("terminal")
        val restoredScript = target.resolve("$guest/usr/bin/sample")
        val restoredLink = target.resolve("$guest/etc/alternatives/sample")
        assertEquals(mode, Files.getPosixFilePermissions(restoredScript))
        assertTrue(Files.isSameFile(restoredScript, restoredScript.resolveSibling("sample-hard")))
        assertTrue(Files.isSameFile(restoredScript, restoredLink))
        assertEquals(Paths.get("../../usr/bin/sample"), Files.readSymbolicLink(restoredLink))
        assertEquals(Paths.get("busybox"), Files.readSymbolicLink(target.resolve("usr/bin/awk")))
        assertFalse(Files.isSymbolicLink(target.resolve("usr/bin/busybox")))
        assertFalse(Files.exists(target.resolve("usr/bin/sudo"), java.nio.file.LinkOption.NOFOLLOW_LINKS))
        assertEquals("guest", restoredScript.resolveSibling("sudo").toFile().readText())
        assertTrue(Files.isDirectory(target.resolve("tmp")))
    }

    @Test
    fun terminalSnapshotSkipsUnreadableSharedStorageMount() {
        val source = temporary.newFolder("source-with-mount").toPath()
        assumeTrue(Files.getFileStore(source).supportsFileAttributeView("posix"))
        val guest = source.resolve("usr/var/lib/proot-distro/installed-rootfs/ubuntu")
        val mount = Files.createDirectories(guest.resolve("storage/emulated/0"))
        Files.write(mount.resolve("phone.txt"), "手机共享存储".toByteArray())
        val guestFile = mount.resolveSibling("guest.txt")
        Files.write(guestFile, "Ubuntu 文件".toByteArray())
        val permissions = Files.getPosixFilePermissions(mount)
        val tar = ByteArrayOutputStream()
        try {
            Files.setPosixFilePermissions(mount, emptySet())
            RawSnapshotTerminalArchive.write(source.toFile(), SOURCE_PACKAGE, listOf("/storage/emulated/0"), tar) {}
        } finally {
            Files.setPosixFilePermissions(mount, permissions)
        }
        val workDir = temporary.newFolder("restored-without-mount")
        val archive = snapshot("without-mount.zip", terminalManifest, mapOf("terminal.tar" to tar.toByteArray()))

        extract(archive, workDir)

        val restored = workDir.toPath().resolve("terminal").resolve(source.relativize(guest))
        assertFalse(Files.exists(restored.resolve("storage/emulated/0")))
        assertEquals("Ubuntu 文件", restored.resolve(guest.relativize(guestFile)).toFile().readText())
    }

    @Test
    fun terminalManifestRequiresActualArchive() {
        val archive = snapshot("missing-tar.zip", terminalManifest, emptyMap())
        val workDir = temporary.newFolder("missing")

        assertThrows(IllegalArgumentException::class.java) { extract(archive, workDir) }
    }

    @Test
    fun incompleteZipIsRejectedBeforeFilesAreExtracted() {
        val archive = snapshot("incomplete.zip", terminalManifest, emptyMap())
        RandomAccessFile(archive, "rw").use { it.setLength(it.length() - 22) }
        val workDir = temporary.newFolder("incomplete")

        assertThrows(ZipException::class.java) { extract(archive, workDir) }
        assertFalse(File(workDir, "payload").exists())
    }

    private fun manifestV3(stores: List<String>, terminal: Boolean = false): String =
        Json { encodeDefaults = true }.encodeToString(RawSnapshotBackupManager.Manifest(
            formatVersion = 3, packageName = SOURCE_PACKAGE, createdAt = 1,
            includes = if (terminal) listOf("payload/files/", "terminal.tar") else listOf("payload/files/"),
            includeTerminalData = terminal, configurationFiles = stores,
        ))

    @Test
    fun snapshotV3KeepsRawModelOverridesFunctionBindingsAndAgentPrompts() {
        val source = "file:///old/theme.png"
        fun store(key: String, text: String) = PreferenceMap.newBuilder()
            .putPreferences(key, Value.newBuilder().setString(text).build()).build().toByteArray()
        val entries = mapOf(
            "payload/files/datastore/model_configs.preferences_pb" to store("config_one",
                """{"id":"one","modelOverrides":{"shared":{"stream":false,"headers":{"X-Mode":null},"summary":true}}}"""),
            "payload/files/datastore/functional_configs.preferences_pb" to store("function_config_mapping",
                """{"CHAT":{"configId":"one","modelId":"shared","thinkingOptionId":"xhigh"}}"""),
            "payload/files/datastore/subagent_configuration.preferences_pb" to store("configuration",
                """{"presets":[{"systemPrompt":"$source"}]}"""),
        )
        val work = temporary.newFolder("v3")
        val paths = entries.keys.toList()
        val archive = snapshot("v3.zip", manifestV3(paths), entries)
        val manifest = extract(archive, work)
        assertFalse(manifest.hasTerminalArchive)
        assertEquals(paths, manifest.configurationFiles)
        assertEquals(paths, RawSnapshotBackupManager.storedConfigs(File(work, "payload/files")))
        RawSnapshotBackupManager.rewriteResourceUrisInExtractedPreferences(work, listOf(
            RawSnapshotResourceRestorePlan(source, archive, File(work, "image"), "file:///new/theme.png"),
        ))
        entries.forEach { (path, bytes) -> assertArrayEquals(bytes, File(work, path).readBytes()) }
    }

    @Test
    fun v3RejectsMissingUndeclaredAndDuplicateConfigurationStores() {
        val path = RawSnapshotBackupManager.FUNCTION_STORE
        val stored = mapOf(path to byteArrayOf(1))
        val invalid = listOf<Pair<String, Map<String, ByteArray>>>(
            manifestV3(listOf(path)) to emptyMap(),
            manifestV3(emptyList()) to stored,
            manifestV3(listOf(path, path)) to stored,
            manifestV3(listOf("payload/datastore/functional_configs.preferences_pb")) to emptyMap(),
            manifestV3(emptyList()).replace("configurationFiles", "unknown") to emptyMap(),
            manifestV3(emptyList()).replace("\"formatVersion\":3", "\"formatVersion\":4") to emptyMap(),
            manifestV3(emptyList(), terminal = true) to emptyMap(),
        )
        invalid.forEachIndexed { index, (text, entries) ->
            val archive = snapshot("invalid-$index.zip", text, entries)
            assertThrows(IllegalArgumentException::class.java) { extract(archive, temporary.newFolder()) }
        }
    }

    @Test
    fun v3WithTerminalStillUsesSeparateTarAndAllowsUninitializedStores() {
        val text = manifestV3(emptyList(), terminal = true)
        val manifest = RawSnapshotBackupManager.readManifest(text.byteInputStream(), SOURCE_PACKAGE)
        assertTrue(manifest.hasTerminalArchive)
        assertEquals(emptyList<String>(), manifest.configurationFiles)
        val archive = snapshot("no-stores.zip", manifestV3(emptyList()), emptyMap())
        assertFalse(extract(archive, temporary.newFolder()).hasTerminalArchive)
    }

    private fun snapshot(name: String, manifest: String, entries: Map<String, ByteArray>): File {
        val archive = temporary.newFile(name)
        ZipOutputStream(archive.outputStream()).use { zip ->
            for ((path, bytes) in mapOf("manifest.json" to manifest.toByteArray()) + entries) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return archive
    }

    private fun extract(archive: File, workDir: File): RawSnapshotBackupManager.Manifest =
        ZipFile(archive).use { zip ->
            RawSnapshotBackupManager.extractZipToWorkDir(
                zip, workDir, File(workDir, "terminal"), "com.example.newinstall", null,
            ) {}
        }

    private val terminalManifest =
        """{"formatVersion":2,"packageName":"$SOURCE_PACKAGE","createdAt":1,"includes":["terminal.tar"],"includeTerminalData":true,"includeLogs":false}"""

    private companion object {
        const val SOURCE_PACKAGE = "com.ai.assistance.operit.kong"
    }
}
