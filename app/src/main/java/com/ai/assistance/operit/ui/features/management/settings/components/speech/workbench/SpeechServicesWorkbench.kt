package com.ai.assistance.operit.ui.features.management.settings.components.speech.workbench

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.speech.stt.SttServiceFactory.SpeechServiceType
import com.ai.assistance.operit.api.speech.tts.TtsServiceFactory.VoiceServiceType
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences
import com.ai.assistance.operit.ui.features.management.settings.components.speech.WakeSettingsSection
import com.ai.assistance.operit.ui.main.LocalTopBarActions
import com.ai.assistance.operit.ui.main.LocalTopBarTitleContent
import com.ai.assistance.operit.ui.main.TopBarTitleContent
import com.ai.assistance.operit.ui.main.components.LocalAppBarContentColor
import com.ai.assistance.operit.ui.main.components.LocalIsCurrentScreen
import com.ai.assistance.operit.ui.main.components.LocalSetScreenSoftInputMode
import com.ai.assistance.operit.ui.main.components.LocalSetUseScreenImePadding
import com.ai.assistance.operit.ui.main.navigation.RegisterRouteBackGuard
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton as IconButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 仅当前路由申请窗口策略。外层已扣除导航栏和键盘，列表内不再预留第二块空间。 */
@Composable
internal fun SpeechWorkbenchImePolicy() {
    if (!LocalIsCurrentScreen.current) return
    val setMode = LocalSetScreenSoftInputMode.current
    val setImePadding = LocalSetUseScreenImePadding.current
    SideEffect {
        setMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        setImePadding(true)
    }
}

