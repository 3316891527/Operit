package com.ai.assistance.operit.core.tools.packTool.parser

import com.ai.assistance.operit.core.tools.packTool.metadata.TOOLPKG_NAV_SURFACE_MAIN_SIDEBAR_PLUGINS
import com.ai.assistance.operit.core.tools.packTool.metadata.TOOLPKG_NAV_SURFACE_PACKAGE_DETAILS
import com.ai.assistance.operit.core.tools.packTool.metadata.TOOLPKG_REGISTRATION_NAVIGATION_ENTRY
import com.ai.assistance.operit.core.tools.packTool.metadata.TOOLPKG_RUNTIME_COMPOSE_DSL
import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgApiContract
import com.ai.assistance.operit.core.tools.packTool.metadata.buildToolPkgRouteId
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** 导入时只绑定合法的声明，不把嵌入页面投送到不相关的侧栏或插件详情。 */
internal enum class ToolPkgNavigationHost(val surface: String, val embedded: Boolean) {
    APP_BAR("app_bar", false),
    ATTACHMENTS("chat_attachments", false),
    SIDEBAR_TABS("chat_sidebar_tabs", true),
    INPUT_MENU("chat_input_menu", true),
    INPUT_MENU_SECTIONS("chat_input_menu_sections", true),
    MESSAGE_AFTER("chat_message_after", true),
    WORKSPACE("workspace", true),
    WORKSPACE_FILE("workspace_file", true),
    WORKSPACE_HOME("workspace_home", true);

    companion object {
        fun find(surface: String) = entries.singleOrNull { it.surface == surface }
    }
}

/** 路由已经校验过归属、导出名和文件路径。仅顶栏可只登记动作而没有页面。 */
internal data class ToolPkgNavigationMount(
    val host: ToolPkgNavigationHost,
    val page: ToolPkgUiRouteRuntime?,
    val params: JsonElement?
)

private val extensionPattern = Regex("[a-z0-9]+(?:[._+-][a-z0-9]+)*")

private fun validateWorkspaceExtensions(params: JsonElement?) {
    val values = (params as? JsonObject)?.get("extensions") as? JsonArray
    val seen = mutableSetOf<String>()
    require(!values.isNullOrEmpty() && values.all { value ->
        value is JsonPrimitive && value.isString && extensionPattern.matches(value.content) && seen.add(value.content)
    }) { "workspace_file requires unique lowercase params.extensions without leading dots" }
}

private fun bindHostMount(
    host: ToolPkgNavigationHost,
    owner: String,
    entry: ToolPkgRegisteredNavigationEntry,
    page: ToolPkgUiRouteRuntime?
): ToolPkgNavigationMount {
    if (host != ToolPkgNavigationHost.APP_BAR) {
        require(entry.action == null) { "ToolPkg navigation '${entry.id}' cannot use an action on ${host.surface}" }
        requireNotNull(page) { "ToolPkg navigation '${entry.id}' requires a route on ${host.surface}" }
    }
    if (host.embedded || page?.routeId?.startsWith("toolpkg:") == true) {
        val prefix = buildToolPkgRouteId(owner, "")
        require(page != null && page.routeId.startsWith(prefix) && page.routeId.length > prefix.length) {
            "ToolPkg navigation '${entry.id}' must use a route owned by $owner"
        }
    }
    if (host == ToolPkgNavigationHost.WORKSPACE_FILE) validateWorkspaceExtensions(entry.params)
    return ToolPkgNavigationMount(host, page, entry.params)
}

