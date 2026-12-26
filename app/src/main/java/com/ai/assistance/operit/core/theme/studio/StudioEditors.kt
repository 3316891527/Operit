package com.ai.assistance.operit.core.theme.studio

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class StudioEditorStatus(
    val sessionRevision: String? = null,
    val dirty: Boolean = false,
    val scriptDirty: Boolean = false,
    val studioDirty: Boolean = false,
    val busy: Boolean = false,
)

internal interface StudioRoleEditor {
    fun status(): StudioEditorStatus
    fun stage(reference: String)
    fun refresh(reference: String?)
}

/** 注册和状态回调都在 UI 线程。只保留在线窗口，不把 Compose 对象传入存储层。 */
internal class StudioEditors(private val dispatcher: CoroutineDispatcher) {
    private class Window(val dirty: () -> Boolean, val reload: () -> Unit)
    private val roles = mutableMapOf<String, MutableSet<StudioRoleEditor>>()
    private val windows = mutableMapOf<String, MutableSet<Window>>()

    fun register(key: String, role: StudioRoleEditor): () -> Unit {
        val group = roles.getOrPut(key) { linkedSetOf() }
        group.add(role)
        return { group.remove(role); if (group.isEmpty()) roles.remove(key, group) }
    }

    fun watch(key: String, dirty: () -> Boolean, reload: () -> Unit): () -> Unit {
        val window = Window(dirty, reload)
        val group = windows.getOrPut(key) { linkedSetOf() }
        group.add(window)
        return { group.remove(window); if (group.isEmpty()) windows.remove(key, group) }
    }

    private fun current(key: String): StudioEditorStatus {
        val list = roles[key].orEmpty().map { it.status() }
        return StudioEditorStatus(list.singleOrNull()?.sessionRevision, list.any { it.dirty }, list.any { it.scriptDirty },
            windows[key].orEmpty().any { it.dirty() }, list.any { it.busy })
    }
    suspend fun status(key: String) = withContext(dispatcher) { current(key) }

    private fun guard(key: String, role: Boolean): StudioEditorStatus {
        val status = current(key)
        if (status.studioDirty || role && (status.scriptDirty || status.busy)) {
            reject("EDITOR_DIRTY", "An editor has pending changes")
        }
        return status
    }
    suspend fun ensureClean(key: String) = withContext(dispatcher) { guard(key, true) }

    suspend fun publish(key: String, replace: () -> Unit) = withContext(dispatcher) {
        guard(key, false)
        replace()
        windows[key].orEmpty().toList().forEach { it.reload() }
    }
    suspend fun stage(key: String, expected: String, reference: String): String = withContext(dispatcher) {
        val role = roles[key]?.singleOrNull() ?: reject("SESSION_UNAVAILABLE", "Exactly one matching online session is required")
        val status = guard(key, true)
        if (expected != status.sessionRevision) reject("SESSION_CONFLICT", "Online draft changed") {
            status.sessionRevision?.let { put("session_revision", kotlinx.serialization.json.JsonPrimitive(it)) }
        }
        role.stage(reference)
        checkNotNull(role.status().sessionRevision)
    }
    suspend fun refresh(key: String, reference: String?) = withContext(dispatcher) {
        roles[key].orEmpty().toList().forEach { role ->
            val status = role.status()
            if (!status.scriptDirty && !status.busy) role.refresh(reference)
        }
    }
    companion object {
        // 仅在线编辑器需要 Android 主线程；构造独立注册表时不能触发平台调度器初始化。
        val live by lazy { StudioEditors(Dispatchers.Main.immediate) }
    }
}
