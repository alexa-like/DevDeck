package com.shellpilot.app.domain.agent

import com.shellpilot.app.data.connector.ConnectorRepository
import com.shellpilot.app.domain.model.ConnectorApprovalScope
import com.shellpilot.app.domain.model.ConnectorSessionApproval
import com.shellpilot.app.domain.model.ConnectorType
import java.util.concurrent.ConcurrentHashMap

/**
 * Mandatory explicit consent gate for external `MCP_SERVER` and `PLUGIN` tool calls.
 *
 * Security invariant: Global `AUTO_ALLOW` / `Auto-allow this session` for built-in workspace file
 * tools MUST NEVER bypass this gate. An external connector tool executes without prompting only
 * when:
 * 1. The user explicitly clicked **Allow for This Session** for `(connectorId, sessionId)`, OR
 * 2. The user explicitly enabled **"Always allow this connector in this workspace"** for
 *    `(workspaceId, connectorId)`.
 */
class PermissionGateManager(
  private val connectorRepository: ConnectorRepository? = null,
) {
  private val sessionApprovals = ConcurrentHashMap<Pair<String, String>, ConnectorSessionApproval>()
  private val workspaceFallbackTrust = ConcurrentHashMap<Pair<String, String>, Boolean>()

  fun requiresConsent(
    connectorId: String?,
    connectorType: ConnectorType?,
    sessionId: String,
    workspaceId: String,
  ): Boolean {
    if (connectorId.isNullOrBlank()) return false
    if (connectorType == null || connectorType == ConnectorType.SKILL) return false

    if (isWorkspaceTrusted(workspaceId, connectorId)) {
      return false
    }
    val sessionKey = sessionId to connectorId
    if (sessionApprovals[sessionKey]?.scope == ConnectorApprovalScope.SESSION) {
      return false
    }
    return true
  }

  fun recordDecision(
    connectorId: String,
    sessionId: String,
    workspaceId: String,
    scope: ConnectorApprovalScope,
  ) {
    when (scope) {
      ConnectorApprovalScope.SESSION -> {
        sessionApprovals[sessionId to connectorId] =
          ConnectorSessionApproval(
            connectorId = connectorId,
            sessionId = sessionId,
            workspaceId = workspaceId,
            scope = scope,
          )
      }
      ConnectorApprovalScope.ONCE,
      ConnectorApprovalScope.DENY -> Unit
    }
  }

  fun isWorkspaceTrusted(workspaceId: String, connectorId: String): Boolean {
    if (connectorRepository?.isWorkspaceAlwaysAllow(workspaceId, connectorId) == true) {
      return true
    }
    return workspaceFallbackTrust[workspaceId to connectorId] == true
  }

  suspend fun setWorkspaceTrusted(
    workspaceId: String,
    connectorId: String,
    allowed: Boolean,
  ) {
    if (allowed) {
      workspaceFallbackTrust[workspaceId to connectorId] = true
    } else {
      workspaceFallbackTrust.remove(workspaceId to connectorId)
    }
    connectorRepository?.setWorkspaceAlwaysAllow(workspaceId, connectorId, allowed)
  }

  fun resetSession(sessionId: String) {
    sessionApprovals.keys
      .filter { it.first == sessionId }
      .forEach { sessionApprovals.remove(it) }
  }

  fun resetAllSessions() {
    sessionApprovals.clear()
  }
}
