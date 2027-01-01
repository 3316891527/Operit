package com.ai.assistance.operit.ui.theme.script

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ai.assistance.operit.core.theme.studio.ThemeViewportReads
import com.ai.assistance.operit.data.theme.script.ThemeScriptViewport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ThemeViewportObserverAndroidTest {
    private suspend fun await(condition: () -> Boolean) = withTimeout(5000L) {
        while (!condition()) {
            Snapshot.sendApplyNotifications()
            delay(10)
        }
    }

    @Test fun unusedHeightIsNotReadAfterInitialEvaluation() = runBlocking {
        for (mask in listOf(0, ThemeViewportReads.WIDTH, ThemeViewportReads.WIDTH_CLASS)) {
            val height = mutableStateOf(640f)
            var reads = 0
            var calls = 0
            var published = 0
            val job = launch {
                observeThemeViewport(read = { fields ->
                    val h = if (fields.needsHeight) { reads++; height.value } else 0f
                    ThemeScriptViewport(360f, h, 1f, 1f)
                }, evaluate = { ThemeViewportResult(++calls, ThemeViewportReads(mask)) }) { published = it }
            }
            try {
                await { published == 1 }
                Snapshot.sendApplyNotifications()
                delay(20)
                val afterLoad = reads
                for (next in listOf(540f, 340f, 500f, 640f)) {
                    height.value = next
                    Snapshot.sendApplyNotifications()
                    delay(100)
                }
                assertEquals(1, calls)
                assertEquals(afterLoad, reads)
            } finally { job.cancelAndJoin() }
        }
    }

    @Test fun aNewBranchCannotPublishHeightThatChangedDuringEvaluation() = runBlocking {
        val width = mutableStateOf(360f)
        val height = mutableStateOf(640f)
        val started = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val accepted = mutableListOf<Float>()
        val job = launch {
            observeThemeViewport(read = { fields ->
                ThemeScriptViewport(width.value, if (fields.needsHeight) height.value else 0f, 1f, 1f)
            }, evaluate = { view ->
                if (view.widthDp < 400f) ThemeViewportResult(-1f, ThemeViewportReads(ThemeViewportReads.WIDTH))
                else {
                    started.complete(Unit)
                    resume.await()
                    ThemeViewportResult(view.heightDp, ThemeViewportReads.All)
                }
            }) { accepted.add(it) }
        }
        try {
            await { accepted.isNotEmpty() }
            Snapshot.sendApplyNotifications()
            delay(20)
            width.value = 480f
            await { started.isCompleted }
            height.value = 330f
            Snapshot.sendApplyNotifications()
            resume.complete(Unit)
            await { accepted.last() == 330f }
            assertEquals(listOf(-1f, 330f), accepted)
        } finally { job.cancelAndJoin() }
    }
}
