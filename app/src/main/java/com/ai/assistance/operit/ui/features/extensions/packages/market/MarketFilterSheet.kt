package com.ai.assistance.operit.ui.features.extensions.packages.market

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.extensions.packages.management.hubIcon
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MarketFilterSheet(
    filters: MarketFilters,
    sortOptions: List<MarketSortOption>,
    supportsApi: Boolean,
    onDismiss: () -> Unit,
    onApply: (MarketFilters) -> Unit,
) {
    // 面板内的选项只修改草稿，返回、下滑和点遮罩不触发市场请求。
    var draft by rememberSaveable(filters, supportsApi) { mutableStateOf(filters) }
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = colors.surfaceContainerLow,
        contentColor = colors.onSurface,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(hubIcon("sliders-horizontal"), null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
            Text(stringResource(R.string.market_filter_title), Modifier.weight(1f).padding(start = 10.dp),
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
            IconButton(onClick = onDismiss) {
                Icon(hubIcon("x"), stringResource(R.string.close), tint = colors.onSurfaceVariant)
            }
        }
        // 矮屏只滚动选项，保留标题和底部的提交操作。
        Column(
            Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            MarketFilterGroup(stringResource(R.string.market_filter_sort)) {
                sortOptions.forEach { option ->
                    MarketFilterChoice(stringResource(option.labelRes), draft.sort == option) {
                        draft = draft.withSort(option)
                    }
                }
            }
            MarketFilterGroup(stringResource(R.string.market_filter_time)) {
                MarketTimeRange.entries.forEach { period ->
                    val label = when (period) {
                        MarketTimeRange.WEEK -> R.string.market_filter_week
                        MarketTimeRange.MONTH -> R.string.market_filter_month
                        MarketTimeRange.ALL -> R.string.market_filter_all_time
                    }
                    MarketFilterChoice(stringResource(label), draft.range == period) {
                        draft = draft.copy(range = period)
                    }
                }
            }
            Surface(shape = RoundedCornerShape(12.dp), color = colors.surfaceContainerHigh) {
                Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(hubIcon("info"), null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                    val hint = if (draft.sort == MarketSortOption.UPDATED) R.string.market_filter_updated_hint
                        else R.string.market_filter_published_hint
                    Text(stringResource(hint), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            if (supportsApi) {
                MarketFilterGroup(stringResource(R.string.market_filter_api)) {
                    MarketFilterChoice(stringResource(R.string.hub_all), !draft.api2Only) {
                        draft = draft.copy(api2Only = false)
                    }
                    MarketFilterChoice("API v2", draft.api2Only) { draft = draft.copy(api2Only = true) }
                }
            }
        }
        HorizontalDivider(color = colors.outlineVariant)
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { draft = MarketFilters() }) { Text(stringResource(R.string.reset)) }
            Button(onClick = { onApply(draft) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text(stringResource(R.string.market_filter_apply))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MarketFilterGroup(title: String, choices: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface)
        FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            choices()
        }
    }
}

@Composable
private fun MarketFilterChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, color = if (selected) colors.onSecondaryContainer else colors.onSurface) },
        leadingIcon = if (selected) ({
            Icon(hubIcon("check"), null, Modifier.size(16.dp), tint = colors.onSecondaryContainer)
        }) else null,
    )
}
