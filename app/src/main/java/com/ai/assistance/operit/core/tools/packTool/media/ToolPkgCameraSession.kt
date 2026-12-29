package com.ai.assistance.operit.core.tools.packTool.media

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import androidx.annotation.MainThread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 一个窗口只允许一个舞台预览。状态变更、设备开关和取帧都在主线程串行执行。 */
internal class ToolPkgCameraSession(
    val owner: String,
    private val requestPermission: suspend () -> Boolean,
    private val openCamera: (Surface) -> AutoCloseable?,
) {
    interface Surface {
        val texture: SurfaceTexture
        val rotationDegrees: Int
        fun readVisibleFrame(): Bitmap?
    }

    // 同一舞台反复启停时也必须区分每次预览，避免旧纹理回调关闭新设备。
    class Stage
    class Preview(val stage: Stage)

    private val active = MutableStateFlow<Preview?>(null)
    val preview = active.asStateFlow()
    private var visible = true
    private var pending: Preview? = null
    private var surface: Surface? = null
    private var device: AutoCloseable? = null

    @MainThread
    fun setVisible(value: Boolean) {
        visible = value
        if (!value) stop()
    }

    @MainThread
    suspend fun toggle(stage: Stage) {
        if (!visible || pending != null) return
        val current = active.value
        if (current != null) {
            if (current.stage === stage) stop()
            return
        }
        val request = Preview(stage)
        pending = request
        try {
            // 权限弹窗期间可能已经隐藏、卸载舞台，甚至重新发起了授权。
            if (requestPermission() && pending === request && visible) active.value = request
        } finally {
            if (pending === request) pending = null
        }
    }

    @MainThread
    fun dispose(stage: Stage) {
        if (pending?.stage === stage || active.value?.stage === stage) stop()
    }

    @MainThread
    fun attach(preview: Preview, target: Surface) {
        if (active.value !== preview || device != null) return
        val opened = openCamera(target)
        if (opened == null) {
            stop()
            return
        }
        surface = target
        device = opened
    }

    @MainThread
    fun detach(preview: Preview, target: Surface) {
        if (active.value === preview && surface === target) stop()
    }

    @MainThread
    fun snapshot(preview: Preview): Bitmap? =
        if (active.value === preview) surface?.readVisibleFrame() else null

    private fun stop() {
        pending = null
        active.value = null
        surface = null
        val opened = device
        device = null
        opened?.close()
    }
}
