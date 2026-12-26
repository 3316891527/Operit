package com.ai.assistance.operit.core.application

/** 业务上报结果；窗口定位、排队、显示和触觉策略都由宿主决定。 */
internal object OperationFeedback {
    enum class Kind { Info, Success, Warning, Error, RequestError }
    data class Event(val kind: Kind, val text: String, val extended: Boolean)
    lateinit var deliver: (Event) -> Unit

    fun post(kind: Kind, text: CharSequence, extended: Boolean = kind == Kind.RequestError) {
        deliver(Event(kind, text.toString(), extended))
    }
}
