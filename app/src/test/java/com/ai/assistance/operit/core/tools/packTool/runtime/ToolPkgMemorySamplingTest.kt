package com.ai.assistance.operit.core.tools.packTool.runtime

import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class ToolPkgMemorySamplingTest {
    @Test
    fun aSampleCanBeOmittedOnOomAndCollectedAgain() {
        val sample = ToolPkgRuntimeMonitor.MemorySample(1L, 8L, 10L, 12L)
        val oom = OutOfMemoryError("采样分配失败")

        assertSame(sample, ToolPkgRuntimeMonitor.captureMemorySample { sample })
        assertNull(ToolPkgRuntimeMonitor.captureMemorySample { throw oom })
        assertSame(sample, ToolPkgRuntimeMonitor.captureMemorySample { sample })
    }

    @Test
    fun propagatesOtherFailures() {
        val interrupted = InterruptedException("采样等待被中断")

        val failure = assertThrows(InterruptedException::class.java) {
            ToolPkgRuntimeMonitor.captureMemorySample { throw interrupted }
        }

        assertSame(interrupted, failure)
    }
}
