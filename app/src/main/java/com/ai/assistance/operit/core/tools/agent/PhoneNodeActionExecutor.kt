package com.ai.assistance.operit.core.tools.agent

import kotlinx.coroutines.delay
import org.json.JSONObject

/** 仅在驱动确认受理后记录轨迹；受理不代表任务完成，结果由下一轮观察确认。 */
internal class PhoneNodeActionExecutor(
    private val driver: PhoneUiDriver,
    private val point: suspend (Int, Int) -> Boolean,
    private val drag: suspend (Int, Int, Int, Int) -> Boolean,
    private val press: suspend (String) -> Boolean,
    private val before: suspend (String) -> Unit,
    private val record: (String, Boolean) -> Unit,
) {
    var delivered = 0
        private set
    var attempts = 0
        private set
    var awaitingReceipt = false
        private set

    private suspend fun send(kind: String, line: String, guard: suspend () -> Unit, input: suspend () -> Boolean) {
        guard()
        before(kind)
        guard()
        attempts++
        awaitingReceipt = true
        if (!input()) throw PhoneUiException("输入未确认；请检查当前界面，不要重放")
        awaitingReceipt = false
        delivered++
        record(line, kind == "tap")
        // 无障碍只返回手势受理。下一次派发不能取消尚在进行的手势。
        when (kind) {
            "tap" -> delay(60)
            "drag" -> delay(270)
        }
        guard()
    }

    suspend fun tap(node: PhoneUiNode, line: String, guard: suspend () -> Unit) =
        send("tap", line, guard) { driver.tap(node) }

    suspend fun coordinates(action: PhoneLiveCommand, frame: PhoneSurface, controls: PhoneControls, guard: suspend () -> Unit) {
        when (action) {
            is PhoneLiveCommand.Point -> {
                val (x, y) = frame.point(action)
                controls.checkPoint(x, y)
                send("tap", "click ${action.x} ${action.y}", guard) { point(x, y) }
            }
            is PhoneLiveCommand.Drag -> {
                val (x, y) = frame.point(action.from)
                val (xx, yy) = frame.point(action.to)
                controls.checkPoint(x, y)
                controls.checkPoint(xx, yy)
                val line = "drag ${action.from.x} ${action.from.y} ${action.to.x} ${action.to.y}"
                send("drag", line, guard) { drag(x, y, xx, yy) }
            }
            else -> error("需要画面动作")
        }
    }

    suspend fun control(cmd: PhoneLiveCommand.Control, controls: PhoneControls, guard: suspend () -> Unit) {
        val value = cmd.argument
        when (cmd.verb) {
            "type" -> {
                val node = controls.input()
                send("type", "type " + JSONObject.quote(value), guard) { driver.type(node, value) }
            }
            "press" -> {
                send("press", "press $value", guard) { press(value) }
            }
            "wait" -> {
                guard()
                delay(value.toLong())
                guard()
                record("wait $value", false)
            }
            else -> error("不能派发终止指令")
        }
    }
}
