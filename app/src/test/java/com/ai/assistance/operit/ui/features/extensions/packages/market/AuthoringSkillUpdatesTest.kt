package com.ai.assistance.operit.ui.features.extensions.packages.market

import com.ai.assistance.operit.ui.features.extensions.packages.screens.AuthoringSkill
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class AuthoringSkillUpdatesTest {
    private val a = "a".repeat(40)
    private val b = "b".repeat(40)
    private val pluginDocs = mapOf("index.md" to a, "guide/api.md" to b)
    private val examples = mapOf("demo/example.js" to b)
    private val themeDocs = listOf(
        "README.md", "index.md", "SKILL.md", "NOTICE.md", "LICENSE", "COPYING",
        "references/theme_authoring_guide.md", "references/theme_script_api.md", "references/capabilities.json",
        "references/oktheme.d.ts", "references/starter.oktheme", "references/starter/manifest.json",
        "references/starter/assets/main.js", "references/starter/theme.json",
    ).associateWith { a }

    private fun files(items: Map<String, String>) = buildJsonArray {
        for ((path, sha) in items) addJsonObject {
            put("path", path); put("sha", sha); put("type", "blob"); put("size", 12); put("mode", "100644")
        }
    }

    private fun manifest(skill: AuthoringSkill) = buildJsonObject {
        val docs = if (skill == AuthoringSkill.PLUGIN) pluginDocs else themeDocs
        put("skill_name", skill.id); put("installation_verified", true)
        put("documentation_repository", skill.repository); put("documentation_revision", a)
        put("documentation_count", docs.size); put("documentation_verified_count", docs.size)
        put("documentation_files", files(docs))
        if (skill == AuthoringSkill.PLUGIN) {
            put("example_repository", "3316891527/Operit"); put("example_revision", a)
            put("builtin_example_files", files(examples))
        }
    }

    private fun tree(items: Map<String, String>, truncated: Boolean = false) = buildJsonObject {
        put("truncated", truncated); put("tree", files(items)); put("sha", b)
    }

    private fun pluginUpdate(docs: Map<String, String> = pluginDocs, packages: Map<String, String> = examples): Boolean {
        val skill = AuthoringSkill.PLUGIN
        return hasAuthoringSkillUpdate(skill, manifest(skill)) { path ->
            when (path) {
                "${skill.repository}/git/trees/main?recursive=1" -> tree(docs)
                "3316891527/Operit/contents/app/src/main/assets?ref=main" -> buildJsonArray {
                    addJsonObject { put("path", "app/src/main/assets/packages"); put("type", "dir"); put("sha", b) }
                }
                "3316891527/Operit/git/trees/$b?recursive=1" -> tree(packages)
                else -> error(path)
            }
        }
    }

    @Test fun installationAloneAndStaleChecksDoNotEnableAnUpdate() {
        val stamp = SkillInstallStamp(10, 42)
        assertEquals(MarketBrowseActionState.Available, authoringSkillAction(null, stamp))
        assertEquals(MarketBrowseActionState.Installed, authoringSkillAction(stamp, null))
        assertEquals(MarketBrowseActionState.Installed, authoringSkillAction(stamp.copy(modified = 12), stamp))
        assertEquals(MarketBrowseActionState.Updatable, authoringSkillAction(stamp, stamp))
    }

    @Test fun unrelatedCommitsAndTreeOrderDoNotChangeInstalledFiles() {
        assertFalse(pluginUpdate(pluginDocs.toList().reversed().toMap()))
    }

    @Test fun pluginChecksDocumentationAndExampleChangesSeparately() {
        assertTrue(pluginUpdate(pluginDocs - "guide/api.md"))
        assertTrue(pluginUpdate(pluginDocs + ("another.md" to b)))
        assertTrue(pluginUpdate(packages = mapOf("demo/example.js" to a)))
    }

    @Test fun themeOnlyReadsItsOwnTreeAndComparesFileContent() {
        val skill = AuthoringSkill.THEME
        fun changed(docs: Map<String, String>) = hasAuthoringSkillUpdate(skill, manifest(skill)) { path ->
            assertEquals("${skill.repository}/git/trees/main?recursive=1", path)
            tree(docs)
        }
        assertFalse(changed(themeDocs))
        assertTrue(changed(themeDocs + ("references/starter.oktheme" to b)))
        assertTrue(runCatching { changed(themeDocs - "SKILL.md") }.isFailure)
        assertTrue(runCatching { changed(themeDocs + ("scripts/install_or_update.js" to b)) }.isFailure)
    }

    @Test fun invalidManifestIsRejectedBeforeRequestingMetadata() {
        val skill = AuthoringSkill.PLUGIN
        val local = manifest(skill)
        for (key in listOf("skill_name", "documentation_repository", "documentation_verified_count", "builtin_example_files")) {
            var requested = false
            val result = runCatching {
                hasAuthoringSkillUpdate(skill, JsonObject(local - key)) { requested = true; tree(pluginDocs) }
            }
            assertTrue(result.isFailure)
            assertFalse(requested)
        }
    }

    @Test fun networkFailureAndTruncatedTreesAreNotVersionAnswers() {
        val skill = AuthoringSkill.THEME
        assertTrue(runCatching { hasAuthoringSkillUpdate(skill, manifest(skill)) { error("HTTP 403") } }.isFailure)
        assertTrue(runCatching { hasAuthoringSkillUpdate(skill, manifest(skill)) { tree(themeDocs, true) } }.isFailure)
    }
}
