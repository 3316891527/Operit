package com.ai.assistance.operit.services.appwidget

import com.ai.assistance.operit.integrations.appwidget.VoiceAssistantGlanceWidget

import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver

/**
 * Widget Receiver for Voice Assistant Widget
 * 
 * This receiver handles widget lifecycle events and binds to the Glance widget.
 */
abstract class VoiceAssistantWidgetReceiverBase : GlanceAppWidgetReceiver() {
    
    override val glanceAppWidget: GlanceAppWidget
        get() = VoiceAssistantGlanceWidget()
}
