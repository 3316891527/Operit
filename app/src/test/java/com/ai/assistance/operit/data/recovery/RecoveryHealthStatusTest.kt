package com.ai.assistance.operit.data.recovery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RecoveryHealthStatusTest {
    @Test
    fun anOccupiedOrUnknownProcessLeavesRoomChecksIncomplete() {
        for (process in listOf(MainProcessController.State.RUNNING, MainProcessController.State.UNKNOWN)) {
            for (hasRepairableIssue in listOf(false, true)) {
                val status = RoomDatabaseHealthManager.reportStatus(false, hasRepairableIssue, process)
                assertEquals(RoomDatabaseHealthManager.Status.CHECK_INCOMPLETE, status)
                val report = RoomDatabaseHealthManager.Report(
                    status, "", "/test/app_database", emptyList(),
                    listOf(RoomDatabaseHealthManager.RepairAction.REBUILD_INDEXES),
                )
                assertFalse(report.canRepair)
            }
        }
    }

    @Test
    fun repairablePreferencesWaitForTheMainProcessWithoutTurningRed() {
        for (process in listOf(MainProcessController.State.RUNNING, MainProcessController.State.UNKNOWN)) {
            val status = PreferencesHealthManager.reportStatus(false, true, process)
            assertEquals(PreferencesHealthManager.Status.CHECK_INCOMPLETE, status)
            assertFalse(PreferencesHealthManager.Report(status, "", emptyList(), listOf("test.preferences_pb")).canRepair)
            assertEquals(PreferencesHealthManager.Status.HEALTHY,
                PreferencesHealthManager.reportStatus(false, false, process))
        }
    }

    @Test
    fun actualFailuresRemainErrorsEvenWhenTheProcessBlocksOtherChecks() {
        for (process in MainProcessController.State.entries) {
            assertEquals(RoomDatabaseHealthManager.Status.MANUAL_RECOVERY_REQUIRED,
                RoomDatabaseHealthManager.reportStatus(true, true, process))
            assertEquals(PreferencesHealthManager.Status.MANUAL_RECOVERY_REQUIRED,
                PreferencesHealthManager.reportStatus(true, true, process))
        }
    }

    @Test
    fun aStoppedProcessAllowsCompletedChecksToDetermineTheReport() {
        val stopped = MainProcessController.State.NOT_RUNNING
        assertEquals(RoomDatabaseHealthManager.Status.HEALTHY,
            RoomDatabaseHealthManager.reportStatus(false, false, stopped))
        assertEquals(RoomDatabaseHealthManager.Status.NEEDS_REPAIR,
            RoomDatabaseHealthManager.reportStatus(false, true, stopped))
        assertEquals(PreferencesHealthManager.Status.HEALTHY,
            PreferencesHealthManager.reportStatus(false, false, stopped))
        assertEquals(PreferencesHealthManager.Status.NEEDS_REPAIR,
            PreferencesHealthManager.reportStatus(false, true, stopped))
    }
}
