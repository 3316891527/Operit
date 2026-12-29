package com.ai.assistance.operit.core.tools.packTool.parser

import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgApiCompatibility
import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgApiContract
import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgManifestRequirement
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject

internal enum class ToolPkgArchiveKind { SCRIPT, RESOURCES, EXCLUDED_THEME_ONLY }

/** 只表示清单及归档中存在的入口，不能用于启用插件或跳过安装校验。 */
internal data class ToolPkgArchivePlan(
    val packageId: String,
    val contract: ToolPkgApiContract,
    val kind: ToolPkgArchiveKind,
    val mainEntry: String?,
    val requirements: List<ToolPkgManifestRequirement>,
    val themeEntries: Map<String, String>,
    val publicApiEntry: String?,
    val optionalRequirements: List<ToolPkgManifestRequirement> = emptyList(),
    val suspends: List<String> = emptyList(),
)

@Serializable
private data class ThemeDeclaration(val id: String, val path: String, val preview: String)

private val manifestJson = Json { ignoreUnknownKeys = true }

/** 二代允许省略依赖说明；一代保持原始解码与非空校验。 */
internal fun decodeArchiveManifest(text: String): ToolPkgManifest {
    val document = manifestJson.parseToJsonElement(text).jsonObject
    val api = (document["api_version"] as? JsonPrimitive)?.content
    val requirements = document["requires"] as? JsonArray
    val v2 = api != null && ToolPkgApiContract.find(ToolPkgApiCompatibility.parseDeclaredApiVersion(api))?.isV2 == true
    if (!v2) return manifestJson.decodeFromJsonElement(document)
    val normalized = if (requirements == null) document else {
        val declared = requirements.map { entry ->
            val item = entry.jsonObject
            if ("description" in item) item else JsonObject(item + ("description" to JsonPrimitive("")))
        }
        JsonObject(document + ("requires" to JsonArray(declared)))
    }
    val reserved = setOf("schema_version", "toolpkg_id", "version", "api_version", "public_api", "requires", "suspends",
        "optional_requires", "main", "display_name", "description", "author", "logo", "license", "enabled_by_default",
        "market_only", "subpackages", "themes", "resources", "wasm_modules", "wasmModules", "workspace_templates", "network")
    val fields = JsonObject(document.filterKeys { it !in reserved })
    val manifest = manifestJson.decodeFromJsonElement<ToolPkgManifest>(normalized)
    // 二代按精确 ID 处理，不能通过 trim、大小写折叠或隐式数字转换改变挂起目标。
    val targets = linkedSetOf<String>()
    document["suspends"]?.let { declaration ->
        require(declaration is JsonArray) { "manifest.suspends must be an array" }
        val required = manifest.requires.mapTo(hashSetOf()) { it.id.trim() }
        for (item in declaration) {
            require(item is JsonPrimitive && item.isString) { "manifest.suspends must contain string IDs" }
            val id = item.content
            require(id.isNotBlank() && id == id.trim() && id != manifest.toolpkgId && id !in required && targets.add(id)) {
                "manifest.suspends must contain unique exact package IDs outside self and required dependencies"
            }
        }
    }
    return manifest.copy(manifestFields = fields.toString(), suspends = targets.toList())
}

