package com.ai.assistance.operit.core.tools.agent

import com.ai.assistance.operit.core.chat.protocol.ProtocolMetaDisplayFilter
import com.ai.assistance.operit.util.stream.Stream
import com.ai.assistance.operit.util.stream.TextStreamEventCarrier
import com.ai.assistance.operit.util.stream.TextStreamEventType
import com.ai.assistance.operit.util.stream.collectRevisionAppliedText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** 叉号只终止所属工具批次的后续规划。普通请求错误、脚本结束和过期回调不能设置该标记。 */
internal class MainUiStop(private val flag: java.util.concurrent.atomic.AtomicBoolean) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<MainUiStop>
    fun stop() { flag.set(true) }

    // 工具结果已经交付后，只能在结束对话和继续处理结果之间选择一条路径。
    suspend fun afterBatch(finish: suspend () -> Unit, resume: suspend () -> Unit) {
        if (flag.get()) finish() else resume()
    }

    fun checkActive() {
        if (flag.get()) throw CancellationException("主屏操作已被用户停止")
    }
}

/** 校验随协程传递，切换线程、隐藏悬浮窗或等待服务重连后，必须在发送输入前再次检查。 */
internal class PhoneInputFence(val check: suspend () -> Unit) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<PhoneInputFence>
}

internal suspend fun checkPhoneInput() {
    val context = currentCoroutineContext()
    val fence = context[PhoneInputFence] ?: return
    context.ensureActive()
    fence.check()
}

/** 已放行的观察仅属于原来的虚拟屏，不能把空 ID、主屏或新建的屏幕当成它。 */
internal fun samePhoneVirtualDisplay(expected: Int?, current: Int?): Boolean =
    expected != null && expected > 0 && expected == current

/** 只有本次画面的像素可用于坐标指令，虚拟屏的归一化坐标不进入主屏解析器。 */
internal sealed interface PhoneLiveCommand {
    data class Click(val field: String, val value: String) : PhoneLiveCommand
    data class Point(val x: Int, val y: Int) : PhoneLiveCommand
    data class Drag(val from: Point, val to: Point) : PhoneLiveCommand
    data class Control(val verb: String, val argument: String = "") : PhoneLiveCommand
    data class Open(val label: String) : PhoneLiveCommand
    data class Keys(val keys: String) : PhoneLiveCommand
    data class Swipe(val start: String, val end: String) : PhoneLiveCommand
}

