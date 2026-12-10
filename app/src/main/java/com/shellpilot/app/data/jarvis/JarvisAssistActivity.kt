package com.shellpilot.app.data.jarvis

import android.app.Activity
import android.os.Bundle
import com.shellpilot.app.data.background.AgentBackgroundBridge

/**
 * Lightweight entry activity for ACTION_ASSIST and ACTION_VOICE_COMMAND intents.
 * Routes immediately into MainActivity with the JARVIS conversational overlay opened.
 */
class JarvisAssistActivity : Activity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    AgentBackgroundBridge.openApp(
      context = this,
      openJarvis = true,
      startJarvisVoice = true,
    )
    finish()
  }
}
