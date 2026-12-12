package com.ai.assistance.operit.data.recovery

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MainProcessControllerTest {
    private val packageName = "com.ai.assistance.operit.debug"
    private val uid = 10862
    private val repairPid = 200
    private val main = MainProcessController.ProcessInfo(100, packageName, uid, 100)

    private fun matches(process: MainProcessController.ProcessInfo): Boolean =
        MainProcessController.isMainProcess(process, packageName, uid, repairPid)

    @Test
    fun mainProcessIsDetectedWithOnlyAServiceOrCachedComponents() {
        for (importance in listOf(100, 125, 200, 300, 400)) {
            assertTrue(matches(main.copy(importance = importance)))
        }
    }

    @Test
    fun repairCrashAndOtherSuffixProcessesAreExcluded() {
        for (suffix in listOf(":repair", ":crash", ":worker")) {
            assertFalse(matches(main.copy(processName = packageName + suffix)))
        }
        assertFalse(matches(main.copy(pid = repairPid)))
        assertFalse(matches(main.copy(pid = 0)))
    }

    @Test
    fun differentInstallationsAndUidsAreExcluded() {
        assertFalse(matches(main.copy(processName = "com.ai.assistance.operit.kong")))
        assertFalse(matches(main.copy(processName = packageName + ".other")))
        assertFalse(matches(main.copy(uid = uid + 1)))
    }
}
