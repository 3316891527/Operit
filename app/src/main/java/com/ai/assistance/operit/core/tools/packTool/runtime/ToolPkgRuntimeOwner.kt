package com.ai.assistance.operit.core.tools.packTool.runtime

/**
 * 同一代容器的主脚本、页面和浮窗共用一个身份。即使包名和窗口 ID 相同，
 * 更新或重新启用后的身份也不同。只能由引擎注册表签发，不能由脚本重建。
 */
internal class ToolPkgRuntimeOwner(val packageName: String) {
    @Volatile var active = true
        private set
    private var postClose: ((ToolPkgRuntimeOwner) -> Unit)? = null

    /** 只有尝试打开窗口的容器才登记清理任务。登记与撤销不能互相错过。 */
    @Synchronized
    fun watchWindows(post: (ToolPkgRuntimeOwner) -> Unit) {
        check(active) { "Expired floating window owner" }
        if (postClose == null) postClose = post
    }

    /** 引擎注册表持锁时只允许投递任务，不能等待控制器、主线程或 JS。 */
    @Synchronized
    fun revoke() {
        if (!active) return
        active = false
        val post = postClose
        postClose = null
        post?.invoke(this)
    }
}
