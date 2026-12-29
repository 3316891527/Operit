package com.ai.assistance.operit.core.extensions.toolpkg

import com.ai.assistance.operit.core.tools.packTool.runtime.ToolPkgRuntimeOwner
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgEventSpec
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.ai.assistance.operit.core.application.OperitApplication
import com.ai.assistance.operit.core.extensions.lifecycle.AppLifecycleEvent
import com.ai.assistance.operit.core.tools.javascript.extractJsExecutionErrorMessage
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgContainerRuntime
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgDeferredHook
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

/** 只转发真实的进程事件和受限系统广播，不传递原始 Intent、附加字段或进程外唤醒能力。 */
internal object ToolPkgHostEvents {
    private class Target(val owner: ToolPkgContainerRuntime, val hook: ToolPkgDeferredHook, val lease: ToolPkgRuntimeOwner) {
        val spec = ToolPkgEventSpec(hook.options)
        override fun equals(other: Any?) = other is Target && lease === other.lease && owner === other.owner && hook == other.hook
        override fun hashCode() = 31 * System.identityHashCode(lease) + hook.hashCode()
    }
    private class Broadcast(val binding: Target, val payload: Map<String, Any?>)
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val clock = ToolPkgEventClock<Target>(scope, System::currentTimeMillis)
    private val incoming = Channel<Broadcast>(64)
    @Volatile private var active = emptySet<Target>()
    private var registered = emptySet<String>()
    private val context get() = OperitApplication.instance.applicationContext
    private val topics = mapOf(
        Intent.ACTION_POWER_CONNECTED to "system.power.connected",
        Intent.ACTION_POWER_DISCONNECTED to "system.power.disconnected",
        Intent.ACTION_BATTERY_LOW to "system.battery.low",
        Intent.ACTION_BATTERY_OKAY to "system.battery.okay",
        Intent.ACTION_SCREEN_ON to "system.screen.on",
        Intent.ACTION_SCREEN_OFF to "system.screen.off",
        Intent.ACTION_USER_PRESENT to "system.user.present",
        Intent.ACTION_TIME_TICK to "system.time.tick",
        Intent.ACTION_DATE_CHANGED to "system.date.changed",
        Intent.ACTION_TIMEZONE_CHANGED to "system.timezone.changed",
        Intent.ACTION_AIRPLANE_MODE_CHANGED to "system.airplane_mode.changed",
    )
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val action = intent.action ?: return
            val topic = topics[action] ?: return
            val data = when (action) {
                Intent.ACTION_POWER_CONNECTED, Intent.ACTION_POWER_DISCONNECTED -> mapOf("connected" to (action == Intent.ACTION_POWER_CONNECTED))
                Intent.ACTION_BATTERY_LOW, Intent.ACTION_BATTERY_OKAY -> mapOf("low" to (action == Intent.ACTION_BATTERY_LOW))
                Intent.ACTION_SCREEN_ON, Intent.ACTION_SCREEN_OFF -> mapOf("screenOn" to (action == Intent.ACTION_SCREEN_ON))
                Intent.ACTION_USER_PRESENT -> mapOf("present" to true)
                Intent.ACTION_AIRPLANE_MODE_CHANGED -> {
                    if (!intent.hasExtra("state")) return
                    mapOf("enabled" to intent.getBooleanExtra("state", false))
                }
                Intent.ACTION_TIME_TICK, Intent.ACTION_DATE_CHANGED, Intent.ACTION_TIMEZONE_CHANGED ->
                    mapOf("timestampMillis" to System.currentTimeMillis(), "timezone" to java.util.TimeZone.getDefault().id)
                else -> return
            }
            broadcast(topic, data)
        }
    }

    init {
        scope.launch { for (event in incoming) dispatch(event.binding, event.payload) }
    }

    @Synchronized
    fun sync(containers: List<ToolPkgContainerRuntime>, owners: Map<String, ToolPkgRuntimeOwner>) {
        // 即使恢复时复用了同一个包快照，广播队列中的旧事件也不能进入新引擎。
        val next = containers.flatMap { owner ->
            val lease = owners[owner.packageName] ?: return@flatMap emptyList<Target>()
            owner.extensions.deferred.filter { it.kind == "registerHostEventHook" }.map { Target(owner, it, lease) }
        }.filter { it.spec.enabled }.toSet()
        active = next
        clock.sync(next.associateWith { it.spec }) { target, due, actual ->
            val spec = target.spec
            val trigger = jsonObjectToMap(spec.trigger)
            val fired = mutableMapOf<String, Any?>("containerPackageName" to target.owner.packageName,
                "hookId" to target.hook.id, "source" to spec.source, "trigger" to trigger,
                "scheduledAtMillis" to due, "firedAtMillis" to actual, spec.field to spec.duration)
            if ("payload" in trigger) fired["payload"] = trigger["payload"]
            dispatch(target, fired)
        }
        val actions = topics.filterValues { topic -> next.any { it.spec.accepts(topic) } }.keys
        if (actions == registered) return
        if (registered.isNotEmpty()) context.unregisterReceiver(receiver)
        registered = emptySet()
        if (actions.isNotEmpty()) {
            val filter = IntentFilter().apply { actions.forEach { addAction(it) } }
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            registered = actions
        }
    }

    fun onLifecycle(event: AppLifecycleEvent) {
        val state = when (event) {
            AppLifecycleEvent.ACTIVITY_RESUME -> "resumed"
            AppLifecycleEvent.ACTIVITY_PAUSE -> "inactive"
            AppLifecycleEvent.APPLICATION_BACKGROUND -> "paused"
            AppLifecycleEvent.APPLICATION_TERMINATE -> "detached"
            else -> return
        }
        broadcast("app.lifecycle.$state", mapOf("state" to state))
    }

    private fun broadcast(topic: String, data: Map<String, Any?>) {
        val payload = mapOf("topic" to topic, "platform" to "android", "data" to data,
            "occurredAtMillis" to System.currentTimeMillis())
        for (target in active) {
            if (target.spec.accepts(topic) && incoming.trySend(Broadcast(target, payload)).isFailure) {
                AppLogger.w("ToolPkgHostEvents", "广播队列已满：${target.hook.id}")
            }
        }
    }

    private suspend fun dispatch(target: Target, payload: Map<String, Any?>) {
        if (!target.lease.active || target !in active) return
        try {
            val manager = toolPkgPackageManager()
            if (manager.getEnabledToolPkgContainerRuntimes().none { it === target.owner }) return
            currentCoroutineContext().ensureActive()
            val hook = target.hook
            val result = manager.toolPkgFacade.runToolPkgMainHook(
                expectedOwner = target.lease,
                containerPackageName = target.owner.packageName, functionName = hook.handler.function,
                event = "toolpkg_host_event", eventName = "host_event", pluginId = hook.id,
                inlineFunctionSource = hook.handler.source, timeoutMillis = 30_000L,
                eventPayload = mapOf("eventSource" to target.spec.source, "hookId" to hook.id,
                    "trigger" to jsonObjectToMap(target.spec.trigger), "payload" to payload),
            ).getOrThrow()
            check(extractJsExecutionErrorMessage(result) == null)
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            AppLogger.w("ToolPkgHostEvents", "事件被取消：${target.hook.id}")
        } catch (e: Exception) {
            AppLogger.w("ToolPkgHostEvents", "${target.owner.packageName}:${target.hook.id} ${e.javaClass.simpleName}")
        }
    }
}
