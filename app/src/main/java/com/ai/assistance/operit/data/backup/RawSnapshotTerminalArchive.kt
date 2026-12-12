package com.ai.assistance.operit.data.backup

import com.ai.assistance.operit.data.storage.DirectoryCleanupRequest
import com.ai.assistance.operit.data.storage.SafeDirectoryCleaner
import com.ai.assistance.operit.util.logging.AppLogger
import java.io.File
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.DirectoryIteratorException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import java.nio.file.attribute.PosixFilePermission
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.tar.TarConstants

/** 保存 Ubuntu 运行需要的目录结构、链接以及 POSIX 读写执行权限。 */
internal object RawSnapshotTerminalArchive {
    val directoryNames = setOf("usr", "tmp", "bin")
    val localStateNames = setOf("common.sh", "terminal-maintenance")

    private val ubuntuRoot = Paths.get("usr/var/lib/proot-distro/installed-rootfs/ubuntu")
    private val transientDirectories = setOf(
        ubuntuRoot.resolveSibling("ubuntu.install.lock"),
        ubuntuRoot.resolveSibling("ubuntu.install.tmp"),
    )
    private val generatedLinks = setOf("busybox", "proot", "loader", "bash", "libtalloc.so.2")
        .map { Paths.get("usr/bin", it) }.toSet()
    private val hostSudo = Paths.get("usr/bin/sudo")
    private val apkRoot = Paths.get("/data/app")
    private val sharedRoots = listOf("/system", "/apex", "/vendor", "/product", "/storage", "/sdcard")
        .map { Paths.get(it) }
    private val permissions = PosixFilePermission.values()
    private val mountEscape = Regex("\\\\([0-7]{3})")

    fun requireOfflineFiles(filesDir: File) {
        val base = filesDir.canonicalFile.toPath()
        val roots = directoryNames.map(base::resolve)
        val mounts = File("/proc/self/mountinfo").useLines { lines ->
            lines.map { line ->
                val field = line.split(' ', limit = 6)[4]
                Paths.get(mountEscape.replace(field) { match -> match.groupValues[1].toInt(8).toChar().toString() })
            }.firstOrNull { mount -> roots.any { mount.startsWith(it) } }
        }
        check(mounts == null) { "Terminal directory is still mounted: $mounts" }
        val removal = base.resolve("terminal-maintenance/ubuntu-removal")
        check(Files.notExists(removal, NOFOLLOW_LINKS) &&
            Files.notExists(removal.resolveSibling("ubuntu-removal.bak"), NOFOLLOW_LINKS)) {
            "Finish removing Ubuntu before taking or restoring a terminal snapshot"
        }
    }

    fun write(
        filesDir: File,
        packageName: String,
        guestBindTargets: List<String>,
        output: OutputStream,
        checkpoint: () -> Unit,
    ) {
        val base = filesDir.toPath()
        val excludedPaths = (transientDirectories + generatedLinks).toMutableSet()
        guestBindTargets.mapTo(excludedPaths) { target ->
            ubuntuRoot.resolve(target.removePrefix("/"))
        }
        val hostRoots = setOf(base.toAbsolutePath(), base.toRealPath(), Paths.get("/data/data", packageName, "files"))
        val firstPathForInode = mutableMapOf<Any, Path>()
        val buffer = ByteArray(64 * 1024)
        val entryStream = object : FilterOutputStream(output) {
            override fun write(bytes: ByteArray, offset: Int, length: Int) = out.write(bytes, offset, length)
            override fun close() = Unit
        }
        TarArchiveOutputStream(entryStream, "UTF-8").use { tar ->
            tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
            tar.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
            tar.setAddPaxHeadersForNonAsciiNames(true)

            fun put(path: Path, attributes: BasicFileAttributes, type: Byte, link: Path? = null) {
                val relative = base.relativize(path)
                val name = if (type == TarConstants.LF_DIR) "$relative/" else relative.toString()
                val entry = TarArchiveEntry(name, type)
                entry.setModTime(attributes.lastModifiedTime().toMillis())
                if (link != null) entry.linkName = link.toString()
                if (type == TarConstants.LF_DIR || type == TarConstants.LF_NORMAL) {
                    entry.mode = modeFor(Files.getPosixFilePermissions(path, NOFOLLOW_LINKS))
                }
                if (type == TarConstants.LF_NORMAL) entry.size = attributes.size()
                tar.putArchiveEntry(entry)
                if (type == TarConstants.LF_NORMAL) {
                    Files.newInputStream(path, NOFOLLOW_LINKS).use { input ->
                        copy(input, tar, buffer, checkpoint)
                    }
                }
                tar.closeArchiveEntry()
            }

            val pending = ArrayDeque<Path>()
            for (name in directoryNames) {
                val relative = Paths.get(name)
                if (!Files.notExists(base.resolve(relative), NOFOLLOW_LINKS)) pending.addLast(relative)
            }
            while (pending.isNotEmpty()) {
                checkpoint()
                val relative = pending.removeLast()
                // PRoot 的挂载占位目录可能不可读，需要在访问路径之前排除。
                if (relative in excludedPaths) continue
                val path = base.resolve(relative)
                val attrs = Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
                if (relative.nameCount == 1) require(attrs.isDirectory) { "Invalid terminal root: $relative" }
                when {
                    attrs.isDirectory -> {
                        put(path, attrs, TarConstants.LF_DIR)
                        try {
                            Files.newDirectoryStream(path).use { children ->
                                for (child in children) {
                                    checkpoint()
                                    pending.addLast(relative.resolve(child.fileName))
                                }
                            }
                        } catch (error: DirectoryIteratorException) {
                            throw checkNotNull(error.cause)
                        }
                    }
                    attrs.isRegularFile -> {
                        val previous = attrs.fileKey()?.let { firstPathForInode.putIfAbsent(it, relative) }
                        if (previous == null) put(path, attrs, TarConstants.LF_NORMAL)
                        else put(path, attrs, TarConstants.LF_LINK, previous)
                    }
                    attrs.isSymbolicLink -> {
                        val raw = Files.readSymbolicLink(path)
                        // 旧安装可能留下宿主 sudo 启动器。安装路径随 APK 变化，不能迁入新环境。
                        if (relative == hostSudo && raw.startsWith(apkRoot) && raw == raw.normalize() &&
                            raw.fileName.toString() == "libsudo.so" && raw.parent?.parent?.fileName?.toString() == "lib") continue
                        val target = portableLink(relative, raw, hostRoots)
                        put(path, attrs, TarConstants.LF_SYMLINK, target)
                    }
                }
            }
        }
    }

