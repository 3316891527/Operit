package com.ai.assistance.operit.core.tools.packTool.dependency

import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgApiCompatibility
import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgApiContract
import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgManifestRequirement
import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgPackageVersion
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgContainerRuntime
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** 身份由宿主从活动调用取得，不接受载荷中的 callerPackage 或宿主标志。 */
internal data class ToolPkgDependencyCaller(val packageName: String, val apiVersion: String)

/** 宿主私有函数不得放入此表。权限名是由原生提供者固定的业务权限，不由插件选择。 */
internal class ToolPkgNativeMethod(
    val permission: String,
    val execute: suspend (ToolPkgDependencyCaller, Any) -> Any,
) {
    init { require(permission.isNotBlank()) }
}

/** 版本指实际兑现的业务契约，不是 SDK 版本、应用版本或参考插件的最新版本。 */
internal class ToolPkgNativeProvider(
    val id: String,
    val version: String,
    methods: Map<String, ToolPkgNativeMethod>,
) {
    private val exports = methods.toMap()

    init {
        require(id.isNotBlank() && id == id.trim() && !id.equals("host", ignoreCase = true))
        require(ToolPkgPackageVersion.parse(version).toString() == version)
        require(exports.isNotEmpty() && exports.keys.all { it.isNotBlank() && it == it.trim() })
    }

    fun method(name: String): ToolPkgNativeMethod = exports[name]
        ?: throw UnsupportedOperationException("Unknown public method: $name")
}

/** 每个包管理器持有固定的宿主提供表。没有公开的脚本注册入口，也不生成占位容器。 */
internal class ToolPkgNativeDependencies(providers: Collection<ToolPkgNativeProvider> = emptyList()) {
    private val registered = providers.associateBy { it.id }
    private val reserved = registered.keys.mapTo(hashSetOf()) { it.lowercase() }
    val ids: Set<String> get() = registered.keys

    init { require(reserved.size == providers.size) { "Conflicting native dependency IDs" } }

    fun reserves(name: String): Boolean = name.trim().lowercase() in reserved

    fun conflictsWith(runtime: ToolPkgContainerRuntime): Boolean =
        reserves(runtime.packageName) || runtime.subpackages.any { reserves(it.packageName) || reserves(it.subpackageId) }

    operator fun get(name: String): ToolPkgNativeProvider? = registered[name]

    fun validate(source: ToolPkgContainerRuntime, requirement: ToolPkgManifestRequirement): ToolPkgNativeProvider {
        val provider = requireNotNull(registered[requirement.id]) { "Unknown native dependency: ${requirement.id}" }
        val api = ToolPkgApiCompatibility.parseDeclaredApiVersion(source.apiVersion)
        require(ToolPkgApiContract.identify(api).isV2) { "Native dependencies require ToolPkg API 2" }
        require(source.packageName != provider.id) { "A package cannot depend on itself" }
        requirement.targetVersionFailure(provider.version)?.let { throw IllegalArgumentException(it) }
        return provider
    }

    suspend fun invoke(
        source: ToolPkgContainerRuntime,
        target: String,
        method: String,
        payload: Any,
        isActive: () -> Boolean,
        permit: suspend (String) -> Unit,
    ): Any {
        val declared = (source.requires + source.optionalRequires).singleOrNull { it.id == target }
            ?: throw SecurityException("Undeclared dependency")
        val handler = validate(source, declared).method(method)
        suspend fun checkActive() {
            currentCoroutineContext().ensureActive()
            if (!isActive()) throw SecurityException("Inactive dependency or caller")
        }
        checkActive()
        permit(handler.permission)
        // 用户确认期间调用方可能被停用、替换，或者提供者已被挂起。
        checkActive()
        val result = handler.execute(ToolPkgDependencyCaller(source.packageName, source.apiVersion), payload)
        checkActive()
        return result
    }
}
