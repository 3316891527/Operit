package com.ai.assistance.operit.core.tools.packTool.business

import java.io.File

/** 虚拟路径描述设备与数据归属，不能用一代工具默认环境推断。 */
internal class ToolPkgBusinessPaths(
    val owner: String,
    private val data: File,
    private val shared: File,
    private val workspaces: File,
    private val outputs: File,
    private val resources: File? = null
) {
    init {
        require(Regex("[a-zA-Z0-9][a-zA-Z0-9_.-]{0,199}").matches(owner)) { "Invalid ToolPkg owner" }
    }

    private fun parts(value: String): List<String> {
        require(value.startsWith('/') && '\\' !in value && value.none { it.isISOControl() }) { "Invalid absolute VFS path" }
        return value.trimEnd('/').drop(1).split('/').also { parts ->
            require(parts.none { it.isBlank() || it == "." || it == ".." }) { "Invalid VFS segment" }
        }
    }

    private fun inside(root: File, names: List<String>): File {
        val base = root.canonicalFile
        val value = names.fold(base) { dir, name -> File(dir, name) }.canonicalFile
        require(value == base || value.toPath().startsWith(base.toPath())) { "Path outside mount" }
        return value
    }

    private fun pluginPath(bits: List<String>, storage: Boolean): File {
        require(bits.size >= 6 && bits.take(4) == listOf("operitapp", "data", "runtime", "plugin_data")) { "Unknown plugin mount" }
        val scope = bits[4]
        require(bits[5] == owner && scope in setOf("device", "space", "config")) { "Wrong plugin scope" }
        val dir = inside(data, listOf(if (storage) "databases" else "files", owner, scope))
        if (storage) require(bits.size > 6) { "Database name required" }
        return inside(dir, bits.drop(6))
    }

    fun database(path: String): File = pluginPath(parts(path), true)

    fun resolve(path: String): File {
        val bits = parts(path)
        val mount = bits.take(3).joinToString("/")
        return when {
            mount == "virtual/android/sdcard" || mount == "mnt/android/sdcard" -> inside(shared, bits.drop(3))
            bits.first() == "sdcard" -> inside(shared, bits.drop(1))
            mount == "storage/emulated/0" -> inside(shared, bits.drop(3))
            mount == "virtual/android/root" || mount == "mnt/android/root" -> {
                // 仅允许已映射的共享存储，不能将私有数据库、应用配置或其他挂载当作原始路径。
                val tail = bits.drop(3)
                when {
                    tail.firstOrNull() == "sdcard" -> inside(shared, tail.drop(1))
                    tail.take(3) == listOf("storage", "emulated", "0") -> inside(shared, tail.drop(3))
                    else -> throw UnsupportedOperationException("Android root is not a shared storage mount")
                }
            }
            bits.take(2) == listOf("operitapp", "toolpkg_resources") -> {
                require(bits.size > 4 && bits[2] == owner)
                inside(inside(requireNotNull(resources), listOf(owner)), bits.drop(3))
            }
            bits.take(2) == listOf("operitapp", "workspaces") -> inside(workspaces, bits.drop(2))
            bits.take(2) == listOf("operitapp", "outputs") -> inside(outputs, bits.drop(2))
            bits.take(2) == listOf("operitapp", "data") -> pluginPath(bits, false)
            else -> throw UnsupportedOperationException("VFS mount is not available on Android")
        }
    }
}
