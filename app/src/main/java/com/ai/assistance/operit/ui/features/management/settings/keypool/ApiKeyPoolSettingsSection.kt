package com.ai.assistance.operit.ui.features.management.settings.keypool

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.keypool.ApiKeyAvailabilityStatus
import com.ai.assistance.operit.api.chat.keypool.ApiKeyCooldownStore
import com.ai.assistance.operit.api.chat.keypool.ApiKeyInfo
import com.ai.assistance.operit.api.chat.keypool.ApiKeyPoolAvailabilityTester
import com.ai.assistance.operit.data.config.model.ApiProviderType
import com.ai.assistance.operit.data.config.model.ModelConfigData
import com.ai.assistance.operit.data.preferences.ModelConfigManager
import com.ai.assistance.operit.ui.common.oktoast.OKToast
import com.ai.assistance.operit.ui.features.management.settings.ModelConfigSaveCoordinator
import com.ai.assistance.operit.ui.features.management.settings.model.WorkspaceProperty
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val MAX_EDITABLE_KEYS = 20

internal sealed interface KeyScreen {
    data object Home : KeyScreen
    data object Menu : KeyScreen
    data object Info : KeyScreen
    data object Import : KeyScreen
    data object ImportPreview : KeyScreen
    data object ClearMarks : KeyScreen
    data class Actions(val id: String) : KeyScreen
    data class Editor(val id: String?) : KeyScreen
    data class Order(val id: String) : KeyScreen
    data class Select(val mode: ApiKeyPoolSelectionMode) : KeyScreen
    data class Delete(val ids: Set<String>) : KeyScreen
    data class Export(val keys: List<ApiKeyInfo>) : KeyScreen
}

/** 草稿只存在于当前弹层；不得注册到外层自动保存。 */
private class KeyEditorSession(val source: ModelConfigData) {
    val original = source.apiKeys
    var keys by mutableStateOf(original)
    var screen by mutableStateOf<KeyScreen>(KeyScreen.Home)
    var filter by mutableStateOf("")
    var clearCooldowns by mutableStateOf(false)
    var imported by mutableStateOf(emptyList<ApiKeyInfo>())
    var importing by mutableStateOf(false)
    var saving by mutableStateOf(false)
    var testStarting by mutableStateOf(false)
    var showTestProgress by mutableStateOf(false)
    var testGeneration = 0
}

