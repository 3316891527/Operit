package com.ai.assistance.operit.ui.features.management.settings.screens.theme

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import com.ai.assistance.operit.data.preferences.glass.GlassRegion
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.layout.ThemeLayoutPreviewContent
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.workbench.*
import com.ai.assistance.operit.ui.features.management.settings.sections.ThemePairPicker
import com.ai.assistance.operit.ui.features.management.settings.sections.activePair
import com.ai.assistance.operit.ui.features.management.settings.sections.themeHex
import com.ai.assistance.operit.ui.features.management.settings.sections.themePairs
import com.ai.assistance.operit.ui.features.management.settings.sections.withPair
import com.ai.assistance.operit.ui.theme.*
import com.ai.assistance.operit.ui.theme.script.ThemeScriptAlertDialog as AlertDialog
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton as IconButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptSurface
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import kotlin.math.roundToInt

internal enum class ThemeScene(val label: Int) {
    CHAT(R.string.theme_tab_chat), SIDE(R.string.inline_side), SETTINGS(R.string.settings)
}
private enum class CompareMode(val label: Int) {
    SAVED(R.string.theme_workbench_saved), DRAFT(R.string.inline_draft), SPLIT(R.string.inline_compare)
}

@Composable
private fun MessagePair(frame: ThemeEditFrame, details: Boolean = false) {
    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        for (user in listOf(true, false)) ThemePreviewMessageSample(
            frame.theme, user, frame.name,
            stringResource(if (user) R.string.chat_style_preview_user_message else R.string.chat_style_preview_ai_message),
            showDetails = details,
        )
    }
}

@Composable
internal fun InlineSample(editor: InlineEditor, block: EditBlock, frame: ThemeEditFrame, floating: Boolean = false) {
    val height = when (block) {
        EditBlock.INPUT -> 112.dp
        EditBlock.INFO -> 194.dp
        EditBlock.FONT, EditBlock.IDENTITY, EditBlock.GLASS, EditBlock.BACKGROUND -> 92.dp
        EditBlock.LAYOUT -> 210.dp
        else -> 146.dp
    }
    val shape = RoundedCornerShape(13.dp)
    val go: ((String) -> Unit)? = if (floating) null else { key ->
        if (block == EditBlock.MESSAGE && blockOf(key) == EditBlock.MESSAGE) editor.user = key == "user_chat_style"
        else editor.go(blockOf(key), key)
    }
    val sample = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).height(height)
        .clip(shape).border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f), shape)
    CompositionLocalProvider(LocalSampleJump provides go) {
        val theme = if (block == EditBlock.FONT) frame.theme.withBoolean("use_background_image", false) else frame.theme
        ThemePreviewFrame(theme, sample) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                when (block) {
                    EditBlock.FONT -> Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text("Aa", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.headlineLarge)
                        Text(stringResource(R.string.theme_workbench_font_sample), style = MaterialTheme.typography.bodyMedium)
                    }
                    EditBlock.IDENTITY -> Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        val preferences = com.ai.assistance.operit.data.preferences.DisplayPreferencesManager.getInstance(
                            androidx.compose.ui.platform.LocalContext.current,
                        )
                        val global by preferences.globalUserAvatarUri.collectAsState(initial = null)
                        for (uri in listOf(theme.string("custom_user_avatar_uri") ?: global, theme.string("custom_ai_avatar_uri"))) {
                            ThemeWorkbenchAvatar(uri, theme.requiredString("avatar_shape"),
                                theme.requiredFloat("avatar_corner_radius"), Modifier.size(54.dp))
                        }
                    }
                    EditBlock.INPUT -> Box(Modifier.padding(8.dp)) { ThemePreviewInput(theme) }
                    EditBlock.GLASS -> Box(Modifier.fillMaxWidth().padding(16.dp).height(56.dp).liquidGlass(
                        isLiquidGlassSupported(), shape, MaterialTheme.colorScheme.primaryContainer, region = editor.region),
                        contentAlignment = Alignment.Center) { Text(stringResource(R.string.glass_preview)) }
                    EditBlock.LAYOUT -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                        ThemeLayoutPreviewContent(theme, frame.layout, frame.name)
                    }
                    EditBlock.BACKGROUND -> Text(stringResource(R.string.theme_background_preview))
                    else -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                        MessagePair(frame, details = block == EditBlock.INFO)
                    }
                }
            }
        }
    }
}

