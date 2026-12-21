package com.ai.assistance.operit.ui.features.extensions.packages.management

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.extensions.packages.components.PackageTab
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

@Composable
internal fun PackageMarketButton(modifier: Modifier = Modifier, onClick: () -> Unit) {
    HubButton(stringResource(R.string.screen_title_market), "store", modifier.widthIn(max = 108.dp),
        market = true, onClick = onClick)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PackageManagerTabs(selectedTab: PackageTab, onSelect: (PackageTab) -> Unit) {
    PrimaryTabRow(
        selectedTabIndex = selectedTab.ordinal, containerColor = Color.Transparent,
        divider = { HubDivider() },
        indicator = {
            TabRowDefaults.PrimaryIndicator(modifier = Modifier.tabIndicatorOffset(selectedTab.ordinal),
                width = 64.dp, height = 2.dp, color = MaterialTheme.colorScheme.primary)
        },
    ) {
        PackageTab.entries.forEach { tab ->
            val (icon, label) = when (tab) {
                PackageTab.PLUGINS -> "puzzle" to R.string.nav_group_plugins
                PackageTab.PACKAGES -> "code-xml" to R.string.packages
                PackageTab.SKILLS -> "sparkles" to R.string.package_tab_skills
                PackageTab.MCP -> "cable" to R.string.hub_mcp_short
            }
            Tab(selected = selectedTab == tab, onClick = { onSelect(tab) },
                selectedContentColor = MaterialTheme.colorScheme.primary,
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant) {
                Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(hubIcon(icon), null, Modifier.size(16.dp))
                    Text(stringResource(label), style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
