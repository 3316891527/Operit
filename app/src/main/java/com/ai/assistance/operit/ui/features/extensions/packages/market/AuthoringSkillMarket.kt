package com.ai.assistance.operit.ui.features.extensions.packages.market

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.skill.SkillManager
import com.ai.assistance.operit.ui.common.icons.rememberImageAssetPainter
import com.ai.assistance.operit.ui.common.oktoast.OKToast
import com.ai.assistance.operit.ui.features.extensions.packages.components.ExtensionDetailFact
import com.ai.assistance.operit.ui.features.extensions.packages.components.ExtensionDetailFacts
import com.ai.assistance.operit.ui.features.extensions.packages.screens.AuthoringSkill
import com.ai.assistance.operit.ui.features.extensions.packages.screens.authoringSkillSetup
import com.ai.assistance.operit.ui.features.extensions.packages.screens.runAuthoringSkillSetup
import com.ai.assistance.operit.ui.main.components.LocalIsCurrentScreen
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class AuthoringSkillItem(
    val skill: AuthoringSkill,
    val title: String,
    val description: String,
    val installed: Boolean,
    val action: MarketBrowseActionState,
    val onAction: () -> Unit,
)

internal fun authoringSkillAction(
    installed: SkillInstallStamp?,
    updateFor: SkillInstallStamp?,
): MarketBrowseActionState = when {
    installed == null -> MarketBrowseActionState.Available
    installed == updateFor -> MarketBrowseActionState.Updatable
    else -> MarketBrowseActionState.Installed
}

@Composable
internal fun AuthoringSkillCheckButton(modifier: Modifier = Modifier) {
    val app = LocalContext.current.applicationContext
    val checking by AuthoringSkillUpdates.checking.collectAsState()
    val installing by authoringSkillSetup.collectAsState()
    Box(modifier) {
        ExtensionCheckButton(checking, installing == null) {
            AuthoringSkillUpdates.checkUpdates(app, AuthoringSkill.entries)?.let { showUpdateSummary(app, it, R.string.no_skills_available) }
        }
    }
}

