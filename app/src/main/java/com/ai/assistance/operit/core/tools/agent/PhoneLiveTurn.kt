package com.ai.assistance.operit.core.tools.agent

import com.ai.assistance.operit.util.stream.Stream
import com.ai.assistance.operit.util.stream.TextStreamEventCarrier
import com.ai.assistance.operit.util.stream.TextStreamEventType
import com.ai.assistance.operit.util.stream.collectRevisionAppliedText
import kotlinx.coroutines.CancellationException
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

/** 仅在回答以专用动词开头时接管。旧 JSON、思考块和普通回复绝不按行执行。 */
internal sealed interface PhoneLiveCommand {
    data class Open(val screen: Long, val label: String) : PhoneLiveCommand
    data class Keys(val screen: Long, val keys: String) : PhoneLiveCommand
    data class Scroll(val screen: Long, val ref: Int, val down: Boolean) : PhoneLiveCommand
    data class Swipe(val start: String, val end: String) : PhoneLiveCommand
}

internal class PhoneLiveTurn(private val budget: Int) {
    private val verb = Regex("^(open|keys|swipe|scroll)(?:\\s|$)")
    private val named = Regex("""(open|keys) ([1-9][0-9]{0,17}) "([^"\\\r\n]{1,60})""" + "\"")
    private val scroll = Regex("""scroll ([1-9][0-9]{0,17}) ([1-9][0-9]{0,3}) (up|down)""")
    private val swipe = Regex("""swipe ([0-9]{1,3}) ([0-9]{1,3}) ([0-9]{1,3}) ([0-9]{1,3})""")
    private var count = 0
    private var routing = false
    @Volatile var claimed = false
        private set
    var stopped: String? = null
        private set

    private fun parse(line: String): PhoneLiveCommand {
        val fields = named.matchEntire(line)?.groupValues
        val coords = swipe.matchEntire(line)?.groupValues
        val list = scroll.matchEntire(line)?.groupValues
        val action = when {
            fields != null && fields[1] == "open" -> PhoneLiveCommand.Open(fields[2].toLong(), fields[3])
            fields != null -> PhoneLiveCommand.Keys(fields[2].toLong(), fields[3])
            list != null -> PhoneLiveCommand.Scroll(list[1].toLong(), list[2].toInt(), list[3] == "down")
            coords != null -> PhoneLiveCommand.Swipe("${coords[1]},${coords[2]}", "${coords[3]},${coords[4]}")
            else -> throw PhoneUiException("Invalid live command")
        }
        if (count > 0 && (!routing || action !is PhoneLiveCommand.Open)) throw PhoneUiException("Mixed live commands")
        routing = action is PhoneLiveCommand.Open
        count += if (action is PhoneLiveCommand.Keys) action.keys.length else 1
        if (count > minOf(16, budget)) throw PhoneUiException("Live action budget exceeded")
        return action
    }

    @Volatile private var carrier: TextStreamEventCarrier? = null

    /** 将创建请求也纳入接管监测。旧协议仍使用应用修订后的正文，流式输入一旦撤销就不再重放。 */
    suspend fun collectModel(
        request: suspend () -> Stream<String>,
        revoked: () -> Boolean,
        onModelEnd: () -> Unit = {},
        dispatch: suspend (PhoneLiveCommand, suspend () -> Unit) -> Unit,
    ): String = collect(
        receive = { emit ->
            try {
                val stream = request()
                carrier = stream as? TextStreamEventCarrier
                stream.collectRevisionAppliedText(emit)
            } finally {
                onModelEnd()
            }
        },
        invalid = { carrier?.eventChannel?.replayCache?.any { it.eventType == TextStreamEventType.ROLLBACK } == true },
        revoked = revoked,
        dispatch = dispatch,
    )

    /** 生产者只提交完整行；流异常、撤销和接管不能把尾部残片变成输入。 */
    suspend fun collect(
        receive: suspend (suspend (String) -> Unit) -> String,
        invalid: () -> Boolean,
        revoked: () -> Boolean = { false },
        dispatch: suspend (PhoneLiveCommand, suspend () -> Unit) -> Unit,
    ): String = coroutineScope {
        val queue = Channel<PhoneLiveCommand>(16)
        val pending = StringBuilder()
        var legacy = false
        var response = ""
        val guard: suspend () -> Unit = {
            currentCoroutineContext().ensureActive()
            if (revoked() || invalid()) throw PhoneUiException("Plan revoked; observe again before further input")
        }
        suspend fun accept(raw: String) {
            val line = raw.trim()
            if (line.isEmpty() || legacy) return
            if (!claimed && !verb.containsMatchIn(line)) {
                legacy = true
                return
            }
            claimed = true
            guard()
            queue.send(parse(line))
        }
        try {
            coroutineScope {
                // 模型尚未返回首行时，接管也要能终止本轮等待，不等待整个网络请求。
                val monitor = launch {
                    while (true) {
                        delay(100)
                        if (claimed && invalid()) throw PhoneUiException("Stream rollback: discard outstanding inputs")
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
                        if (!legacy) {
                            pending.append(chunk)
                            while (!legacy) {
                                val cut = pending.indexOf("\n")
                                if (cut < 0) break
                                accept(pending.substring(0, cut))
                                pending.delete(0, cut + 1)
                            }
                            if (pending.length > 1024) {
                                if (claimed || verb.containsMatchIn(pending.toString().trimStart())) {
                                    claimed = true
                                    throw PhoneUiException("Live command too long")
                                }
                                legacy = true
                            }
                        }
                    }
                    if (!legacy) accept(pending.toString())
                    if (claimed) guard()
                }
                producer.invokeOnCompletion { cause ->
                    if (cause is CancellationException) queue.cancel(cause) else queue.close(cause)
                }
                for (action in queue) {
                    guard()
                    withContext(PhoneInputFence(guard)) { dispatch(action, guard) }
                }
                producer.join()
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
        response
    }
}
