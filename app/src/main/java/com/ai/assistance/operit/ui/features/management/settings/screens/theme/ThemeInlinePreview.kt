package com.ai.assistance.operit.ui.features.management.settings.screens.theme

import com.ai.assistance.operit.ui.features.management.settings.screens.theme.studio.NativeSidebarSample
import com.ai.assistance.operit.ui.features.management.settings.screens.PersonalizationSettings
import androidx.compose.ui.text.style.TextOverflow
import com.ai.assistance.operit.ui.features.extensions.packages.components.ExtensionSwitch
import com.ai.assistance.operit.ui.features.extensions.packages.components.PackageTab
import com.ai.assistance.operit.ui.features.extensions.packages.management.HubDivider
import com.ai.assistance.operit.ui.features.extensions.packages.management.HubHeader
import com.ai.assistance.operit.ui.features.extensions.packages.management.PackageManagerTabs
import com.ai.assistance.operit.ui.features.extensions.packages.management.PackageMarketButton
import com.ai.assistance.operit.ui.features.extensions.packages.management.hubIcon
import com.ai.assistance.operit.ui.features.extensions.packages.screens.PluginListRow
import com.ai.assistance.operit.ui.theme.glass.rememberGlassAppearance
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
        ThemePreviewMessage(user = true, details = details)
        ThemePreviewMessage(user = false, details = details, expanded = details)
        if (details) ThemePreviewInput(frame.layout.chatSettingsButtonEndPadding, processing = true)
    }
}

@Composable
internal fun InlineSample(editor: InlineEditor, block: EditBlock, frame: ThemeEditFrame, floating: Boolean = false) {
    val height = when (block) {
        EditBlock.INPUT -> 158.dp
        EditBlock.INFO -> 252.dp
        EditBlock.GLASS -> when (editor.region) {
            GlassRegion.GLOBAL -> 92.dp
            GlassRegion.PACKAGE_CARDS -> 284.dp
            else -> 184.dp
        }
        EditBlock.FONT, EditBlock.IDENTITY, EditBlock.BACKGROUND -> 92.dp
        EditBlock.LAYOUT -> 210.dp
        else -> 146.dp
    }
    val shape = RoundedCornerShape(13.dp)
    val go: ((String) -> Unit)? = if (floating) null else { key ->
        if (block == EditBlock.MESSAGE && blockOf(key) == EditBlock.MESSAGE) editor.user = key == "user_chat_style"
        else editor.go(blockOf(key), key)
    }
    // 磨砂参数面板本身已有外边距，给四个等宽标签留出实际可用宽度。
    val packagePanel = block == EditBlock.GLASS && editor.region == GlassRegion.PACKAGE_CARDS
    val inset = if (packagePanel && !floating) 0.dp else 16.dp
    val sample = Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 6.dp).height(height)
        .clip(shape).border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f), shape)
    CompositionLocalProvider(LocalSampleJump provides go) {
        val theme = if (block == EditBlock.FONT) frame.theme.withBoolean("use_background_image", false) else frame.theme
        ThemePreviewFrame(theme, sample, frame.name, frame.layout) {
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
                    EditBlock.INPUT -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                        ThemePreviewInput(frame.layout.chatSettingsButtonEndPadding)
                    }
                    EditBlock.GLASS -> key(editor.region) {
                        GlassRegionSample(editor.region, frame)
                    }
                    EditBlock.LAYOUT -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                        ThemeLayoutPreviewContent(frame.layout)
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
                            ThemePreviewFrame(trial.theme, Modifier.fillMaxWidth().height(224.dp).clip(RoundedCornerShape(12.dp)), trial.name, trial.layout) {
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

/** 全局是独立的材质试片；分区直接显示正式组件，不能替用户打开对应的玻璃开关。 */
@Composable
private fun GlassRegionSample(region: GlassRegion, frame: ThemeEditFrame) {
    if (region == GlassRegion.GLOBAL) {
        Box(Modifier.fillMaxWidth().padding(16.dp).height(56.dp).liquidGlass(
            isLiquidGlassSupported(), RoundedCornerShape(13.dp), MaterialTheme.colorScheme.primaryContainer, region = region),
            contentAlignment = Alignment.Center) { Text(stringResource(R.string.glass_preview)) }
        return
    }
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxWidth().verticalScroll(scroll)) {
        when (region) {
            GlassRegion.SIDEBAR, GlassRegion.SIDEBAR_BUTTONS, GlassRegion.CONVERSATION_LIST -> {
                SidebarScene()
                if (region == GlassRegion.CONVERSATION_LIST) LaunchedEffect(scroll) {
                    snapshotFlow { scroll.maxValue }.collect { max ->
                        if (max != Int.MAX_VALUE) scroll.scrollTo(max / 2)
                    }
                }
            }
            GlassRegion.PACKAGE_CARDS, GlassRegion.SETTINGS_CARDS -> SettingsScene(only = region)
            GlassRegion.INPUT -> ThemePreviewInput(frame.layout.chatSettingsButtonEndPadding)
            GlassRegion.USER_MESSAGE, GlassRegion.AI_MESSAGE -> Box(Modifier.padding(8.dp)) {
                ThemePreviewMessage(user = region == GlassRegion.USER_MESSAGE, details = false)
            }
            GlassRegion.GLOBAL -> Unit
        }
    }
}

@Composable
internal fun SidebarScene() {
    // 真实侧栏含带权重的历史列表。分界两侧由外层滚动，列表始终收到有限的高度。
    ReadOnlySample("navigation_drawer_water_glass", stringResource(R.string.theme_area_navigation),
        Modifier.widthIn(max = 360.dp).fillMaxWidth().height(568.dp),
        actions = listOf(
            "navigation_drawer_button_liquid_glass" to stringResource(R.string.theme_area_navigation_item),
            "glass_conversation_list" to stringResource(R.string.theme_workbench_example_conversation),
        ),
    ) { NativeSidebarSample("Operit") }
}

@Composable
internal fun SettingsScene(only: GlassRegion? = null) {
    val inset = if (only == GlassRegion.PACKAGE_CARDS) 0.dp else 16.dp
    Column(Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 8.dp)) {
        if (only != GlassRegion.PACKAGE_CARDS) ReadOnlySample("glass_settings_cards", stringResource(R.string.theme_area_settings_card)) {
            PersonalizationSettings({}, {})
        }
        if (only != GlassRegion.SETTINGS_CARDS) ReadOnlySample("glass_package_cards", stringResource(R.string.glass_package_cards), actions = listOf(
            "package_market_button_color" to stringResource(R.string.glass_market_button_color),
            "package_add_button_color" to stringResource(R.string.glass_add_button_color),
        )) {
            PackageManagerSample()
        }
    }
}

