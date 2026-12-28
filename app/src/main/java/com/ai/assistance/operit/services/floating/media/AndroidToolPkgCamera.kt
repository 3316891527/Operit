@file:Suppress("DEPRECATION")

package com.ai.assistance.operit.services.floating.media

import android.hardware.Camera
import androidx.annotation.MainThread
import com.ai.assistance.operit.core.tools.packTool.media.ToolPkgCameraSession
import com.ai.assistance.operit.util.logging.AppLogger

/** 设备只接收预览输出纹理与屏幕方向，不持有窗口或 Compose 组件。 */
@MainThread
internal fun openToolPkgCamera(surface: ToolPkgCameraSession.Surface): AutoCloseable? {
    var opened: Camera? = null
    try {
        val info = Camera.CameraInfo()
        val count = Camera.getNumberOfCameras()
        if (count == 0) return null
        val index = (0 until count).firstOrNull {
            Camera.getCameraInfo(it, info)
            info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT
        } ?: 0
        Camera.getCameraInfo(index, info)
        val camera = Camera.open(index)
        opened = camera
        camera.setPreviewTexture(surface.texture)
        val degrees = surface.rotationDegrees
        val rotation = if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) {
            (360 - (info.orientation + degrees) % 360) % 360
        } else {
            (info.orientation - degrees + 360) % 360
        }
        camera.setDisplayOrientation(rotation)
        camera.startPreview()
        return AutoCloseable { camera.releasePreview() }
    } catch (error: Exception) {
        opened?.releasePreview()
        AppLogger.w("ToolPkgCamera", "启动相机预览失败：${error.javaClass.simpleName}")
        return null
    }
}

private fun Camera.releasePreview() {
    try {
        release()
    } catch (error: RuntimeException) {
        AppLogger.w("ToolPkgCamera", "释放相机预览失败：${error.javaClass.simpleName}")
    }
}
