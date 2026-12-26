package com.ai.assistance.operit.data.theme.studio

import android.graphics.Bitmap
import com.ai.assistance.operit.core.theme.studio.*
import java.io.File
import kotlin.math.roundToInt
import kotlinx.serialization.json.*

/** 先完成整组比较再登记媒体。任何一帧失效都不能向后续模型轮次发送半组画面。 */
internal class AndroidStudioPreview(private val cache: File, private val turn: StudioMediaTurn?) : StudioPreviewPort {
    override suspend fun render(plan: StudioPreviewPlan, stillCurrent: suspend () -> Boolean): JsonObject {
        val current = turn ?: reject("IMAGE_DELIVERY_FAILED", "No active conversation")
        current.authorize(plan.delivery)
        val queue = StudioNativePreview.queue
        val frames = plan.frames()
        if (!queue.available) reject("PREVIEW_HOST_UNAVAILABLE", "No foreground Compose host")
        val lease = queue.currentHost ?: reject("PREVIEW_HOST_UNAVAILABLE", "No foreground Compose host")
        val images = mutableListOf<Bitmap>()
        val regions = mutableListOf<StudioArea?>()
        try {
            for ((_, input) in frames) {
                val source = queue.capture(input, 15000) { queue.currentHost === lease && stillCurrent() }
                var cropped = source
                try {
                    val area = input.area
                    if (plan.scene.focus != null && area == null) reject("SCENE_UNAVAILABLE", "Focus not visible in the requested viewport")
                    if (plan.scene.crop && area != null) {
                        cropped = Bitmap.createBitmap(source, area.x, area.y, area.width, area.height)
                    }
                    val ratio = minOf(1f, plan.scene.edge.toFloat() / maxOf(cropped.width, cropped.height))
                    val output = Bitmap.createScaledBitmap(cropped, maxOf(1, (cropped.width * ratio).roundToInt()),
                        maxOf(1, (cropped.height * ratio).roundToInt()), true)
                    images.add(output)
                    regions.add(if (plan.scene.crop) StudioArea(0, 0, output.width, output.height)
                        else area?.scale(source.width, source.height, output.width, output.height))
                } finally {
                    if (cropped !== source && cropped !== images.lastOrNull()) cropped.recycle()
                    if (source !== images.lastOrNull()) source.recycle()
                }
            }
            if (queue.currentHost !== lease || !stillCurrent()) reject("PREVIEW_STALE", "Project, target or viewport changed before delivery")
            val refs = StudioImageStore.register(cache, current, plan.project, plan.revision, plan.delivery, images)
            return buildJsonObject {
                put("renderer", "native_compose"); put("delivery", plan.delivery)
                put("environment_id", plan.env.id); put("target_revision", plan.env.targetRevision)
                put("preview_id", StudioPreviewReceipts.remember(plan))
                putJsonArray("images") { images.forEachIndexed { i, bitmap -> addJsonObject {
                    put("image_id", refs[i]); put("mime", "image/png"); put("role", "preview")
                    put("width_px", bitmap.width); put("height_px", bitmap.height); put("mode", frames[i].second.mode)
                } } }
                putJsonArray("frames") { frames.forEachIndexed { i, (side, input) -> addJsonObject {
                    put("image_id", refs[i]); put("side", side); put("scene", input.scene); put("mode", input.mode)
                    put("revision", input.revision); put("input_style", input.inputStyle); put("time_ms", plan.scene.time)
                    plan.scene.focus?.let { put("focus", it) }; plan.scene.page?.let { put("page_id", it) }
                    plan.scene.popup?.let { put("popup", it) }; plan.scene.state?.let { put("state", it) }
                    regions[i]?.let { put("rect_px", it.json()) }
                } } }
                putJsonArray("warnings") {
                    if (plan.env.values.booleans.any { (key, enabled) -> enabled && (key.endsWith("_glass") || key == "use_background_blur") }) {
                        add("Isolated scene does not sample window glass or background blur")
                    }
                }
            }
        } finally { images.forEach { it.recycle() } }
    }
}
