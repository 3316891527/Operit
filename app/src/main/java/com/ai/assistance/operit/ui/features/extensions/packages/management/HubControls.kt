package com.ai.assistance.operit.ui.features.extensions.packages.management

import androidx.compose.ui.graphics.compositeOver
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.glass.GlassRegion
import com.ai.assistance.operit.ui.common.a2ui.CardIcons
import com.ai.assistance.operit.ui.theme.LocalThemePreferenceSnapshot
import com.ai.assistance.operit.ui.theme.getTextColorForBackground
import com.ai.assistance.operit.ui.theme.glass.rememberGlassAppearance
import com.ai.assistance.operit.ui.theme.liquidGlass
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

internal fun hubIcon(name: String): ImageVector = checkNotNull(CardIcons.get("lucide:$name"))

/** 按钮、调色面板和重置后的色块使用同一组主题默认色。 */
internal val ColorScheme.packageMarketButtonDefault: Color get() = surfaceContainer
internal val ColorScheme.packageAddButtonDefault: Color get() = primary

@Composable
internal fun HubButton(
    label: String, icon: String, modifier: Modifier = Modifier, active: Boolean = false,
    dropdown: Boolean = false, filled: Boolean = false, market: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val values = LocalThemePreferenceSnapshot.current.values
    val shape = RoundedCornerShape(9.dp)
    val background = when {
        filled -> values.int("package_add_button_color")?.let(::Color) ?: colors.packageAddButtonDefault
        market -> values.int("package_market_button_color")?.let(::Color) ?: colors.packageMarketButtonDefault
        active -> colors.primary.copy(alpha = 0.13f)
        else -> Color.Transparent
    }
    val appearance = rememberGlassAppearance(GlassRegion.PACKAGE_CARDS)
    val glass = (market || filled) && appearance.packageCards
    val textColor = when {
        glass -> getTextColorForBackground(background.copy(alpha = appearance.tintOpacity).compositeOver(colors.background))
        market || filled -> getTextColorForBackground(background)
        active -> colors.primary
        else -> colors.onSurfaceVariant
    }
    Surface(
        modifier = modifier.liquidGlass(glass, shape, background, region = GlassRegion.PACKAGE_CARDS),
        shape = shape, color = if (glass) Color.Transparent else background, contentColor = textColor,
        border = if (active || filled) null else BorderStroke(0.8.dp, colors.outlineVariant),
    ) {
        Row(Modifier.clickable(role = Role.Button, onClick = onClick).heightIn(min = if (filled) 36.dp else 32.dp)
            .padding(horizontal = if (filled) 12.dp else 7.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(hubIcon(icon), null, Modifier.size(if (filled) 16.dp else 14.dp))
            Text(label, Modifier.widthIn(max = if (filled) 120.dp else 146.dp), maxLines = if (filled) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                style = if (filled) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium)
            if (dropdown) Icon(hubIcon("chevron-down"), null, Modifier.size(11.dp))
        }
    }
}

@Composable
internal fun HubHeader(
    title: Int, count: Int, enabled: Int, action: Int,
    actionModifier: Modifier = Modifier,
    onAdd: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val heading = "${stringResource(title)} $count"
                val status = "${stringResource(R.string.extension_detail_enabled)} $enabled"
                if (maxWidth < 174.dp) {
                    Column {
                        Text(heading, style = MaterialTheme.typography.titleMedium)
                        Text(status, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(heading, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f, fill = false))
                        Text("  ·  $status", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 100.dp))
                    }
                }
            }
        }
        HubButton(stringResource(action), "plus", actionModifier.widthIn(max = 146.dp), filled = true, onClick = onAdd)
    }
}

@Composable
internal fun HubDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(modifier, thickness = 0.5.dp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.13f))
}

@Composable
internal fun HubToolbar(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        content = content)
}

@Composable
internal fun HubDialog(title: String, dismiss: () -> Unit, footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(16.dp).widthIn(max = 480.dp).fillMaxWidth()
            .heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.88f),
            shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Column(Modifier.padding(vertical = 8.dp)) {
                Row(Modifier.padding(start = 20.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = dismiss) { Icon(hubIcon("x"), stringResource(R.string.close), Modifier.size(18.dp)) }
                }
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 6.dp), content = content)
                if (footer != null) {
                    HubDivider()
                    footer()
                }
            }
        }
    }
}

@Composable
internal fun HubChoice(label: String, icon: ImageVector, checked: Boolean = false,
    modifier: Modifier = Modifier, detail: String? = null, count: Int? = null, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier = modifier.padding(vertical = 1.dp), shape = RoundedCornerShape(9.dp),
        color = if (checked) colors.primary.copy(alpha = 0.12f) else Color.Transparent,
        contentColor = if (checked) colors.primary else colors.onSurface) {
        Row(Modifier.fillMaxWidth().semantics { selected = checked }.clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = if (detail == null) 48.dp else 62.dp).padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(17.dp))
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyMedium)
                if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            when {
                checked -> Icon(hubIcon("circle-check"), null, Modifier.size(17.dp))
                detail != null -> Icon(hubIcon("chevron-right"), null, Modifier.size(15.dp))
                count != null -> Text(count.toString(), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

/** 对话框内先编辑副本，确认后一次性合并至可见位置。列表本身仍支持长按拖动。 */
@Composable
internal fun HubOrderDialog(names: List<String>, label: (String) -> String, dismiss: () -> Unit, save: (List<String>) -> Unit) {
    val draft = androidx.compose.runtime.remember(names) { androidx.compose.runtime.mutableStateOf(names) }
    HubDialog(stringResource(R.string.model_keys_reorder), dismiss, footer = {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) }
            Button(enabled = draft.value != names, onClick = { save(draft.value); dismiss() }) {
                Text(stringResource(R.string.colorpicker_apply))
            }
        }
    }) {
        draft.value.forEachIndexed { index, name ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(label(name), Modifier.weight(1f).padding(start = 8.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                listOf(-1, 1).forEach { step ->
                    val target = index + step
                    IconButton(enabled = target in names.indices, onClick = {
                        draft.value = draft.value.toMutableList().apply { add(target, removeAt(index)) }
                    }) {
                        Icon(hubIcon(if (step < 0) "arrow-up" else "arrow-down"),
                            stringResource(if (step < 0) R.string.model_keys_move_up else R.string.model_keys_move_down), Modifier.size(17.dp))
                    }
                }
            }
        }
    }
}

@Composable
internal fun HubImportTabs(titles: List<Int>, index: Int, select: (Int) -> Unit) {
    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Row(Modifier.padding(4.dp).fillMaxWidth()) {
            titles.forEachIndexed { i, title ->
                val active = index == i
                Surface(Modifier.weight(1f), shape = RoundedCornerShape(7.dp),
                    color = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.13f) else Color.Transparent) {
                    Box(Modifier.semantics { selected = active }.clickable(role = Role.Tab) { select(i) }
                        .heightIn(min = 34.dp).padding(3.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(title), style = MaterialTheme.typography.labelMedium,
                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