/** 顶栏只展示操作位置，不向宿主注册导航、搜索或菜单，也不读取已安装插件。 */
@Composable
private fun PackageManagerSample() {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(hubIcon("menu"), null, Modifier.size(19.dp), tint = colors.onSurface)
            Text(stringResource(R.string.nav_packages), Modifier.weight(1f),
                color = colors.onSurface, style = MaterialTheme.typography.titleMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            PackageMarketButton(Modifier.previewTarget("package_market_button_color")) {}
            Icon(hubIcon("search"), null, Modifier.size(19.dp), tint = colors.onSurface)
            Icon(hubIcon("ellipsis-vertical"), null, Modifier.size(19.dp), tint = colors.onSurface)
        }
        PackageManagerTabs(PackageTab.PLUGINS) {}
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            HubHeader(
                title = R.string.installed, count = 8, enabled = 5,
                action = R.string.package_add_dialog_title_plugin,
                actionModifier = Modifier.previewTarget("package_add_button_color"),
            ) {}
            HubDivider()
            PluginListRow(
                title = "Operit", logoPainter = null, isEnabled = true,
                glassEnabled = rememberGlassAppearance(GlassRegion.PACKAGE_CARDS).packageCards,
                onClick = {},
                version = {
                    Text(stringResource(R.string.builtin), style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                actions = { ExtensionSwitch(checked = true, onCheckedChange = {}, hapticsEnabled = false) },
            )
        }
    }
}

@Composable
private fun SceneFrame(frame: ThemeEditFrame, scene: ThemeScene, modifier: Modifier, scroll: ScrollState,
                       play: Boolean, onJump: ((String) -> Unit)?) {
    CompositionLocalProvider(LocalSampleJump provides onJump) {
        ThemePreviewFrame(frame.theme, modifier, frame.name, frame.layout, playVideo = play) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                when (scene) {
                    ThemeScene.CHAT -> ThemeLayoutPreviewContent(frame.layout)
                    ThemeScene.SIDE -> SidebarScene()
                    ThemeScene.SETTINGS -> SettingsScene()
                }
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
