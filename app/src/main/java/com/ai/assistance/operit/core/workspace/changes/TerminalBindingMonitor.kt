package com.ai.assistance.operit.core.workspace.changes

/** 终端记录来源所需的最小工作区契约。 */
internal interface TerminalBindingMonitor {
    fun bindingIdentity(recording: WorkspaceRecordingScope): Any?
    suspend fun reconcile(recording: WorkspaceRecordingScope, identity: Any? = null)
}
