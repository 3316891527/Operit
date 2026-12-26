package com.ai.assistance.operit.data.theme.studio

import com.ai.assistance.operit.core.theme.studio.reject
import java.io.File
import java.io.InputStream
import java.net.URI
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

/** 仅开放终端输出目录的直接普通子文件，读取时仍受具体动作的字节预算限制。 */
internal object StudioSandbox {
    fun available(root: File): Boolean {
        val path = root.toPath()
        return Files.isDirectory(path, NOFOLLOW_LINKS) && Files.isDirectory(path.resolve("mnt"), NOFOLLOW_LINKS) &&
            Files.isDirectory(path.resolve("mnt/data"), NOFOLLOW_LINKS)
    }
    fun path(address: String): String {
        val parsed = try { URI(address) } catch (e: java.net.URISyntaxException) { reject("INVALID_ARGUMENT", "Invalid sandbox reference") }
        val prefix = "/mnt/data/"
        val path = parsed.path
        if (!address.startsWith("sandbox:$prefix") || path == null || parsed.rawQuery != null || parsed.rawFragment != null ||
            parsed.rawAuthority != null || !path.startsWith(prefix)) reject("INVALID_ARGUMENT", "Expected an output file")
        val name = path.removePrefix(prefix)
        if (name.isBlank() || name.startsWith('.') || name.any { it.isISOControl() || it == '/' || it == '\\' }) {
            reject("INVALID_ARGUMENT", "Invalid output filename")
        }
        return path
    }
    fun open(root: File, address: String, allow: (String) -> Boolean): InputStream {
        val path = path(address)
        if (!allow(path)) reject("PERMISSION_DENIED", "Terminal file read denied")
        val output = root.toPath().resolve(path.removePrefix("/"))
        if (!available(root) || !Files.isRegularFile(output, NOFOLLOW_LINKS)) reject("SOURCE_UNAVAILABLE", "No regular output file")
        if (Files.size(output) > 128L * 1024 * 1024) reject("RESOURCE_LIMIT", "Terminal output exceeds 128 MiB")
        return Files.newInputStream(output, NOFOLLOW_LINKS)
    }
}
