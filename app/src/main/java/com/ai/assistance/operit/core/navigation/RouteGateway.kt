package com.ai.assistance.operit.core.navigation

enum class RouteRuntime {
    NATIVE,
    TOOLPKG_COMPOSE_DSL
}

enum class RouteEntrySource {
    DEFAULT,
    DRAWER,
    SCRIPT
}

/** 脚本可见的路由信息不携带图标或导航栈对象。 */
internal data class ScriptRoute(
    val routeId: String, val runtime: RouteRuntime, val title: String?,
    val ownerPackageName: String?, val toolPkgUiModuleId: String?,
)

internal object AppRouterGateway {
    @Volatile
    private var navigateHandler: ((String, Map<String, Any?>, RouteEntrySource) -> Unit)? = null
    @Volatile
    private var resetHandler: ((String, Map<String, Any?>, RouteEntrySource) -> Unit)? = null

    fun install(
        handler: (String, Map<String, Any?>, RouteEntrySource) -> Unit,
        reset: (String, Map<String, Any?>, RouteEntrySource) -> Unit
    ) {
        navigateHandler = handler
        resetHandler = reset
    }

    fun clear() {
        navigateHandler = null
        resetHandler = null
    }

    fun navigate(
        routeId: String,
        args: Map<String, Any?> = emptyMap(),
        source: RouteEntrySource = RouteEntrySource.SCRIPT
    ) {
        navigateHandler?.invoke(routeId, args, source)
    }

    fun resetTo(
        routeId: String,
        args: Map<String, Any?> = emptyMap(),
        source: RouteEntrySource = RouteEntrySource.SCRIPT
    ) {
        resetHandler?.invoke(routeId, args, source)
    }
}

internal object AppRouteDiscoveryGateway {
    @Volatile
    private var routesProvider: (() -> List<ScriptRoute>)? = null

    fun install(provider: () -> List<ScriptRoute>) {
        routesProvider = provider
    }

    fun clear() {
        routesProvider = null
    }

    fun listRoutes(): List<ScriptRoute> {
        return routesProvider?.invoke().orEmpty()
    }
}
