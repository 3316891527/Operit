package com.ai.assistance.operit.core.tools.permissions

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.util.logging.AppLogger
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.ai.assistance.operit.core.tools.protocol.AITool
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

// Define DataStore
private val Context.toolPermissionsDataStore: DataStore<Preferences> by preferencesDataStore(name = "tool_permissions")

/**
 * Centralized tool permission system that manages both permission storage and checking
 */
class ToolPermissionSystem private constructor(private val context: Context) {

    companion object {
        internal lateinit var prompt: ToolPermissionPrompt
        private const val TAG = "ToolPermissionSystem"
        private const val PERMISSION_REQUEST_TIMEOUT_MS = 60000L // 60 seconds timeout

        // DataStore keys
        private val MASTER_SWITCH = stringPreferencesKey("master_switch")

        // Default permission setting
        private val DEFAULT_MASTER_SWITCH = PermissionLevel.ASK.name

        @Volatile
        private var INSTANCE: ToolPermissionSystem? = null

        fun getInstance(context: Context): ToolPermissionSystem {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: ToolPermissionSystem(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    // 工具权限存储：使用 "tool_permission_<tool_name>" 作为key
    private fun toolPermissionKey(toolName: String) = stringPreferencesKey("tool_permission_$toolName")

    // Permission request management
    private val pendingLock = Mutex()
    private val approvals = ChatToolApprovals()
    internal val pendingChatRequests get() = approvals.requests
    internal fun respondToChat(owner: String, chat: String, id: String, decision: String) =
        approvals.respond(owner, chat, id, decision)
    internal fun forgetPresenter(owner: String) = approvals.forget(owner)
    @Volatile private var currentPermissionCallback: ((ToolPermissionCheckResult) -> Unit)? = null
    @Volatile private var permissionRequestInfo: Pair<AITool, String>? = null

    // Permission request state flow
    private val _permissionRequestState = MutableStateFlow<Pair<AITool, String>?>(null)
    val permissionRequestState = _permissionRequestState.asStateFlow()

    // Permission level flows
    val masterSwitchFlow: Flow<PermissionLevel> = context.toolPermissionsDataStore.data.map { preferences ->
        PermissionLevel.fromString(preferences[MASTER_SWITCH] ?: DEFAULT_MASTER_SWITCH)
    }

    /** 同一次 DataStore 快照中的默认方式与全部单项规则，避免页面短暂显示相互矛盾的状态。 */
    val settingsFlow: Flow<ToolPermissionSettings> = context.toolPermissionsDataStore.data.map { preferences ->
        ToolPermissionSettings(
            master = PermissionLevel.fromString(preferences[MASTER_SWITCH] ?: DEFAULT_MASTER_SWITCH),
            overrides = preferences.asMap().entries.filter { it.key.name.startsWith("tool_permission_") }
                .associate { it.key.name.removePrefix("tool_permission_") to PermissionLevel.fromString(it.value as String) }
        )
    }

    /** 批量应用与跟随默认一次写入，只记录本次实际变更的旧值供撤销。 */
    suspend fun updateSettings(master: PermissionLevel? = null, overrides: Map<String, PermissionLevel?> = emptyMap()): ToolPermissionChange {
        var previousMaster: PermissionLevel? = null
        val previousOverrides = mutableMapOf<String, PermissionLevel?>()
        context.toolPermissionsDataStore.edit { preferences ->
            val currentMaster = PermissionLevel.fromString(preferences[MASTER_SWITCH] ?: DEFAULT_MASTER_SWITCH)
            if (master != null && master != currentMaster) {
                previousMaster = currentMaster
                preferences[MASTER_SWITCH] = master.name
            }
            overrides.forEach { (name, level) ->
                val key = toolPermissionKey(name)
                val previous = preferences[key]?.let { PermissionLevel.fromString(it) }
                if (previous != level) {
                    previousOverrides[name] = previous
                    if (level == null) preferences.remove(key) else preferences[key] = level.name
                }
            }
        }
        return ToolPermissionChange(previousMaster, previousOverrides)
    }

    /**
     * Get permission level flow for a specific tool
     * If no permission is set for the tool, returns ASK as default
     */
    fun getToolPermissionFlow(toolName: String): Flow<PermissionLevel> {
        return context.toolPermissionsDataStore.data.map { preferences ->
            val key = toolPermissionKey(toolName)
            PermissionLevel.fromString(preferences[key] ?: PermissionLevel.ASK.name)
        }
    }

    // MCP startup registers verified plugins concurrently, while permission checks may read this.
    private val operationDescriptionRegistry = ConcurrentHashMap<String, (AITool) -> String>()

    /**
     * Register a description generator for a tool
     */
    fun registerOperationDescription(toolName: String, descriptionGenerator: (AITool) -> String) {
        operationDescriptionRegistry[toolName] = descriptionGenerator
    }

    /**
     * Save permission level settings
     */
    suspend fun saveMasterSwitch(level: PermissionLevel) {
        context.toolPermissionsDataStore.edit { preferences ->
            preferences[MASTER_SWITCH] = level.name
        }
    }

    /**
     * Save permission level for a specific tool
     */
    suspend fun saveToolPermission(toolName: String, level: PermissionLevel) {
        context.toolPermissionsDataStore.edit { preferences ->
            val key = toolPermissionKey(toolName)
            preferences[key] = level.name
        }
    }

    suspend fun clearToolPermission(toolName: String) {
        context.toolPermissionsDataStore.edit { preferences ->
            val key = toolPermissionKey(toolName)
            preferences.remove(key)
        }
    }

    /**
     * Save permission levels for multiple tools at once
     */
    suspend fun saveToolPermissions(toolPermissions: Map<String, PermissionLevel>) {
        context.toolPermissionsDataStore.edit { preferences ->
            toolPermissions.forEach { (toolName, level) ->
                val key = toolPermissionKey(toolName)
                preferences[key] = level.name
            }
        }
    }

    /**
     * Get permission level for a specific tool (synchronous, for one-time reads)
     * If no permission is set for the tool, returns ASK as default
     */
    suspend fun getToolPermission(toolName: String): PermissionLevel {
        val preferences = context.toolPermissionsDataStore.data.first()
        val key = toolPermissionKey(toolName)
        return PermissionLevel.fromString(preferences[key] ?: PermissionLevel.ASK.name)
    }

    suspend fun getToolPermissionOverride(toolName: String): PermissionLevel? {
        val preferences = context.toolPermissionsDataStore.data.first()
        val key = toolPermissionKey(toolName)
        val stored = preferences[key]
        return stored?.let { PermissionLevel.fromString(it) }
    }

    /**
     * Get human-readable description of an operation
     */
    fun getOperationDescription(tool: AITool): String {
        return operationDescriptionRegistry[tool.name]?.invoke(tool) ?: context.getString(R.string.tool_permission_operation, tool.name)
    }

    /**
     * Check if a tool is allowed to execute
     */
    /** 影响角色或包含个人资源的操作单独授权；全局放行不代表确认此类写入。 */
    internal suspend fun checkStudioCommit(tool: AITool): ToolPermissionCheckResult {
        val preferences = context.toolPermissionsDataStore.data.first()
        val master = PermissionLevel.fromString(preferences[MASTER_SWITCH] ?: DEFAULT_MASTER_SWITCH)
        val decision = preferences[toolPermissionKey(tool.name)]?.let { PermissionLevel.fromString(it) }
        if (decision == PermissionLevel.FORBID || decision == null && master == PermissionLevel.FORBID) {
            return ToolPermissionCheckResult.DENIED
        }
        if (decision == PermissionLevel.ALLOW) return ToolPermissionCheckResult.GRANTED
        if (hasActivePermissionRequest()) return ToolPermissionCheckResult.DENIED
        return requestPermission(tool, null)
    }

    suspend fun checkToolPermission(tool: AITool): ToolPermissionCheckResult = checkChatToolPermission(tool, null)

    internal suspend fun checkChatToolPermission(tool: AITool, chat: String?): ToolPermissionCheckResult {
        AppLogger.d(TAG, "Starting permission check: ${tool.name}")

        val preferences = context.toolPermissionsDataStore.data.first()
        val masterSwitch = PermissionLevel.fromString(preferences[MASTER_SWITCH] ?: DEFAULT_MASTER_SWITCH)
        val key = toolPermissionKey(tool.name)
        val overrideLevel = preferences[key]?.let { PermissionLevel.fromString(it) }

        val permissionLevel = overrideLevel ?: masterSwitch

        return when (permissionLevel) {
            PermissionLevel.ALLOW -> ToolPermissionCheckResult.GRANTED
            PermissionLevel.ASK -> requestPermission(tool, chat)
            PermissionLevel.FORBID -> ToolPermissionCheckResult.DENIED
        }
    }

    /**
     * Request permission from the user to execute a tool
     */
    private suspend fun requestPermission(tool: AITool, chat: String?, consent: String? = null): ToolPermissionCheckResult =
        pendingLock.withLock {
            if (chat != null && approvals.permitted(chat, tool)) return@withLock ToolPermissionCheckResult.GRANTED
            val description = consent ?: getOperationDescription(tool)
            val response = CompletableDeferred<ToolPermissionCheckResult>()
            val request = if (!chat.isNullOrBlank()) approvals.open(chat, tool, description, response) else null
            try {
                withTimeoutOrNull(PERMISSION_REQUEST_TIMEOUT_MS) {
                    withContext(Dispatchers.Main.immediate) {
                        val callback: (ToolPermissionCheckResult) -> Unit = { response.complete(it) }
                        currentPermissionCallback = callback
                        permissionRequestInfo = tool to description
                        _permissionRequestState.value = permissionRequestInfo
                        if (!prompt.hasOverlayPermission()) {
                            prompt.requestOverlayPermission()
                            response.complete(ToolPermissionCheckResult.OVERLAY_PERMISSION_REQUIRED)
                        } else if (response.isActive) {
                            prompt.show(tool, description) { result ->
                                if (currentPermissionCallback === callback && response.isActive) {
                                    if (consent != null) response.complete(if (result == PermissionRequestResult.DENY)
                                        ToolPermissionCheckResult.DENIED else ToolPermissionCheckResult.GRANTED)
                                    else handlePermissionResult(result)
                                }
                            }
                        }
                    }
                    response.await()
                } ?: ToolPermissionCheckResult.CONFIRMATION_TIMEOUT
            } finally {
                if (request != null) approvals.close(request)
                response.cancel()
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    currentPermissionCallback = null
                    permissionRequestInfo = null
                    _permissionRequestState.value = null
                    prompt.dismiss()
                }
            }
        }

    /** 审批呈现者必须单独取得原生确认。不能用全局允许、插件自己的审批 API 或永久工具授权代替。 */
    internal suspend fun confirmPresenter(owner: String): Boolean {
        if (masterSwitchFlow.first() == PermissionLevel.FORBID || getToolPermission("toolpkg_approvals:$owner") == PermissionLevel.FORBID) return false
        return requestPermission(AITool("toolpkg_approvals:$owner"), null,
            context.getString(R.string.toolpkg_approval_consent, owner)).isGranted
    }

    /**
     * Handle permission request result
     */
    fun handlePermissionResult(result: PermissionRequestResult) {
        val permissionResult =
            when (result) {
                PermissionRequestResult.ALLOW -> ToolPermissionCheckResult.GRANTED
                PermissionRequestResult.DENY -> ToolPermissionCheckResult.DENIED
                PermissionRequestResult.ALWAYS_ALLOW -> {
                    permissionRequestInfo?.first?.let { tool ->
                        CoroutineScope(Dispatchers.IO).launch {
                            saveToolPermission(tool.name, PermissionLevel.ALLOW)
                        }
                    }
                    ToolPermissionCheckResult.GRANTED
                }
            }
        currentPermissionCallback?.invoke(permissionResult)
    }

    /**
     * Get current permission request info
     */
    fun getCurrentPermissionRequest(): Pair<AITool, String>? {
        return permissionRequestInfo
    }

    /**
     * Check if there is an active permission request
     */
    fun hasActivePermissionRequest(): Boolean {
        return permissionRequestInfo != null && currentPermissionCallback != null
    }

    /**
     * Refresh permission request state
     */
    fun refreshPermissionRequestState(): Boolean {
        return hasActivePermissionRequest()
    }
}
