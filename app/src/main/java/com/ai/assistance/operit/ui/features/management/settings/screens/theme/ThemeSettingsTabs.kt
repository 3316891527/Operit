package com.ai.assistance.operit.ui.features.management.settings.screens.theme

import com.ai.assistance.operit.ui.components.slider.LocalSliderGestureObserver
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.ui.common.dialogs.AppFullscreenDialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.glass.GlassRegion
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.layout.ThemeLayoutTab
import com.ai.assistance.operit.ui.features.management.settings.screens.theme.workbench.*
import com.ai.assistance.operit.ui.features.management.settings.sections.ThemeSettingsBackgroundSection
import com.ai.assistance.operit.ui.theme.LocalThemePreferenceSnapshot
import com.ai.assistance.operit.ui.theme.resolveThemeColorScheme
import com.ai.assistance.operit.ui.theme.script.ThemeScriptAlertDialog as AlertDialog
import com.ai.assistance.operit.ui.theme.script.ThemeScriptButton as Button
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton as IconButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.components.textfield.OKTextField
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

private enum class Panel { MORE, RESET, DISCARD, CHANGES, HISTORY, TRIAL, PREVIEW }

@Composable
internal fun InlineThemeSettings(
    shared: ThemeSettingsShared,
    searching: Boolean,
    onSearch: (Boolean) -> Unit,
    saving: Boolean,
    onSave: () -> Unit,
    allowCopy: Boolean,
    onCopy: () -> Unit,
    onLanguage: (String) -> Unit,
    target: @Composable () -> Unit,
) {
    val session = shared.editorSession
    val editor = remember(session) { InlineEditor(session) }
    val steps by session.steps.collectAsState()
    val baseline by session.baseline.collectAsState()
    val frame = steps.current
    val diff = remember(frame, baseline) { frame.differences(baseline) }
    val dirty = remember(diff) { diff.map { blockOf(it).chapter }.toSet() }
    val snapshot = LocalThemePreferenceSnapshot.current.copy(values = frame.theme)
    val config = LocalConfiguration.current
    val colors = remember(snapshot, config) { resolveThemeColorScheme(shared.context, snapshot) }
    val index = remember(config, shared.context) { ThemeChangeIndex(shared.context) }
    val list = rememberLazyListState()
    val filtered = rememberLazyListState()
    val focus = LocalFocusManager.current
    var query by remember { mutableStateOf("") }
    var panel by remember { mutableStateOf<Panel?>(null) }
    var quick by remember { mutableStateOf(false) }
    val all = remember { EditBlock.values().toList() }
    val results = remember(index, query) { index.search(query) }
    val matches = remember(index, query) { results.associateWith { index.match(it, query) } }
    val blocks = if (searching) results else all
    val active by remember(list) { derivedStateOf {
        if (list.layoutInfo.totalItemsCount > 0 && !list.canScrollForward && list.canScrollBackward) Chapter.LAYOUT
        else all[list.firstVisibleItemIndex.coerceIn(all.indices)].chapter
    } }
    val scene = if (active != Chapter.GLASS) ThemeScene.CHAT else when (editor.region) {
        GlassRegion.SIDEBAR, GlassRegion.SIDEBAR_BUTTONS, GlassRegion.CONVERSATION_LIST -> ThemeScene.SIDE
        GlassRegion.PACKAGE_CARDS, GlassRegion.SETTINGS_CARDS -> ThemeScene.SETTINGS
        else -> ThemeScene.CHAT
    }
    val background = rememberThemeSettingsBackgroundRuntime(shared.context, shared.scope, session)
    val chat = rememberInlineChatRuntime(shared)
    val font = rememberGlobalFontPicker(shared.context, shared)
    val bubbleFont = rememberBubbleFontPicker(shared)
    fun search(enable: Boolean) {
        focus.clearFocus()
        query = ""
        onSearch(enable)
    }
    BackHandler(enabled = searching && panel == null) { search(false) }
    LaunchedEffect(searching, query) {
        if (searching) {
            if (results.isNotEmpty()) filtered.scrollToItem(0)
        } else query = ""
    }
    LaunchedEffect(editor.destination, searching) {
        val request = editor.destination ?: return@LaunchedEffect
        if (searching) { search(false); return@LaunchedEffect }
        focus.clearFocus()
        list.scrollToItem(request.block.ordinal)
        if (request.key.isNotEmpty()) {
            // 高级图片参数在章节进入组合后展开，等待布局完成再读取定位器。
            withFrameNanos { }
            if (request.key !in editor.fields) withFrameNanos { }
            val area = androidx.compose.ui.geometry.Rect(0f, 0f, 1f, editor.viewport.height * .48f)
            editor.fields[request.key]?.bringIntoView(area)
        }
        editor.destination = null
    }
    CompositionLocalProvider(LocalInlineEditor provides editor, LocalThemeFieldEditor provides editor,
        LocalSliderGestureObserver provides rememberThemeSliderObserver(editor),
        LocalThemePreferenceSnapshot provides snapshot, LocalInlineSection provides true) {
        MaterialTheme(colorScheme = colors) {
            val cardColors = CardDefaults.cardColors(containerColor = colors.surface)
            Surface(Modifier.fillMaxSize(), color = colors.surface) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val wide = maxWidth >= 1050.dp && !searching
                    val rail = maxWidth >= 760.dp && !searching
                    Column(Modifier.fillMaxSize()) {
                        ThemeToolbar(searching, query, { query = it }, ::search, target,
                            onMore = { if (!saving) panel = Panel.MORE }, onView = { panel = Panel.PREVIEW },
                            onQuick = { quick = it })
                        HorizontalDivider(color = colors.outlineVariant.copy(alpha = .45f))
                        Row(Modifier.fillMaxSize()) {
                            if (rail) ChapterRail(active, dirty, editor)
                            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                                if (!rail && !searching) ChapterTabs(active, dirty, editor)
                                Box(Modifier.widthIn(max = 730.dp).fillMaxWidth().weight(1f)
                                    .onGloballyPositioned { editor.viewport = it.boundsInWindow() }) {
                                    if (blocks.isEmpty()) Text(stringResource(R.string.theme_target_no_matches),
                                        Modifier.align(Alignment.Center), color = colors.onSurfaceVariant)
                                    val state = if (searching) filtered else list
                                    key(searching) {
                                        LazyColumn(Modifier.fillMaxSize(), state = state,
                                            contentPadding = PaddingValues(bottom = 34.dp)) {
                                            items(blocks, key = { it.name }) { block ->
                                                CompositionLocalProvider(
                                                    LocalSliderGestureObserver provides rememberThemeSliderObserver(editor, block),
                                                ) {
                                                    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                                                        ChapterHeading(block, searching, editor, matches[block].orEmpty()) { panel = Panel.TRIAL }
                                                        if (block in listOf(EditBlock.FONT, EditBlock.MESSAGE, EditBlock.INFO, EditBlock.INPUT, EditBlock.LAYOUT)) {
                                                            ThemeSampleAnchor(block) { InlineSample(editor, block, frame) }
                                                        }
                                                        when (block) {
                                                            EditBlock.LOOK -> ThemeAppearanceChapter(shared, cardColors)
                                                            EditBlock.BACKGROUND -> ThemeSettingsBackgroundSection(session, background)
                                                            EditBlock.FONT -> ThemeFontChapter(shared, font, cardColors, !saving, onLanguage)
                                                            EditBlock.MESSAGE -> ThemeMessageChapter(chat, bubbleFont, editor.user,
                                                                { editor.user = it }, shared, cardColors)
                                                            EditBlock.INFO -> ThemeInfoPanel(session)
                                                            EditBlock.IDENTITY -> ThemeIdentityChapter(shared, chat)
                                                            EditBlock.INPUT -> ThemeSettingsInputTab(shared, cardColors)
                                                            EditBlock.GLASS -> ThemeGlassChapter(shared, cardColors, editor.region) { editor.region = it }
                                                            EditBlock.LAYOUT -> ThemeLayoutTab(session)
                                                        }
                                                    }
                                                    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = colors.outlineVariant.copy(alpha = .55f))
                                                }
                                            }
                                        }
                                    }
                                    val sample = editor.floating
                                    if (sample != null && !wide && panel == null) {
                                        Surface(Modifier.align(if (sample.above) Alignment.TopCenter else Alignment.BottomCenter)
                                            .fillMaxWidth().fillMaxHeight(.42f).padding(10.dp).wrapContentHeight().clearAndSetSemantics {},
                                            shape = RoundedCornerShape(16.dp), shadowElevation = 9.dp) {
                                            InlineSample(editor, sample.block, frame, floating = true)
                                        }
                                    }
                                }
                                if (diff.isNotEmpty() || steps.canUndo || steps.canRedo || saving) {
                                    ThemeDock(diff, steps, saving, onSave, { panel = Panel.CHANGES }, { panel = Panel.HISTORY }, session::jumpTo)
                                }
                            }
                            if (wide) {
                                VerticalDivider()
                                ThemeReview(editor, Modifier.width(350.dp).fillMaxHeight().padding(10.dp), false, false, scene) {}
                            }
                        }
                    }
                    // 长按不打开新窗口，保留最初接收指针的按钮直到松手或取消。
                    if (quick) ThemeReview(editor, Modifier.fillMaxSize().clearAndSetSemantics {}, true, true, scene) {}
                }
            }
            val close = { panel = null }
            when (panel) {
                Panel.PREVIEW -> AppFullscreenDialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                    ThemeReview(editor, Modifier.fillMaxSize().systemBarsPadding(), false, true, scene, close)
                }
                Panel.TRIAL -> PairTrial(session, close)
                Panel.CHANGES, Panel.HISTORY -> ThemeChangeSheet(editor, index, panel == Panel.HISTORY, close)
                Panel.MORE -> ThemeWorkbenchDialog(stringResource(R.string.theme_workbench_more), close) {
                    ThemeWorkbenchRow(stringResource(R.string.inline_records)) { panel = Panel.CHANGES }
                    if (allowCopy) ThemeWorkbenchRow(stringResource(R.string.theme_apply_to_all_character_cards), enabled = !saving) { close(); onCopy() }
                    ThemeWorkbenchRow(stringResource(R.string.theme_reset), enabled = !saving) { panel = Panel.RESET }
                    ThemeWorkbenchRow(stringResource(R.string.theme_workbench_discard), enabled = !saving && diff.isNotEmpty()) { panel = Panel.DISCARD }
                }
                Panel.RESET, Panel.DISCARD -> {
                    val reset = panel == Panel.RESET
                    AlertDialog(onDismissRequest = close,
                        title = { Text(stringResource(if (reset) R.string.theme_reset else R.string.theme_workbench_discard)) },
                        text = { Text(stringResource(if (reset) R.string.theme_layout_theme_reset_message else R.string.inline_discard_hint)) },
                        confirmButton = { TextButton(enabled = !saving, onClick = {
                            if (reset) session.reset() else session.discard()
                            close()
                        }) { Text(stringResource(R.string.confirm_action)) } },
                        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.cancel_action)) } },
                    )
                }
                null -> Unit
            }
        }
    }
}