@Composable
fun ApiKeyPoolSettingsSection(
    config: ModelConfigData,
    configManager: ModelConfigManager,
    saveCoordinator: ModelConfigSaveCoordinator,
    keyAvailabilityTester: ApiKeyPoolAvailabilityTester,
) {
    val context = LocalContext.current
    val usesApiKeys = ApiProviderType.fromProviderTypeId(config.apiProviderTypeId) !in setOf(
        ApiProviderType.OPENAI_CODEX, ApiProviderType.ANTIGRAVITY, ApiProviderType.MNN, ApiProviderType.LLAMA_CPP,
    )
    var session by remember(config.id, config.apiProviderTypeId) { mutableStateOf<KeyEditorSession?>(null) }
    var importOwner by remember(config.id) { mutableStateOf<KeyEditorSession?>(null) }
    var exportKeys by remember(config.id) { mutableStateOf(emptyList<ApiKeyInfo>()) }
    val scope = rememberCoroutineScope()

    DisposableEffect(config.id, config.apiProviderTypeId, keyAvailabilityTester) {
        onDispose { keyAvailabilityTester.pause() }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val owner = importOwner
        importOwner = null
        if (uri != null && owner != null && session === owner && owner.screen == KeyScreen.Import) {
            owner.importing = true
            scope.launch {
                try {
                    val keys = withContext(Dispatchers.IO) {
                        val ioScope = currentCoroutineContext()
                        checkNotNull(context.contentResolver.openInputStream(uri)).bufferedReader().useLines { lines ->
                            lines.map { line ->
                                ioScope.ensureActive()
                                line.trim()
                            }.filter(String::isNotEmpty).map { secret ->
                                ApiKeyInfo(id = UUID.randomUUID().toString(), key = secret)
                            }.toList()
                        }
                    }
                    if (session === owner && owner.screen == KeyScreen.Import) {
                        if (keys.isEmpty()) {
                            OKToast.warning(context, context.getString(R.string.no_valid_keys_found)).show()
                        } else {
                            owner.imported = keys
                            owner.screen = KeyScreen.ImportPreview
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (session === owner) OKToast.error(context, context.getString(R.string.batch_import_failed)).show()
                } finally {
                    owner.importing = false
                }
            }
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val keys = exportKeys
        exportKeys = emptyList()
        if (uri != null && keys.isNotEmpty()) {
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val ioScope = currentCoroutineContext()
                        checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use { writer ->
                            keys.forEachIndexed { index, key ->
                                ioScope.ensureActive()
                                if (index > 0) writer.newLine()
                                writer.write(key.key)
                            }
                        }
                    }
                    OKToast.success(context, context.getString(R.string.exported_keys_count, keys.size)).show()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    OKToast.error(context, context.getString(R.string.export_keys_failed)).show()
                }
            }
        }
    }

    val savedKeys = config.apiKeys
    val summary = when {
        !usesApiKeys -> stringResource(R.string.model_keys_not_applicable)
        savedKeys.isEmpty() -> stringResource(R.string.api_key_pool_add_short)
        savedKeys.size == 1 -> savedKeys.single().let {
            if (it.isEnabled) maskApiKey(it.key) else stringResource(R.string.model_keys_disabled_mask, maskApiKey(it.key))
        }
        else -> stringResource(R.string.model_keys_pool, savedKeys.count { it.isEnabled }, savedKeys.size)
    }
    if (usesApiKeys) {
        WorkspaceProperty(
            label = stringResource(R.string.model_keys_title), value = summary, trailingIcon = Icons.Outlined.Edit,
            onClick = {
                scope.launch {
                    try {
                        saveCoordinator.flushAll(showSuccess = false)
                        val saved = configManager.requireModelConfig(config.id)
                        if (saved.apiProviderTypeId == config.apiProviderTypeId && session == null) {
                            session = KeyEditorSession(saved)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        OKToast.error(context, context.getString(R.string.save_failed)).show()
                    }
                }
            },
        )
    } else {
        ApiKeyNotApplicableRow(value = summary)
        return
    }

    val draft = session ?: return
    val testState by keyAvailabilityTester.state.collectAsState()
    val savedById = remember(draft.original) { draft.original.associateBy { it.id } }
    val cooldownKeys = remember(draft.keys, draft.clearCooldowns) {
        if (draft.clearCooldowns) emptyList() else draft.keys.filter { savedById[it.id]?.key == it.key }
    }
    val cooldowns = rememberApiKeyCooldowns(configId = config.id, keys = cooldownKeys)

    fun pauseTest() {
        draft.testGeneration++
        draft.testStarting = false
        keyAvailabilityTester.pause()
    }
    fun navigate(screen: KeyScreen) {
        pauseTest()
        draft.screen = screen
    }
    fun dismiss() {
        if (draft.saving) return
        pauseTest()
        importOwner = null
        draft.imported = emptyList()
        draft.keys = emptyList()
        session = null
    }
    fun backToList() {
        draft.imported = emptyList()
        navigate(KeyScreen.Home)
    }
    fun changeList(keys: List<ApiKeyInfo>, resetFilter: Boolean = false) {
        pauseTest()
        draft.showTestProgress = false
        draft.keys = keys
        if (resetFilter) draft.filter = ""
        draft.screen = KeyScreen.Home
    }
    fun startOrPauseTest() {
        if (draft.testStarting || testState.running) {
            pauseTest()
            return
        }
        val generation = ++draft.testGeneration
        draft.testStarting = true
        draft.showTestProgress = true
        scope.launch {
            try {
                keyAvailabilityTester.pauseAndJoin()
                val base = configManager.requireKeyEditorSource(draft.source)
                if (session !== draft || draft.testGeneration != generation) return@launch
                if (draft.keys.none { it.isEnabled && it.availabilityStatus == ApiKeyAvailabilityStatus.UNTESTED }) {
                    draft.keys = draft.keys.map { key ->
                        if (key.isEnabled) key.copy(availabilityStatus = ApiKeyAvailabilityStatus.UNTESTED) else key
                    }
                }
                keyAvailabilityTester.startOrResume(
                    context = context, baseConfig = base, apiKeys = draft.keys, concurrency = 5,
                    onPoolUpdated = { keys ->
                        if (session === draft && draft.testGeneration == generation) draft.keys = keys
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (session === draft && draft.testGeneration == generation) {
                    OKToast.error(context, context.getString(R.string.model_keys_test_error)).show()
                }
            } finally {
                if (draft.testGeneration == generation) draft.testStarting = false
            }
        }
    }
    fun applyDraft() {
        if (draft.saving) return
        pauseTest()
        val keys = draft.keys
        if (keys == draft.original && !draft.clearCooldowns) {
            dismiss()
            return
        }
        draft.saving = true
        scope.launch {
            try {
                keyAvailabilityTester.pauseAndJoin()
                if (keys != draft.original) configManager.updateApiKeys(draft.source, keys)
                else configManager.requireKeyEditorSource(draft.source)
                if (draft.clearCooldowns) {
                    ApiKeyCooldownStore.clearConfig(config.id)
                } else {
                    val remainingById = keys.associateBy { it.id }
                    draft.original.filter { remainingById[it.id]?.key != it.key }
                        .forEach { ApiKeyCooldownStore.clear(config.id, it.id) }
                }
                session = null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                OKToast.error(context, context.getString(R.string.save_failed)).show()
            } finally {
                draft.saving = false
            }
        }
    }

    val screen = draft.screen
    when (screen) {
        KeyScreen.Home -> ApiKeyHomeDialog(
            keys = draft.keys, filter = draft.filter, cooldowns = cooldowns,
            saving = draft.saving, started = draft.testStarting, showTestProgress = draft.showTestProgress,
            testState = testState, onFilterChange = { draft.filter = it }, onDismiss = ::dismiss,
            onDone = ::applyDraft, onTest = ::startOrPauseTest, onNavigate = ::navigate,
            onReorder = { fromId, toId -> changeList(draft.keys.moveKey(fromId, toId)) },
        )
        KeyScreen.Menu -> ApiKeyMenuDialog(draft.keys.isNotEmpty(), ::dismiss, ::backToList, ::navigate)
        KeyScreen.Info -> ApiKeyPoolInfoSheet(config.id, draft.keys, cooldowns, ::dismiss, ::backToList)
        KeyScreen.Import -> ApiKeyImportDialog(draft.importing, ::dismiss, ::backToList) {
            if (importOwner == null) {
                importOwner = draft
                importLauncher.launch(arrayOf("text/*"))
            }
        }
        KeyScreen.ImportPreview -> ApiKeyTransferPreview(
            keys = draft.imported, exporting = false, onDismiss = ::dismiss, onBack = ::backToList,
            onConfirm = {
                val imported = draft.imported
                draft.imported = emptyList()
                changeList(draft.keys + imported, resetFilter = true)
            },
        )
        KeyScreen.ClearMarks -> ApiKeyClearMarksDialog(::dismiss, ::backToList) {
            draft.clearCooldowns = true
            changeList(draft.keys.map { it.copy(availabilityStatus = ApiKeyAvailabilityStatus.UNTESTED) })
        }
        is KeyScreen.Actions -> draft.keys.firstOrNull { it.id == screen.id }?.let { key ->
            ApiKeyActionsDialog(key, draft.keys.size > 1, ::dismiss, ::backToList, ::navigate) {
                changeList(draft.keys.map { if (it.id == key.id) it.copy(isEnabled = !it.isEnabled) else it })
            }
        }
        is KeyScreen.Editor -> {
            val entry = draft.keys.firstOrNull { it.id == screen.id }
            ApiKeyEditorDialog(entry, ::dismiss, ::backToList) { changed ->
                changeList(
                    if (entry == null) draft.keys + changed else draft.keys.map { if (it.id == entry.id) changed else it },
                    resetFilter = true,
                )
            }
        }
        is KeyScreen.Order -> {
            val index = draft.keys.indexOfFirst { it.id == screen.id }
            if (index >= 0) {
                ApiKeyOrderDialog(draft.keys[index], index, draft.keys.size, ::dismiss, ::backToList) { to ->
                    changeList(draft.keys.moveKey(screen.id, draft.keys[to].id))
                }
            }
        }
        is KeyScreen.Select -> ApiKeyPoolSelectionSheet(screen.mode, draft.keys, ::dismiss, ::backToList) { keys ->
            navigate(
                if (screen.mode == ApiKeyPoolSelectionMode.EXPORT) KeyScreen.Export(keys)
                else KeyScreen.Delete(keys.mapTo(mutableSetOf()) { it.id })
            )
        }
        is KeyScreen.Delete -> ApiKeyDeleteDialog(
            keys = draft.keys.filter { it.id in screen.ids }, totalCount = draft.keys.size,
            onDismiss = ::dismiss, onBack = ::backToList,
        ) { changeList(draft.keys.filterNot { it.id in screen.ids }, resetFilter = true) }
        is KeyScreen.Export -> ApiKeyTransferPreview(
            keys = screen.keys, exporting = true, onDismiss = ::dismiss, onBack = ::backToList,
            onConfirm = {
                exportKeys = screen.keys
                backToList()
                exportLauncher.launch("api_keys.txt")
            },
        )
    }
}
