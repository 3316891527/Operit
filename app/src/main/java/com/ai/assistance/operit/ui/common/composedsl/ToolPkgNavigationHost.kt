package com.ai.assistance.operit.ui.common.composedsl

import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgTabRequest
import com.ai.assistance.operit.core.tools.javascript.JsEngine

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.navigation.AppRouterGateway
import com.ai.assistance.operit.core.navigation.RouteEntrySource
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgContainerRuntime
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgNavigationEntryRuntime
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgNavigationHost as Host
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgUiRouteRuntime
import com.ai.assistance.operit.core.tools.packTool.runtime.PackageManager
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgPresentation
import com.ai.assistance.operit.core.tools.packTool.uidsl.navigationValue
import com.ai.assistance.operit.ui.common.icons.MaterialIconNameResolver
import com.ai.assistance.operit.util.logging.AppLogger
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** 一个主界面只订阅一次有效容器。气泡、菜单和标签不分别监听包管理器。 */
internal val LocalToolPkgHosts = compositionLocalOf { ToolPkgHostCatalog(emptyList()) }
internal class ToolPkgWorkspaceTarget(
    val chatId: String?,
    val open: (ToolPkgHostEntry, ToolPkgTabRequest) -> Unit,
)
internal val LocalToolPkgWorkspace = compositionLocalOf<ToolPkgWorkspaceTarget?> { null }

/** 只拦截工作台声明；登记归属来自引擎绑定，而非脚本可伪造的导航参数。 */
@Composable
internal fun BindWorkspaceNavigation(engine: JsEngine, owner: String, chatId: String?, visible: Boolean) {
    val entries = LocalToolPkgHosts.current[Host.WORKSPACE]
    val target = LocalToolPkgWorkspace.current
    val scope = rememberCoroutineScope()
    DisposableEffect(engine, owner, entries, chatId, target, visible) {
        val bound = java.util.concurrent.atomic.AtomicBoolean(true)
        engine.composeNavigation = navigate@{ route, args ->
            val matches = entries.filter { it.entry.routeId == route }
            if (matches.isEmpty()) return@navigate false
            val item = matches.singleOrNull { it.owner.packageName == owner } ?: return@navigate true
            val request = ToolPkgTabRequest.parse(args) ?: return@navigate true
            if (visible && target != null && (chatId == null || chatId == target.chatId)) {
                scope.launch {
                    if (bound.get() && item.active()) target.open(item, request)
                }
            }
            true
        }
        onDispose { bound.set(false); engine.composeNavigation = null }
    }
}


internal class ToolPkgHostCatalog(entries: List<ToolPkgHostEntry>) {
    private val grouped = entries.sortedWith(compareBy({ it.entry.order }, { it.owner.packageName }, { it.entry.id }))
        .groupBy { it.host }
    operator fun get(host: Host) = grouped[host].orEmpty()
}

internal fun PackageManager.navigationHosts(context: Context) = ToolPkgHostCatalog(
    getEnabledToolPkgContainerRuntimes().flatMap { owner ->
        owner.navigationEntries.filter { it.mount != null }.map { entry ->
            ToolPkgHostEntry(this, owner, entry, entry.title.resolve(context).trim().ifEmpty { entry.id })
        }
    },
)

internal class ToolPkgHostEntry(
    private val manager: PackageManager,
    val owner: ToolPkgContainerRuntime,
    val entry: ToolPkgNavigationEntryRuntime,
    val title: String,
) {
    private val mount = requireNotNull(entry.mount)
    val host = mount.host
    val input = mount.params?.navigationValue()
    val route get() = requireNotNull(mount.page)
    val icon get() = MaterialIconNameResolver.resolveOrDefault(entry.icon, Icons.Default.Extension)
    // 同包同名的覆盖安装仍是新实例，不能复用前一版脚本或接收其回执。
    override fun equals(other: Any?) = other is ToolPkgHostEntry && owner === other.owner && entry === other.entry
    override fun hashCode() = 31 * System.identityHashCode(owner) + System.identityHashCode(entry)
    fun active() = manager.getEnabledToolPkgContainerRuntimes().any { it === owner }

    fun source(page: ToolPkgUiRouteRuntime) = EmbeddedPageSource { packages ->
        if (owner.uiRoutes.none { it === page }) return@EmbeddedPageSource null
        packages.embeddedSource(owner, page.screen, page.screenExport)
    }

    fun runAction() {
        val action = entry.action ?: return
        if (!active() || host != Host.APP_BAR) return
        manager.runToolPkgNavigationEntryAction(
            containerPackageName = owner.packageName,
            entryId = entry.id,
            functionName = action.function,
            inlineFunctionSource = action.functionSource,
            eventPayload = mapOf("entryId" to entry.id, "routeId" to entry.routeId,
                "surface" to host.surface, "title" to title, "params" to input),
        ).onFailure { AppLogger.e("ToolPkgAppBar", "执行插件顶栏动作失败: ${owner.packageName}/${entry.id}", it) }
    }
}

