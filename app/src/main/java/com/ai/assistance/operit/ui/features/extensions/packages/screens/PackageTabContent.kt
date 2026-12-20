package com.ai.assistance.operit.ui.features.extensions.packages.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import com.ai.assistance.operit.ui.features.extensions.packages.management.*
import com.ai.assistance.operit.ui.features.extensions.packages.components.rememberBuiltInExtensionLogo
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import com.ai.assistance.operit.ui.features.extensions.packages.components.ExtensionSwitch
import com.ai.assistance.operit.data.preferences.glass.GlassRegion

import com.ai.assistance.operit.ui.theme.glass.rememberGlassAppearance
import com.ai.assistance.operit.ui.theme.liquidGlass

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.ToolPackage
import com.ai.assistance.operit.ui.features.extensions.packages.components.EmptyState

@Composable
fun PackageTabContent(
    packages: Map<String, ToolPackage>,
    enabledPackageNames: List<String>,
    isLoading: Boolean,
    isSearchActive: Boolean,
    showGroups: Boolean,
    dismissGroups: () -> Unit,
    collapsedGroups: List<String>,
    onCollapsedGroupsChange: (List<String>) -> Unit,
    onPackageClick: (String) -> Unit,
    onTogglePackage: (String, Boolean) -> Unit
) {
    val context = LocalContext.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
    ) {
        if (packages.isEmpty() && isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            Box(modifier = Modifier.fillMaxSize()) {
                val groupedPackagesRaw = packages.entries.groupBy { it.value.category }
                val categoryOrder = listOf("Automatic", "Experimental", "Draw", "Other")
                val sortedCategories =
                    groupedPackagesRaw.keys.sortedWith { a, b ->
                        val indexA = categoryOrder.indexOf(a)
                        val indexB = categoryOrder.indexOf(b)
                        when {
                            indexA == -1 && indexB == -1 -> a.compareTo(b)
                            indexA == -1 -> 1
                            indexB == -1 -> -1
                            else -> indexA - indexB
                        }
                    }

                val groupedPackages = linkedMapOf<String, Map<String, ToolPackage>>()
                sortedCategories.forEach { category ->
                    val entries = groupedPackagesRaw[category].orEmpty()
                    val sortedEntries = entries.sortedBy { it.key }
                    groupedPackages[category] =
                        sortedEntries.associate { entry -> entry.key to entry.value }
                }

                val automaticColor = MaterialTheme.colorScheme.primary
                val experimentalColor = MaterialTheme.colorScheme.tertiary
                val drawColor = MaterialTheme.colorScheme.secondary
                val otherColor = MaterialTheme.colorScheme.onSurfaceVariant

                fun toggle(group: String) {
                    onCollapsedGroupsChange(if (group in collapsedGroups) collapsedGroups - group else collapsedGroups + group)
                }
                if (showGroups) HubDialog(stringResource(R.string.html_export_group), dismissGroups) {
                    HubChoice(stringResource(R.string.hub_expand), hubIcon("layers")) {
                        onCollapsedGroupsChange(emptyList())
                        dismissGroups()
                    }
                    HubChoice(stringResource(R.string.hub_collapse), hubIcon("layers")) {
                        onCollapsedGroupsChange(sortedCategories)
                        dismissGroups()
                    }
                    HubDivider()
                    sortedCategories.forEach { category ->
                        HubChoice(scriptGroupLabel(category), hubIcon("folder"), category !in collapsedGroups) { toggle(category) }
                    }
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 32.dp)
                ) {
                    if (packages.isEmpty()) {
                        item(key = "empty_packages_state") {
                            EmptyState(
                                message =
                                    context.getString(
                                        if (isSearchActive) {
                                            R.string.no_matching_packages_found
                                        } else {
                                            R.string.no_packages_available
                                        }
                                    )
                            )
                        }
                    }

                    groupedPackages.forEach { (category, packagesInCategory) ->
                        val categoryColor = when (category) {
                            "Automatic" -> automaticColor
                            "Experimental" -> experimentalColor
                            "Draw" -> drawColor
                            else -> otherColor
                        }

                        val folded = category in collapsedGroups
                        item(key = "group:$category") {
                            Row(Modifier.fillMaxWidth().clickable { toggle(category) }.heightIn(min = 42.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("${scriptGroupLabel(category)}   ${packagesInCategory.size}",
                                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                HubDivider(Modifier.weight(1f))
                                Icon(hubIcon(if (folded) "chevron-right" else "chevron-down"), null, Modifier.size(14.dp))
                            }
                        }
                        val names = packagesInCategory.keys.toList()
                        if (!folded) items(names, key = { "script:$it" }) { packageName ->
                            PackageListItemWithTag(
                                packageName = packageName,
                                toolPackage = packagesInCategory[packageName],
                                isImported = enabledPackageNames.contains(packageName),
                                categoryTag = null,
                                category = category,
                                categoryColor = categoryColor,
                                onPackageClick = { onPackageClick(packageName) },
                                onToggleImport = { isChecked ->
                                    onTogglePackage(packageName, isChecked)
                                }
                            )
                            if (packageName != names.last()) HubDivider(Modifier.padding(start = 50.dp))
                        }
                    }
                }
            }
        }

        if (isLoading && packages.isNotEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
    }
}

@Composable
private fun scriptGroupLabel(group: String): String = when (group) {
    "Automatic" -> stringResource(R.string.hub_auto)
    "Experimental" -> stringResource(R.string.hub_experimental)
    "Draw" -> stringResource(R.string.hub_draw)
    "Other" -> stringResource(R.string.market_category_other)
    else -> group
}

@Composable
internal fun PackageListItemWithTag(
    packageName: String,
    toolPackage: ToolPackage?,
    isImported: Boolean,
    categoryTag: String?,
    category: String,
    categoryColor: Color,
    onPackageClick: () -> Unit,
    onToggleImport: (Boolean) -> Unit,
    preview: Boolean = false,
) {
    val context = LocalContext.current
    val packageDisplayName =
        toolPackage
            ?.displayName
            ?.resolve(context)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val displayName = packageDisplayName ?: toolPackage?.name ?: packageName
    val glassEnabled = rememberGlassAppearance().packageCards

    Column(modifier = Modifier.fillMaxWidth()) {
        if (categoryTag != null) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    modifier =
                        Modifier
                            .width(3.dp)
                            .height(12.dp),
                    color = categoryColor,
                    shape = RoundedCornerShape(1.5.dp)
                ) {}
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = categoryTag,
                    style = MaterialTheme.typography.labelSmall,
                    color = categoryColor,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Surface(
            onClick = onPackageClick,
            modifier = Modifier.fillMaxWidth()
                .padding(horizontal = if (glassEnabled) 8.dp else 0.dp, vertical = if (glassEnabled) 3.dp else 0.dp)
                .liquidGlass(glassEnabled, RoundedCornerShape(12.dp), MaterialTheme.colorScheme.surfaceContainer,
                    region = GlassRegion.PACKAGE_CARDS,
                ),
            color = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            shape = RoundedCornerShape(if (glassEnabled) 12.dp else 0.dp)
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = if (preview) 16.dp else 0.dp,
                            vertical = if (categoryTag != null) 4.dp else 9.dp
                        ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val logo = if (toolPackage?.isBuiltIn == true) {
                    rememberBuiltInExtensionLogo(packageName, 32.dp)
                } else null
                if (logo != null) {
                    Image(logo, contentDescription = null, modifier = Modifier.size(34.dp), contentScale = ContentScale.Fit)
                } else {
                    Icon(
                        imageVector = when (category) {
                            "Automatic" -> Icons.Default.AutoMode
                            "Experimental" -> Icons.Default.Science
                            "Draw" -> Icons.Default.Palette
                            "Other" -> Icons.Default.Widgets
                            else -> Icons.Default.Extension
                        },
                        contentDescription = null,
                        modifier = Modifier.size(34.dp),
                        tint = categoryColor
                    )
                }
                Spacer(modifier = Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!preview) com.ai.assistance.operit.ui.features.extensions.packages.market.ExtensionListVersion(
                        packageName, toolPackage?.version.orEmpty(), toolPackage?.isBuiltIn == true)
                }
                Spacer(modifier = Modifier.width(8.dp))
                if (preview) ExtensionSwitch(checked = isImported, onCheckedChange = {}, hapticsEnabled = false)
                else com.ai.assistance.operit.ui.features.extensions.packages.market.ExtensionUpdateAction(
                    packageName = packageName, checked = isImported, onToggle = onToggleImport,
                )
            }
        }
    }
}