@Composable
fun SpeechServicesWorkbench(initialTabIndex: Int) {
    SpeechWorkbenchImePolicy()
    val context = LocalContext.current
    val prefs = remember { SpeechServiceProfilesPreferences(context.applicationContext) }
    val readers by prefs.ttsProfilesFlow.collectAsState(initial = emptyList())
    val listeners by prefs.sttProfilesFlow.collectAsState(initial = emptyList())
    val readId by prefs.currentTtsProfileIdFlow.collectAsState(initial = "")
    val listenId by prefs.currentSttProfileIdFlow.collectAsState(initial = "")
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableIntStateOf(initialTabIndex.coerceIn(0, 2)) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    // 连接信息只保存在内存中，不将密钥写进 Activity 的保存状态。
    var staged by remember { mutableStateOf<SpeechForm?>(null) }
    var panel by remember { mutableStateOf<SpeechPanel?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val tts = tab == 0
    val activeId = if (tts) readId else listenId
    val target = selected ?: activeId
    val source: SpeechForm? = remember(readers, listeners, tts, target) {
        if (tts) readers.find { it.id == target }?.let { SpeechForm.Read(TtsProfileDraft(it)) }
        else listeners.find { it.id == target }?.let { SpeechForm.Listen(it) }
    }
    val locale = LocalConfiguration.current
    val readEntries = remember(readers, locale) { readers.map { it.entry(context) } }
    val listenEntries = remember(listeners, locale) { listeners.map { it.entry(context) } }
    val entries = if (tts) readEntries else listenEntries
    val current = entries.firstOrNull { it.id == activeId }
    if (source == null || current == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        LaunchedEffect(selected, entries, busy) {
            if (!busy && selected != null && entries.isNotEmpty() && entries.none { it.id == selected }) selected = null
        }
        return
    }
    val editor = remember(tts, target) {
        SpeechProfileEditorState<SpeechForm, SpeechForm>(source, source, acceptExternal = { saved, incoming -> incoming.updated >= saved.updated }) {
            it.update(prefs)
        }
    }
    LaunchedEffect(source, editor.pending, editor.saving) { editor.syncExternal(source) { it } }
    PersistSpeechDraft(editor)
    val form = staged ?: editor.draft
    val detail = selected != null || staged != null
    val added = entries.map { it.type }.toSet()
    val error = failure ?: editor.error
    val names = entries.map { it.name }
    val invalidName = when {
        form.name.isBlank() -> stringResource(R.string.sv_required)
        entries.any { it.id != form.id && it.name == form.name.trim() } -> stringResource(R.string.sv_duplicate)
        else -> null
    }
    fun show(next: SpeechPanel?) { if (!busy) { failure = null; panel = next } }
    fun perform(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        failure = null
        scope.launch {
            try {
                if (editor.save()) action()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (exception: Exception) {
                AppLogger.e("SpeechServicesWorkbench", "语音档案操作失败", exception)
                failure = exception.localizedMessage ?: exception.javaClass.simpleName
            } finally { busy = false }
        }
    }
    fun back() {
        if (busy) return
        if (staged != null) { show(SpeechPanel.Discard); return }
        perform { selected = null }
    }
    fun change(value: SpeechForm) {
        if (busy) return
        failure = null
        when {
            staged != null -> staged = value
            value.type != form.type || (form.ready() && !value.ready()) -> perform { staged = value }
            else -> editor.draft = value
        }
    }
    fun open(entry: SpeechEntry) = perform {
        panel = null
        tab = if (entry.tts) 0 else 1
        selected = entry.id
    }
    suspend fun activate(id: String) {
        if (id == activeId) return
        val candidate: SpeechForm = when {
            id == editor.draft.id -> editor.draft
            tts -> SpeechForm.Read(TtsProfileDraft(readers.first { it.id == id }))
            else -> SpeechForm.Listen(listeners.first { it.id == id })
        }
        require(candidate.ready()) { context.getString(R.string.sv_incomplete) }
        if (tts) prefs.selectTtsProfile(id) else prefs.selectSttProfile(id)
        resetSpeechEngine(tts)
    }
    SpeechNavigation(detail, staged != null, busy, ::back, ::show)
    RegisterRouteBackGuard {
        when {
            busy -> false
            staged != null -> { show(SpeechPanel.Discard); false }
            else -> editor.save()
        }
    }
    val homeScroll = rememberScrollState()
    val inset = if (LocalConfiguration.current.screenWidthDp <= 375) 18.dp else 23.dp
    CompositionLocalProvider(LocalSpeechDialogs provides true) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val body = Modifier.widthIn(max = 570.dp).fillMaxSize()
            Column(body) {
                if (error != null) Text(stringResource(R.string.speech_workbench_save_error, error),
                    Modifier.padding(horizontal = inset, vertical = 8.dp), color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (!detail) {
                    Column(Modifier.fillMaxSize().verticalScroll(homeScroll).padding(horizontal = inset).padding(top = 14.dp, bottom = 48.dp)) {
                        SpeechHomeHeader(tab, !busy, { next -> perform { tab = next; homeScroll.scrollTo(0) } }, { show(SpeechPanel.New) })
                        if (tab == 2) WakeSettingsSection(Modifier.padding(top = 16.dp))
                        else key(tab, activeId) {
                            SpeechHome(current, entries, form, ::open, { show(SpeechPanel.Switch) }, { show(SpeechPanel.New) }, ::change)
                        }
                    }
                } else key(tts, form.id, staged != null) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = inset).padding(top = 14.dp, bottom = 48.dp)) {
                        SpeechDetails(form, added, form.id == activeId, staged != null && selected != null, form.type != editor.draft.type,
                            busy, editor.pending, invalidName, { perform { activate(form.id) } }, ::change) { makeCurrent ->
                            perform {
                                val confirmed = form.renamed(form.name.trim())
                                if (form.id.isEmpty()) {
                                    confirmed.insert(prefs, makeCurrent)
                                    staged = null
                                    homeScroll.scrollTo(0)
                                } else {
                                    val updated = confirmed.update(prefs)
                                    editor.syncExternal(updated) { it }
                                    staged = null
                                }
                            }
                        }
                    }
                }
            }
        }
        val dismiss = { show(null) }
        when (panel) {
            SpeechPanel.New -> SpeechProviderPicker(tts, added, onDismiss = dismiss) { type ->
                val title = if (tts) VoiceServiceType.valueOf(type).titleRes() else SpeechServiceType.valueOf(type).titleRes()
                perform {
                    staged = newSpeechForm(tts, type, uniqueSpeechName(context.getString(title), names))
                    panel = null
                }
            }
            SpeechPanel.Search -> SpeechSearch(readEntries, listenEntries, dismiss, ::open)
            SpeechPanel.Switch -> SpeechSwitch(entries, activeId, busy, error, dismiss,
                { show(SpeechPanel.New) }) { id -> perform { activate(id); panel = null } }
            SpeechPanel.Manage -> SpeechManage(form, entries.size > 1, dismiss, ::show)
            SpeechPanel.Copy, SpeechPanel.Rename -> {
                val copy = panel == SpeechPanel.Copy
                SpeechName(if (copy) uniqueSpeechName(context.getString(R.string.speech_workbench_copy_name, form.name), names) else form.name,
                    copy, entries.filter { copy || it.id != form.id }.map { it.name }, busy, error, dismiss) { name ->
                    perform {
                        val renamed = editor.draft.renamed(name)
                        if (copy) selected = renamed.insert(prefs, activate = false)
                        else {
                            editor.draft = renamed
                            if (!editor.save()) return@perform
                        }
                        panel = null
                    }
                }
            }
            SpeechPanel.Delete -> SpeechDelete(form, entries, activeId, busy, error, dismiss) { replacement ->
                perform {
                    if (form.id == activeId) activate(checkNotNull(replacement))
                    if (tts) prefs.deleteTtsProfile(form.id) else prefs.deleteSttProfile(form.id)
                    selected = null
                    panel = null
                }
            }
            SpeechPanel.Discard -> SpeechWorkbenchSheet(stringResource(R.string.sv_discard), dismiss) {
                Text(stringResource(R.string.sv_discard_hint), color = MaterialTheme.colorScheme.onSurface)
                SpeechActions(dismiss, !busy, { staged = null; panel = null }, R.string.sv_drop)
            }
            null -> Unit
        }
    }
}