@Composable
internal fun PairTrial(session: ThemeEditorSession, close: () -> Unit) {
    val steps by session.steps.collectAsState()
    val frame = steps.current
    val original = frame.theme.activePair(MaterialTheme.colorScheme)
    var pair by remember { mutableStateOf(themePairs.first { it != original }) }
    AlertDialog(onDismissRequest = close,
        title = { Text(stringResource(R.string.inline_trial)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (before in listOf(true, false)) {
                        val trial = if (before) frame else frame.copy(theme = frame.theme.withPair(pair))
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(stringResource(if (before) R.string.inline_draft else R.string.inline_trial_color),
                                style = MaterialTheme.typography.labelMedium)
                            ThemePreviewFrame(trial.theme, Modifier.fillMaxWidth().height(224.dp).clip(RoundedCornerShape(12.dp))) {
                                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                    MessagePair(trial)
                                    Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Box(Modifier.weight(1f).height(14.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
                                        Box(Modifier.weight(1f).height(14.dp).background(MaterialTheme.colorScheme.secondary, CircleShape))
                                    }
                                }
                            }
                            Text(themeHex(if (before) original.first else pair.first), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                ThemePairPicker(pair) { pair = it }
            }
        },
        confirmButton = { TextButton(onClick = { session.update { it.withPair(pair) }; close() }) { Text(stringResource(R.string.apply_changes)) } },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.cancel_action)) } },
    )
}

