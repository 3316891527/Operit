package com.ai.assistance.operit.core.extensions.toolpkg

import com.ai.assistance.operit.core.tools.packTool.runtime.ToolPkgRuntimeOwner
import com.ai.assistance.operit.core.application.OperitApplication
import com.ai.assistance.operit.core.tools.runtime.AIToolHandler
import com.ai.assistance.operit.core.tools.packTool.runtime.PackageManager
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgContainerRuntime
import com.ai.assistance.operit.core.extensions.toolpkg.sortedByToolPkgLoadOrder
import com.ai.assistance.operit.core.extensions.OperitPlugin
import com.ai.assistance.operit.core.extensions.lifecycle.AppLifecycleEvent
import com.ai.assistance.operit.core.extensions.lifecycle.AppLifecycleHookParams
import com.ai.assistance.operit.core.extensions.lifecycle.AppLifecycleHookPlugin
import com.ai.assistance.operit.core.extensions.lifecycle.AppLifecycleHookPluginRegistry
import com.ai.assistance.operit.core.extensions.lifecycle.AppLifecycleReplayEvent
import com.ai.assistance.operit.core.extensions.toolpkg.ToolPkgAppLifecycleHookRegistration
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.CoroutineScope
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private object ToolPkgAppLifecycleHookPlugin : AppLifecycleHookPlugin {
    private const val TAG = "ToolPkgLifecyclePlugin"
    @Volatile
    private var hooksByEvent: Map<String, List<ToolPkgAppLifecycleHookRegistration>> = emptyMap()

    override val id: String = "builtin.toolpkg.app-lifecycle"

    override suspend fun onEvent(
        event: AppLifecycleEvent,
        params: AppLifecycleHookParams
    ) {
        ToolPkgHostEvents.onLifecycle(event)
        val hooks = hooksByEvent[event.wireName.trim().lowercase()].orEmpty()
        dispatchHooks(
            hooks = hooks,
            params = params
        )
    }

    fun syncToolPkgRegistrations(
        activeContainers: List<ToolPkgContainerRuntime>,
        owners: Map<String, ToolPkgRuntimeOwner>,
    ): Map<String, List<ToolPkgAppLifecycleHookRegistration>> {
        val previousHooksByEvent = hooksByEvent
        val nextHooksByEvent =
            activeContainers.flatMap { runtime ->
                    val owner = owners[runtime.packageName] ?: return@flatMap emptyList<ToolPkgAppLifecycleHookRegistration>()
                    runtime.appLifecycleHooks.mapNotNull { hook ->
                        val normalizedEvent = hook.event.trim().lowercase()
                        if (normalizedEvent.isBlank()) {
                            null
                        } else {
                            ToolPkgAppLifecycleHookRegistration(
                                owner = owner,
                                containerPackageName = runtime.packageName,
                                hookId = hook.id,
                                event = hook.event,
                                functionName = hook.function,
                                functionSource = hook.functionSource
                            )
                        }
                    }
                }
                .groupBy { hook -> hook.event.trim().lowercase() }
                .mapValues { (_, hooks) ->
                    hooks.sortedByToolPkgLoadOrder(
                        activeContainers = activeContainers,
                        containerPackageName = ToolPkgAppLifecycleHookRegistration::containerPackageName,
                        registrationId = ToolPkgAppLifecycleHookRegistration::hookId
                    )
                }
        hooksByEvent = nextHooksByEvent

        return nextHooksByEvent.mapValues { (eventKey, hooks) ->
            val previousSet = previousHooksByEvent[eventKey].orEmpty().toSet()
            hooks.filterNot { it in previousSet }
        }.filterValues { hooks -> hooks.isNotEmpty() }
    }

    suspend fun replayHooks(
        replayEvents: List<AppLifecycleReplayEvent>,
        hooksToReplayByEvent: Map<String, List<ToolPkgAppLifecycleHookRegistration>>
    ) {
        for (replayEvent in replayEvents) {
            val eventKey = replayEvent.event.wireName.trim().lowercase()
            val hooks = hooksToReplayByEvent[eventKey].orEmpty()
            if (hooks.isEmpty()) {
                continue
            }
            AppLogger.i(
                TAG,
                "Replaying app lifecycle event to newly loaded toolpkg hooks: event=${replayEvent.event.wireName}, hookCount=${hooks.size}"
            )
            dispatchHooks(
                hooks = hooks,
                params = replayEvent.params
            )
        }
    }

    private suspend fun dispatchHooks(
        hooks: List<ToolPkgAppLifecycleHookRegistration>,
        params: AppLifecycleHookParams
    ) {
        val context = params.context
        val packageManager =
            PackageManager.getInstance(
                context,
                AIToolHandler.getInstance(context)
            )

        for (hook in hooks) {
            if (!hook.owner.active) continue
            val result =
                withContext(Dispatchers.IO) {
                    packageManager.toolPkgFacade.runToolPkgMainHook(
                        expectedOwner = hook.owner,
                        containerPackageName = hook.containerPackageName,
                        functionName = hook.functionName,
                        event = hook.event,
                        pluginId = hook.hookId,
                        inlineFunctionSource = hook.functionSource,
                        eventPayload =
                            mapOf(
                                "extras" to params.extras
                            )
                    )
                }
            result.onFailure { error ->
                AppLogger.e(
                    TAG,
                    "ToolPkg app lifecycle hook failed: ${hook.containerPackageName}:${hook.hookId}",
                    error
                )
            }
        }
    }
}

object ToolPkgLifecyclePlugin : OperitPlugin {
    override val id: String = "builtin.toolpkg.lifecycle"
    private val installed = AtomicBoolean(false)
    private val replayScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val runtimeChangeListener =
        PackageManager.ToolPkgRuntimeChangeListener { activeContainers ->
            val owners = toolPkgPackageManager().toolPkgOwners.value
            syncAndReplayToolPkgLifecycleHooks(activeContainers, owners)
            ToolPkgHostEvents.sync(activeContainers, owners)
        }

    override fun register() {
        if (!installed.compareAndSet(false, true)) {
            return
        }
        AppLifecycleHookPluginRegistry.register(ToolPkgAppLifecycleHookPlugin)

        val context = OperitApplication.instance.applicationContext
        val packageManager = PackageManager.getInstance(context, AIToolHandler.getInstance(context))
        packageManager.addToolPkgRuntimeChangeListener(runtimeChangeListener)
    }

    private fun syncAndReplayToolPkgLifecycleHooks(
        activeContainers: List<ToolPkgContainerRuntime>,
        owners: Map<String, ToolPkgRuntimeOwner>,
    ) {
        val hooksToReplayByEvent = ToolPkgAppLifecycleHookPlugin.syncToolPkgRegistrations(
            activeContainers, owners
        )
        val replayEvents = AppLifecycleHookPluginRegistry.getReplayableApplicationEvents()
        if (hooksToReplayByEvent.isEmpty() || replayEvents.isEmpty()) {
            return
        }
        replayScope.launch {
            ToolPkgAppLifecycleHookPlugin.replayHooks(
                replayEvents = replayEvents,
                hooksToReplayByEvent = hooksToReplayByEvent
            )
        }
    }
}
