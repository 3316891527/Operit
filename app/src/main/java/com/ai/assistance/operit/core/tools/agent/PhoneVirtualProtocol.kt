package com.ai.assistance.operit.core.tools.agent

/** 只有虚拟屏仍使用原有截图提示和单步动作。 */
internal object PhoneVirtualProtocol {
    val executableActions = setOf("Launch", "Tap", "Type", "Swipe", "Back", "Home", "Wait", "Take_over")
    fun launchPrompt(useEnglish: Boolean): String = if (useEnglish) {
        "\nAPP_LAUNCH_STATE distinguishes an accepted launch, reuse of an already foreground app, and UI readiness. Missing or unreadable nodes do not mean the app failed to start. When same_app_launch_allowed=false, continue from the current app with Wait/Inspect/Observe; do not send Launch again. A tap being accepted does not prove the intended control responded.\n"
    } else {
        "\nAPP_LAUNCH_STATE 区分启动请求已受理、直接复用已在前台的 App 和页面就绪。节点缺失或读取失败不代表软件启动失败。same_app_launch_allowed=false 时，在当前 App 上继续等待或请求 Inspect/Observe，不得再次 Launch。点击受理不等于目标控件已响应。\n"
    }

    fun livePrompt(english: Boolean): String = buildString {
        appendLine(if (english) "USER_CORRECTION supersedes conflicting instructions. Check progress first. End each fast command with a newline."
            else "USER_CORRECTION 是用户接管后的纠正，优先于冲突的旧要求。先检查已完成的步骤。每条快速指令后立即换行。")
        appendLine(if (english) "For a SCREENSHOT swipe only, prefer one plain line without tags: swipe 500 700 500 300 (replace with observed start and end, 0..999). Never chain coordinates."
            else "SCREENSHOT 下滑动优先直接输出一行纯文本 swipe 500 700 500 300，不带标签；替换为图中起点和终点的 0..999 坐标。不得连续盲滑。")
    }
}