@Composable
internal fun ToolPkgHostPage(
    item: ToolPkgHostEntry,
    chatId: String?,
    state: Map<String, Any?>,
    page: ToolPkgUiRouteRuntime = item.route,
    visible: Boolean = true,
    onResult: ((Map<String, Any?>) -> Unit)? = null,
) {
    key(item, page.routeId, chatId) {
        val instance = remember { UUID.randomUUID().toString() }
        val source = remember { item.source(page) }
        ToolPkgDslSurface(
            routeInstanceId = instance,
            containerPackageName = item.owner.packageName,
            uiModuleId = page.id,
            fallbackTitle = item.title,
            embedded = source,
            hostState = state,
            chatId = chatId,
            visible = visible,
            onHostResult = if (onResult == null) null else { result ->
                if (visible && item.active()) onResult(result)
            },
        )
    }
}

internal class ToolPkgDialogRequest(
    val item: ToolPkgHostEntry,
    val page: ToolPkgUiRouteRuntime,
    val chatId: String?,
    input: Any?,
) {
    val request = ToolPkgPresentation(UUID.randomUUID().toString().replace("-", ""))
    val state = mapOf("chatId" to chatId, "presentation" to mapOf("requestId" to request.requestId, "input" to input))
}

@Composable
internal fun ToolPkgPresentationDialog(
    dialog: ToolPkgDialogRequest,
    onDismiss: () -> Unit,
    onComplete: (Any?) -> Unit,
) {
    val request = dialog.request
    fun close() { request.close(); onDismiss() }
    DisposableEffect(request) { onDispose { request.close() } }
    if (dialog.item !in LocalToolPkgHosts.current[dialog.item.host]) {
        LaunchedEffect(request) { close() }
        return
    }
    key(request) {
        Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxWidth(.94f).fillMaxHeight(.85f).imePadding(), shape = MaterialTheme.shapes.large) {
                Column {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(dialog.item.title, Modifier.weight(1f), maxLines = 1, color = MaterialTheme.colorScheme.onSurface)
                        IconButton(onClick = ::close) {
                            Icon(Icons.Default.Close, stringResource(R.string.close), tint = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    ToolPkgHostPage(dialog.item, dialog.chatId, dialog.state, dialog.page) { result ->
                        request.receive(result, { value -> onDismiss(); onComplete(value) }, ::close)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ToolPkgAppBarActions() {
    val items = LocalToolPkgHosts.current[Host.APP_BAR]
    if (items.isEmpty()) return
    val scope = rememberCoroutineScope()
    var expanded by remember(items) { mutableStateOf(false) }
    fun open(item: ToolPkgHostEntry) {
        expanded = false
        if (item.entry.action != null) {
            scope.launch(Dispatchers.IO) { item.runAction() }
        } else if (item.active()) {
            AppRouterGateway.navigate(item.route.routeId, mapOf("input" to item.input), RouteEntrySource.DEFAULT)
        }
    }
    // 两套聊天顶栏都只占一格，原有调节、浮窗和工作台按钮不移动到插件菜单里。
    Box {
        val single = items.singleOrNull()
        IconButton(onClick = { if (single == null) expanded = true else open(single) }, modifier = Modifier.size(36.dp)) {
            Icon(single?.icon ?: Icons.Default.Extension, single?.title ?: stringResource(R.string.nav_group_plugins),
                modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface)
        }
        if (expanded) DropdownMenu(expanded = true, onDismissRequest = { expanded = false }) {
            items.forEach { item ->
                DropdownMenuItem(text = { Text(item.title, color = MaterialTheme.colorScheme.onSurface) },
                    leadingIcon = { Icon(item.icon, null, tint = MaterialTheme.colorScheme.onSurface) }, onClick = { open(item) })
            }
        }
    }
}
