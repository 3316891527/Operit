package com.ai.assistance.operit.ui.features.extensions.packages.market

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.skill.SkillManager
import com.ai.assistance.operit.ui.features.extensions.packages.screens.AuthoringSkill
import com.ai.assistance.operit.ui.features.extensions.packages.screens.authoringSkillSetup
import com.ai.assistance.operit.util.logging.AppLogger
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

private const val EXAMPLES_REPO = "3316891527/Operit"
private const val ASSETS = "app/src/main/assets"
private val themeRoots = setOf("README.md", "index.md", "SKILL.md", "NOTICE.md", "LICENSE", "COPYING")
private val themeRequired = themeRoots + setOf(
    "references/theme_authoring_guide.md", "references/theme_script_api.md", "references/capabilities.json",
    "references/oktheme.d.ts", "references/starter.oktheme", "references/starter/manifest.json",
    "references/starter/assets/main.js", "references/starter/theme.json",
)
private val blobId = Regex("[0-9a-f]{40}")

// 只比较安装器实际同步的路径和 Git blob，不以主仓库提交变更推断示例有更新。
private fun JsonArray.fileVersions(remote: Boolean, theme: Boolean): Map<String, String> {
    val files = mutableMapOf<String, String>()
    val names = mutableSetOf<String>()
    var total = 0L
    for (entry in this) {
        val file = entry.jsonObject
        if (remote) {
            val type = file.getValue("type").jsonPrimitive.content
            if (type == "tree") continue
            val mode = file.getValue("mode").jsonPrimitive.content
            require(type == "blob" && (mode == "100644" || (!theme && mode == "100755")))
        }
        val path = file.getValue("path").jsonPrimitive.content
        val sha = file.getValue("sha").jsonPrimitive.content
        require(path.isNotBlank() && path.split('/').none { it.isEmpty() || it == "." || it == ".." })
        require('\\' !in path && '\u0000' !in path && names.add(path.lowercase()) && sha.matches(blobId))
        if (remote) {
            val size = file.getValue("size").jsonPrimitive.long
            require(size >= 0)
            if (theme) {
                require(path in themeRoots || path.startsWith("references/"))
                require(size <= 8L * 1024 * 1024 && files.size < 512)
                total += size
                require(total <= 32L * 1024 * 1024 && (path !in themeRequired || size > 0))
            }
        }
        files[path] = sha
    }
    require(files.isNotEmpty())
    return files
}

internal fun hasAuthoringSkillUpdate(
    skill: AuthoringSkill,
    manifest: JsonObject,
    fetch: (String) -> JsonElement,
): Boolean {
    val theme = skill == AuthoringSkill.THEME
    require(manifest.getValue("skill_name").jsonPrimitive.content == skill.id)
    require(manifest.getValue("installation_verified").jsonPrimitive.boolean)
    require(manifest.getValue("documentation_repository").jsonPrimitive.content == skill.repository)
    require(manifest.getValue("documentation_revision").jsonPrimitive.content.matches(blobId))
    val docs = manifest.getValue("documentation_files").jsonArray.fileVersions(false, theme)
    require(docs.size == manifest.getValue("documentation_count").jsonPrimitive.int)
    require(docs.size == manifest.getValue("documentation_verified_count").jsonPrimitive.int)
    val examples = if (theme) null else {
        require(manifest.getValue("example_repository").jsonPrimitive.content == EXAMPLES_REPO)
        require(manifest.getValue("example_revision").jsonPrimitive.content.matches(blobId))
        manifest.getValue("builtin_example_files").jsonArray.fileVersions(false, false)
    }
    fun tree(repo: String, ref: String): Map<String, String> {
        val result = fetch("$repo/git/trees/$ref?recursive=1").jsonObject
        require(!result.getValue("truncated").jsonPrimitive.boolean)
        return result.getValue("tree").jsonArray.fileVersions(true, theme)
    }
    val latest = tree(skill.repository, "main")
    require("index.md" in latest)
    if (theme) {
        require(latest.keys.containsAll(themeRequired))
        return docs != latest
    }
    // 目录接口给出子树 SHA，避免下载整个应用仓库的递归文件树。
    val packages = fetch("$EXAMPLES_REPO/contents/$ASSETS?ref=main").jsonArray.single {
        it.jsonObject["path"]?.jsonPrimitive?.content == "$ASSETS/packages"
    }.jsonObject
    require(packages["type"]?.jsonPrimitive?.content == "dir")
    val ref = packages.getValue("sha").jsonPrimitive.content
    require(ref.matches(blobId))
    val latestExamples = tree(EXAMPLES_REPO, ref)
    return docs != latest || examples != latestExamples
}

