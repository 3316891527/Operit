package com.ai.assistance.operit.core.files.sandbox

import com.ai.assistance.operit.core.files.transfer.BinaryFileIo
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.URISyntaxException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** 先认协议再验地址，非法的本地链接也不能交给系统应用。 */
internal fun isSandboxLink(url: String): Boolean =
    url.trim().removeSurrounding("<", ">").startsWith("sandbox:", ignoreCase = true)

internal class InvalidSandboxAddress : IOException("无效的本机附件地址")
internal class UnreadableSandboxOutput : IOException("本机终端输出目录中没有可读取的附件")

/** 只保存一次 URI 解码后的单个文件名，不能通过构造器或复制传入路径。 */
internal class SandboxOutput private constructor(val name: String) {
    companion object {
        fun parse(address: String): SandboxOutput {
            if (address.any { it.isISOControl() }) throw InvalidSandboxAddress()
            val source = address.trim().removeSurrounding("<", ">")
            if (!source.startsWith("sandbox:", ignoreCase = true) || !source.substringAfter(':').startsWith("/mnt/data/") ||
                '?' in source || '#' in source) throw InvalidSandboxAddress()
            val path = try {
                URI(source.replace(" ", "%20")).path
            } catch (_: URISyntaxException) {
                throw InvalidSandboxAddress()
            }
            val name = path?.removePrefix("/mnt/data/") ?: throw InvalidSandboxAddress()
            if (name.isBlank() || name.startsWith('.') || name.toByteArray().size > 255 ||
                name.any { it == '/' || it == '\\' || it == '\uFFFD' || it.isISOControl() }) {
                throw InvalidSandboxAddress()
            }
            return SandboxOutput(name)
        }
    }

    fun open(root: File): InputStream {
        val base = root.toPath()
        val mount = base.resolve("mnt")
        val output = mount.resolve("data")
        val file = output.resolve(name)
        try {
            if (!Files.isDirectory(base, NOFOLLOW_LINKS) || !Files.isDirectory(mount, NOFOLLOW_LINKS) ||
                !Files.isDirectory(output, NOFOLLOW_LINKS) || !Files.isRegularFile(file, NOFOLLOW_LINKS)) {
                throw IOException()
            }
            return Files.newInputStream(file, NOFOLLOW_LINKS)
        } catch (_: IOException) {
            throw UnreadableSandboxOutput()
        } catch (_: SecurityException) {
            throw UnreadableSandboxOutput()
        }
    }
}

internal const val SANDBOX_SNAPSHOT_MIB = 128

/** 预览器只取得独立副本，生命周期覆盖读取、显示和用户主动保存。取消复制也要清理。 */
internal suspend fun SandboxOutput.withSnapshot(root: File, cache: File, use: suspend (File) -> Unit) {
    var directory: File? = null
    try {
        val snapshot = withContext(Dispatchers.IO) {
            val execution = currentCoroutineContext()
            open(root).use { source ->
                val folder = Files.createTempDirectory(cache.toPath(), "sandbox-preview-").toFile()
                directory = folder
                val target = folder.resolve(name)
                target.outputStream().use { dest ->
                    BinaryFileIo.copy(source, dest, SANDBOX_SNAPSHOT_MIB * 1024L * 1024) { execution.ensureActive() }
                }
                target
            }
        }
        use(snapshot)
    } finally {
        withContext(NonCancellable + Dispatchers.IO) { directory?.deleteRecursively() }
    }
}
