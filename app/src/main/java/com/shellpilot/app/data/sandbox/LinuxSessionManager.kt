package com.shellpilot.app.data.sandbox

import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Metadata and state for an active terminal session.
 */
data class TerminalSessionInfo(
  val sessionId: String,
  val title: String,
  val projectId: String,
  val workingDir: String,
  val createdAtMs: Long = System.currentTimeMillis(),
  val isActive: Boolean = true,
  val exitCode: Int? = null,
  val lastActivityMs: Long = System.currentTimeMillis(),
)

/**
 * Manages multiple concurrent terminal sessions, lifecycle restoration,
 * and PTY stream routing.
 */
class LinuxSessionManager {

  private val TAG = "LinuxSessionManager"
  private val sessionCounter = AtomicInteger(1)
  private val sessions = ConcurrentHashMap<String, ProotInteractiveSession>()
  private val sessionMetadata = ConcurrentHashMap<String, TerminalSessionInfo>()

  private val _activeSessionId = MutableStateFlow<String?>(null)
  val activeSessionId: StateFlow<String?> = _activeSessionId.asStateFlow()

  private val _sessionsList = MutableStateFlow<List<TerminalSessionInfo>>(emptyList())
  val sessionsList: StateFlow<List<TerminalSessionInfo>> = _sessionsList.asStateFlow()

  /**
   * Registers a newly started interactive session.
   */
  fun registerSession(
    projectId: String,
    workingDir: String,
    session: ProotInteractiveSession,
    title: String? = null,
  ): String {
    val id = "term-${sessionCounter.getAndIncrement()}"
    val sessionTitle = title ?: "Terminal #${id.removePrefix("term-")}"
    val info =
      TerminalSessionInfo(
        sessionId = id,
        title = sessionTitle,
        projectId = projectId,
        workingDir = workingDir,
      )

    sessions[id] = session
    sessionMetadata[id] = info
    _activeSessionId.value = id
    refreshSessionsList()
    Log.d(TAG, "Registered new terminal session: $id ($sessionTitle)")
    return id
  }

  /**
   * Retrieves the active interactive session if alive.
   */
  fun getActiveSession(): Pair<String, ProotInteractiveSession>? {
    val id = _activeSessionId.value ?: return null
    val session = sessions[id] ?: return null
    return if (session.isAlive) id to session else null
  }

  /**
   * Retrieves a specific session by ID.
   */
  fun getSession(sessionId: String): ProotInteractiveSession? = sessions[sessionId]

  /**
   * Switches active terminal focus to a specific session ID.
   */
  fun switchActiveSession(sessionId: String): Boolean {
    if (!sessions.containsKey(sessionId)) return false
    _activeSessionId.value = sessionId
    sessionMetadata[sessionId]?.let { current ->
      sessionMetadata[sessionId] = current.copy(lastActivityMs = System.currentTimeMillis())
    }
    refreshSessionsList()
    return true
  }

  /**
   * Closes a specific session.
   */
  fun closeSession(sessionId: String) {
    val session = sessions.remove(sessionId)
    session?.close()
    sessionMetadata[sessionId]?.let { current ->
      sessionMetadata[sessionId] = current.copy(isActive = false)
    }
    if (_activeSessionId.value == sessionId) {
      val remaining = sessions.keys.firstOrNull()
      _activeSessionId.value = remaining
    }
    refreshSessionsList()
  }

  /**
   * Marks a session exited.
   */
  fun markSessionExited(sessionId: String, exitCode: Int) {
    sessionMetadata[sessionId]?.let { current ->
      sessionMetadata[sessionId] = current.copy(isActive = false, exitCode = exitCode)
    }
    sessions.remove(sessionId)
    if (_activeSessionId.value == sessionId) {
      val remaining = sessions.keys.firstOrNull()
      _activeSessionId.value = remaining
    }
    refreshSessionsList()
  }

  /**
   * Sends user input into the currently active session.
   */
  fun sendInput(text: String): Boolean {
    val (_, session) = getActiveSession() ?: return false
    return session.writeInput(text)
  }

  /**
   * Sends Ctrl+C (SIGINT) to the currently active session.
   */
  fun sendInterrupt(): Boolean {
    val (_, session) = getActiveSession() ?: return false
    return session.sendInterrupt()
  }

  /**
   * Resizes the currently active terminal session.
   */
  fun resize(cols: Int, rows: Int): Boolean {
    val (_, session) = getActiveSession() ?: return false
    return session.resize(cols, rows)
  }

  /**
   * Closes all active sessions.
   */
  fun closeAll() {
    sessions.values.forEach { it.close() }
    sessions.clear()
    sessionMetadata.clear()
    _activeSessionId.value = null
    refreshSessionsList()
  }

  private fun refreshSessionsList() {
    _sessionsList.value = sessionMetadata.values.sortedByDescending { it.createdAtMs }
  }
}
