package com.ai.assistance.operit.core.extensions.toolpkg

import com.ai.assistance.operit.data.config.model.ApiProviderType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.ai.assistance.operit.core.tools.packTool.runtime.PackageManager
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgContainerRuntime
import java.util.concurrent.atomic.AtomicBoolean

internal object ToolPkgAiProviderRegistry {
    private val installed = AtomicBoolean(false)

    private val providers = MutableStateFlow<Map<String, ToolPkgAiProviderRegistration>>(emptyMap())
    val active = providers.asStateFlow()

    private val runtimeChangeListener =
        PackageManager.ToolPkgRuntimeChangeListener { activeContainers ->
            syncToolPkgRegistrations(activeContainers)
        }

    fun register() {
        if (!installed.compareAndSet(false, true)) {
            return
        }
        val manager = toolPkgPackageManager()
        manager.addToolPkgRuntimeChangeListener(runtimeChangeListener)
    }

    fun get(providerId: String): ToolPkgAiProviderRegistration? {
        register()
        return providers.value[providerId.trim().lowercase()]
    }

    fun list(): List<ToolPkgAiProviderRegistration> {
        register()
        return providers.value.values.toList()
    }

    fun releasedTokenProviderAliases(): Map<String, String> =
        buildMap {
            list().forEach { registration ->
                registration.releasedTokenProviderAliases.forEach { (alias, identity) ->
                    val previous = put(alias, identity)
                    require(previous == null || previous == identity) {
                        "Conflicting ToolPkg token provider alias: $alias"
                    }
                }
            }
        }

    private var owners = emptyMap<String, ToolPkgContainerRuntime>()

    @Synchronized
    private fun syncToolPkgRegistrations(activeContainers: List<ToolPkgContainerRuntime>) {
        val previous = providers.value
        val registrations =
            activeContainers
                .flatMap { runtime ->
                    runtime.aiProviders.filter { ApiProviderType.fromProviderTypeId(it.id) == null }.map { provider ->
                        val existing = previous[provider.id.trim().lowercase()]
                        if (owners[runtime.packageName] === runtime && existing?.containerPackageName == runtime.packageName) {
                            return@map existing
                        }
                        ToolPkgAiProviderRegistration(
                            containerPackageName = runtime.packageName,
                            providerId = provider.id,
                            displayName = provider.displayName,
                            description = provider.description,
                            extras = provider.extras,
                            listModelsFunctionName = provider.listModelsHandler.function,
                            listModelsFunctionSource = provider.listModelsHandler.functionSource,
                            sendMessageFunctionName = provider.sendMessageHandler.function,
                            sendMessageFunctionSource = provider.sendMessageHandler.functionSource,
                            testConnectionFunctionName = provider.testConnectionHandler.function,
                            testConnectionFunctionSource =
                                provider.testConnectionHandler.functionSource,
                            calculateInputTokensFunctionName =
                                provider.calculateInputTokensHandler.function,
                            calculateInputTokensFunctionSource =
                                provider.calculateInputTokensHandler.functionSource
                        )
                    }
                }
                .sortedByToolPkgLoadOrder(
                    activeContainers = activeContainers,
                    containerPackageName = ToolPkgAiProviderRegistration::containerPackageName,
                    registrationId = ToolPkgAiProviderRegistration::providerId
                )
        owners = activeContainers.filter { it.aiProviders.isNotEmpty() }.associateBy { it.packageName }
        // 重名的提供商不能按加载顺序接管另一个插件已保存的配置。
        providers.value = registrations.groupBy { it.providerId.trim().lowercase() }
            .filterValues { it.size == 1 }.mapValues { it.value.single() }
    }
}