internal fun planArchive(preview: ToolPkgManifestPreview, index: ToolPkgEntryIndex): ToolPkgArchivePlan {
    val manifest = preview.manifest
    val contract = ToolPkgApiContract.identify(ToolPkgApiCompatibility.parseDeclaredApiVersion(manifest.apiVersion))
    require(manifest.toolpkgId.isNotBlank()) { "manifest.toolpkg_id is required" }
    val requirements = ToolPkgArchiveParser.normalizeRequirements(
        "manifest.requires", manifest.requires, descriptionRequired = !contract.isV2
    )
    // 可选依赖只限定调用目标，不参与必需依赖的加载排序和缺失阻断。
    val optional = if (contract.isV2 && manifest.optionalRequirementDeclarations != null) {
        val declarations = manifest.optionalRequirementDeclarations as? JsonArray
            ?: throw IllegalArgumentException("manifest.optional_requires must be an array")
        val entries = declarations.map { entry ->
            val fields = entry.jsonObject
            manifestJson.decodeFromJsonElement<ToolPkgManifestRequirement>(
                if ("description" in fields) fields else JsonObject(fields + ("description" to JsonPrimitive("")))
            )
        }
        ToolPkgArchiveParser.normalizeRequirements("manifest.optional_requires", entries, descriptionRequired = false)
    } else emptyList()
    require(optional.none { opt -> requirements.any { it.id == opt.id } }) { "Dependency declared twice" }
    val base = preview.entryName.substringBeforeLast('/', "")
    fun resolve(raw: String, field: String, directory: Boolean = false): String {
        val path = if (directory) raw.trimEnd('/') else raw
        if (contract.isV2) {
            require(path == path.trim() && path.split('/', '\\').none {
                it.isEmpty() || it == "." || it == ".." || ':' in it
            }) { "Invalid $field path: $raw" }
        }
        val normalized = ToolPkgArchiveParser.resolveManifestRelativeZipEntryPath(base, path)
            ?: throw IllegalArgumentException("$field is required")
        val exists = if (directory) index.containsEntriesUnderDirectory(normalized) else index.containsEntry(normalized)
        require(exists) { "Cannot find $field entry '$raw'" }
        return normalized
    }

    val themes = linkedMapOf<String, String>()
    var publicApi: String? = null
    if (contract.isV2) {
        val declarations = manifest.themeDeclarations?.let {
            manifestJson.decodeFromJsonElement<List<ThemeDeclaration>>(it)
        }.orEmpty()
        for (theme in declarations) {
            require(theme.id.isNotBlank() && ':' !in theme.id && theme.id !in themes) {
                "Invalid or duplicate manifest.themes id: ${theme.id}"
            }
            themes[theme.id] = resolve(theme.path, "manifest.themes.path")
            resolve(theme.preview, "manifest.themes.preview")
        }
        manifest.publicApiDeclaration?.let {
            require(it is JsonPrimitive && it.isString && it.content.endsWith(".ts")) {
                "manifest.public_api must reference a TypeScript file"
            }
            publicApi = resolve(it.content, "manifest.public_api")
        }
        for (resource in manifest.resources) {
            require(resource.key.isNotBlank()) { "resource.key is required" }
            resolve(resource.path, "resource.path", ToolPkgArchiveParser.isDirectoryResourceMime(resource.mime))
        }
    }
    val main = if (contract.isV2 && manifest.main.isEmpty()) {
        require(publicApi == null && manifest.subpackages.isEmpty()) {
            "Script APIs and subpackages require manifest.main"
        }
        require(themes.isNotEmpty() || manifest.resources.isNotEmpty()) {
            "A package without manifest.main must declare themes or resources"
        }
        null
    } else {
        resolve(manifest.main, "manifest.main")
    }
    // 图标是归档元数据，不是独立的资源能力；混合包中的普通资源和模板仍需单独评估。
    val onlyThemes = themes.isNotEmpty() && manifest.resources.all { it.key == manifest.logo } &&
        manifest.workflowTemplates.isEmpty() && manifest.workspaceTemplates.isEmpty() && manifest.wasmModules.isEmpty()
    val kind = when {
        main != null -> ToolPkgArchiveKind.SCRIPT
        onlyThemes -> ToolPkgArchiveKind.EXCLUDED_THEME_ONLY
        else -> ToolPkgArchiveKind.RESOURCES
    }
    return ToolPkgArchivePlan(
        manifest.toolpkgId, contract, kind, main, requirements, themes, publicApi, optional, manifest.suspends
    )
}
