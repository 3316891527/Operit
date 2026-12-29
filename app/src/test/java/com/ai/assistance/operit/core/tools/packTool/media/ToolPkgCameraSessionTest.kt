package com.ai.assistance.operit.core.tools.packTool.media

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ToolPkgCameraSessionTest {
    private class TestSurface : ToolPkgCameraSession.Surface {
        override val texture: SurfaceTexture get() = error("测试不访问真实纹理")
        override val rotationDegrees = 0
        var reads = 0
        override fun readVisibleFrame(): Bitmap? {
            reads++
            return null
        }
    }

    private val stage = ToolPkgCameraSession.Stage()
    private val target = TestSurface()
    private var opened = 0
    private var closed = 0

    private fun session(permission: suspend () -> Boolean = { true }) =
        ToolPkgCameraSession("demo", permission) {
            opened++
            AutoCloseable { closed++ }
        }

    @Test
    fun hiddenAndDeniedRequestsNeverStartPreview() = runBlocking {
        var prompts = 0
        val camera = session { prompts++; false }
        camera.setVisible(false)
        camera.toggle(stage)
        assertEquals(0, prompts)
        camera.setVisible(true)
        camera.toggle(stage)
        assertEquals(1, prompts)
        assertNull(camera.preview.value)
        assertEquals(0, opened)
    }

    @Test
    fun lateGrantAfterHideCannotReplaceOrCancelNewRequest() = runBlocking {
        val old = CompletableDeferred<Boolean>()
        val next = CompletableDeferred<Boolean>()
        var prompts = 0
        val camera = session { (if (++prompts == 1) old else next).await() }
        val first = launch(start = CoroutineStart.UNDISPATCHED) { camera.toggle(stage) }
        camera.toggle(stage)
        assertEquals(1, prompts)
        camera.setVisible(false)
        camera.setVisible(true)
        val second = launch(start = CoroutineStart.UNDISPATCHED) { camera.toggle(stage) }
        old.complete(true)
        first.join()
        assertNull(camera.preview.value)
        next.complete(true)
        second.join()
        assertSame(stage, camera.preview.value?.stage)
        assertEquals(2, prompts)
    }

    @Test
    fun removedStageAndCancelledRequestReleaseTheirPendingSlot() = runBlocking {
        val result = CompletableDeferred<Boolean>()
        val camera = session { result.await() }
        val cancelled = launch(start = CoroutineStart.UNDISPATCHED) { camera.toggle(stage) }
        cancelled.cancelAndJoin()
        val removed = launch(start = CoroutineStart.UNDISPATCHED) { camera.toggle(stage) }
        camera.dispose(stage)
        result.complete(true)
        removed.join()
        assertNull(camera.preview.value)
        camera.toggle(stage)
        assertSame(stage, camera.preview.value?.stage)
    }

    @Test
    fun hideReleasesDeviceOnceAndDoesNotResumeOnShow() = runBlocking {
        val camera = session()
        camera.toggle(stage)
        val preview = checkNotNull(camera.preview.value)
        assertEquals(0, opened)
        camera.attach(preview, target)
        camera.attach(preview, target)
        assertEquals(1, opened)
        camera.snapshot(preview)
        assertEquals(1, target.reads)
        camera.setVisible(false)
        assertEquals(1, closed)
        camera.setVisible(true)
        camera.attach(preview, target)
        camera.detach(preview, target)
        camera.dispose(stage)
        camera.snapshot(preview)
        assertNull(camera.preview.value)
        assertEquals(1, opened)
        assertEquals(1, closed)
        assertEquals(1, target.reads)
    }

    @Test
    fun oldTextureAndOtherStageCannotControlNewPreview() = runBlocking {
        val camera = session()
        camera.toggle(stage)
        val old = checkNotNull(camera.preview.value)
        camera.attach(old, target)
        camera.toggle(stage)
        camera.toggle(stage)
        val current = checkNotNull(camera.preview.value)
        assertNotSame(old, current)
        val currentTarget = TestSurface()
        val other = ToolPkgCameraSession.Stage()
        camera.attach(current, currentTarget)
        camera.detach(old, target)
        camera.detach(current, target)
        camera.toggle(other)
        camera.dispose(other)
        camera.snapshot(old)
        assertEquals(0, currentTarget.reads)
        assertSame(current, camera.preview.value)
        assertEquals(1, closed)
        camera.detach(current, currentTarget)
        assertNull(camera.preview.value)
        assertEquals(2, closed)
    }

    @Test
    fun samePackageWindowsDoNotShareCameraOrFrames() = runBlocking {
        val first = session()
        val second = session()
        first.toggle(stage)
        val preview = checkNotNull(first.preview.value)
        first.attach(preview, target)
        second.attach(preview, target)
        second.snapshot(preview)
        second.setVisible(false)
        assertEquals(1, opened)
        assertEquals(0, target.reads)
        assertEquals(0, closed)
        first.dispose(stage)
        assertEquals(1, closed)
    }

    @Test
    fun failedDeviceOpenRequiresAnotherExplicitRequest() = runBlocking {
        val camera = ToolPkgCameraSession("demo", { true }) { opened++; null }
        camera.toggle(stage)
        val preview = checkNotNull(camera.preview.value)
        camera.attach(preview, target)
        camera.attach(preview, target)
        assertNull(camera.preview.value)
        assertEquals(1, opened)
    }
}