// 安装任务属于页面，不属于可能滚出可见区域的单个列表项。
@Composable
internal fun rememberAuthoringSkills(type: String, query: String, only: AuthoringSkill? = null): List<AuthoringSkillItem> {
    if (type.isNotEmpty() && type != "skill") return emptyList()
    val app = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val active = LocalIsCurrentScreen.current
    val running by authoringSkillSetup.collectAsState()
    val updates by AuthoringSkillUpdates.available.collectAsState()
    val checking by AuthoringSkillUpdates.checking.collectAsState()
    val guides = remember(only) { AuthoringSkill.entries.filter { only == null || only == it } }
    var installed by remember(only) { mutableStateOf<Map<AuthoringSkill, SkillInstallStamp?>?>(null) }
    LaunchedEffect(active, running, guides, checking) {
        if (!active || running != null || checking) return@LaunchedEffect
        try {
            installed = withContext(Dispatchers.IO) {
                val manager = SkillManager.getInstance(app)
                guides.associateWith { skill ->
                    val local = AuthoringSkillUpdates.installed(manager, skill)
                    if (local == null) AuthoringSkillUpdates.clear(skill)
                    local
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            installed = null
            AppLogger.e("AuthoringSkill", "读取开发技能安装状态失败", error)
            OKToast.error(app, extensionErrorDetails(error), OKToast.LENGTH_LONG).show()
        }
    }
    val items = mutableListOf<AuthoringSkillItem>()
    for (skill in guides) {
        val title = stringResource(skill.title)
        val description = stringResource(skill.description)
        if (!skill.matches(type, query, title, description)) continue
        val local = installed?.get(skill)
        val present = local != null
        val action = when {
            running == skill -> MarketBrowseActionState.Installing()
            installed == null -> MarketBrowseActionState.Unavailable()
            running != null || checking -> if (present) MarketBrowseActionState.Installed else MarketBrowseActionState.Unavailable()
            else -> authoringSkillAction(local, updates[skill])
        }
        items += AuthoringSkillItem(skill, title, description, present, action) {
            when (action) {
                MarketBrowseActionState.Available, MarketBrowseActionState.Updatable ->
                    scope.launch(Dispatchers.IO) { installAndNotify(app, skill) }
                MarketBrowseActionState.Installed -> if (!checking && running == null) scope.launch {
                    AuthoringSkillUpdates.checkUpdates(app, listOf(skill))?.let { showUpdateSummary(app, it, R.string.no_skills_available) }
                }
                else -> Unit
            }
        }
    }
    return items
}

private fun installAndNotify(app: Context, skill: AuthoringSkill) {
    val result = runAuthoringSkillSetup(app, skill)
    if (result.success) {
        OKToast.success(app, skill.successMessage).show()
    } else {
        OKToast.error(app, result.error ?: app.getString(skill.failureMessage), OKToast.LENGTH_LONG).show()
    }
}

internal fun LazyListScope.authoringSkillItems(skills: List<AuthoringSkillItem>, onOpenDetail: (String) -> Unit) {
    items(skills, key = { it.skill.route }) { item ->
        MarketBrowseCard(
            model = MarketBrowseCardModel(
                title = item.title, description = item.description,
                versionLabel = listOfNotNull(stringResource(R.string.builtin), stringResource(R.string.market_tab_skill),
                    if (item.action == MarketBrowseActionState.Updatable) stringResource(R.string.installed) else null).joinToString(" · "),
                actionState = item.action, showStats = false,
            ),
            logoPainter = rememberImageAssetPainter(item.skill.logo, 48.dp),
            onViewDetails = { onOpenDetail(item.skill.route) },
            onInstall = item.onAction,
        )
    }
}

@Composable
internal fun AuthoringSkillDetail(skill: AuthoringSkill) {
    val model = rememberAuthoringSkills("skill", "", skill).single()
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val busy = model.action is MarketBrowseActionState.Installing
    val checking by AuthoringSkillUpdates.checking.collectAsState()
    val running by authoringSkillSetup.collectAsState()
    val canCheck = model.action == MarketBrowseActionState.Installed
    BindUnifiedMarketDetailTopBarTitle(model.title, visible = true)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item {
            UnifiedMarketDetailHeaderCard(
                header = UnifiedMarketDetailHeader(
                    title = model.title, fallbackAvatarText = marketDetailInitial(model.title),
                    subtitle = stringResource(R.string.builtin), badges = listOf(stringResource(R.string.market_tab_skill)),
                    statusLabel = if (model.installed) stringResource(R.string.installed) else null,
                ),
                logoPainter = rememberImageAssetPainter(skill.logo, 80.dp),
                primaryAction = UnifiedMarketDetailAction(
                    label = stringResource(when {
                        busy -> R.string.extension_updating
                        model.action == MarketBrowseActionState.Updatable -> R.string.extension_update_now
                        canCheck && checking -> R.string.checking_updates
                        canCheck -> R.string.pkg_check_update
                        else -> R.string.extension_install
                    }),
                    enabled = !checking && running == null && model.action !is MarketBrowseActionState.Unavailable,
                    isLoading = busy || (checking && canCheck),
                    icon = if (canCheck) Icons.Default.Refresh else Icons.Default.Download, onClick = model.onAction,
                ),
                secondaryAction = UnifiedMarketDetailAction(
                    label = "GitHub", icon = Icons.AutoMirrored.Filled.OpenInNew,
                    onClick = {
                        try {
                            uriHandler.openUri("https://github.com/${skill.repository}")
                        } catch (error: Exception) {
                            AppLogger.e("AuthoringSkill", "打开开发文档失败：${skill.id}", error)
                            OKToast.error(context, R.string.doc_link_failed).show()
                        }
                    },
                ),
            )
        }
        item {
            UnifiedMarketDetailSectionCard(UnifiedMarketDetailSection(
                title = stringResource(R.string.builtin_market_about),
                body = model.description + "\n\n" + stringResource(R.string.authoring_install_note),
            ))
        }
        item {
            ExtensionDetailFacts(stringResource(R.string.builtin_market_information), listOf(
                ExtensionDetailFact(stringResource(R.string.skillmgr_direct_skill_id), skill.id, monospace = true),
                ExtensionDetailFact(stringResource(R.string.builtin_market_source), skill.repository),
            ))
        }
    }
}