@Composable
private fun ThemeToolbar(searching: Boolean, query: String, onQuery: (String) -> Unit, search: (Boolean) -> Unit,
                         target: @Composable () -> Unit, onMore: () -> Unit, onView: () -> Unit, onQuick: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(start = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (searching) {
            val request = remember { FocusRequester() }
            LaunchedEffect(request) { request.requestFocus() }
            OKTextField(value = query, onValueChange = onQuery, modifier = Modifier.weight(1f).focusRequester(request),
                placeholder = { Text(stringResource(R.string.inline_search)) }, singleLine = true, shape = RoundedCornerShape(15.dp))
            IconButton(onClick = { search(false) }) { Icon(Icons.Default.Close, stringResource(R.string.close)) }
        } else {
            Box(Modifier.weight(1f)) { target() }
            IconButton(onClick = { search(true) }) { Icon(Icons.Default.Search, stringResource(R.string.inline_search)) }
            val label = stringResource(R.string.theme_workbench_full_preview)
            val peek by rememberUpdatedState(onQuick)
            val preview by rememberUpdatedState(onView)
            Box(Modifier.size(48.dp).semantics {
                role = Role.Button
                contentDescription = label
                onClick { preview(); true }
                onLongClick { preview(); true }
            }.pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    try {
                        val released = withTimeoutOrNull(315L) {
                            val up = waitForUpOrCancellation()
                            up?.consume()
                            up != null
                        }
                        when (released) {
                            true -> preview()
                            null -> {
                                peek(true)
                                waitForUpOrCancellation()?.consume()
                            }
                            false -> Unit
                        }
                    } finally { peek(false) }
                }
            }, contentAlignment = Alignment.Center) { Icon(Icons.Default.Visibility, null) }
            IconButton(onClick = onMore) { Icon(Icons.Default.MoreHoriz, stringResource(R.string.theme_workbench_more)) }
        }
    }
}

