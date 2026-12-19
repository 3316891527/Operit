package com.ai.assistance.operit.ui.features.management.settings.sections

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import com.ai.assistance.operit.data.preferences.UserPreferencesManager
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.ThemeEditorSession
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.ThemeFieldAnchor
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.workbench.ThemeWorkbenchSegments
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.workbench.ThemeWorkbenchSwitchRow
import com.ai.assistance.operit.ui.theme.LocalThemePreferenceSnapshot
import com.ai.assistance.operit.ui.theme.resolveThemeColorScheme
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import java.util.Locale

internal val themePairs = listOf(
    0x8578ED to 0x76B7EA, 0x568DEA to 0x78CECB, 0x34ADBC to 0x6C9EEE, 0x55B589 to 0xE7B769,
    0xE7B04F to 0xDE896E, 0xED815B to 0xDCA957, 0xE57098 to 0xAD95ED, 0x969CA9 to 0x91B7B4,
).map { (a, b) -> (a or 0xff000000.toInt()) to (b or 0xff000000.toInt()) }

// 使用已选原始色而非调色后派生出的控件颜色，取色时只替换所选色槽。
internal fun ThemePreferenceValues.activePair(colors: ColorScheme): Pair<Int, Int> {
    val custom = requiredBoolean("use_custom_colors")
    val primary = if (custom) int("custom_primary_color") else null
    val secondary = if (custom) int("custom_secondary_color") else null
    return (primary ?: colors.primary.toArgb()) to (secondary ?: colors.secondary.toArgb())
}

internal fun ThemePreferenceValues.withPair(pair: Pair<Int, Int>): ThemePreferenceValues =
    withBoolean("use_custom_colors", true).withInt("custom_primary_color", pair.first)
        .withInt("custom_secondary_color", pair.second)

internal fun themeHex(argb: Int): String = if (argb ushr 24 == 255)
    String.format(Locale.ROOT, "#%06X", argb and 0xffffff) else String.format(Locale.ROOT, "#%08X", argb)

@Composable
internal fun ThemePairPicker(selected: Pair<Int, Int>?, onChoose: (Pair<Int, Int>) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        for (pair in themePairs) {
            val on = selected == pair
            val main = Color(pair.first)
            Box(Modifier.weight(1f).height(46.dp).semantics {
                contentDescription = themeHex(pair.first) + " · " + themeHex(pair.second)
            }.selectable(on, role = Role.RadioButton) { onChoose(pair) }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(32.dp).then(if (on) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, CircleShape)
                    else Modifier).padding(4.dp).background(Brush.linearGradient(0f to main, .64f to main,
                        .65f to Color(pair.second), 1f to Color(pair.second)), CircleShape), contentAlignment = Alignment.Center) {
                    if (on) Icon(Icons.Default.Check, null, Modifier.size(15.dp), tint = if (main.luminance() > .18f) Color.Black else Color.White)
                }
            }
        }
    }
}

