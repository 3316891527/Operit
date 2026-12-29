package com.ai.assistance.operit.core.tools.javascript

import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgApiContract
import com.ai.assistance.operit.core.tools.packTool.runtime.ToolPkgRuntimeOwner
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Job
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolPkgMainRuntimeTest {
    private val runtime = ToolPkgMainRuntime()
    private val owner = ToolPkgRuntimeOwner("demo")
    private val version = ToolPkgApiContract.V200.version
    private val parent = Job()

    @Test fun simultaneousColdEntriesBindOnlyOneMainJob() {
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(4)
        try {
            val jobs = List(24) {
                pool.submit<ToolPkgMainRuntime.Binding> {
                    start.await()
                    runtime.bind(owner, version, parent)
                }
            }
            start.countDown()
            val main = jobs.first().get(10, TimeUnit.SECONDS)
            jobs.forEach { assertSame(main, it.get(10, TimeUnit.SECONDS)) }
            assertSame(main, runtime.resolve(main.id))
            assertNull(runtime.resolve("request"))
            assertSame(main.job, parent.children.single())
        } finally {
            pool.shutdownNow()
            parent.cancel()
        }
    }

    @Test fun disableAndReplacementCannotBorrowTheOldMainBinding() {
        val first = runtime.bind(owner, version, parent)
        val other = ToolPkgRuntimeOwner(owner.packageName)
        assertThrows(IllegalStateException::class.java) { runtime.bind(other, version, parent) }
        assertThrows(IllegalStateException::class.java) { runtime.bind(owner, ToolPkgApiContract.V201.version, parent) }
        owner.revoke()
        assertNull(runtime.resolve(first.id))
        assertThrows(IllegalStateException::class.java) { runtime.bind(owner, version, parent) }
        runtime.clear()
        assertFalse(first.job.isActive)
        val next = runtime.bind(other, ToolPkgApiContract.V201.version, parent)
        assertNotEquals(first.id, next.id)
        assertNull(runtime.resolve(first.id))
        assertSame(next, runtime.resolve(next.id))
        parent.cancel()
        assertNull(runtime.resolve(next.id))
    }

    @Test fun resetCancelsOnlyMainWorkAndDoesNotReviveOldCallbacks() {
        val first = runtime.bind(owner, version, parent)
        val timer = Job(first.job)
        val sibling = Job(parent)
        repeat(2) { runtime.clear() }
        assertTrue(timer.isCancelled)
        assertTrue(sibling.isActive)
        val fresh = runtime.bind(owner, version, parent)
        assertNotEquals(first.id, fresh.id)
        assertNull(runtime.resolve(first.id))
        assertSame(fresh, runtime.resolve(fresh.id))
        parent.cancel()
        assertTrue(fresh.job.isCancelled)
    }

    @Test fun legacyContractsNeverAcquireAMainBinding() {
        for (contract in ToolPkgApiContract.entries.filterNot { it.isV2 }) {
            assertThrows(IllegalStateException::class.java) { runtime.bind(owner, contract.version, parent) }
        }
        assertTrue(parent.children.none())
        parent.cancel()
    }
}