    fun extract(input: InputStream, destination: File, checkpoint: () -> Unit) {
        val root = Files.createDirectory(destination.toPath())
        val directoryMetadata = mutableMapOf<Path, EntryMetadata>()
        val regularFiles = mutableSetOf<Path>()
        val hardLinks = mutableMapOf<Path, Path>()
        val symbolicLinks = mutableMapOf<Path, Path>()
        val seen = mutableSetOf<Path>()
        val buffer = ByteArray(64 * 1024)
        val entryStream = object : FilterInputStream(input) {
            override fun close() = Unit
        }
        TarArchiveInputStream(entryStream, "UTF-8").use { tar ->
            while (true) {
                checkpoint()
                val entry = tar.nextTarEntry ?: break
                require(entry.isCheckSumOK) { "Invalid terminal archive header: ${entry.name}" }
                val relative = archivePath(entry.name.trimEnd('/'))
                val target = root.resolve(relative)
                require(seen.add(target)) { "Duplicate terminal entry: $relative" }
                require(!entry.isSparse && entry.size >= 0) { "Unsupported terminal entry size: $relative" }
                require((relative.nameCount > 1 && relative != ubuntuRoot) || entry.linkFlag == TarConstants.LF_DIR) {
                    "Invalid terminal root: $relative"
                }
                require(relative !in generatedLinks && transientDirectories.none(relative::startsWith)) {
                    "Local terminal state in archive: $relative"
                }
                Files.createDirectories(target.parent)
                val metadata = EntryMetadata(entry.mode, FileTime.fromMillis(entry.modTime.time))
                when (entry.linkFlag) {
                    TarConstants.LF_DIR -> {
                        Files.createDirectories(target)
                        directoryMetadata[target] = metadata
                    }
                    TarConstants.LF_NORMAL, TarConstants.LF_OLDNORM -> {
                        Files.newOutputStream(target, java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE).use {
                            output -> copy(tar, output, buffer, checkpoint)
                        }
                        require(Files.size(target) == entry.size) { "Incomplete terminal file: $relative" }
                        applyMetadata(target, metadata)
                        regularFiles.add(target)
                    }
                    TarConstants.LF_LINK -> hardLinks[target] = root.resolve(archivePath(entry.linkName))
                    TarConstants.LF_SYMLINK -> {
                        val link = Paths.get(entry.linkName)
                        validateLink(relative, link)
                        symbolicLinks[target] = link
                    }
                    else -> throw IOException("Unsupported terminal entry: $relative")
                }
            }
        }
        // 链接最后创建，任何条目都不能借用链接改变解包路径。
        hardLinks.forEach { (path, target) ->
            checkpoint()
            require(target in regularFiles) { "Invalid terminal hard link: ${root.relativize(path)}" }
            Files.createLink(path, target)
        }
        symbolicLinks.forEach { (path, target) ->
            checkpoint()
            Files.createSymbolicLink(path, target)
        }
        directoryMetadata.entries.sortedByDescending { it.key.nameCount }.forEach { (path, metadata) ->
            checkpoint()
            applyMetadata(path, metadata)
        }
    }

