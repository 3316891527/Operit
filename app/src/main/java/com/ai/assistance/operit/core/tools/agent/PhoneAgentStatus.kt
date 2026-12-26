package com.ai.assistance.operit.core.tools.agent

/** 与主题和图标无关的任务进度。 */
enum class PhoneAgentStatus {
    Scanning,
    Planning,
    Tapping,
    Typing,
    Swiping,
    EnteringApp,
    Back,
    Home,
    Waiting,
    Working,
    Paused,
    NeedsUser,
    Completed,
    Unconfirmed,
    ScreenUnavailable;
    val needsAttention: Boolean
        get() = this == Unconfirmed || this == ScreenUnavailable
}
