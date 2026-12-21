package com.ai.assistance.operit.ui.features.extensions.packages.market

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.api.MarketV2Entry
import com.ai.assistance.operit.ui.features.extensions.packages.management.hubIcon
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import kotlinx.coroutines.launch

internal fun marketTypeLabel(type: String): Int = when (type) {
    "package" -> R.string.market_category_type_package
    "script" -> R.string.market_category_type_script
    "skill" -> R.string.market_category_type_skill
    "mcp" -> R.string.hub_mcp_short
    else -> R.string.market_category_type_all
}

@Composable
internal fun MarketSpotlight(items: List<MarketV2Entry>, page: Int, select: (Int) -> Unit, open: (MarketV2Entry) -> Unit) {
    if (items.isEmpty()) return
    val pager = rememberPagerState(initialPage = page.coerceIn(items.indices), pageCount = { items.size })
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    androidx.compose.runtime.LaunchedEffect(pager.settledPage) { select(pager.settledPage) }
    fun go(index: Int) {
        if (index in items.indices) scope.launch { pager.animateScrollToPage(index) }
    }
    HorizontalPager(state = pager, pageSpacing = 12.dp, key = { items[it].id },
        modifier = Modifier.fillMaxWidth().padding(top = 18.dp).onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (event.key) {
                Key.DirectionLeft -> go(pager.currentPage - 1)
                Key.DirectionRight -> go(pager.currentPage + 1)
                else -> return@onPreviewKeyEvent false
            }
            true
        }) { index ->
        val entry = items[index]
        Surface(shape = RoundedCornerShape(16.dp), color = colors.surface,
            border = BorderStroke(0.6.dp, colors.primary.copy(alpha = 0.24f))) {
            Row(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(colors.primary.copy(alpha = 0.10f),
                colors.primary.copy(alpha = 0.24f)))).clickable(role = Role.Button) { open(entry) }
                .padding(start = 18.dp, end = 10.dp, top = 16.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1.85f).heightIn(min = 126.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Icon(hubIcon("sparkles"), null, Modifier.size(14.dp), tint = colors.primary)
                            val label = stringResource(if (entry.featured) R.string.hub_editors else R.string.market_sort_updated)
                            Text("$label  ·  ${stringResource(marketTypeLabel(entry.type))}", style = MaterialTheme.typography.labelSmall,
                                color = colors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(entry.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium,
                            color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(entry.description, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.view_details), style = MaterialTheme.typography.labelMedium, color = colors.primary)
                        Icon(hubIcon("arrow-right"), null, Modifier.size(14.dp), tint = colors.primary)
                    }
                }
                Box(Modifier.weight(1f, fill = false).widthIn(max = 140.dp).aspectRatio(1f).clipToBounds(), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        val w = size.width
                        for (i in 0..6) {
                            val x = w * i / 6f
                            drawLine(colors.primary.copy(alpha = 0.12f), Offset(x, 0f), Offset(0f, x * 0.6f))
                            drawLine(colors.primary.copy(alpha = 0.12f), Offset(w, x * 0.6f), Offset(0f, x * 0.6f + w * 0.6f))
                        }
                        for (i in 2 downTo 0) {
                            val y = w * (0.36f + i * 0.16f)
                            val path = Path().apply {
                                moveTo(w * 0.5f, y - w * 0.26f); lineTo(w * 0.96f, y)
                                lineTo(w * 0.5f, y + w * 0.26f); lineTo(w * 0.04f, y); close()
                            }
                            drawPath(path, if (i == 0) colors.primary else colors.primary.copy(alpha = 0.32f))
                            drawPath(path, colors.primary, style = Stroke(1.dp.toPx()))
                        }
                    }
                    val glyph = when (entry.type) {
                        "package" -> "puzzle"
                        "script" -> "code-xml"
                        "skill" -> "sparkles"
                        "mcp" -> "cable"
                        else -> "layers"
                    }
                    Icon(hubIcon(glyph), null, Modifier.fillMaxWidth(0.23f).aspectRatio(1f).offset(y = (-15).dp), tint = colors.onPrimary)
                }
            }
        }
    }
    if (items.size > 1) Box(Modifier.fillMaxWidth().padding(top = 3.dp), contentAlignment = Alignment.Center) {
        Row(Modifier.width((items.size * 24).dp), horizontalArrangement = Arrangement.Center) {
            items.forEachIndexed { index, entry ->
                val current = pager.currentPage == index
                Box(Modifier.weight(1f).height(26.dp).semantics { selected = current }
                    .clickable(role = Role.Tab, onClickLabel = entry.title) { go(index) },
                    contentAlignment = Alignment.Center) {
                    Box(Modifier.size(if (current) 18.dp else 6.dp, 6.dp)
                        .background(if (current) colors.primary else colors.outline.copy(alpha = 0.6f), CircleShape))
                }
            }
        }
    }
}
