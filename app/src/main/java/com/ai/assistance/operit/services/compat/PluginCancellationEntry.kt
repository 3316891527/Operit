package com.ai.assistance.operit.plugins.toolpkg

import com.ai.assistance.operit.core.chat.plugins.MessageProcessingController
import com.ai.assistance.operit.core.extensions.toolpkg.ToolPkgMessageProcessingCancellationRegistry as Registry

/** 已发布脚本通过 Java 静态方法访问该名称，所有调用必须共享同一取消表。 */
object ToolPkgMessageProcessingCancellationRegistry {
    @JvmStatic fun register(executionId: String, controller: MessageProcessingController) = Registry.register(executionId, controller)
    @JvmStatic fun unregister(executionId: String) = Registry.unregister(executionId)
    @JvmStatic fun cancel(executionId: String) = Registry.cancel(executionId)
}