private fun fetchSkillMetadata(path: String): JsonElement {
    val connection = URL("https://api.github.com/repos/$path").openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 10_000
        connection.readTimeout = 15_000
        connection.useCaches = false
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "Operit-Skill-Client")
        val status = connection.responseCode
        check(status == HttpURLConnection.HTTP_OK) { "GitHub HTTP $status" }
        return connection.inputStream.bufferedReader().use { Json.parseToJsonElement(it.readText()) }
    } finally {
        connection.disconnect()
    }
}

// 结果仅对检查时的本地清单有效。安装完成、外部替换及再次检查时不可沿用旧提示。
internal data class SkillInstallStamp(val modified: Long, val size: Long)

internal object AuthoringSkillUpdates {
    private val busy = MutableStateFlow(false)
    val checking = busy.asStateFlow()
    private val pending = MutableStateFlow<Map<AuthoringSkill, SkillInstallStamp>>(emptyMap())
    val available = pending.asStateFlow()

    private fun manifest(manager: SkillManager, skill: AuthoringSkill) =
        File(manager.getSkillsDirectoryPath(), "${skill.id}/install-manifest.json")

    fun installed(manager: SkillManager, skill: AuthoringSkill): SkillInstallStamp? {
        if (manager.installedNameInDirectory(skill.id) != skill.id) return null
        return stamp(manager, skill)
    }

    fun stamp(manager: SkillManager, skill: AuthoringSkill): SkillInstallStamp {
        val file = manifest(manager, skill)
        return SkillInstallStamp(file.lastModified(), file.length())
    }

    fun clear(skill: AuthoringSkill) = pending.update { it - skill }

    suspend fun checkUpdates(context: Context, skills: List<AuthoringSkill>): ExtensionUpdateCheckSummary? {
        if (!busy.compareAndSet(false, true)) return null
        try {
            if (authoringSkillSetup.value != null) return null
            pending.update { it - skills.toSet() }
            return withContext(Dispatchers.IO) {
                val manager = SkillManager.getInstance(context)
                val failures = mutableListOf<ExtensionUpdateFailure>()
                val changes = mutableMapOf<AuthoringSkill, SkillInstallStamp>()
                var sources = 0
                for (skill in skills) {
                    ensureActive()
                    try {
                        val stamp = installed(manager, skill) ?: continue
                        sources++
                        val file = manifest(manager, skill)
                        check(file.isFile && stamp.size in 1L..4_194_304L) {
                            context.getString(R.string.skill_error_cannot_read_file, file.name)
                        }
                        val local = Json.parseToJsonElement(file.readText()).jsonObject
                        val newer = hasAuthoringSkillUpdate(skill, local) { path ->
                            ensureActive()
                            fetchSkillMetadata(path)
                        }
                        check(installed(manager, skill) == stamp) { context.getString(R.string.skill_error_cannot_read_file, file.name) }
                        if (newer) changes[skill] = stamp
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        AppLogger.e("AuthoringSkill", "检查开发资料失败：${skill.id}", error)
                        failures += ExtensionUpdateFailure(context.getString(skill.title), extensionErrorDetails(error))
                    }
                }
                ensureActive()
                pending.update { it + changes }
                ExtensionUpdateCheckSummary(sources, changes.size, failures)
            }
        } finally {
            busy.value = false
        }
    }
}