    suspend fun install(source: File, filesDir: File, noBackupFilesDir: File) {
        requireOfflineFiles(filesDir)
        val previous = Files.createTempDirectory(noBackupFilesDir.toPath(), "raw_snapshot_previous_terminal_")
        try {
            for (name in directoryNames) {
                val target = filesDir.toPath().resolve(name)
                if (!Files.notExists(target, NOFOLLOW_LINKS)) {
                    Files.move(target, previous.resolve(name), ATOMIC_MOVE)
                }
                val replacement = source.toPath().resolve(name)
                if (!Files.notExists(replacement, NOFOLLOW_LINKS)) {
                    Files.move(replacement, target, ATOMIC_MOVE)
                }
            }
        } catch (error: Exception) {
            // 移动中断时保全已移走的原件，清理动作只在全部安装成功后执行。
            throw IOException("Terminal restore interrupted. Original directories already moved are at $previous", error)
        }
        cleanStagingDirectory(previous.toFile())
    }

    suspend fun cleanStagingDirectory(directory: File) {
        val cleanup = SafeDirectoryCleaner().clean(
            listOf(DirectoryCleanupRequest(directory, repairDirectoryPermissions = true)),
        )
        if (cleanup.failedEntryCount > 0 || !directory.delete()) {
            AppLogger.w("RawSnapshotTerminal", "Could not clean snapshot staging: ${cleanup.firstFailedPath ?: directory.path}")
        }
    }

    private fun archivePath(name: String): Path {
        val segments = name.split('/')
        require(segments.first() in directoryNames && segments.none { it.isEmpty() || it == "." || it == ".." }) {
            "Invalid terminal archive path: $name"
        }
        return Paths.get(name)
    }

    private fun portableLink(relative: Path, target: Path, hostRoots: Set<Path>): Path {
        val parent = relative.parent
        val normalizedTarget = target.normalize()
        val hostRoot = hostRoots.firstOrNull { normalizedTarget.startsWith(it) }
        val portable = when {
            hostRoot != null -> relativeTarget(parent, hostRoot.relativize(normalizedTarget))
            relative.startsWith(ubuntuRoot) -> {
                // 客体的绝对路径以 Ubuntu 为根。写成相对链接后也能在新安装的根目录内解析。
                val guestParent = Paths.get("/").resolve(ubuntuRoot.relativize(parent))
                val guestTarget = guestParent.resolve(target).normalize()
                relativeTarget(parent, ubuntuRoot.resolve(guestTarget.toString().removePrefix("/")))
            }
            target.isAbsolute -> normalizedTarget
            else -> relativeTarget(parent, parent.resolve(target).normalize())
        }
        validateLink(relative, portable)
        return portable
    }

    private fun relativeTarget(parent: Path, target: Path): Path {
        val relative = parent.relativize(target)
        return if (relative.toString().isEmpty()) Paths.get(".") else relative
    }

    private fun validateLink(relative: Path, target: Path) {
        require(target.toString().isNotEmpty()) { "Empty terminal link: $relative" }
        val parent = relative.parent
        val resolved = parent.resolve(target).normalize()
        val valid = when {
            relative.startsWith(ubuntuRoot) -> !target.isAbsolute && resolved.startsWith(ubuntuRoot)
            target.isAbsolute -> target == target.normalize() && sharedRoots.any { target.startsWith(it) }
            else -> resolved.nameCount > 0 && resolved.getName(0).toString() in directoryNames
        }
        require(valid && (target.isAbsolute || target == relativeTarget(parent, resolved))) {
            "Terminal link leaves its supported root: $relative"
        }
    }

    private data class EntryMetadata(val mode: Int, val modified: FileTime)

    private fun modeFor(active: Set<PosixFilePermission>): Int =
        permissions.indices.fold(0) { mode, index ->
            if (permissions[index] in active) mode or (1 shl (8 - index)) else mode
        }

    private fun applyMetadata(path: Path, metadata: EntryMetadata) {
        Files.setLastModifiedTime(path, metadata.modified)
        val active = permissions.filterIndexed { index, _ -> metadata.mode and (1 shl (8 - index)) != 0 }
        Files.setPosixFilePermissions(path, active.toSet())
    }

    private fun copy(input: InputStream, output: OutputStream, buffer: ByteArray, checkpoint: () -> Unit) {
        while (true) {
            checkpoint()
            val count = input.read(buffer)
            if (count < 0) break
            output.write(buffer, 0, count)
        }
    }
}