@Composable
private fun SpeechNavigation(detail: Boolean, staged: Boolean, busy: Boolean, back: () -> Unit, show: (SpeechPanel?) -> Unit) {
    val current = LocalIsCurrentScreen.current
    val color = LocalAppBarContentColor.current
    val setTitle = LocalTopBarTitleContent.current
    val setActions = LocalTopBarActions.current
    val navigate by rememberUpdatedState(back)
    val display by rememberUpdatedState(show)
    val enabled by rememberUpdatedState(!busy)
    val crumb = stringResource(if (detail) R.string.sv_title else R.string.settings)
    BackHandler(current && detail) { navigate() }
    LaunchedEffect(current, color, crumb, detail, staged) {
        if (current) {
            setTitle(TopBarTitleContent {
                Text(crumb, color = color, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }.apply { onNavigateUp = if (detail) ({ navigate() }) else null })
            setActions {
                if (!staged) IconButton(enabled = enabled, onClick = { display(if (detail) SpeechPanel.Manage else SpeechPanel.Search) }) {
                    Icon(if (detail) Icons.Default.MoreHoriz else Icons.Default.Search,
                        stringResource(if (detail) R.string.sv_manage else R.string.sv_search), tint = color)
                }
            }
        }
    }
}

@OptIn(FlowPreview::class)
@Composable
private fun <D, P> PersistSpeechDraft(state: SpeechProfileEditorState<D, P>) {
    LaunchedEffect(state) {
        try {
            snapshotFlow { state.draft }.debounce(350).collect { state.save() }
        } finally {
            // 离页和切换档案取消防抖时，最后一次有效输入仍写入它所属的档案。
            withContext(NonCancellable) { state.save() }
        }
    }
}
