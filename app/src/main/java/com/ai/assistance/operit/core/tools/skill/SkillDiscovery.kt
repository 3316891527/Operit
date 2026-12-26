package com.ai.assistance.operit.core.tools.skill

import java.io.File
import java.nio.file.Files

internal const val DEFAULT_SKILL_DEPTH = 3
internal const val MAX_SKILL_DEPTH = 8

/** 一级子目录为深度 1。以目录深度和相对路径确定同名技能的顺序，不依赖文件系统返回顺序。 */
internal object SkillDiscovery {
    fun manifest(dir: File): File? = sequenceOf("SKILL.md", "skill.md")
        .map { File(dir, it) }.firstOrNull { it.isFile && !Files.isSymbolicLink(it.toPath()) }

    private val excluded = setOf(".git", ".operit")

    fun isResourceName(name: String) = !name.startsWith(".import_tmp_") && name !in excluded

    private fun children(dir: File): List<File> = dir.listFiles().orEmpty().filter {
        isResourceName(it.name) &&
            !Files.isSymbolicLink(it.toPath())
    }

    internal data class Result(val manifests: List<File>, val missing: List<File>)

    fun scan(root: File, depth: Int): Result {
        require(depth in 1..MAX_SKILL_DEPTH)
        val top = children(root).filter { it.isDirectory }.sortedBy { it.name }
        val missing = top.toMutableSet()
        val found = mutableListOf<File>()
        var level = top.map { it to it }
        for (current in 1..depth) {
            if (level.isEmpty()) break
            val next = mutableListOf<Pair<File, File>>()
            for ((dir, bucket) in level) {
                manifest(dir)?.let { found.add(it); missing.remove(bucket) }
                if (current < depth) {
                    children(dir).filter { it.isDirectory }.sortedBy { it.name }.forEach { next.add(it to bucket) }
                }
            }
            level = next
        }
        return Result(found, missing.toList())
    }

    /** 合集本身也可能是技能，展示目录时不能把其他技能的资源注入当前提示。 */
    fun ownChildren(dir: File): List<File> = children(dir)
        .filterNot { it.isDirectory && manifest(it) != null }
        .sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() }, { it.name }))

    fun tree(root: File): String {
        val text = StringBuilder()
        val stack = ArrayDeque<Pair<File, Int>>()
        ownChildren(root).asReversed().forEach { stack.addLast(it to 0) }
        while (stack.isNotEmpty()) {
            val (child, depth) = stack.removeLast()
            text.append("  ".repeat(depth)).append("- ").append(child.name)
            if (child.isDirectory) {
                text.appendLine("/")
                ownChildren(child).asReversed().forEach { stack.addLast(it to depth + 1) }
            } else text.appendLine()
        }
        return if (text.isEmpty()) "(empty directory)" else text.trimEnd().toString()
    }

    /** 删除检查不能受展示深度或当前可见性限制。无法完整检查的目录不允许整棵删除。 */
    fun canDeleteDirectory(root: File): Boolean {
        if (Files.isSymbolicLink(root.toPath()) || manifest(root) == null) return false
        val todo = ArrayDeque<File>()
        todo.add(root)
        while (todo.isNotEmpty()) {
            val dir = todo.removeLast()
            for (file in dir.listFiles() ?: return false) {
                if (Files.isSymbolicLink(file.toPath())) return false
                if (file.isDirectory) {
                    if (manifest(file) != null) return false
                    todo.add(file)
                }
            }
        }
        return true
    }
}