@Composable
private fun ModeSlice(dark: Boolean, modifier: Modifier) {
    val local = LocalThemePreferenceSnapshot.current
    val colors = remember(local, dark) { resolveThemeColorScheme(local, dark) }
    Column(modifier.background(colors.background).padding(8.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Box(Modifier.fillMaxWidth(.46f).height(5.dp).background(colors.onSurface.copy(alpha = .36f), CircleShape))
        Box(Modifier.align(Alignment.End).fillMaxWidth(.68f).height(21.dp).background(colors.primary, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
            Text("Aa", color = colors.onPrimary, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
        Box(Modifier.fillMaxWidth().height(11.dp).background(colors.surfaceVariant, CircleShape).padding(2.dp)) {
            Box(Modifier.align(Alignment.CenterEnd).size(7.dp).background(colors.secondary, CircleShape))
        }
    }
}

@Composable
internal fun ThemeSettingsColorCustomizationSection(
    cardColors: CardColors,
    editorSession: ThemeEditorSession,
    useCustomColorsInput: Boolean,
    primaryColorInput: Int,
    secondaryColorInput: Int,
    onColorModeInput: String,
    onShowColorPicker: (String) -> Unit,
) {
    val values by editorSession.values.collectAsState()
    val mode = if (values.requiredBoolean("use_system_theme")) "system" else values.requiredString("theme_mode")
    val light = UserPreferencesManager.THEME_MODE_LIGHT
    val dark = UserPreferencesManager.THEME_MODE_DARK
    val shape = RoundedCornerShape(12.dp)
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for ((id, label) in listOf(light to R.string.studio_light, "system" to R.string.language_follow_system, dark to R.string.studio_dark)) {
            val active = mode == id
            Column(Modifier.weight(1f).selectable(active, role = Role.RadioButton) {
                editorSession.update { before ->
                    val next = before.withBoolean("use_system_theme", id == "system")
                    if (id == "system") next else next.withString("theme_mode", id)
                }
            }, horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth().height(76.dp).border(if (active) 2.dp else 1.dp,
                    if (active) colors.primary else colors.outlineVariant, shape).padding(3.dp).clip(RoundedCornerShape(10.dp))) {
                    if (id != dark) ModeSlice(false, Modifier.weight(1f).fillMaxHeight())
                    if (id != light) ModeSlice(true, Modifier.weight(1f).fillMaxHeight())
                }
                Text(stringResource(label), Modifier.padding(top = 5.dp), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelMedium, color = if (active) colors.primary else colors.onSurfaceVariant)
            }
        }
    }
    ThemeFieldAnchor("use_custom_colors", "custom_primary_color", "custom_secondary_color")
    val pair = primaryColorInput to secondaryColorInput
    ThemeWorkbenchSwitchRow(stringResource(R.string.theme_custom_color), useCustomColorsInput) { enabled ->
        editorSession.update { if (enabled) it.withPair(pair) else it.withBoolean("use_custom_colors", false) }
    }
    ThemePairPicker(if (useCustomColorsInput) pair else null) { selected -> editorSession.update { it.withPair(selected) } }
    Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for ((key, label, value) in listOf(Triple("primary", R.string.theme_primary_color, primaryColorInput),
            Triple("secondary", R.string.theme_secondary_color, secondaryColorInput))) {
            Row(Modifier.weight(1f).clip(shape).background(colors.surfaceContainerLow).border(1.dp, colors.outlineVariant, shape)
                .clickable { onShowColorPicker(key) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(24.dp).background(Color(value), RoundedCornerShape(7.dp)))
                Column { Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
                    Text(themeHex(value), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant) }
            }
        }
    }
    ThemeFieldAnchor("on_color_mode")
    Text(stringResource(R.string.theme_on_color_mode), Modifier.padding(horizontal = 16.dp, vertical = 5.dp),
        style = MaterialTheme.typography.bodyMedium)
    ThemeWorkbenchSegments(listOf(
        UserPreferencesManager.ON_COLOR_MODE_AUTO to stringResource(R.string.theme_on_color_auto),
        UserPreferencesManager.ON_COLOR_MODE_LIGHT to stringResource(R.string.theme_on_color_light),
        UserPreferencesManager.ON_COLOR_MODE_DARK to stringResource(R.string.theme_on_color_dark),
    ), onColorModeInput) { editorSession.setString("on_color_mode", it) }
    if (useCustomColorsInput && onColorModeInput != UserPreferencesManager.ON_COLOR_MODE_AUTO) {
        val lightText = onColorModeInput == UserPreferencesManager.ON_COLOR_MODE_LIGHT
        if (listOf(pair.first, pair.second).any { (Color(it).luminance() > .18f) == lightText })
            Text(stringResource(R.string.theme_contrast_tip), Modifier.padding(horizontal = 16.dp),
                color = colors.error, style = MaterialTheme.typography.bodySmall)
    }
}
