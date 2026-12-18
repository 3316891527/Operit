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

/** 主屏仅接受完整指令行，设备派发不再解析模型文本。 */
internal sealed interface PhoneLiveCommand {
    data class Node(val screen: Long, val ref: Int, val text: String?) : PhoneLiveCommand
    data class Point(val position: String) : PhoneLiveCommand
    data class Control(val verb: String, val argument: String = "") : PhoneLiveCommand
    data class Open(val screen: Long, val label: String) : PhoneLiveCommand
    data class Keys(val screen: Long, val keys: String) : PhoneLiveCommand
    data class Scroll(val screen: Long, val ref: Int, val down: Boolean) : PhoneLiveCommand
    data class Swipe(val start: String, val end: String) : PhoneLiveCommand
}

internal class PhoneLiveTurn(
    private val budget: Int,
    private val virtual: Boolean = false,
    private val observation: Long? = null,
    private val controls: PhoneControls? = null,
) {
    private val node = Regex("""(tap|type) ([1-9][0-9]{0,17}) ([1-9][0-9]{0,3})(?: (.+))?""")
    private val point = Regex("""point ([0-9]{1,3}) ([0-9]{1,3})""")
    private val control = Regex("""(launch|done|help) (.+)""")
    private val quoted = Regex(""""(?:[^"\\\x00-\x1f]|\\["\\/bfnrt]|\\u[0-9a-fA-F]{4})*"""")
    private fun argument(value: String): String {
        if (!quoted.matches(value)) throw PhoneUiException("Expected one quoted argument")
        return org.json.JSONArray("[$value]").getString(0)
    }
    private val selector = Regex("""click (?:(id|desc) )?(.+)""")
    private val named = Regex("""(open|keys) (?:([1-9][0-9]{0,17}) )?"([^"\\\r\n]{1,60})""" + "\"")
    private val scroll = Regex("""scroll ([1-9][0-9]{0,17}) ([1-9][0-9]{0,3}) (up|down)""")
    private val swipe = Regex("""swipe ([0-9]{1,3}) ([0-9]{1,3}) ([0-9]{1,3}) ([0-9]{1,3})""")
    var formatError = false
        private set
    private var count = 0
    private var first: PhoneLiveCommand? = null
    private var sealed = false
    var waitAfterTap = false
        private set
    private fun sealsTurn(action: PhoneLiveCommand) = !virtual && (action is PhoneLiveCommand.Keys ||
        action is PhoneLiveCommand.Control && action.verb in setOf("back", "done", "help"))
    @Volatile var claimed = false
        private set
    var stopped: String? = null
        private set

    private fun parse(line: String): PhoneLiveCommand {
        val fields = named.matchEntire(line)?.groupValues
        val click = if (virtual) null else selector.matchEntire(line)?.groupValues
        fun screen() = fields?.get(2)?.toLongOrNull() ?: observation ?: throw PhoneUiException("No current screen")
        val coords = swipe.matchEntire(line)?.groupValues
        val list = scroll.matchEntire(line)?.groupValues
        val target = node.matchEntire(line)?.groupValues
        val position = point.matchEntire(line)?.groupValues
        val command = control.matchEntire(line)?.groupValues
        val action = when {
            target != null && (target[1] == "type") == target[4].isNotEmpty() -> PhoneLiveCommand.Node(
                target[2].toLong(), target[3].toInt(), target[4].takeIf { it.isNotEmpty() }?.let(::argument))
            click != null && controls != null -> {
                val ref = controls.uniqueRef(click[1], argument(click[2]))
                PhoneLiveCommand.Node(screen(), ref, null)
            }
            position != null -> PhoneLiveCommand.Point("${position[1]},${position[2]}")
            command != null -> PhoneLiveCommand.Control(command[1], argument(command[2]).also {
                if (it.isBlank()) throw PhoneUiException("Missing action argument")
            })
            !virtual && line == "press BACK" -> PhoneLiveCommand.Control("back")
            line in setOf("back", "home", "wait") -> PhoneLiveCommand.Control(line)
            fields != null && fields[1] == "open" -> PhoneLiveCommand.Open(screen(), fields[3])
            fields != null -> PhoneLiveCommand.Keys(screen(), fields[3].filterNot(Char::isWhitespace))
            list != null -> PhoneLiveCommand.Scroll(list[1].toLong(), list[2].toInt(), list[3] == "down")
            coords != null -> PhoneLiveCommand.Swipe("${coords[1]},${coords[2]}", "${coords[3]},${coords[4]}")
            else -> throw PhoneUiException("Invalid live command")
        }
        val start = first
        if (start != null) {
            // 模型在普通点击后显式收尾。只作为观察屏障，不向设备发送、不消费动作预算。
            if (!virtual && start is PhoneLiveCommand.Node && start.text == null &&
                action is PhoneLiveCommand.Control && action.verb == "wait") {
                sealed = true
                return action
            }
            val route = start is PhoneLiveCommand.Open && action is PhoneLiveCommand.Open && start.screen == action.screen
            val taps = !virtual && start is PhoneLiveCommand.Node && start.text == null &&
                action is PhoneLiveCommand.Node && action.text == null && start.screen == action.screen
            if (!route && !taps) throw PhoneUiException("Mixed live commands")
        }
        first = start ?: action
        // 封口只影响主屏。返回、整组按键和结束指令之后，即便同一块还有下一页的指令也不派发。
        sealed = sealsTurn(action)
        if (action is PhoneLiveCommand.Control && action.verb in setOf("done", "help")) return action
        count += if (action is PhoneLiveCommand.Keys) action.keys.length else 1
        if (count > minOf(16, budget)) throw PhoneUiException("Live action budget exceeded")
        return action
    }

    @Volatile private var carrier: TextStreamEventCarrier? = null

    /** 将创建请求也纳入接管监测。虚拟屏保留原有正文，流式输入一旦撤销就不再重放。 */
    suspend fun collectModel(
        request: suspend () -> Stream<String>,
        revoked: () -> Boolean,
        onModelEnd: () -> Unit = {},
        onDrained: suspend (suspend () -> Unit) -> Unit = {},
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
        onDrained = onDrained,
        dispatch = dispatch,
    )

    /** 生产者只提交完整行；流异常、撤销和接管不能把尾部残片变成输入。 */
    suspend fun collect(
        receive: suspend (suspend (String) -> Unit) -> String,
        invalid: () -> Boolean,
        revoked: () -> Boolean = { false },
        onDrained: suspend (suspend () -> Unit) -> Unit = {},
        dispatch: suspend (PhoneLiveCommand, suspend () -> Unit) -> Unit,
    ): String = coroutineScope {
        val queue = Channel<PhoneLiveCommand>(16)
        val pending = StringBuilder()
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
                if (line.length > 1024) throw PhoneUiException("Command too long")
                parse(line)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                formatError = true
                throw PhoneUiException("Invalid or mixed command. Use only the listed plain command lines.")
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
                val producer = launch {
                    if (revoked()) {
                        claimed = true
                        throw PhoneUiException("Observation revoked before model request")
                    }
                    response = receive { chunk ->
                        if (!virtualAnswer && !sealed) {
                            pending.append(if (virtual) chunk else projection.append(chunk))
                            while (!virtualAnswer && !sealed) {
                                val cut = pending.indexOf("\n")
                                if (cut < 0) break
                                accept(pending.substring(0, cut))
                                pending.delete(0, cut + 1)
                            }
                            if (pending.length > 8192 && !virtualAnswer && !sealed) {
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
                    if (!virtual && action is PhoneLiveCommand.Control && action.verb == "wait" && first is PhoneLiveCommand.Node) {
                        waitAfterTap = true
                        producer.cancelAndJoin()
                        break
                    }
                    withContext(PhoneInputFence(guard)) { dispatch(action, guard) }
                    // 完成封口动作后不要等待供应商的空尾流；动作执行期间仍然监听修订和接管。
                    if (sealsTurn(action)) {
                        producer.cancelAndJoin()
                        break
                    }
                }
                producer.join()
                if (!virtual && claimed) {
                    guard()
                    withContext(PhoneInputFence(guard)) { onDrained(guard) }
                }
                monitor.cancel()
                if (claimed) guard()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!claimed) throw e
            stopped = if (e is PhoneUiException) e.message else "Live turn interrupted: ${e.javaClass.simpleName}"
        } finally {
            queue.cancel()
        }
        if (virtual) response else ""
    }
}
