package com.ai.assistance.operit.ui.features.extensions.packages.market

import com.ai.assistance.operit.core.tools.packTool.install.packageErrorSummary
import android.content.Context
import androidx.compose.foundation.layout.*
import com.ai.assistance.operit.ui.features.extensions.packages.screens.AuthoringSkill
import com.ai.assistance.operit.ui.features.extensions.packages.screens.authoringSkillSetup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.common.oktoast.OKToast
import com.ai.assistance.operit.core.tools.packTool.runtime.PackageManager
import com.ai.assistance.operit.core.tools.packTool.runtime.PackageUpdateState
import com.ai.assistance.operit.core.tools.runtime.AIToolHandler
import com.ai.assistance.operit.ui.features.extensions.packages.components.ExtensionSwitch
import com.ai.assistance.operit.ui.features.extensions.packages.market.transfer.MarketInstallProgressCard
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.ai.assistance.operit.data.resources.extensions.BuiltInExtensionResources
import com.ai.assistance.operit.data.resources.packs.PackResources
import kotlinx.coroutines.launch

@Composable
fun ExtensionUpdateToolbar(manager: PackageManager, scope: ExtensionUpdateScope = ExtensionUpdateScope(), modifier: Modifier = Modifier) {
    ExtensionUpdateRow(manager, scope, modifier, singleLine = false)
}

