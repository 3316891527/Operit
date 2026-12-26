package com.ai.assistance.operit.ui.common.displays

import androidx.annotation.StringRes
import com.ai.assistance.operit.core.tools.agent.PhoneAgentStatus
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.HourglassBottom
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.ui.graphics.vector.ImageVector
import com.ai.assistance.operit.R

@get:StringRes
internal val PhoneAgentStatus.labelResId: Int
    get() = when (this) {
        PhoneAgentStatus.Scanning -> R.string.phone_agent_scanning
        PhoneAgentStatus.Planning -> R.string.phone_agent_planning
        PhoneAgentStatus.Tapping -> R.string.phone_agent_tapping
        PhoneAgentStatus.Typing -> R.string.phone_agent_typing
        PhoneAgentStatus.Swiping -> R.string.phone_agent_swiping
        PhoneAgentStatus.EnteringApp -> R.string.phone_agent_entering_app
        PhoneAgentStatus.Back -> R.string.phone_agent_back
        PhoneAgentStatus.Home -> R.string.phone_agent_home
        PhoneAgentStatus.Waiting -> R.string.phone_agent_waiting
        PhoneAgentStatus.Working -> R.string.phone_agent_working
        PhoneAgentStatus.Paused -> R.string.phone_agent_paused
        PhoneAgentStatus.NeedsUser -> R.string.phone_agent_needs_user
        PhoneAgentStatus.Completed -> R.string.phone_agent_completed
        PhoneAgentStatus.Unconfirmed -> R.string.phone_agent_unconfirmed
        PhoneAgentStatus.ScreenUnavailable -> R.string.phone_agent_screen_unavailable
    }

internal val PhoneAgentStatus.icon: ImageVector
        get() = when (this) {
            PhoneAgentStatus.Scanning -> Icons.Filled.Search
            PhoneAgentStatus.Planning -> Icons.Filled.Psychology
            PhoneAgentStatus.Tapping, PhoneAgentStatus.Working -> Icons.Filled.TouchApp
            PhoneAgentStatus.Typing -> Icons.Filled.Keyboard
            PhoneAgentStatus.Swiping -> Icons.Filled.OpenInFull
            PhoneAgentStatus.EnteringApp -> Icons.AutoMirrored.Filled.OpenInNew
            PhoneAgentStatus.Back -> Icons.AutoMirrored.Filled.ArrowBack
            PhoneAgentStatus.Home -> Icons.Filled.Home
            PhoneAgentStatus.Waiting -> Icons.Filled.HourglassBottom
            PhoneAgentStatus.Paused -> Icons.Filled.Pause
            PhoneAgentStatus.NeedsUser -> Icons.Filled.Person
            PhoneAgentStatus.Completed -> Icons.Filled.CheckCircle
            PhoneAgentStatus.Unconfirmed, PhoneAgentStatus.ScreenUnavailable -> Icons.Filled.ErrorOutline
        }