internal class PhoneLiveTurn(
    private val budget: Int,
    private val virtual: Boolean = false,
    private val serial: Boolean = false,
) {
    private val point = Regex("""(?:click|tap) (\d+) (\d+)""")
    private val drag = Regex("""drag (\d+) (\d+) (\d+) (\d+)""")
    private val named = Regex("""(open|keys|type|done|ask|click|tap)(?: (id|desc|bounds))? (.+)""")
    private val quoted = Regex(""""(?:[^"\\\x00-\x1f]|\\["\\/bfnrt]|\\u[0-9a-fA-F]{4})*"""")
    private val press = Regex("press (ENTER|BACK|TAB|ESCAPE|UP|DOWN|LEFT|RIGHT)")
    private val wait = Regex("wait ([0-9]{1,4})")
    private val swipe = Regex("""swipe ([0-9]{1,3}) ([0-9]{1,3}) ([0-9]{1,3}) ([0-9]{1,3})""")
    var formatError = false
        private set
    private var count = 0
    private var first: PhoneLiveCommand? = null
    private var sealed = false
    @Volatile var claimed = false
        private set
    var stopped: String? = null
        private set

    private fun ends(action: PhoneLiveCommand) = !virtual && (action is PhoneLiveCommand.Keys ||
        action is PhoneLiveCommand.Control && (action.verb in setOf("done", "ask") ||
            action.verb == "press" && action.argument == "BACK"))

    private fun decode(line: String): PhoneLiveCommand {
        if (virtual) {
            val v = requireNotNull(swipe.matchEntire(line)).groupValues
            return PhoneLiveCommand.Swipe("${v[1]},${v[2]}", "${v[3]},${v[4]}")
        }
        if (!serial) {
            point.matchEntire(line)?.groupValues?.let { return PhoneLiveCommand.Point(it[1].toInt(), it[2].toInt()) }
            drag.matchEntire(line)?.groupValues?.let {
                return PhoneLiveCommand.Drag(PhoneLiveCommand.Point(it[1].toInt(), it[2].toInt()),
                    PhoneLiveCommand.Point(it[3].toInt(), it[4].toInt()))
            }
        }
        press.matchEntire(line)?.let { return PhoneLiveCommand.Control("press", it.groupValues[1]) }
        wait.matchEntire(line)?.let {
            val ms = it.groupValues[1].toInt()
            require(ms <= 2000)
            return PhoneLiveCommand.Control("wait", ms.toString())
        }
        val parts = requireNotNull(named.matchEntire(line)).groupValues
        require(quoted.matches(parts[3]))
        val value = org.json.JSONArray("[${parts[3]}]").getString(0)
        require(value.isNotBlank() && value.length <= 2000)
        if (parts[1] in setOf("click", "tap")) return PhoneLiveCommand.Click(parts[2], value)
        require(parts[2].isEmpty())
        return when (parts[1]) {
            "keys" -> {
                require(!serial)
                PhoneLiveCommand.Keys(value.filterNot(Char::isWhitespace))
            }
            "open" -> { require(!serial); PhoneLiveCommand.Open(value) }
            else -> PhoneLiveCommand.Control(parts[1], value)
        }
    }

    private fun parse(line: String): PhoneLiveCommand? {
        val start = first
        if (!virtual && start != null && (start is PhoneLiveCommand.Open) != line.startsWith("open \"")) {
            sealed = true
            return null
        }
        val action = decode(line)
        val terminal = action is PhoneLiveCommand.Control && action.verb in setOf("done", "ask")
        if (start != null) require(!virtual && !serial && !terminal)
        first = start ?: action
        sealed = ends(action)
        if (!terminal) {
            count += if (action is PhoneLiveCommand.Keys) action.keys.length else 1
            require(count <= minOf(16, budget))
        }
        return action
    }

    @Volatile private var carrier: TextStreamEventCarrier? = null

    /** 将创建请求也纳入接管监测。虚拟屏保留原有正文，流式输入一旦撤销就不再重放。 */
    suspend fun collectModel(
        request: suspend () -> Stream<String>,
        revoked: () -> Boolean,
        onModelEnd: () -> Unit = {},
        watch: (suspend () -> Unit)? = null,
        dispatch: suspend (PhoneLiveCommand, suspend () -> Unit) -> Unit,
    ): String = collect(
        receive = { emit ->
            try {
                val stream = request()
                carrier = stream as? TextStreamEventCarrier
                if (virtual) stream.collectRevisionAppliedText(emit) else {
                    stream.collect { emit(it) }
                    ""
                }
            } finally {
                onModelEnd()
            }
        },
        invalid = { carrier?.eventChannel?.replayCache?.any { it.eventType == TextStreamEventType.ROLLBACK } == true },
        revoked = revoked,
        watch = watch,
        dispatch = dispatch,
    )

    /** 生产者只提交完整行；流异常、撤销和接管不能把尾部残片变成输入。 */
    suspend fun collect(
        receive: suspend (suspend (String) -> Unit) -> String,
        invalid: () -> Boolean,
        revoked: () -> Boolean = { false },
        watch: (suspend () -> Unit)? = null,
        dispatch: suspend (PhoneLiveCommand, suspend () -> Unit) -> Unit,
    ): String = coroutineScope {
        val queue = Channel<PhoneLiveCommand>(16)
        val pending = StringBuilder()
        var total = 0
        var virtualAnswer = false
        val projection = ProtocolMetaDisplayFilter(preserveCodeExamples = false)
        var thinking = false
        var atStart = true
        var response = ""
        val guard: suspend () -> Unit = {
            currentCoroutineContext().ensureActive()
            if (revoked() || invalid()) throw PhoneUiException("Plan revoked; observe again before further input")
        }
        suspend fun accept(raw: String) {
            if (virtualAnswer || sealed) return
            var line = raw.trim()
            if (!virtual && atStart) {
                if (line.startsWith("<think>")) thinking = true
                if (thinking) {
                    if ("</think>" !in line) return
                    line = line.substringAfter("</think>").trim()
                    thinking = false
                }
            }
            if (line.isEmpty()) return
            atStart = false
            if (virtual && !claimed && !line.startsWith("swipe ")) {
                virtualAnswer = true
                return
            }
            claimed = true
            guard()
            val command = try {
                parse(line) ?: return
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                formatError = true
                throw PhoneUiException("Invalid command. Use the listed plain commands only.")
            }
            queue.send(command)
        }
        try {
            coroutineScope {
                // 模型尚未返回首行时，接管也要能终止本轮等待，不等待整个网络请求。
                val monitor = launch {
                    while (true) {
                        delay(100)
                        if ((claimed || !virtual) && invalid()) {
                            claimed = true
                            throw PhoneUiException("Stream rollback: discard outstanding inputs")
                        }
                        if (revoked()) {
                            claimed = true
                            throw PhoneUiException("User takeover: cancel pending actions")
                        }
                    }
                }
                val observer = watch?.let { sample -> launch {
                    // 主屏仅在较长的模型等待期间预采一次，之后低频查窗口。接管和回滚独立监测。
                    var interval = if (virtual) 180L else 900L
                    while (true) {
                        delay(interval)
                        guard()
                        sample()
                        if (!virtual) interval = 2100L
                    }
                } }
                val producer = launch {
                    if (revoked()) {
                        claimed = true
                        throw PhoneUiException("Observation revoked before model request")
                    }
                    // 解析与网络回调分开，语法错误不会穿透供应商的 JSON 解码器并触发请求重试。
                    val chunks = Channel<String>(8)
                    val reader = launch {
                        response = receive { chunk -> chunks.send(chunk) }
                    }
                    reader.invokeOnCompletion { cause -> chunks.close(cause) }
                    for (chunk in chunks) {
                        if (!virtualAnswer && !sealed) {
                            pending.append(if (virtual) chunk else projection.append(chunk))
                            total += chunk.length
                            if (!virtual && total > 16384) {
                                claimed = true
                                formatError = true
                                throw PhoneUiException("Command stream too long")
                            }
                            while (!serial && !virtualAnswer && !sealed) {
                                val cut = pending.indexOf("\n")
                                if (cut < 0) break
                                accept(pending.substring(0, cut))
                                pending.delete(0, cut + 1)
                            }
                            if (pending.length > (if (virtual) 8192 else 16384) && !virtualAnswer && !sealed) {
                                if (virtual && !claimed) virtualAnswer = true else {
                                    claimed = true
                                    formatError = true
                                    throw PhoneUiException("Command too long")
                                }
                            }
                        }
                    }
                    if (!virtual && !sealed) {
                        val end = projection.checkpoint()
                        if (end.hiding || end.openingLength != 0) {
                            claimed = true
                            formatError = true
                            throw PhoneUiException("Incomplete protocol metadata")
                        }
                        pending.append(projection.finish())
                    }
                    if (serial && pending.toString().trim().lines().count { it.isNotBlank() } != 1) {
                        formatError = true
                        claimed = true
                        throw PhoneUiException("Serial mode requires exactly one command")
                    }
                    if (!virtualAnswer) accept(pending.toString())
                    if (!virtual && !claimed) {
                        claimed = true
                        formatError = true
                        throw PhoneUiException("No command received")
                    }
                    if (claimed) guard()
                }
                producer.invokeOnCompletion { cause ->
                    if (cause is CancellationException) queue.cancel(cause) else queue.close(cause)
                }
                for (action in queue) {
                    guard()
                    withContext(PhoneInputFence(guard)) { dispatch(action, guard) }
                    // 完成封口动作后不要等待供应商的空尾流；动作执行期间仍然监听修订和接管。
                    if (ends(action)) {
                        producer.cancelAndJoin()
                        break
                    }
                }
                producer.join()
                observer?.cancelAndJoin()
                monitor.cancel()
                if (claimed) guard()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is PhonePlanChanged || !claimed) throw e
            stopped = if (e is PhoneUiException) e.message else "Live turn interrupted: ${e.javaClass.simpleName}"
        } finally {
            queue.cancel()
        }
        if (virtual) response else ""
    }
}