/** 整批校验后才返回宿主入口；不改写路由、页面导出或插件回调。 */
internal fun bindToolPkgNavigation(
    contract: ToolPkgApiContract,
    owner: String,
    registeredNavigationEntries: List<ToolPkgRegisteredNavigationEntry>,
    uiRoutes: List<ToolPkgUiRouteRuntime>
): List<ToolPkgNavigationEntryRuntime> {
    val navigationEntryIds = linkedSetOf<String>()
    return registeredNavigationEntries.mapIndexed { index, entry ->
        val id = entry.id.trim()
        val routeId = entry.routeId.trim()
        val surface = if (contract.isV2) entry.surface else entry.surface.trim().lowercase()
        val action = entry.action
        if (id.isBlank()) {
            throw IllegalArgumentException("$TOOLPKG_REGISTRATION_NAVIGATION_ENTRY[$index].id is required")
        }
        if (!navigationEntryIds.add(id.lowercase())) {
            throw IllegalArgumentException("Duplicate toolpkg navigation entry id: $id")
        }
        if (routeId.isBlank() && action == null) {
            throw IllegalArgumentException(
                "$TOOLPKG_REGISTRATION_NAVIGATION_ENTRY[$index].route or action is required"
            )
        }
        val page = if (routeId.isBlank()) null else {
            val route = requireNotNull(uiRoutes.singleOrNull { it.routeId.equals(routeId, ignoreCase = !contract.isV2) }) {
                "$TOOLPKG_REGISTRATION_NAVIGATION_ENTRY[$index].route not found: $routeId"
            }
            require(!contract.isV2 || route.runtime == TOOLPKG_RUNTIME_COMPOSE_DSL) {
                "ToolPkg navigation '$id' needs a page host: ${route.runtime}"
            }
            route
        }
        val host = if (contract.isV2) ToolPkgNavigationHost.find(surface) else null
        val hostSurface = if (host != null) {
            host.surface
        } else if (contract.isV2) {
            require(entry.params == null || entry.params == JsonNull) { "ToolPkg navigation '$id' cannot deliver params on $surface" }
            when (surface) {
                "toolbox" -> {
                    // 插件详情宿主只从路由构建页面，不会执行工具箱动作。
                    require(action == null) { "ToolPkg navigation '$id' cannot deliver a toolbox action" }
                    TOOLPKG_NAV_SURFACE_PACKAGE_DETAILS
                }
                TOOLPKG_NAV_SURFACE_MAIN_SIDEBAR_PLUGINS -> surface
                else -> throw IllegalArgumentException("Unknown ToolPkg navigation surface: $surface")
            }
        } else {
            require(surface == TOOLPKG_NAV_SURFACE_PACKAGE_DETAILS || surface == TOOLPKG_NAV_SURFACE_MAIN_SIDEBAR_PLUGINS) {
                "$TOOLPKG_REGISTRATION_NAVIGATION_ENTRY[$index].surface is unsupported: $surface"
            }
            surface
        }
        ToolPkgNavigationEntryRuntime(
            id = id,
            routeId = routeId,
            surface = hostSurface,
            title = entry.title,
            action = action,
            icon = entry.icon,
            order = entry.order,
            mount = host?.let { bindHostMount(it, owner, entry, page) }
        )
    }
}

/** 详情只列出已登记的页面，多个入口指向同一路由时只展示一次。 */
internal fun selectPackageDetailsRoutes(
    routes: List<ToolPkgUiRouteRuntime>,
    entries: List<ToolPkgNavigationEntryRuntime>,
    runtime: String
): List<ToolPkgUiRouteRuntime> {
    val selected = entries.filter { it.surface.equals(TOOLPKG_NAV_SURFACE_PACKAGE_DETAILS, ignoreCase = true) }
        .mapTo(hashSetOf()) { it.routeId.lowercase() }
    return routes.filter { route ->
        route.runtime.equals(runtime, ignoreCase = true) &&
            (route.registeredAsUiModule || route.routeId.lowercase() in selected)
    }
}

/** 二代详情顶部的「打开」列出独立路由；下方配置卡片仍只列出明确登记的详情入口。 */
internal fun selectStandaloneRoutes(
    routes: List<ToolPkgUiRouteRuntime>,
    entries: List<ToolPkgNavigationEntryRuntime>,
    runtime: String,
): List<ToolPkgUiRouteRuntime> {
    val workspace = mutableSetOf<String>()
    val standalone = mutableSetOf<String>()
    for (entry in entries) {
        when (entry.surface) {
            ToolPkgNavigationHost.WORKSPACE.surface,
            ToolPkgNavigationHost.WORKSPACE_FILE.surface,
            ToolPkgNavigationHost.WORKSPACE_HOME.surface -> workspace.add(entry.routeId)
            // 绑定时 toolbox 已转换为 package_details；纯动作不能把工作区专用页变为独立页面。
            TOOLPKG_NAV_SURFACE_PACKAGE_DETAILS,
            TOOLPKG_NAV_SURFACE_MAIN_SIDEBAR_PLUGINS,
            ToolPkgNavigationHost.APP_BAR.surface -> if (entry.action == null) standalone.add(entry.routeId)
        }
    }
    // 以已验证的路由列表为准，保留声明顺序，不按标题或脚本文件合并。
    return routes.filter { it.runtime == runtime && (it.routeId !in workspace || it.routeId in standalone) }
}
