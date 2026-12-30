package com.ai.assistance.operit.ui.features.extensions.packages.screens

import androidx.compose.foundation.background
import com.ai.assistance.operit.ui.features.extensions.packages.management.*
import com.ai.assistance.operit.ui.features.extensions.packages.components.rememberBuiltInExtensionLogo
import com.ai.assistance.operit.data.preferences.glass.GlassRegion

import com.ai.assistance.operit.ui.theme.LocalThemePreferenceSnapshot
import com.ai.assistance.operit.ui.theme.glass.rememberGlassAppearance
import com.ai.assistance.operit.ui.theme.liquidGlass

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import com.ai.assistance.operit.ui.features.extensions.packages.market.ExtensionListVersion
import com.ai.assistance.operit.ui.features.extensions.packages.market.ExtensionUpdateAction
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.packTool.runtime.PackageManager
import com.ai.assistance.operit.core.tools.packTool.metadata.PluginActivity
import com.ai.assistance.operit.ui.common.icons.rememberImageAssetPainter
import com.ai.assistance.operit.ui.features.extensions.packages.components.EmptyState
import com.ai.assistance.operit.ui.features.extensions.packages.management.PluginSortEntry
import com.ai.assistance.operit.ui.features.extensions.packages.management.PluginSortSelection
import com.ai.assistance.operit.ui.features.extensions.packages.management.sortPluginEntries
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun PluginTabContent(
    plugins: Map<String, PackageManager.ToolPkgContainerDetails>,
    enabledPackageNames: List<String>,
    isLoading: Boolean,
    isSearchActive: Boolean,
    onPluginClick: (String) -> Unit,
    onTogglePlugin: (PackageManager.ToolPkgContainerDetails, Boolean) -> Unit,
    loadPluginLogo: suspend (String) -> PackageManager.ToolPkgLogoBytes?,
    pluginOrder: List<String> = emptyList(),
    onSavePluginOrder: (List<String>) -> Unit = {},
    sort: PluginSortSelection = PluginSortSelection(),
    showReorder: Boolean = false,
    dismissReorder: () -> Unit = {},
    pluginLabel: (String) -> String = { it },
    activities: Map<String, PluginActivity> = emptyMap()
) {
    val glassEnabled = rememberGlassAppearance().packageCards
    val orderedPluginList = remember(plugins, pluginOrder, sort, activities, enabledPackageNames) {
        sortPluginEntries(
            entries = plugins.map { (name, details) ->
                val activity = activities[name]
                PluginSortEntry(
                    packageName = name,
                    displayName = details.displayName,
                    enabled = name in enabledPackageNames,
                    fileSizeBytes = details.fileSizeBytes,
                    installedAt = activity?.installedAt ?: 0L,
                    lastUsedAt = activity?.lastUsedAt ?: 0L
                )
            },
            selection = sort,
            customOrder = pluginOrder
        ).map { it.packageName }
    }
    if (showReorder) HubOrderDialog(orderedPluginList, { plugins.getValue(it).displayName }, dismissReorder, onSavePluginOrder)
    var orderedItems by remember(orderedPluginList) { mutableStateOf(orderedPluginList) }
    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        orderedItems = orderedItems.toMutableList().apply { add(to.index, removeAt(from.index)) }
        onSavePluginOrder(orderedItems)
    }

    Box(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp)
        ) {
            if (plugins.isEmpty() && !isLoading) {
                item(key = "empty_plugins_state") {
                    EmptyState(
                        message = stringResource(
                            if (isSearchActive) R.string.no_matching_plugins_found else R.string.no_plugins_available
                        )
                    )
                }
            }
            itemsIndexed(orderedItems, key = { _, name -> name }) { index, packageName ->
                val details = plugins.getValue(packageName)
                val isEnabled = packageName in enabledPackageNames
                val logo by produceState<PackageManager.ToolPkgLogoBytes?>(
                    initialValue = null, packageName, details.version, details.logoResourceKey
                ) {
                    value = if (details.logoResourceKey == null) null
                    else withContext(Dispatchers.IO) { loadPluginLogo(packageName) }
                }
                val logoPainter = if (details.isBuiltIn && details.logoResourceKey == null) {
                    rememberBuiltInExtensionLogo(packageName, 36.dp)
                } else {
                    rememberImageAssetPainter(
                        imageKey = "$packageName:${details.version}:${details.logoResourceKey}",
                        bytes = logo?.bytes,
                        mimeType = logo?.mimeType,
                        fileName = logo?.fileName,
                        size = 36.dp
                    )
                }
                ReorderableItem(
                    reorderableState,
                    key = packageName,
                    animateItemModifier = Modifier.animateItem(
                        fadeInSpec = spring(stiffness = Spring.StiffnessMediumLow),
                        placementSpec = spring(stiffness = Spring.StiffnessMediumLow),
                        fadeOutSpec = spring(stiffness = Spring.StiffnessMediumLow)
                    )
                ) { isDragging ->
                    PluginListRow(
                        title = details.displayName,
                        logoPainter = logoPainter,
                        isEnabled = isEnabled,
                        glassEnabled = glassEnabled,
                        isDragging = isDragging,
                        dragHandle = Modifier.longPressDraggableHandle(),
                        onClick = { onPluginClick(packageName) },
                        version = {
                            PluginBlockReason(details.suspendedBy, details.blockedBy, isEnabled, pluginLabel)
                            ExtensionListVersion(packageName, details.version, details.isBuiltIn)
                        },
                        actions = { ExtensionUpdateAction(packageName, isEnabled) { onTogglePlugin(details, it) } },
                    )
                    if (index < orderedItems.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 54.dp),
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.12f)
                        )
                    }
                }
            }
        }
        if (isLoading) {
            CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
        }
    }
}

