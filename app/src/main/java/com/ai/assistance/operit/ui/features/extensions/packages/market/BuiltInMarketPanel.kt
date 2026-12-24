package com.ai.assistance.operit.ui.features.extensions.packages.market

import com.ai.assistance.operit.ui.features.extensions.packages.components.rememberBuiltInExtensionLogo
import com.ai.assistance.operit.ui.features.extensions.packages.management.HubButton
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.common.oktoast.OKToast
import com.ai.assistance.operit.core.tools.packTool.runtime.PackageManager
import com.ai.assistance.operit.core.tools.packTool.runtime.PackageUpdateState
import com.ai.assistance.operit.core.tools.runtime.AIToolHandler
import com.ai.assistance.operit.data.resources.extensions.BuiltInExtensionResources
import com.ai.assistance.operit.data.resources.packs.PackResources
import com.ai.assistance.operit.data.resources.packs.ResourcePackSpec
import com.ai.assistance.operit.ui.main.components.LocalIsCurrentScreen
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun BuiltInMarketPanel(
    query: String,
    type: String,
    onOpenDetail: (String) -> Unit,
    onExitBuiltIn: (() -> Unit)?,
) {
    val skills = rememberAuthoringSkills(type, query)
    if (type == "skill") {
        // 技能检查只访问资料仓库，不加载插件目录或离线资源清单。
        Column(Modifier.fillMaxSize()) {
            if (skills.any { it.installed }) {
                AuthoringSkillCheckButton(Modifier.align(Alignment.End).padding(horizontal = 16.dp))
            }
            LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (skills.isEmpty()) item { Text(stringResource(R.string.no_matching_skills_found), Modifier.padding(16.dp)) }
                authoringSkillItems(skills, onOpenDetail)
            }
        }
        return
    }
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val manager = remember(context) { PackageManager.getInstance(context, AIToolHandler.getInstance(context)) }
    val revision by PackageUpdateState.revision.collectAsState()
    val updating by PackageUpdateState.updating.collectAsState()
    val transfers by MarketInstallStateStore.installStates.collectAsState()
    val checking by ExtensionUpdates.checking.collectAsState()
    val currentScreen = LocalIsCurrentScreen.current
    val checkScope = remember(type) { ExtensionUpdateScope(type, builtInOnly = true) }
    var specs by remember { mutableStateOf<List<ResourcePackSpec>>(emptyList()) }
    var ready by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var current by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(revision, checking, currentScreen) {
        if (!currentScreen) return@LaunchedEffect
        try {
            withContext(Dispatchers.IO) {
                val catalog = BuiltInExtensionResources.specs(context)
                Triple(catalog, catalog.associate { it.id to PackResources.isReady(context, it.id) },
                    catalog.associate { it.id to PackResources.isCurrentReady(context, it.id) })
            }.let { (catalog, installed, upToDate) -> specs = catalog; ready = installed; current = upToDate; error = null }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { AppLogger.e("BuiltInMarket", "Catalog could not be loaded", failure); error = failure.message }
    }
    Column(Modifier.fillMaxSize()) {
        if (onExitBuiltIn != null) {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HubButton(stringResource(R.string.builtin), "package", active = true, onClick = onExitBuiltIn)
                ExtensionUpdateRow(manager, checkScope, Modifier.weight(1f), singleLine = true)
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.End) {
                ExtensionUpdateToolbar(manager, checkScope)
            }
        }
        listOfNotNull(error).forEach { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            authoringSkillItems(skills, onOpenDetail)
            items(specs.filter {
                checkScope.accepts(ExtensionUpdate.BuiltIn(it)) &&
                    (query.isBlank() || it.name.contains(query, true) || it.extension!!.packageNames.any { name -> name.contains(query, true) })
            }, key = { it.id }) { spec ->
                val progress = transfers[spec.id]
                val installed = ready[spec.id] == true
                val upToDate = current[spec.id] == true
                val blocked = checking || spec.extension!!.packageNames.any { it in updating }
                val state = when {
                    progress != null -> MarketBrowseActionState.Installing(progress.progress)
                    upToDate -> MarketBrowseActionState.Installed
                    blocked -> MarketBrowseActionState.Unavailable()
                    installed -> MarketBrowseActionState.Updatable
                    else -> MarketBrowseActionState.Available
                }
                MarketBrowseCard(
                    model = MarketBrowseCardModel(title = spec.name,
                        description = stringResource(R.string.builtin) + " · " + stringResource(
                            if (spec.extension!!.kind == "plugin") R.string.extension_detail_plugin else R.string.extension_detail_script),
                        versionLabel = stringResource(R.string.builtin_market_version, spec.version),
                        actionState = state, installProgress = progress, showStats = false),
                    logoPainter = rememberBuiltInExtensionLogo(spec.extension!!.packageNames.first(), 48.dp),
                    onViewDetails = { onOpenDetail(spec.id) },
                    onInstall = {
                        coroutineScope.launch {
                            try { ExtensionUpdates.installBuiltIn(context, manager, spec) }
                            catch (cancelled: CancellationException) { throw cancelled }
                            catch (failure: Exception) { AppLogger.e("BuiltInMarket", "Install failed: ${spec.id}", failure); OKToast.error(context, extensionErrorDetails(failure), OKToast.LENGTH_LONG).show() }
                        }
                    },
                )
            }
        }
    }
}
