package com.ai.assistance.operit.core.tools.javascript

import java.util.concurrent.CompletableFuture
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.Semaphore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

/** 普通和流式调用共用名额，直到最终结果交付或引擎取消。 */
internal class JsAsyncToolDispatcher(private val maxInFlight: Int = 32) {
    private val slots = Semaphore(maxInFlight)
    // 工具内部可同步等待 Dispatchers.IO，入口使用独立的弹性 IO 视图。
    private val workers = Dispatchers.IO.limitedParallelism(maxInFlight)

    fun dispatch(scope: CoroutineScope, execute: () -> Job?): Job {
        // 宿主回调正在 JS 线程上，同步等待名额会挡住释放名额所需的结果回调。
        if (!slots.tryAcquire()) {
            throw RejectedExecutionException("Too many asynchronous tool calls in flight (limit $maxInFlight)")
        }
        val task = try {
            scope.launch(workers) {
                val delivery = runInterruptible { execute() }
                delivery?.join()
            }
        } catch (failure: Throwable) {
            slots.release()
            throw failure
        }
        // 即使引擎在协程首次执行前关闭，完成通知也会归还名额。
        task.invokeOnCompletion { slots.release() }
        return task
    }
}

/** 调用方取消或脚本结束都应撤销主屏操作，包括已经入队、尚未进入原生执行器的请求。 */
internal fun mainUiCallJob(caller: Job?, scriptEnd: CompletableFuture<*>): Job {
    val owner = SupervisorJob(caller)
    scriptEnd.whenComplete { _, _ -> owner.cancel() }
    return owner
}
