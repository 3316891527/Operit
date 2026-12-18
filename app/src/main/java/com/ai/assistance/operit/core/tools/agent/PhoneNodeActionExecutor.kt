package com.ai.assistance.operit.core.tools.agent

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

internal data class PhoneNodeResult(
    val completed: Int,
    val attempted: Int,
    val lastActionAccepted: Boolean,
    val lastActionMayHaveRun: Boolean,
    val success: Boolean,
    val message: String,
    val conditionWaitMs: Long,
    val verifiedActions: Int = 0,
    val snapshot: PhoneUiSnapshot? = null,
)


internal class PhoneNodeActionExecutor(private val driver: PhoneUiDriver) {
    suspend fun execute(
        command: PhoneLiveCommand.Node,
        observed: PhoneUiSnapshot,
        shown: Map<Int, PhoneUiNode>,
        task: String,
        remainingActions: Int,
        checkpoint: suspend () -> Unit,
        markInput: () -> Unit = {},
    ): PhoneNodeResult {
        var attempted = 0
        var accepted = false
        var mayHaveRun = false
        var latest: PhoneUiSnapshot? = null
        var settleMs = 0L
        try {
            if (remainingActions < 1) throw PhoneUiException("No actions remain")
            if (command.screen != observed.revision) throw PhoneUiException("Element reference belongs to another observation")
            val previous = shown[command.ref] ?: throw PhoneUiException("ref was not present in the latest model observation")
            checkpoint()
            val before = driver.read().also { latest = it }
            checkpoint()
            if (before.packageName != observed.packageName) throw PhoneUiException("Active app changed before dispatch")
            val matches = before.summary(task).candidates.filter {
                it.sameTargetAs(previous) && it.modelLabel == previous.modelLabel
            }
            if (matches.size != 1) throw PhoneUiException("Observed control changed or became ambiguous; no action was sent")
            val node = matches.single()
            if (command.text == null && !node.clickable && !node.editable) throw PhoneUiException("Target is not interactive")
            if (!node.enabled || node.password || node.bounds?.isUsable != true) throw PhoneUiException("Control is not available for this action")
            if (command.text != null) {
                if (!node.editable || !node.focused) throw PhoneUiException("Type requires a focused ordinary input; tap it first")
                if (before.nodes.count { it.editable && it.focused && before.isVisible(it) } != 1) {
                    throw PhoneUiException("Input focus is ambiguous")
                }
            }
            checkpoint()
            markInput()
            attempted = 1
            mayHaveRun = true
            latest = null
            accepted = if (command.text == null) driver.tap(node) else driver.type(node, command.text)
            if (!accepted) throw PhoneUiException("Action delivery was not confirmed; do not resend without inspection")
            // 第一次读回若已发生交互变化即可继续；旧页面或异步输入再等到原先的观察时点。
            delay(75)
            settleMs = 75
            checkpoint()
            var after = driver.read().also { latest = it }
            checkpoint()
            if (before.sameVisiblePage(after)) {
                delay(225)
                settleMs += 225
                checkpoint()
                after = driver.read().also { latest = it }
                checkpoint()
            }
            val verified = when {
                command.text != null -> {
                    val inputs = after.nodes.filter {
                        after.packageName == node.packageName && after.isVisible(it) &&
                            it.packageName == node.packageName && it.editable && it.focused && !it.password &&
                            it.className == node.className &&
                            (if (node.resourceId.isNotEmpty()) it.resourceId == node.resourceId
                             else it.description == node.description && it.hint == node.hint)
                    }
                    if (inputs.size != 1 || inputs.single().text != command.text) {
                        return PhoneNodeResult(0, 1, true, true, false,
                            "Text was delivered but exact readback was not confirmed; inspect the new state", settleMs, snapshot = after)
                    }
                    if (node.text != command.text) 1 else 0
                }
                else -> if (interactionState(before) != interactionState(after)) 1 else 0
            }
            return PhoneNodeResult(1, 1, true, true, true,
                if (command.text != null) "Input readback matches; verify the user's task outcome"
                else "Tap dispatched; inspect the returned state to determine whether it reached the intended page", settleMs, verified, after)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return PhoneNodeResult(0, attempted, accepted, mayHaveRun, false,
                "Node action stopped: ${e.message}." + if (mayHaveRun) " The action may have taken effect; inspect before repeating." else " No input was dispatched.", settleMs, snapshot = latest)
        }
    }

    private fun interactionState(state: PhoneUiSnapshot): Pair<String, List<String>> = state.packageName to state.nodes
        .filter { it.packageName == state.packageName && state.isVisible(it) && (it.clickable || it.editable || it.scrollable) }
        .map { "${it.resourceId}|${it.className}|${it.editable}|${it.focused}|${it.selected}|${it.checked}|${it.enabled}" }
        .sorted()
}