@Composable
private fun ChapterHeading(block: EditBlock, searching: Boolean, editor: InlineEditor, match: String, trial: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(block.title), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        when {
            searching -> TextButton(onClick = { editor.go(block, match) }) { Text(stringResource(R.string.inline_locate)) }
            block == EditBlock.LOOK -> TextButton(onClick = trial) { Text(stringResource(R.string.inline_trial)) }
            block == EditBlock.MESSAGE -> TextButton(onClick = { editor.go(EditBlock.INFO) }) {
                Text(stringResource(R.string.theme_workbench_message_information))
            }
            block == EditBlock.FONT -> TextButton(onClick = { editor.go(EditBlock.LAYOUT) }) {
                Text(stringResource(R.string.theme_layout_tab))
            }
        }
    }
}

@Composable
private fun ChapterButton(chapter: Chapter, active: Boolean, dirty: Boolean, rail: Boolean, editor: InlineEditor, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val label = stringResource(if (rail) chapter.title else chapter.label)
    val pending = stringResource(R.string.theme_workbench_unsaved)
    Box(modifier.heightIn(min = 44.dp).background(if (rail && active) colors.primary.copy(alpha = .1f) else Color.Transparent,
        RoundedCornerShape(10.dp)).semantics { if (dirty) stateDescription = pending }
        .selectable(active, role = Role.Tab) { editor.go(EditBlock.values().first { it.chapter == chapter }) },
        contentAlignment = if (rail) Alignment.CenterStart else Alignment.Center) {
        Text(label, Modifier.padding(horizontal = if (rail) 12.dp else 3.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelMedium, color = if (active) colors.primary else colors.onSurfaceVariant,
            maxLines = if (rail) 2 else 1, overflow = TextOverflow.Ellipsis)
        if (dirty) Box(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 3.dp).size(5.dp).background(colors.primary, CircleShape))
        if (!rail && active) Box(Modifier.align(Alignment.BottomCenter).size(23.dp, 3.dp).background(colors.primary, CircleShape))
    }
}

