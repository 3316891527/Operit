package com.ai.assistance.operit.core.tools.skill

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SkillDiscoveryTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun add(path: String, file: String = "SKILL.md"): File {
        val dir = File(tmp.root, path)
        dir.mkdirs()
        File(dir, file).writeText("---\nname: sample\n---\n")
        return dir
    }

    @Test fun `default finds buckets with no false load error`() {
        add("repo/engineering/alpha")
        add("repo/writing/beta", "skill.md")
        add("repo/writing/deep/gamma")
        add("flat")
        val result = SkillDiscovery.scan(tmp.root, DEFAULT_SKILL_DEPTH)
        assertEquals(listOf("flat", "alpha", "beta"), result.manifests.map { it.parentFile!!.name })
        assertTrue(result.missing.isEmpty())
        assertEquals(4, SkillDiscovery.scan(tmp.root, 4).manifests.size)
        assertEquals(1, SkillDiscovery.scan(tmp.root, 1).manifests.size)
    }

    @Test fun `shallower then lexical order wins independently of creation order`() {
        val deep = add("a/b/c")
        val last = add("z")
        val first = add("d")
        assertEquals(listOf(first, last, deep), SkillDiscovery.scan(tmp.root, 3).manifests.map { it.parentFile })
    }

    @Test fun `unrecognized buckets reported once and staging ignored`() {
        val empty = tmp.newFolder("empty")
        File(empty, "other").mkdir()
        add(".import_tmp_12/test")
        add(".git/test")
        val result = SkillDiscovery.scan(tmp.root, 3)
        assertEquals(listOf(empty), result.missing)
        assertTrue(result.manifests.isEmpty())
    }

    @Test fun `parent and child are separate prompt and deletion boundaries`() {
        val parent = add("group")
        val child = add("group/tools/nested")
        File(parent, "parent.txt").writeText("p")
        File(child, "child.txt").writeText("c")
        assertEquals(2, SkillDiscovery.scan(tmp.root, 3).manifests.size)
        assertFalse(SkillDiscovery.tree(parent).contains("child.txt"))
        assertFalse(SkillDiscovery.tree(child).contains("parent.txt"))
        assertTrue(SkillDiscovery.tree(child).contains("child.txt"))
        assertFalse(SkillDiscovery.canDeleteDirectory(parent))
        assertTrue(SkillDiscovery.canDeleteDirectory(child))
    }

    @Test fun `linked directories are not traversed or deleted`() {
        val parent = add("skill")
        val link = File(parent, "loop").toPath()
        Files.createSymbolicLink(link, tmp.root.toPath())
        try {
            assertEquals(1, SkillDiscovery.scan(tmp.root, 4).manifests.size)
            assertFalse(SkillDiscovery.tree(parent).contains("loop"))
            assertFalse(SkillDiscovery.canDeleteDirectory(parent))
        } finally {
            Files.delete(link)
        }
    }
}
