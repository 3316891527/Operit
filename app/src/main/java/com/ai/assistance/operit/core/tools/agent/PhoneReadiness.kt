package com.ai.assistance.operit.core.tools.agent

import kotlinx.coroutines.delay
import kotlin.math.abs

private val splashText = Regex("^(?:广告|(?:[0-9]+\\s*[s秒]?\\s*)?跳过(?:广告)?(?:\\s*[0-9]+\\s*[s秒]?)?|加载中[.…]*|skip(?: ad)?(?: in [0-9]+s?)?|loading[.…]*)$", RegexOption.IGNORE_CASE)

internal fun PhoneUiSnapshot.hasStartupBlocker(): Boolean = nodes.any { node ->
    isVisible(node) && (splashText.matches(node.text.trim()) || splashText.matches(node.description.trim()) ||
        node.resourceId.substringAfterLast('/').contains("splash", ignoreCase = true))
}

/** 有明确交互目标时可提早观察；只有静态文字、启动图或广告时不要把它当成应用首页。 */
internal class PhoneStartupGate {
    suspend fun read(
        expected: String, deadline: Long, checkpoint: suspend () -> Unit,
        now: () -> Long = { System.nanoTime() / 1_000_000 }, read: suspend () -> PhoneUiSnapshot,
    ): PhoneUiSnapshot {
        val started = now()
        var previous: PhoneUiSnapshot? = null
        repeat(28) { index ->
            checkpoint()
            val current = read()
            checkpoint()
            if (current.packageName != expected) throw PhoneUiUnavailableException("Waiting for requested app")
            val blocked = current.hasStartupBlocker()
            val interactive = current.nodes.any { it.enabled && (it.clickable || it.editable || it.scrollable) && current.isVisible(it) }
            if (!blocked && (interactive || now() - started >= 3000) && previous?.sameControls(current) == true) return current
            previous = if (blocked) null else current
            val remaining = deadline - now()
            if (remaining <= 0) breakAtDeadline()
            delay(minOf(remaining, if (index < 4) 150L else 650L))
        }
        breakAtDeadline()
    }
    private fun breakAtDeadline(): Nothing = throw PhoneUiUnavailableException("No stable app surface before startup deadline")
}

/** 仅截图的主屏没有节点就绪信号，首次观察仍保留冷启动缓冲，不重复等待。 */
internal suspend fun PhoneAppLaunchState.awaitScreenshotGrace(now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    if (pendingPackage == null || foregroundConfirmed) return
    val deadline = deadlineMs ?: return
    val remaining = deadline - PhoneAppLaunchState.STARTUP_WINDOW_MS + 3000L - now()
    if (remaining > 0) delay(remaining.coerceAtMost(3000L))
}

/** 采样图只在本地比较，不写入图片池或历史。 */
internal data class PhoneFrame(
    val width: Int, val height: Int, val luma: IntArray,
    val targets: PhoneTargetMap? = null,
) {
    fun changed(next: PhoneFrame, fraction: Double = .02): Boolean {
        if (width != next.width || height != next.height || luma.size != next.luma.size) return true
        val limit = luma.size * fraction
        var changed = 0
        for (i in luma.indices) if (luma[i] >= 0 && next.luma[i] >= 0 && abs(luma[i] - next.luma[i]) >= 24 && ++changed > limit) return true
        return false
    }
}

/** 冷启动保留原有缓冲。普通动作必须先看见变化，不能把输入前的旧帧误认作完成。 */
internal suspend fun settlePhoneFrame(
    initial: PhoneFrame?, launching: Boolean, now: () -> Long = { System.nanoTime() / 1_000_000 },
    sample: suspend () -> PhoneFrame?,
) {
    val started = now()
    val grace = if (launching) 3000L else 500L
    if (launching) delay(2800)
    var previous = initial
    var changed = launching
    var stable = 0
    while (now() - started < grace + 1000L) {
        delay(65)
        val next = sample()
        val elapsed = now() - started
        if (next == null) {
            if (elapsed < grace) delay(grace - elapsed)
            return
        }
        if (previous != null && previous.changed(next)) {
            changed = true
            stable = 0
        } else if (previous != null) stable++
        previous = next
        if (changed && stable >= 2 && (!launching || elapsed >= grace)) return
        if (!changed && elapsed >= grace) return
    }
}
