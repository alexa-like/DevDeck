package com.shellpilot.app.data.jarvis

import android.content.Context
import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import com.shellpilot.app.data.background.AgentBackgroundBridge

/**
 * Handles system-wide assistant invocation gestures (power button hold, corner swipe, home hold)
 * when ShellPilot / JARVIS is configured as the device's default digital assistant.
 */
class JarvisVoiceInteractionSessionService : VoiceInteractionSessionService() {
  override fun onNewSession(args: Bundle?): VoiceInteractionSession =
    JarvisVoiceInteractionSession(this)
}

class JarvisVoiceInteractionSession(context: Context) : VoiceInteractionSession(context) {
  override fun onShow(args: Bundle?, showFlags: Int) {
    super.onShow(args, showFlags)
    AgentBackgroundBridge.requestOpenJarvis(context, startVoice = true)
    finish()
  }
}
