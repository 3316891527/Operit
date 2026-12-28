package com.ai.assistance.operit.ui.features.conversation.workspace

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgNavigationHost
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgTabRequest
import com.ai.assistance.operit.core.tools.packTool.uidsl.acceptsWorkspaceFile
import com.ai.assistance.operit.ui.common.composedsl.LocalToolPkgHosts
import com.ai.assistance.operit.ui.common.composedsl.LocalToolPkgWorkspace
import com.ai.assistance.operit.ui.common.composedsl.ToolPkgHostEntry
import com.ai.assistance.operit.ui.features.conversation.workspace.browser.WorkspaceLocation
import com.ai.assistance.operit.ui.features.conversation.workspace.browser.properties.WorkspacePropertiesRepository
import com.ai.assistance.operit.ui.features.conversation.workspace.browser.properties.WorkspacePropertiesTarget
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private class FileOffer(
    val location: WorkspaceLocation,
    val relative: String,
    val entries: List<ToolPkgHostEntry>,
    val native: () -> Unit,
    val external: (() -> Unit)?,
)

/** 仅为绑定目录里的普通文件列候选。不传文件内容、临时授权或宿主读写接口。 */
@Composable
internal fun rememberWorkspaceFilePicker(
    root: WorkspaceLocation?,
    active: Boolean,
): ((WorkspaceLocation, () -> Unit, (() -> Unit)?) -> Unit)? {
    val items = LocalToolPkgHosts.current[ToolPkgNavigationHost.WORKSPACE_FILE]
    val target = LocalToolPkgWorkspace.current
    if (!active || items.isEmpty() || root == null || target?.chatId == null) return null
    val context = LocalContext.current
    return key(root, target, items) {
        var pending by remember { mutableStateOf<FileOffer?>(null) }
        var checking by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        suspend fun candidates(location: WorkspaceLocation): List<ToolPkgHostEntry> {
            val name = location.path.substringAfterLast('/')
            val matching = items.filter { acceptsWorkspaceFile(it.input, name, 0L) }
            if (matching.isEmpty()) return emptyList()
            val node = try {
                WorkspacePropertiesRepository.open(context, WorkspacePropertiesTarget(location.path, location.environment)).read().node
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                AppLogger.w("WorkspacePlugin", "无法核实插件文件入口的文件属性", failure)
                return emptyList()
            }
            if (node.directory || node.symbolicLink) return emptyList()
            return matching.filter { acceptsWorkspaceFile(it.input, name, node.size) && it.active() }
        }
        pending?.let { offer ->
            AlertDialog(onDismissRequest = { pending = null },
                title = { Text(stringResource(R.string.tp_workspace_open), color = MaterialTheme.colorScheme.onSurface) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        TextButton(onClick = { pending = null; offer.native() }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.tp_workspace_builtin), color = MaterialTheme.colorScheme.onSurface)
                        }
                        offer.entries.forEach { entry ->
                            TextButton(onClick = {
                                if (!checking) scope.launch {
                                    checking = true
                                    try {
                                        if (entry in candidates(offer.location) && pending === offer) {
                                            val path = offer.location.path
                                            pending = null
                                            target.open(entry, ToolPkgTabRequest(path, entry.title, mapOf(
                                                "path" to path, "relativePath" to offer.relative,
                                                "name" to path.substringAfterLast('/'), "chatId" to target.chatId,
                                            )))
                                        } else if (pending === offer) {
                                            pending = null
                                            android.widget.Toast.makeText(context, R.string.file_error_open_failed,
                                                android.widget.Toast.LENGTH_SHORT).show()
                                        }
                                    } finally { checking = false }
                                }
                            }, modifier = Modifier.fillMaxWidth()) {
                                Text(entry.title, color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                        offer.external?.let { open ->
                            TextButton(onClick = { pending = null; open() }, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.tp_workspace_external), color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { pending = null }) { Text(stringResource(R.string.cancel)) } },
            )
        }
        val choose: (WorkspaceLocation, () -> Unit, (() -> Unit)?) -> Unit = { location, native, external ->
            val prefix = root.path.trimEnd('/') + "/"
            val relative = location.path.removePrefix(prefix)
            val inside = location.environment == root.environment && location.path.startsWith(prefix) &&
                relative.split('/').none { it == "." || it == ".." || it.isEmpty() }
            if (!inside) (external ?: native)()
            else if (!checking && pending == null) scope.launch {
                checking = true
                try {
                    val entries = candidates(location)
                    if (entries.isEmpty()) (external ?: native)()
                    else pending = FileOffer(location, relative, entries, native, external)
                } finally { checking = false }
            }
        }
        choose
    }
}
