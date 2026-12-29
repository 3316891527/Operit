package com.ai.assistance.operit.core.tools.packTool.runtime

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.ai.assistance.operit.core.tools.javascript.JsEngine
import com.ai.assistance.operit.core.tools.javascript.QuickJsMemoryUsage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgContainerRuntime
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgSubpackageRuntime

/**
 * 一个 ToolPkg 容器当前活跃执行引擎的运行信息。
 * 性能分析界面用它把 QuickJS 运行线程的 CPU 和 JS 堆内存归属到具体插件。
 */
internal data class ToolPkgEngineRuntimeInfo(
    val containerPackageName: String,
    val engineCount: Int,
    val engineThreadIds: List<Long>,
    val quickJsMemoryUsedBytes: Long,
    val quickJsMallocBytes: Long
)

internal class ToolPkgManager(
    private val context: Context,
    private val createExecutionEngine: () -> JsEngine = { JsEngine(context) }
) {
    internal val containersInternal = ConcurrentHashMap<String, ToolPkgContainerRuntime>()
    internal val subpackageByPackageNameInternal =
        ConcurrentHashMap<String, ToolPkgSubpackageRuntime>()

    private val runtimeChangeListeners =
        CopyOnWriteArrayList<PackageManager.ToolPkgRuntimeChangeListener>()
    private data class ExecutionEngineEntry(
        val containerPackageName: String,
        val engine: JsEngine,
        val activeLeases: Int = 0
    )

    // 只在 executionEngineLock 内签发、撤销；不同上下文的正常释放不等于停用包。
    private val runtimeOwners = mutableMapOf<String, ToolPkgRuntimeOwner>()
    private val executionEngineLock = Any()
    private val executionEngines = ConcurrentHashMap<String, ExecutionEngineEntry>()
    private val destroyed = AtomicBoolean(false)

    fun isToolPkgContainer(packageName: String): Boolean {
        return containersInternal.containsKey(packageName.trim())
    }

    fun hasSubpackage(packageName: String): Boolean {
        return subpackageByPackageNameInternal.containsKey(packageName.trim())
    }

    fun getToolPkgContainerRuntimes(): List<ToolPkgContainerRuntime> {
        return containersInternal.values.sortedBy(ToolPkgContainerRuntime::packageName)
    }

    fun getToolPkgContainerRuntime(containerPackageName: String): ToolPkgContainerRuntime? {
        return containersInternal[containerPackageName.trim()]
    }

    private val scriptOwners = MutableStateFlow<Map<String, ToolPkgRuntimeOwner>>(emptyMap())
    val activeOwners = scriptOwners.asStateFlow()
    private val admitted: Set<String> get() = scriptOwners.value.keys
    private var nativeAdmission: Set<String> = emptySet()

    /** 与引擎租约共用一把锁：先阻止重建，摘除所有失效租约，再由调用方在锁外销毁。 */
    fun publishAdmission(names: Set<String>, native: Set<String> = emptySet()): List<JsEngine> =
        synchronized(executionEngineLock) {
            check(names.none { it in native })
            check(!destroyed.get())
            val retiring = runtimeOwners.keys.filter { name ->
                if (name in admitted) name !in names else name !in native
            }
            val retired = retiring.flatMap { detachLocked(it) }
            nativeAdmission = native.toSet()
            scriptOwners.value = names.associateWith { name -> runtimeOwners.getOrPut(name) { ToolPkgRuntimeOwner(name) } }
            retired
        }

    // 原生提供者只有依赖调用身份，不能凭此取得脚本引擎或登记成包。
    fun dependencyOwner(name: String): ToolPkgRuntimeOwner = synchronized(executionEngineLock) {
        if (destroyed.get() || (name !in admitted && name !in nativeAdmission)) {
            throw UnsupportedOperationException("Inactive dependency")
        }
        runtimeOwners.getOrPut(name) { ToolPkgRuntimeOwner(name) }
    }

    private fun checkAdmission(name: String, expected: ToolPkgRuntimeOwner?) {
        check(name in admitted) { "Inactive ToolPkg container: $name" }
        if (expected != null) {
            check(expected.active && runtimeOwners[name] === expected) { "Expired ToolPkg runtime owner" }
        }
    }

    fun addToolPkgRuntimeChangeListener(
        listener: PackageManager.ToolPkgRuntimeChangeListener,
        activeContainers: List<ToolPkgContainerRuntime>
    ) {
        if (!runtimeChangeListeners.contains(listener)) {
            runtimeChangeListeners.add(listener)
        }
        listener.onToolPkgRuntimeChanged(activeContainers)
    }

    fun removeToolPkgRuntimeChangeListener(listener: PackageManager.ToolPkgRuntimeChangeListener) {
        runtimeChangeListeners.remove(listener)
    }

    fun notifyToolPkgRuntimeChangeListeners(activeContainers: List<ToolPkgContainerRuntime>) {
        runtimeChangeListeners.forEach { listener ->
            listener.onToolPkgRuntimeChanged(activeContainers)
        }
    }

    private fun createToolPkgExecutionEngine(containerPackageName: String): JsEngine =
        createExecutionEngine().also { engine ->
            engine.bindToolPkgOwner(runtimeOwners.getValue(containerPackageName))
        }

    fun getToolPkgExecutionEngine(
        contextKey: String,
        containerPackageName: String,
        expectedOwner: ToolPkgRuntimeOwner? = null,
    ): JsEngine {
        val normalizedKey = contextKey.trim()
        val normalizedContainer = containerPackageName.trim()
        require(normalizedKey.isNotBlank()) { "ToolPkg execution context key is required" }
        require(normalizedContainer.isNotBlank()) { "ToolPkg execution container is required" }

        return synchronized(executionEngineLock) {
            check(!destroyed.get()) { "ToolPkg manager already destroyed" }
            checkAdmission(normalizedContainer, expectedOwner)
            val entry =
                executionEngines.computeIfAbsent(normalizedKey) {
                    ExecutionEngineEntry(
                        containerPackageName = normalizedContainer,
                        engine = createToolPkgExecutionEngine(normalizedContainer)
                    )
                }
            check(entry.containerPackageName == normalizedContainer) {
                "ToolPkg execution context '$normalizedKey' belongs to '${entry.containerPackageName}', not '$normalizedContainer'"
            }
            entry.engine
        }
    }

    // Compose 记住路由到实际申请租约之间可能发生退役。仅过期身份返回空，其他引擎错误照常上报。
    fun tryAcquirePage(contextKey: String, owner: ToolPkgRuntimeOwner): JsEngine? = synchronized(executionEngineLock) {
        if (destroyed.get() || !owner.active || scriptOwners.value[owner.packageName] !== owner) return@synchronized null
        acquireToolPkgExecutionEngine(contextKey, owner.packageName, owner)
    }

    fun acquireToolPkgExecutionEngine(
        contextKey: String,
        containerPackageName: String,
        expectedOwner: ToolPkgRuntimeOwner? = null,
    ): JsEngine {
        val normalizedKey = contextKey.trim()
        val normalizedContainer = containerPackageName.trim()
        require(normalizedKey.isNotBlank()) { "ToolPkg execution context key is required" }
        require(normalizedContainer.isNotBlank()) { "ToolPkg execution container is required" }

        return synchronized(executionEngineLock) {
            check(!destroyed.get()) { "ToolPkg manager already destroyed" }
            // 路由解析与申请租约之间可能发生停用或替换，旧命令不能创建新引擎。
            checkAdmission(normalizedContainer, expectedOwner)
            val entry = executionEngines[normalizedKey]
            if (entry == null) {
                val createdEntry =
                    ExecutionEngineEntry(
                        containerPackageName = normalizedContainer,
                        engine = createToolPkgExecutionEngine(normalizedContainer),
                        activeLeases = 1
                    )
                executionEngines[normalizedKey] = createdEntry
                return@synchronized createdEntry.engine
            }
            check(entry.containerPackageName == normalizedContainer) {
                "ToolPkg execution context belongs to another container"
            }
            executionEngines[normalizedKey] = entry.copy(activeLeases = entry.activeLeases + 1)
            entry.engine
        }
    }

    fun findToolPkgExecutionEngine(contextKey: String): JsEngine? {
        val normalizedKey = contextKey.trim()
        if (normalizedKey.isBlank()) {
            return null
        }
        return executionEngines[normalizedKey]?.engine
    }

    fun getToolPkgRuntimeMemoryUsage(containerPackageName: String): List<QuickJsMemoryUsage> {
        val normalizedContainer = containerPackageName.trim()
        if (normalizedContainer.isBlank()) {
            return emptyList()
        }
        val engines =
            synchronized(executionEngineLock) {
                executionEngines.values
                    .filter { entry -> entry.containerPackageName == normalizedContainer }
                    .map { entry -> entry.engine }
            }
        return engines.mapNotNull { engine -> engine.getQuickJsMemoryUsage() }
    }

    fun getToolPkgEngineRuntimeInfo(): List<ToolPkgEngineRuntimeInfo> {
        val enginesByContainer =
            synchronized(executionEngineLock) {
                executionEngines.values.groupBy(
                    keySelector = { entry -> entry.containerPackageName },
                    valueTransform = { entry -> entry.engine }
                )
            }
        return enginesByContainer.map { (containerPackageName, engines) ->
            val memoryUsages = engines.mapNotNull { engine -> engine.getQuickJsMemoryUsage() }
            ToolPkgEngineRuntimeInfo(
                containerPackageName = containerPackageName,
                engineCount = engines.size,
                engineThreadIds = engines.mapNotNull { engine -> engine.getQuickJsRuntimeTid() },
                quickJsMemoryUsedBytes = memoryUsages.sumOf { usage -> usage.memoryUsedBytes },
                quickJsMallocBytes = memoryUsages.sumOf { usage -> usage.mallocSizeBytes }
            )
        }.sortedBy { info -> info.containerPackageName }
    }

    fun releaseToolPkgExecutionEngine(
        contextKey: String,
        executionEngine: JsEngine
    ) {
        val normalizedKey = contextKey.trim()
        if (normalizedKey.isBlank()) {
            return
        }
        val removedEntry =
            synchronized(executionEngineLock) {
                val entry = executionEngines[normalizedKey]
                if (
                    entry != null &&
                        entry.engine === executionEngine &&
                        entry.activeLeases > 1
                ) {
                    executionEngines[normalizedKey] = entry.copy(activeLeases = entry.activeLeases - 1)
                    null
                } else if (
                    entry != null &&
                        entry.engine === executionEngine &&
                        executionEngines.remove(normalizedKey, entry)
                ) {
                    entry
                } else {
                    null
                }
            }
        removedEntry?.engine?.let(::releaseExecutionEngine)
    }

    private fun releaseExecutionEngine(engine: JsEngine) {
        // 只有正常释放的二代页面需要异步清理。强制停用、更新和销毁仍直接中断引擎。
        if (!engine.releaseComposePage()) engine.destroy()
    }

    fun releaseToolPkgExecutionEngine(contextKey: String) {
        // Kept for existing callers; lifecycle-aware owners use the identity-checked overload.
        val normalizedKey = contextKey.trim()
        if (normalizedKey.isBlank()) {
            return
        }
        val removedEntry =
            synchronized(executionEngineLock) {
                val entry = executionEngines[normalizedKey]
                if (entry != null && entry.activeLeases > 1) {
                    executionEngines[normalizedKey] = entry.copy(activeLeases = entry.activeLeases - 1)
                    null
                } else {
                    executionEngines.remove(normalizedKey)
                }
            }
        removedEntry?.engine?.let(::releaseExecutionEngine)
    }

    fun cancelExecutionsForChat(chatId: String, reason: String): Boolean {
        var cancelledAny = false
        executionEngines.values.forEach { entry ->
            if (entry.engine.cancelExecutionsForChat(chatId, reason)) {
                cancelledAny = true
            }
        }
        return cancelledAny
    }

    private fun detachLocked(name: String): List<JsEngine> {
        val retired = executionEngines.entries.mapNotNull { (key, entry) ->
            if (entry.containerPackageName == name && executionEngines.remove(key, entry)) entry.engine else null
        }
        runtimeOwners.remove(name)?.revoke()
        return retired
    }

    fun destroyToolPkgExecutionEngines(containerPackageName: String) {
        val name = containerPackageName.trim()
        if (name.isBlank()) return
        synchronized(executionEngineLock) {
            val retired = detachLocked(name)
            if (name in admitted && !destroyed.get()) {
                val replacement = ToolPkgRuntimeOwner(name)
                runtimeOwners[name] = replacement
                scriptOwners.value = scriptOwners.value + (name to replacement)
            }
            retired
        }.forEach { it.destroy() }
    }

    fun clear() {
        containersInternal.clear()
        subpackageByPackageNameInternal.clear()
    }

    fun destroy() {
        if (!destroyed.compareAndSet(false, true)) {
            return
        }
        val entries =
            synchronized(executionEngineLock) {
                executionEngines.values.toList().also {
                    executionEngines.clear()
                    runtimeOwners.values.forEach { owner -> owner.revoke() }
                    runtimeOwners.clear()
                    scriptOwners.value = emptyMap()
                    nativeAdmission = emptySet()
                }
            }
        entries.forEach { entry -> entry.engine.destroy() }
    }
}
