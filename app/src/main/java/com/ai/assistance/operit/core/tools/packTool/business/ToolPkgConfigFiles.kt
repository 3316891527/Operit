package com.ai.assistance.operit.core.tools.packTool.business

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import org.json.JSONObject

/** 与虚拟配置目录使用同一个文件，按包锁住读写，失败时保留原版本。 */
internal class ToolPkgConfigFiles(private val paths: ToolPkgBusinessPaths) {
    private companion object {
        val stripes = Array(32) { Any() }
    }

    fun request(op: String, args: JSONObject): Any {
        val file = args.getString("file")
        require(file.endsWith(".json") && '/' !in file && '\\' !in file && file.none { it.isISOControl() })
        val root = paths.resolve("/operitapp/data/runtime/plugin_data/config/${paths.owner}")
        val target = File(root, file)
        require(target.canonicalFile == target)
        return synchronized(stripes[paths.owner.hashCode() and 31]) {
            when (op) {
                "config.read" -> {
                    val value = if (target.exists()) JSONObject(target.readText()) else JSONObject.NULL
                    JSONObject().put("value", value)
                }
                "config.write" -> {
                    val json = args.getString("value")
                    JSONObject(json)
                    check(root.isDirectory || root.mkdirs())
                    val tmp = File.createTempFile("cfg", ".part", root)
                    try {
                        tmp.writeText(json)
                        Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                    } finally {
                        tmp.delete()
                    }
                    JSONObject.NULL
                }
                else -> throw IllegalArgumentException(op)
            }
        }
    }
}
