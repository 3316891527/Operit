package com.ai.assistance.operit.ui.features.management.settings.screens.theme

import android.net.Uri
import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import com.ai.assistance.operit.data.preferences.UserPreferencesManager
import com.ai.assistance.operit.data.preferences.layout.ChatLayoutSettings
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// 文件复制不能在返回主线程前丢掉副本地址；接收阶段会按会话和请求决定登记还是删除。
internal fun CoroutineScope.launchThemeImport(block: suspend () -> Unit) {
    launch { withContext(NonCancellable) { block() } }
}

internal class ThemeEditorSession(
    private val persistentPreferences: UserPreferencesManager,
    initialValues: ThemePreferenceValues,
    initialGlobalUserName: String,
    initialLayout: ChatLayoutSettings,
) : com.ai.assistance.operit.core.theme.studio.StudioRoleEditor {
    private val sessionKey = java.util.UUID.randomUUID().toString()
    private var sequence = 0L

    override fun status() = com.ai.assistance.operit.core.theme.studio.StudioEditorStatus(
        sessionRevision = "$sessionKey:$sequence", dirty = hasUnsavedChanges,
        scriptDirty = resetRequested || currentValues.string(ThemePreferenceValues.SCRIPT_URI_KEY) !=
            baselineValues.string(ThemePreferenceValues.SCRIPT_URI_KEY),
        busy = disposed || inFlightSavedValues != null,
    )

    override fun stage(reference: String) {
        check(!disposed && inFlightSavedValues == null)
        registerStagedAsset(reference)
        setString(ThemePreferenceValues.SCRIPT_URI_KEY, reference)
    }

    override fun refresh(reference: String?) {
        val key = ThemePreferenceValues.SCRIPT_URI_KEY
        val previous = baselineValues.string(key)
        if (disposed || inFlightSavedValues != null || currentValues.string(key) != previous) return
        // 已提交的脚本随基线推进，保留未保存的颜色、布局与其他字段。
        baselineValues = baselineValues.withString(key, reference)
        history.advance { frame ->
            if (frame.theme.string(key) == previous) frame.copy(theme = frame.theme.withString(key, reference)) else frame
        }
        _values.value = steps.value.current.theme
        advanceBaseline()
    }

    private val _values = MutableStateFlow(initialValues)
    private val _hasUnsavedChanges = MutableStateFlow(false)
    private var baselineValues = initialValues
    private val _globalUserName = MutableStateFlow(initialGlobalUserName)
    private var baselineGlobalUserName = initialGlobalUserName
    private val _layout = MutableStateFlow(initialLayout)
    private var baselineLayout = initialLayout
    private var resetRequested = false
    private val stagedAssetUris = mutableSetOf<String>()
    private var inFlightSavedValues: ThemePreferenceValues? = null
    private var themeConfirmed = false
    private var disposed = false
    private val imports = mutableMapOf<String, Any>()

    fun startImport(key: String): Any = Any().also { imports[key] = it }

    fun cancelImport(key: String) {
        imports.remove(key)
    }

    // 只处理刚复制到应用内部的独立文件，绝不清理选择器返回的源 URI。
    fun acceptImport(key: String, request: Any, uri: String, stage: Boolean = true): Boolean {
        if (disposed || imports[key] !== request) {
            deleteStagedAssets(setOf(uri))
            return false
        }
        imports.remove(key)
        if (stage) registerStagedAsset(uri)
        return true
    }

    fun acceptBackground(request: Any, uri: String, type: String): Boolean {
        if (!acceptImport("background_image_uri", request, uri)) return false
        update { values -> values.withString("background_image_uri", uri)
            .withString("background_media_type", type).withBoolean("use_background_image", true) }
        return true
    }

    fun removeBackground() {
        cancelImport("background_image_uri")
        update { values -> values.withString("background_image_uri", null)
            .withString("background_media_type", UserPreferencesManager.MEDIA_TYPE_IMAGE)
            .withBoolean("use_background_image", false) }
    }

    private fun frame() = ThemeEditFrame(currentValues, currentGlobalUserName, currentLayout, resetRequested)
    private val history = ThemeEditHistory(frame())
    val steps = history.steps
    private val _baseline = MutableStateFlow(frame())
    val baseline = _baseline.asStateFlow()

    fun beginGesture(token: Any) = history.begin(token)

    fun finishGesture(token: Any) {
        history.end(token)
        deleteUnreferencedStagedAssets(currentValues)
    }

    fun groupEdits(block: () -> Unit) {
        val token = Any()
        beginGesture(token)
        try { block() } finally { finishGesture(token) }
    }

    fun jumpTo(index: Int) {
        if (disposed || inFlightSavedValues != null || index !in steps.value.frames.indices) return
        imports.clear()
        install(history.move(index))
    }

    fun restoreSetting(key: String) {
        if (disposed || inFlightSavedValues != null) return
        history.end()
        imports.clear()
        val restored = frame().restore(key, baseline.value)
        history.record(restored)
        install(restored)
    }

    private fun install(restored: ThemeEditFrame) {
        _values.value = restored.theme
        _layout.value = restored.layout
        _globalUserName.value = restored.name
        resetRequested = restored.reset
        deleteUnreferencedStagedAssets(currentValues)
        updateDirtyState()
    }

    private fun advanceBaseline() {
        _baseline.value = ThemeEditFrame(baselineValues, baselineGlobalUserName, baselineLayout)
        deleteUnreferencedStagedAssets(currentValues)
        updateDirtyState()
    }

    val values: StateFlow<ThemePreferenceValues> = _values.asStateFlow()
    val globalUserNameFlow: StateFlow<String> = _globalUserName.asStateFlow()
    val layout: StateFlow<ChatLayoutSettings> = _layout.asStateFlow()
    val hasUnsavedChangesFlow: StateFlow<Boolean> = _hasUnsavedChanges.asStateFlow()
    val recentColorsFlow: Flow<List<Int>> = persistentPreferences.recentColorsFlow

    val currentValues: ThemePreferenceValues
        get() = _values.value

    val currentBaselineValues: ThemePreferenceValues
        get() = baselineValues

    val currentGlobalUserName: String
        get() = _globalUserName.value

    val currentBaselineGlobalUserName: String
        get() = baselineGlobalUserName

    val currentLayout: ChatLayoutSettings
        get() = _layout.value

    val hasLayoutChanges: Boolean
        get() = currentLayout != baselineLayout

    val hasThemeChanges: Boolean
        get() = resetRequested || currentValues != baselineValues

    val hasGlobalUserNameChanges: Boolean
        get() = currentGlobalUserName != baselineGlobalUserName

    val hasUnsavedChanges: Boolean
        get() = hasThemeChanges || hasGlobalUserNameChanges || hasLayoutChanges

    // 全局名字参与编辑会话的保存和放弃，但不进入角色主题字段。
    fun setGlobalUserName(value: String) {
        if (disposed || value == currentGlobalUserName) return
        _globalUserName.value = value
        history.record(frame())
        deleteUnreferencedStagedAssets(currentValues)
        updateDirtyState()
    }

    fun updateLayout(transform: (ChatLayoutSettings) -> ChatLayoutSettings) {
        if (disposed) return
        val updated = transform(currentLayout)
        updated.validate()
        if (updated == currentLayout) return
        _layout.value = updated
        history.record(frame())
        deleteUnreferencedStagedAssets(currentValues)
        updateDirtyState()
    }

    fun resetLayout() = updateLayout { ChatLayoutSettings() }

    val isResetRequested: Boolean
        get() = resetRequested

    fun update(transform: (ThemePreferenceValues) -> ThemePreferenceValues) {
        if (disposed) return
        val updated = transform(currentValues)
        if (updated == currentValues) return
        // 手动切换来源或清除媒体后，尚在复制的旧选择不得再写回。
        imports.keys.removeAll { key ->
            val prefix = key.removeSuffix("custom_font_path")
            currentValues.string(key) != updated.string(key) ||
                (key.endsWith("custom_font_path") && (
                    currentValues.string(prefix + "font_type") != updated.string(prefix + "font_type") ||
                    currentValues.string(prefix + "system_font_name") != updated.string(prefix + "system_font_name") ||
                    currentValues.boolean(prefix + "use_custom_font") != updated.boolean(prefix + "use_custom_font")))
        }
        _values.value = updated
        resetRequested = false
        history.record(frame())
        deleteUnreferencedStagedAssets(updated)
        updateDirtyState()
    }

    fun setString(name: String, value: String) {
        update { it.withString(name, value) }
    }

    fun setOptionalString(name: String, value: String?) {
        cancelImport(name)
        update { it.withString(name, value?.takeIf(String::isNotBlank)) }
    }

    fun setBoolean(name: String, value: Boolean) {
        update { current ->
            var updated = current.withBoolean(name, value)
            if (value) {
                updated =
                    when (name) {
                        "chat_input_liquid_glass" ->
                            updated.withBoolean("chat_input_water_glass", false)

                        "chat_input_water_glass" ->
                            updated.withBoolean("chat_input_liquid_glass", false)

                        "cursor_user_bubble_liquid_glass" ->
                            updated.withBoolean("cursor_user_bubble_water_glass", false)

                        "cursor_user_bubble_water_glass" ->
                            updated.withBoolean("cursor_user_bubble_liquid_glass", false)

                        "bubble_user_bubble_liquid_glass" ->
                            updated
                                .withBoolean("bubble_user_bubble_water_glass", false)
                                .withBoolean("bubble_user_use_image", false)

                        "bubble_user_bubble_water_glass" ->
                            updated
                                .withBoolean("bubble_user_bubble_liquid_glass", false)
                                .withBoolean("bubble_user_use_image", false)

                        "bubble_ai_bubble_liquid_glass" ->
                            updated
                                .withBoolean("bubble_ai_bubble_water_glass", false)
                                .withBoolean("bubble_ai_use_image", false)

                        "bubble_ai_bubble_water_glass" ->
                            updated
                                .withBoolean("bubble_ai_bubble_liquid_glass", false)
                                .withBoolean("bubble_ai_use_image", false)

                        else -> updated
                    }
            }
            if (value && (name == "chat_input_liquid_glass" || name == "chat_input_water_glass")) {
                // 开启玻璃时同步启用透明背景，避免开关开启而输入框仍按不透明区域绘制。
                updated = updated.withBoolean("chat_input_transparent", true)
                val key =
                    com.ai.assistance.operit.data.preferences.transparency
                        .ThemeTransparencyPreferences
                        .INPUT
                if (updated.float(key) == 1f) updated = updated.copy(floats = updated.floats - key)
            }
            updated
        }
    }

    fun setInt(name: String, value: Int?) {
        update { it.withInt(name, value) }
    }

    fun setFloat(name: String, value: Float) {
        update { it.withFloat(name, value) }
    }

    fun reset() {
        if (disposed) return
        history.end()
        imports.clear()
        val resetValues =
            ThemePreferenceValues.defaultVisual()
                .withString("custom_ai_avatar_uri", currentValues.string("custom_ai_avatar_uri"))
                .withString("custom_chat_title", currentValues.string("custom_chat_title"))
        _values.value = resetValues
        resetRequested = true
        history.record(frame())
        deleteUnreferencedStagedAssets(resetValues)
        updateDirtyState()
    }

    fun discard() {
        if (disposed || inFlightSavedValues != null) return
        imports.clear()
        deleteStagedAssets(stagedAssetUris.toSet())
        _values.value = baselineValues
        _globalUserName.value = baselineGlobalUserName
        _layout.value = baselineLayout
        resetRequested = false
        history.clear(frame())
        updateDirtyState()
    }

    fun beginSave(savedValues: ThemePreferenceValues) {
        themeConfirmed = false
        history.beginSave()
        imports.clear()
        inFlightSavedValues = savedValues
    }

    fun markThemeSaved(savedValues: ThemePreferenceValues) {
        val submitted = checkNotNull(inFlightSavedValues)
        // 合并带回外部更新，同时将提交后继续编辑的字段保留为未保存草稿。
        history.confirmTheme(submitted, savedValues)
        themeConfirmed = true
        _values.value = steps.value.current.theme
        stagedAssetUris.removeAll(savedValues.strings.values)
        baselineValues = savedValues
        inFlightSavedValues = savedValues
        resetRequested = steps.value.current.reset
        advanceBaseline()
    }

    fun markSaved(savedValues: ThemePreferenceValues, savedGlobalUserName: String, savedLayout: ChatLayoutSettings) {
        // 支持整体提交与分阶段提交；收到落盘回调后不再重复合并。
        if (!themeConfirmed) markThemeSaved(savedValues)
        inFlightSavedValues = null
        // 保存期间继续输入的名字保留为草稿，只更新本次保存的基线。
        baselineGlobalUserName = savedGlobalUserName
        // 只推进已完成保存的布局基线，保存期间继续调整的数值仍属于未保存草稿。
        baselineLayout = savedLayout
        advanceBaseline()
        if (disposed) {
            deleteStagedAssets(stagedAssetUris.toSet())
        } else {
            deleteUnreferencedStagedAssets(currentValues)
        }
        updateDirtyState()
    }

    fun markGlobalUserNameSaved(submitted: String, saved: String) {
        history.advance { if (it.name == submitted) it.copy(name = saved) else it }
        _globalUserName.value = steps.value.current.name
        baselineGlobalUserName = saved
        advanceBaseline()
    }

    fun cancelSave() {
        history.cancelSave()
        inFlightSavedValues = null
        if (disposed) {
            deleteStagedAssets(stagedAssetUris.toSet())
        } else {
            deleteUnreferencedStagedAssets(currentValues)
        }
    }

    fun dispose() {
        disposed = true
        imports.clear()
        if (inFlightSavedValues == null) {
            deleteStagedAssets(stagedAssetUris.toSet())
        }
    }

    fun registerStagedAsset(uri: String) {
        if (disposed) {
            deleteStagedAssets(setOf(uri))
            return
        }
        stagedAssetUris += uri
    }

    suspend fun addRecentColor(color: Int) {
        persistentPreferences.addRecentColor(color)
    }

    private fun deleteUnreferencedStagedAssets(values: ThemePreferenceValues) {
        if (stagedAssetUris.isEmpty()) return
        val referencedUris = buildSet<String> {
            history.addReferences(this)
            addAll(baselineValues.strings.values)
            addAll(values.strings.values)
            inFlightSavedValues?.strings?.values?.let(::addAll)
        }
        deleteStagedAssets(stagedAssetUris.filterNot(referencedUris::contains).toSet())
    }

    private fun deleteStagedAssets(uris: Set<String>) {
        uris.forEach { uriString ->
            val uri = Uri.parse(uriString)
            if (uri.scheme == "file") {
                uri.path?.let { path -> File(path).delete() }
            }
            stagedAssetUris.remove(uriString)
        }
    }

    private fun updateDirtyState() {
        sequence++
        _hasUnsavedChanges.value = hasUnsavedChanges
    }
}
