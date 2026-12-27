package com.ai.assistance.operit.core.tools.packTool.parser

import com.ai.assistance.operit.core.tools.packTool.metadata.TOOLPKG_NAV_SURFACE_MAIN_SIDEBAR_PLUGINS
import com.ai.assistance.operit.core.tools.packTool.metadata.TOOLPKG_NAV_SURFACE_PACKAGE_DETAILS
import com.ai.assistance.operit.core.tools.packTool.metadata.TOOLPKG_REGISTRATION_NAVIGATION_ENTRY
import com.ai.assistance.operit.core.tools.packTool.metadata.TOOLPKG_RUNTIME_COMPOSE_DSL
import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgApiContract

// 这几种挂载面在二代有定义，但不能由侧栏或插件详情代替。
private val unmountedSurfaces = setOf(
    "app_bar", "chat_attachments", "chat_sidebar_tabs", "chat_input_menu", "chat_input_menu_sections",
    "chat_message_after", "workspace", "workspace_file", "workspace_home"
)

/** 整批校验后才返回宿主入口；不改写路由、页面导出或插件回调。 */
internal fun bindToolPkgNavigation(
    contract: ToolPkgApiContract,
    registeredNavigationEntries: List<ToolPkgRegisteredNavigationEntry>,
    uiRoutes: List<ToolPkgUiRouteRuntime>
): List<ToolPkgNavigationEntryRuntime> {
    val navigationEntryIds = linkedSetOf<String>()
    return registeredNavigationEntries.mapIndexed { index, entry ->
        val id = entry.id.trim()
        val routeId = entry.routeId.trim()
        val surface = entry.surface.trim().lowercase()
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
        if (routeId.isNotBlank()) {
            val route = requireNotNull(uiRoutes.singleOrNull { it.routeId.equals(routeId, ignoreCase = !contract.isV2) }) {
                "$TOOLPKG_REGISTRATION_NAVIGATION_ENTRY[$index].route not found: $routeId"
            }
            require(!contract.isV2 || route.runtime == TOOLPKG_RUNTIME_COMPOSE_DSL) {
                "ToolPkg navigation '$id' needs a page host: ${route.runtime}"
            }
        }
        val hostSurface = if (contract.isV2) {
            require(surface !in unmountedSurfaces) { "ToolPkg navigation '$id' needs a UI host: $surface" }
            require(!entry.hasParams) { "ToolPkg navigation '$id' cannot deliver params on $surface" }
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
            order = entry.order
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
