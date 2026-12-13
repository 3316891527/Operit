package com.ai.assistance.operit.api.chat.protocol.anthropic.stream


internal fun shouldPropagateClaudeCancellation(isManuallyCancelled: Boolean): Boolean =
    isManuallyCancelled
