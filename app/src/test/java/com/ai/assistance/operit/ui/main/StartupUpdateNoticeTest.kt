package com.ai.assistance.operit.ui.main

import androidx.compose.material3.SnackbarResult
import com.ai.assistance.operit.data.updates.UpdateStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class StartupUpdateNoticeTest {
    private val updates = listOf(
        UpdateStatus.Available("2.1.0", "release", "notes", "apk"),
        UpdateStatus.PatchAvailable("2.0.0+17", "release", "notes", "patch", "meta", "apk"),
    )

    @Test
    fun viewPassesTheExactFullOrPatchResultOnce() = runBlocking {
        val versions = mutableListOf<String>()
        val opened = mutableListOf<UpdateStatus>()
        for (update in updates) {
            offerStartupUpdate(update, { version ->
                versions += version
                SnackbarResult.ActionPerformed
            }) { opened += it }
        }
        assertEquals(listOf("2.1.0", "2.0.0+17"), versions)
        assertEquals(2, opened.size)
        updates.forEachIndexed { index, update -> assertSame(update, opened[index]) }
    }

    @Test
    fun dismissalOrTimeoutDoesNotNavigate() = runBlocking {
        for (update in updates) {
            offerStartupUpdate(update, { SnackbarResult.Dismissed }) { error("关闭提示不应跳转") }
        }
    }

    @Test
    fun noReleaseDoesNotShowNotice() = runBlocking {
        for (status in listOf(UpdateStatus.Initial, UpdateStatus.Checking, UpdateStatus.UpToDate, UpdateStatus.Error("离线"))) {
            offerStartupUpdate(status, { error("没有新版本时不应提醒") }) { error("不应跳转") }
        }
    }

    @Test(expected = CancellationException::class)
    fun leavingWhileWaitingPropagatesCancellation() = runBlocking {
        offerStartupUpdate(updates.first(), { throw CancellationException() }) { error("已取消的提示不应跳转") }
    }
}
