package com.ai.assistance.operit.ui.features.extensions.packages.market

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import com.ai.assistance.operit.ui.features.extensions.packages.screens.marketCategoryLabel
import com.ai.assistance.operit.ui.features.extensions.packages.management.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R

@Composable
internal fun MarketBrowseControls(
    sortOption: MarketSortOption,
    onSortOptionChanged: (MarketSortOption) -> Unit,
    sortOptions: List<MarketSortOption>,
    featuredOnly: Boolean,
    onFeaturedOnlyChanged: (Boolean) -> Unit,
    showBuiltIn: Boolean,
    builtInSelected: Boolean,
    api2Only: Boolean?,
    onApi2Changed: (Boolean) -> Unit,
    onBuiltInChanged: (Boolean) -> Unit,
    category: String?,
    count: Int?,
    onChooseCategory: () -> Unit,
    onClearCategory: () -> Unit,
    onRefresh: () -> Unit,
    loading: Boolean,
) {
    var showSort by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!builtInSelected) {
                HubButton(stringResource(sortOption.labelRes), "arrow-up-down", dropdown = true) { showSort = true }
                if (api2Only != null) HubButton("API 2", "list-filter", active = api2Only) {
                    onApi2Changed(!api2Only)
                }
                if (category != null) HubButton(stringResource(R.string.market_tab_categories), "layout-grid",
                    active = category.isNotBlank(), dropdown = true, onClick = onChooseCategory)
            }
            if (showBuiltIn) HubButton(stringResource(R.string.builtin), "package", active = builtInSelected) {
                onBuiltInChanged(!builtInSelected)
            }
            if (!builtInSelected) HubButton(stringResource(R.string.market_filter_featured_only), "star", active = featuredOnly) {
                onFeaturedOnlyChanged(!featuredOnly)
            }
        }
        if (!builtInSelected) IconButton(onClick = onRefresh, enabled = !loading, modifier = Modifier.width(36.dp)) {
            Icon(hubIcon("refresh-cw"), stringResource(R.string.refresh), Modifier.size(17.dp))
        }
    }
    if (!builtInSelected && !category.isNullOrBlank()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onChooseCategory, modifier = Modifier.weight(1f, fill = false)) {
                Text(marketCategoryLabel(category))
                Icon(hubIcon("chevron-down"), null, Modifier.size(13.dp))
            }
            if (count != null) Text(count.toString(), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onClearCategory) {
                Text(stringResource(R.string.clear))
                Icon(hubIcon("x"), null, Modifier.size(14.dp))
            }
        }
    }
    if (showSort) HubDialog(stringResource(R.string.character_card_sort), { showSort = false }) {
        sortOptions.forEach { option ->
            HubChoice(stringResource(option.labelRes), hubIcon("arrow-up-down"), checked = option == sortOption) {
                showSort = false
                onSortOptionChanged(option)
            }
        }
    }
}

@Composable
fun MarketStatsSummary(
    downloads: Int,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.Download,
                contentDescription = null,
                modifier = Modifier.size(12.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Text(
                text = stringResource(R.string.market_stat_downloads_short, downloads),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