@Composable
private fun ChapterTabs(active: Chapter, dirty: Set<Chapter>, editor: InlineEditor) {
    val entries = Chapter.values().toList()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val labels = entries.map { stringResource(it.label) }
    val style = MaterialTheme.typography.labelMedium
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val longest = remember(labels, style, density, measurer) {
        labels.maxOf { measurer.measure(it, style = style).size.width }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth / entries.size >= with(density) { longest.toDp() } + 10.dp) {
            Row(Modifier.fillMaxWidth()) {
                entries.forEach { chapter -> ChapterButton(chapter, active == chapter, chapter in dirty, false, editor, Modifier.weight(1f)) }
            }
        } else {
            val strip = rememberLazyListState()
            LaunchedEffect(active) {
                if (strip.layoutInfo.visibleItemsInfo.none { it.index == active.ordinal && it.offset >= 0 &&
                        it.offset + it.size <= strip.layoutInfo.viewportEndOffset }) strip.animateScrollToItem((active.ordinal - 1).coerceAtLeast(0))
            }
            LazyRow(Modifier.fillMaxWidth(), state = strip) {
                items(entries) { chapter -> ChapterButton(chapter, active == chapter, chapter in dirty, false, editor,
                    Modifier.widthIn(min = 48.dp).padding(horizontal = 5.dp)) }
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
}

@Composable
private fun ChapterRail(active: Chapter, dirty: Set<Chapter>, editor: InlineEditor) {
    val state = rememberLazyListState()
    LaunchedEffect(active) {
        if (state.layoutInfo.visibleItemsInfo.none { it.index == active.ordinal }) state.animateScrollToItem(active.ordinal)
    }
    LazyColumn(Modifier.width(174.dp).fillMaxHeight(), state = state, contentPadding = PaddingValues(10.dp)) {
        items(Chapter.values().toList()) { chapter -> ChapterButton(chapter, active == chapter, chapter in dirty, true, editor, Modifier.fillMaxWidth()) }
    }
    VerticalDivider()
}

@Composable
private fun ThemeDock(diff: Set<String>, steps: ThemeSteps, saving: Boolean, save: () -> Unit,
                      changes: () -> Unit, history: () -> Unit, jump: (Int) -> Unit) {
    val global = diff.any { it == THEME_USER_NAME || it in layoutKeys }
    val compact = LocalConfiguration.current.screenWidthDp < 370 || LocalConfiguration.current.fontScale > 1.2f
    Surface(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
        shape = RoundedCornerShape(17.dp), color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 4.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(enabled = !saving, onClick = changes).padding(horizontal = 6.dp, vertical = 5.dp)) {
                Text(if (diff.isEmpty()) stringResource(R.string.theme_workbench_saved) else stringResource(R.string.inline_changes, diff.size),
                    style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (global) Text(stringResource(R.string.inline_global), color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!compact) IconButton(onClick = history, enabled = !saving, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Default.History, stringResource(R.string.inline_history), Modifier.size(19.dp))
            }
            IconButton(onClick = { jump(steps.index - 1) }, enabled = steps.canUndo && !saving, modifier = Modifier.size(40.dp)) {
                Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.undo), Modifier.size(19.dp))
            }
            IconButton(onClick = { jump(steps.index + 1) }, enabled = steps.canRedo && !saving, modifier = Modifier.size(40.dp)) {
                Icon(Icons.AutoMirrored.Filled.Redo, stringResource(R.string.redo), Modifier.size(19.dp))
            }
            Button(modifier = Modifier.widthIn(max = if (compact) 104.dp else 148.dp), onClick = save, enabled = diff.isNotEmpty() && !saving, shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp)) {
                if (saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Text(stringResource(R.string.save_action), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