/** 预览与插件列表共用行布局；图标加载、更新和拖动只由正式列表提供。 */
@Composable
internal fun PluginListRow(
    title: String,
    logoPainter: Painter?,
    isEnabled: Boolean,
    glassEnabled: Boolean,
    isDragging: Boolean = false,
    dragHandle: Modifier = Modifier,
    onClick: () -> Unit,
    version: @Composable () -> Unit,
    actions: @Composable () -> Unit,
) {
    val useCustomColors = LocalThemePreferenceSnapshot.current.useCustomColors
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth()
            .padding(vertical = if (glassEnabled) 3.dp else 0.dp)
            .liquidGlass(glassEnabled, RoundedCornerShape(12.dp), MaterialTheme.colorScheme.surfaceContainer,
                region = GlassRegion.PACKAGE_CARDS,
            )
            .then(dragHandle)
            .then(if (isDragging) Modifier.shadow(8.dp, RoundedCornerShape(12.dp)) else Modifier),
        shape = RoundedCornerShape(if (isDragging || glassEnabled) 12.dp else 0.dp),
        // 普通行透出页面底色，拖动时保留浮起反馈。
        color = if (isDragging && !glassEnabled) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(40.dp).alpha(if (isEnabled) 1f else 0.75f)
                    .background(if (logoPainter == null) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        else Color.Transparent, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (logoPainter != null) {
                    Image(
                        painter = logoPainter,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(36.dp)
                    )
                } else {
                    // 默认图标跟随定制主色，自带 Logo 保留原始配色。
                    Icon(
                        imageVector = hubIcon("puzzle"),
                        contentDescription = null,
                        tint = if (useCustomColors) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                version()
            }
            actions()
        }
    }
}

@Composable
internal fun PluginBlockReason(
    direct: Set<String>, required: Set<String>, enabled: Boolean, label: (String) -> String,
) {
    if (direct.isNotEmpty()) {
        val reason = if (enabled) R.string.extension_suspended_by else R.string.extension_enable_blocked_by
        Text(stringResource(reason, direct.joinToString(transform = label)),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    }
    if (required.isNotEmpty()) {
        Text(stringResource(R.string.extension_blocked_by, required.joinToString(transform = label)),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    }
}
