package com.ai.assistance.operit.data.backup

import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Paths
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RawSnapshotTerminalLinkTest {
    @get:Rule val temporary = TemporaryFolder()
    private fun roundTrip(target: String) = temporary.newFolder().let { source ->
        val bin = Files.createDirectories(source.toPath().resolve("usr/bin"))
        Files.createSymbolicLink(bin.resolve("sudo"), Paths.get(target))
        val guest = "usr/var/lib/proot-distro/installed-rootfs/ubuntu/usr/bin"
        val dir = Files.createDirectories(source.toPath().resolve(guest))
        Files.write(dir.resolve("sudo"), "guest".toByteArray())
        val tar = ByteArrayOutputStream()
        RawSnapshotTerminalArchive.write(source, "example", emptyList(), tar) {}
        val result = temporary.root.resolve("restored")
        RawSnapshotTerminalArchive.extract(tar.toByteArray().inputStream(), result) {}
        assertEquals("guest", result.resolve("$guest/sudo").readText())
        result.resolve("usr/bin/sudo").toPath()
    }

    @Test fun hostLauncherIsExcludedButGuestExecutableSurvives() {
        val restored = roundTrip("/data/app/old/install/lib/arm64/libsudo.so")
        assertFalse(Files.exists(restored, NOFOLLOW_LINKS))
    }

    @Test fun validRelativeTargetIsPreserved() {
        assertEquals(Paths.get("helper"), Files.readSymbolicLink(roundTrip("helper")))
    }

    @Test(expected = IllegalArgumentException::class)
    fun unrelatedExternalTargetIsStillRejected() {
        roundTrip("/data/app/old/install/lib/arm64/other.so")
    }
}
