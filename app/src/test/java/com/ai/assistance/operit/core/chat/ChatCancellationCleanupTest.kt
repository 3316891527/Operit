package com.ai.assistance.operit.core.chat

import com.ai.assistance.operit.util.stream.share
import com.ai.assistance.operit.util.stream.stream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatCancellationCleanupTest {
    @Test
    fun stopClosesPartialReplyWhileToolCleansUpAndAllowsNextReply() = runBlocking {
        withTimeout(5_000) {
            val cleanup = ChatCancellationCleanup()
            val enteredTool = CompletableDeferred<Unit>()
            val enteredCleanup = CompletableDeferred<Unit>()
            val releaseTool = CompletableDeferred<Unit>()
            val oldSource = Job(coroutineContext[Job])
            val batch = async<String>(start = CoroutineStart.LAZY) {
                try {
                    enteredTool.complete(Unit)
                    awaitCancellation()
                } finally {
                    withContext(NonCancellable) {
                        enteredCleanup.complete(Unit)
                        releaseTool.await()
                    }
                }
            }
            val oldReply = stream {
                emit("部分回复")
                awaitToolBatch(batch)
                emit("旧工具的结果")
            }.share(
                scope = CoroutineScope(coroutineContext + cleanup + oldSource),
                replay = Int.MAX_VALUE,
                propagateCompletionCause = false,
            )
            try {
                enteredTool.await()
                oldSource.cancel()
                oldSource.cancel()
                enteredCleanup.await()
                oldSource.join()
                val oldText = mutableListOf<String>()
                oldReply.collect { oldText += it }
                assertEquals(listOf("部分回复"), oldText)
                assertTrue(oldReply.completionCause is CancellationException)
                assertFalse(batch.isCompleted)

                val newReply = stream { emit(awaitToolBatch(async { "新工具的结果" })) }
                    .share(CoroutineScope(coroutineContext + cleanup), replay = Int.MAX_VALUE)
                val newText = mutableListOf<String>()
                newReply.collect { newText += it }
                assertEquals(listOf("新工具的结果"), newText)

                val mutation = launch(start = CoroutineStart.UNDISPATCHED) { cleanup.awaitCompletion() }
                assertFalse(mutation.isCompleted)
                releaseTool.complete(Unit)
                mutation.join()
                assertTrue(batch.isCompleted)
                assertEquals(listOf("部分回复"), oldReply.replayCache)
                assertEquals(listOf("新工具的结果"), newReply.replayCache)
            } finally {
                releaseTool.complete(Unit)
                oldSource.cancel()
            }
        }
    }

    @Test
    fun callerWithoutChatCleanupStillWaitsForToolExitOnCancellation() = runBlocking {
        withTimeout(5_000) {
            val enteredTool = CompletableDeferred<Unit>()
            val enteredCleanup = CompletableDeferred<Unit>()
            val releaseTool = CompletableDeferred<Unit>()
            val batch = async(start = CoroutineStart.LAZY) {
                try {
                    enteredTool.complete(Unit)
                    awaitCancellation()
                } finally {
                    withContext(NonCancellable) {
                        enteredCleanup.complete(Unit)
                        releaseTool.await()
                    }
                }
            }
            val caller = launch { awaitToolBatch(batch) }
            try {
                enteredTool.await()
                caller.cancel()
                enteredCleanup.await()
                assertFalse(caller.isCompleted)
                releaseTool.complete(Unit)
                caller.join()
                assertTrue(batch.isCompleted)
            } finally {
                releaseTool.complete(Unit)
            }
        }
    }
}
