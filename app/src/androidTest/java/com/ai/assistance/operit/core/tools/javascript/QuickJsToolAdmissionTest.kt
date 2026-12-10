package com.ai.assistance.operit.core.tools.javascript

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class QuickJsToolAdmissionTest {
    @Suppress("UNUSED_PARAMETER")
    class Host(private val request: () -> Unit) {
        fun callToolAsync(callback: String, type: String, name: String, params: String) = request()
        fun callToolAsyncStreaming(callback: String, intermediate: String, type: String, name: String, params: String) = request()
    }

    @Test(timeout = 10_000)
    fun realHostRefusalRejectsBothPromisesAndReleasesTheirCallbacks() {
        val dispatcher = JsAsyncToolDispatcher(1)
        val scope = CoroutineScope(SupervisorJob())
        val delivery = Job()
        val occupied = dispatcher.dispatch(scope) { delivery }
        try {
            OperitQuickJsEngine().use { engine ->
                engine.bindNativeInterface(Host { dispatcher.dispatch(scope) { null } })
                buildInitRuntimeModules("/downloads", "/clean").filter {
                    it.fileName == "quickjs/init/runtime-expose.js" || it.fileName == "quickjs/init/runtime-tool-call.js"
                }.forEach { engine.evaluate<Any?>(it.source, it.fileName) }
                engine.evaluate<Any?>("""
                    globalThis.busy = 0;
                    function observe(error) {
                        if (String(error).includes('limit 1')) ++globalThis.busy;
                    }
                    toolCall('file_exists', {}).catch(observe);
                    toolCall('file_exists', {}, {onIntermediateResult() {}}).catch(observe);
                    null;
                """.trimIndent())
                assertEquals(2, engine.evaluate<Int>("globalThis.busy"))
                assertEquals(0, engine.evaluate<Int>("Object.keys(globalThis).filter(k => k.startsWith('__operit_tool_')).length"))
            }
        } finally {
            delivery.complete()
            runBlocking { occupied.join() }
            scope.cancel()
        }
    }
}