@Composable
private fun RegionScene(values: ThemePreferenceValues, scene: ThemeScene) {
    val colors = MaterialTheme.colorScheme
    val jump = LocalSampleJump.current
    val side = scene == ThemeScene.SIDE
    val entries = if (side) listOf(
        Triple("navigation_drawer_water_glass", GlassRegion.SIDEBAR, R.string.theme_area_navigation),
        Triple("navigation_drawer_button_liquid_glass", GlassRegion.SIDEBAR_BUTTONS, R.string.theme_area_navigation_item),
        Triple("glass_conversation_list", GlassRegion.CONVERSATION_LIST, R.string.theme_workbench_example_conversation),
    ) else listOf(
        Triple("glass_settings_cards", GlassRegion.SETTINGS_CARDS, R.string.theme_area_settings_card),
        Triple("glass_package_cards", GlassRegion.PACKAGE_CARDS, R.string.glass_package_cards),
    )
    Column(Modifier.fillMaxWidth(if (side) .9f else 1f).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for ((key, region, label) in entries) {
            val shape = RoundedCornerShape(14.dp)
            val sidebar = region == GlassRegion.SIDEBAR
            val item = region == GlassRegion.SIDEBAR_BUTTONS
            val id = when { sidebar -> "navigation"; item -> "navigationItem"; side -> "listItem"; else -> "settingsCard" }
            val colorKey = if (sidebar) "custom_navigation_drawer_background_color" else "custom_navigation_drawer_accent_color"
            val customColor = values.int(colorKey)
            val tint = when {
                (item || sidebar) && customColor != null && values.requiredBoolean("use_$colorKey") -> Color(customColor)
                item -> colors.primaryContainer
                else -> colors.surfaceContainerLow
            }
            val enabled = values.requiredBoolean(key)
            val glass = when {
                enabled && sidebar && isWaterGlassSupported() -> Modifier.waterGlass(true, shape, tint, region = region)
                enabled && !sidebar && isLiquidGlassSupported() -> Modifier.liquidGlass(true, shape, tint, region = region)
                else -> Modifier.background(tint, shape)
            }
            Box(Modifier.fillMaxWidth().then(glass).then(if (jump == null) Modifier else Modifier.clickable { jump(key) })) {
                ThemeScriptSurface(id, selected = item, originalShape = shape) {
                    Text(stringResource(label), Modifier.fillMaxWidth().padding(18.dp), style = MaterialTheme.typography.titleSmall)
                }
            }
        }
        if (!side) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for ((key, label) in listOf("package_market_button_color" to R.string.glass_market_button_color,
                "package_add_button_color" to R.string.glass_add_button_color)) {
                val color = values.int(key)?.let { Color(it) } ?: if (key == "package_market_button_color") colors.secondaryContainer else colors.primaryContainer
                Text(stringResource(label), Modifier.weight(1f).background(color, RoundedCornerShape(12.dp))
                    .then(if (jump == null) Modifier else Modifier.clickable { jump(key) }).padding(12.dp),
                    color = getTextColorForBackground(color), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun SceneFrame(frame: ThemeEditFrame, scene: ThemeScene, modifier: Modifier, scroll: ScrollState,
                       play: Boolean, onJump: ((String) -> Unit)?) {
    CompositionLocalProvider(LocalSampleJump provides onJump) {
        ThemePreviewFrame(frame.theme, modifier, playVideo = play) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                if (scene == ThemeScene.CHAT) ThemeLayoutPreviewContent(frame.theme, frame.layout, frame.name)
                else RegionScene(frame.theme, scene)
            }
        }
    }
}

@Composable
internal fun ThemeReview(editor: InlineEditor, modifier: Modifier, quick: Boolean,
                         full: Boolean, initialScene: ThemeScene, close: () -> Unit) {
    val steps by editor.session.steps.collectAsState()
    val baseline by editor.session.baseline.collectAsState()
    var scene by remember(initialScene) { mutableStateOf(initialScene) }
    var mode by remember { mutableStateOf(CompareMode.DRAFT) }
    var split by remember { mutableFloatStateOf(.5f) }
    val jump: (String) -> Unit = { key ->
        if (full) close()
        editor.go(blockOf(key), key)
    }
    Column(modifier.background(MaterialTheme.colorScheme.surface)) {
        if (!quick) {
            if (full) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    ThemeWorkbenchSegments(CompareMode.values().map { it.name to stringResource(it.label) }, mode.name) {
                        mode = CompareMode.valueOf(it)
                    }
                }
                IconButton(onClick = close) { Icon(Icons.Default.Close, stringResource(R.string.close)) }
            }
            ThemeWorkbenchSegments(ThemeScene.values().map { it.name to stringResource(it.label) }, scene.name) {
                scene = ThemeScene.valueOf(it)
            }
        }
        key(scene) {
            val first = rememberScrollState()
            val second = rememberScrollState()
            var width by remember { mutableIntStateOf(0) }
            Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(12.dp)).onSizeChanged { width = it.width }) {
                val comparing = mode == CompareMode.SPLIT
                key(mode == CompareMode.SAVED) {
                    SceneFrame(if (mode == CompareMode.SAVED) baseline else steps.current, scene,
                        Modifier.fillMaxSize(), first, play = full && !quick && !comparing,
                        onJump = if (mode == CompareMode.DRAFT && !quick) jump else null)
                }
                if (comparing) {
                    LaunchedEffect(first, second) {
                        snapshotFlow { first.value to second.maxValue }.collect { (scroll, max) ->
                            second.scrollTo(scroll.coerceAtMost(max))
                        }
                    }
                    // 两版都以完整宽度排版；只裁切已保存层，不把两侧挤成半屏。
                    SceneFrame(baseline, scene, Modifier.fillMaxSize().drawWithContent {
                        clipRect(right = size.width * split) { this@drawWithContent.drawContent() }
                    }.clearAndSetSemantics {}, second, play = false, onJump = null)
                    Box(Modifier.matchParentSize().scrollable(first, Orientation.Vertical, reverseDirection = true))
                    val label = stringResource(R.string.inline_compare)
                    Box(Modifier.absoluteOffset { IntOffset((width * split).roundToInt() - 20.dp.roundToPx(), 0) }
                        .width(40.dp).fillMaxHeight().semantics {
                            contentDescription = label
                            progressBarRangeInfo = ProgressBarRangeInfo(split, .05f.. .95f)
                            setProgress { value -> split = value.coerceIn(.05f, .95f); true }
                        }.pointerInput(width) {
                            detectHorizontalDragGestures { change, dx ->
                                change.consume()
                                if (width > 0) split = (split + dx / width).coerceIn(.05f, .95f)
                            }
                        }, contentAlignment = Alignment.Center) {
                        Box(Modifier.width(2.dp).fillMaxHeight().background(Color.White))
                        Icon(Icons.Default.SwapHoriz, null, Modifier.size(34.dp).background(Color.White, CircleShape).padding(6.dp), tint = Color.Black)
                    }
                }
            }
        }
        if (!quick && mode != CompareMode.SAVED) Text(
            stringResource(if (mode == CompareMode.SPLIT) R.string.inline_split_hint else R.string.inline_jump_hint),
            Modifier.fillMaxWidth().padding(10.dp), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
