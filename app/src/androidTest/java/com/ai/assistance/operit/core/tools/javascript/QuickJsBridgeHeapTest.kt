package com.ai.assistance.operit.core.tools.javascript

import java.util.concurrent.ConcurrentHashMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickJsBridgeHeapTest {
    class ScannerBridge {
        val objects = ConcurrentHashMap<String, Any>()

        fun javaNewInstance(type: String, args: String): String =
            JsJavaBridgeDelegates.newInstance(type, args, objects)

        fun javaHasInstanceMethod(handle: String, name: String): String =
            JsJavaBridgeDelegates.hasInstanceMethod(handle, name, objects)

        fun javaCallInstance(handle: String, name: String, args: String): String =
            JsJavaBridgeDelegates.callInstance(handle, name, args, objects)

        fun __javaReleaseInstanceInternal(handle: String): String =
            JsJavaBridgeDelegates.releaseInstance(handle, objects)
    }

    @Test
    fun allocatedBytesTrackLiveStorageAndPeakAcrossGrowthAndRelease() {
        OperitQuickJsEngine().use { engine ->
            val initial = engine.getMemoryUsage().mallocSizeBytes
            assertTrue("运行时初始化分配应计入 QuickJS", initial > 0)
            engine.evaluate<Any?>("globalThis.b = new ArrayBuffer(524288); void 0")
            val held = engine.getMemoryUsage()
            assertTrue(held.mallocSizeBytes >= initial + 500_000)
            assertTrue(held.peakMallocSizeBytes >= held.mallocSizeBytes)
            engine.evaluate<Any?>("globalThis.b = null")
            val after = engine.getMemoryUsage()
            assertTrue(after.mallocSizeBytes > 0 && after.mallocSizeBytes <= held.mallocSizeBytes - 500_000)
            engine.resetMemoryPeak()
            val reset = engine.getMemoryUsage()
            assertEquals(reset.mallocSizeBytes, reset.peakMallocSizeBytes)
        }
    }

    @Test
    fun rejectedAllocationPreservesConfiguredLimitAndPreviousBuffer() {
        val host = object : QuickJsNativeRuntime.HostBridge {
            override fun onCall(method: String, argsJson: String?): String? = null
        }
        QuickJsNativeRuntime.create(host).use { runtime ->
            runtime.setExecutionLimits(3L * 1024 * 1024, 2000)
            assertTrue(runtime.eval("globalThis.kept = new Uint8Array(32768); kept[17] = 79;").success)
            val rejected = runtime.eval("try { new ArrayBuffer(4 * 1024 * 1024); false } catch (error) { true }")
            assertEquals("true", rejected.valueJson)
            assertEquals("79", runtime.eval("kept[17]").valueJson)
            assertEquals("4096", runtime.eval("new ArrayBuffer(4096).byteLength").valueJson)
        }
    }

    @Test
    fun ordinaryAllocationReleasesExpiredJavaProxiesAndPreservesReachableScanner() {
        OperitQuickJsEngine().use { engine ->
            val bridge = ScannerBridge()
            engine.bindNativeInterface(bridge)
            engine.evaluate<Any?>(buildJavaClassBridgeDefinition())
            engine.evaluate<Any?>("""
                globalThis.keptScanner = Java.newInstance('java.util.Scanner', 'retained');
                (function () {
                    const input = 'x'.repeat(16384);
                    for (let i = 0; i < 24; i++) {
                        const scanner = Java.newInstance('java.util.Scanner', input);
                        try {
                            if (scanner.next().length !== input.length) throw Error('length');
                        } finally { scanner.close(); }
                    }
                })();
            """.trimIndent())
            // 让真实解释器按分配量自行回收并执行终结任务，同时保留一个仍可调用的代理。
            allocateObjects(engine, 8192)
            assertEquals(1, bridge.objects.size)
            assertEquals("retained", engine.evaluate<String>("keptScanner.next()"))
            engine.evaluate<Any?>("keptScanner.close(); globalThis.keptScanner = null;")
            allocateObjects(engine, 32768)
            assertTrue(bridge.objects.isEmpty())
        }
    }

    private fun allocateObjects(engine: OperitQuickJsEngine, count: Int) {
        engine.evaluate<Any?>("""
            (function () {
                const entries = [];
                for (let i = 0; i < $count; i++) entries.push({ index: i, values: [i] });
                return entries.length;
            })();
        """.trimIndent())
    }
}