@Composable
internal fun ExtensionUpdateRow(
    manager: PackageManager,
    scope: ExtensionUpdateScope,
    modifier: Modifier,
    singleLine: Boolean,
) {
    val context = LocalContext.current
    val updates by ExtensionUpdates.available.collectAsState()
    val checking by ExtensionUpdates.checking.collectAsState()
    val checked by ExtensionUpdates.checkedScopes.collectAsState()
    val updating by PackageUpdateState.updating.collectAsState()
    val includeSkills = scope.builtInOnly && scope.type.isEmpty()
    val skillChecking by AuthoringSkillUpdates.checking.collectAsState()
    val skillUpdates by AuthoringSkillUpdates.available.collectAsState()
    val installing by authoringSkillSetup.collectAsState()
    val arrangement = if (singleLine) Arrangement.spacedBy(4.dp, Alignment.End) else Arrangement.spacedBy(4.dp)
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = arrangement) {
        if (checked.any { (it.type.isEmpty() || it.type == scope.type) && (!it.builtInOnly || scope.builtInOnly) }) {
            val count = updates.values.count(scope::accepts) + (if (includeSkills) skillUpdates.size else 0)
            // 单行时先测量右端按钮，只有计数文字使用剩余宽度，末端始终贴近按钮。
            Text(
                stringResource(R.string.extension_updates_count, count),
                modifier = if (singleLine) Modifier.weight(1f) else Modifier.widthIn(max = 48.dp),
                color = LocalContentColor.current,
                style = MaterialTheme.typography.labelSmall,
                textAlign = if (singleLine) TextAlign.End else null,
                softWrap = !singleLine,
                maxLines = if (singleLine) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        ExtensionCheckButton(
            checking || (includeSkills && skillChecking),
            updating.isEmpty() && (!includeSkills || installing == null),
            singleLine = singleLine,
        ) {
            val packages = ExtensionUpdates.check(context, manager, scope) ?: return@ExtensionCheckButton
            if (!includeSkills) {
                showUpdateSummary(context, packages)
            } else {
                val skills = AuthoringSkillUpdates.checkUpdates(context, AuthoringSkill.entries) ?: return@ExtensionCheckButton
                showUpdateSummary(context, ExtensionUpdateCheckSummary(
                    packages.sources + skills.sources, packages.updates + skills.updates, packages.failures + skills.failures,
                ))
            }
        }
    }
}

internal fun showUpdateSummary(context: Context, result: ExtensionUpdateCheckSummary, emptyMessage: Int = R.string.extension_updates_no_sources) {
    when {
        result.failures.isNotEmpty() -> OKToast.error(context,
            result.failures.joinToString("\n\n") { "${it.source}: ${it.reason}" }, OKToast.LENGTH_LONG).show()
        result.sources == 0 -> OKToast.info(context, emptyMessage, OKToast.LENGTH_LONG).show()
        result.updates == 0 -> OKToast.success(context, R.string.pkg_check_update_up_to_date).show()
        else -> OKToast.success(context, context.getString(R.string.extension_updates_count, result.updates), OKToast.LENGTH_LONG).show()
    }
}

@Composable
internal fun ExtensionCheckButton(
    checking: Boolean,
    enabled: Boolean,
    singleLine: Boolean = false,
    check: suspend () -> Unit,
) {
    val scope = rememberCoroutineScope()
    TextButton(enabled = !checking && enabled,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(999.dp),
        contentPadding = PaddingValues(horizontal = 5.dp, vertical = 6.dp),
        onClick = { scope.launch { check() } }) {
        if (checking) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        else Icon(Icons.Default.Refresh, null, Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text(stringResource(R.string.pkg_check_update), style = MaterialTheme.typography.labelMedium,
            maxLines = if (singleLine) 1 else 2, softWrap = !singleLine, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun rememberResourceVersion(packageName: String, needed: Boolean): String? {
    val context = LocalContext.current
    val revision by PackageUpdateState.revision.collectAsState()
    val result by produceState<String?>(null, packageName, needed, revision) {
        value = null
        if (needed) {
            try {
                value = withContext(Dispatchers.IO) {
                    val spec = BuiltInExtensionResources.specs(context).firstOrNull { packageName in it.extension!!.packageNames }
                    if (spec == null) null
                    else if (PackResources.isBundled(context, spec.id)) spec.version
                    else PackResources.installedSpec(context, spec.id)?.version
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { AppLogger.e("ExtensionVersion", "无法读取已安装的资源版本：$packageName", error) }
        }
    }
    return result
}

/** 列表只短显资源修订号，详情页使用同一来源读取完整值。 */
@Composable
fun ExtensionListVersion(packageName: String, version: String, builtIn: Boolean = false) {
    val updates by ExtensionUpdates.available.collectAsState()
    val context = LocalContext.current
    val revision by PackageUpdateState.revision.collectAsState()
    val source by produceState<Int?>(null, packageName, builtIn, revision) {
        value = if (builtIn) R.string.builtin else withContext(Dispatchers.IO) {
            val manager = PackageManager.getInstance(context, AIToolHandler.getInstance(context))
            if (readMarketInstallMarkerForPackage(manager, packageName) != null) R.string.screen_title_market else R.string.hub_local
        }
    }
    val resourceVersion = rememberResourceVersion(packageName, builtIn && version.isBlank())
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        source?.let {
            Text(stringResource(it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (version.isNotBlank() || resourceVersion != null) Text("·", color = MaterialTheme.colorScheme.outline)
        }
        if (version.isNotBlank()) Text("v$version", style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
            modifier = Modifier.weight(1f, fill = false), overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        resourceVersion?.let {
            Text(stringResource(R.string.hub_resource_short, it.take(7)), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f, fill = false))
        }
        if (packageName in updates) Text(stringResource(R.string.extension_new_version),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1)
    }
}

@Composable
fun ExtensionUpdateAction(packageName: String, checked: Boolean, enabled: Boolean = true, onToggle: (Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = remember(context) { PackageManager.getInstance(context, AIToolHandler.getInstance(context)) }
    val updates by ExtensionUpdates.available.collectAsState()
    val updating by PackageUpdateState.updating.collectAsState()
    val checking by ExtensionUpdates.checking.collectAsState()
    val update = updates[packageName]
    val busy = packageName in updating
    val enableBlocks by manager.toolPkgEnableBlocks.collectAsState()
    Row(verticalAlignment = Alignment.CenterVertically) {
        // 更新与启用是独立操作，只有安装和重载中的包暂停切换。
        if (update != null || busy) {
            TextButton(enabled = enabled && update != null && !busy && !checking,
                modifier = Modifier.widthIn(max = 90.dp), contentPadding = PaddingValues(horizontal = 4.dp), onClick = {
                if (update != null) scope.launch {
                    try {
                        ExtensionUpdates.install(context, manager, packageName, update)
                        OKToast.success(context, R.string.extension_update_success).show()
                    }
                    catch (cancelled: CancellationException) {
                        OKToast.info(context, R.string.extension_update_cancelled).show()
                        throw cancelled
                    }
                    catch (error: Exception) {
                        AppLogger.e("ExtensionUpdates", "Update failed: $packageName", error)
                        OKToast.error(context,
                            context.getString(R.string.extension_update_failed,
                                packageErrorSummary(error.message) ?: context.getString(R.string.unknown_error)),
                            OKToast.LENGTH_LONG).show()
                    }
                }
            }) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(16.dp),
                        color = MaterialTheme.colorScheme.primary, strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                }
                Text(stringResource(if (busy) R.string.extension_updating else R.string.extension_update_now),
                    color = if (busy) MaterialTheme.colorScheme.onSurfaceVariant else LocalContentColor.current)
            }
        }
        ExtensionSwitch(checked = checked, enabled = enabled && !busy && (checked || packageName !in enableBlocks), onCheckedChange = {
            if (!PackageUpdateState.contains(packageName)) onToggle(it)
        })
    }
}

@Composable
fun ExtensionUpdateProgress(packageName: String) {
    val updates by ExtensionUpdates.available.collectAsState()
    val transfers by MarketInstallStateStore.installStates.collectAsState()
    val key = when (val update = updates[packageName]) {
        is ExtensionUpdate.Market -> update.entry.id
        is ExtensionUpdate.BuiltIn -> update.spec.id
        null -> null
    }
    key?.let { transfers[it] }?.let { MarketInstallProgressCard(it, compact = true) }
}
