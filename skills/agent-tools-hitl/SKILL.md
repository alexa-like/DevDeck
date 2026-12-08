---
name: "agent-tools-hitl"
description: >-
  Security and workflow skill for configuring agent tool schemas, Human-in-the-Loop (HITL)
  approval policies, unified diff generation, and safe execution isolation.
---

# Agent Tools & Human-in-the-Loop (HITL) Security

This skill establishes the security protocols, tool schemas, and approval mechanisms required for safe AI agent operation in developer workspaces.

## 1. Tool Permission Tiers

| Tier | Category | Tools | Permission Policy |
|------|----------|-------|-------------------|
| **Tier 1: Safe Read-Only** | Inspection | `list_dir`, `read_file`, `query_market_snapshot` | **Auto-Approved**: Executes immediately without prompting operator. |
| **Tier 2: Workspace Mutation** | File Editing | `write_file`, `create_dir`, `delete_file` | **HITL Required**: Mandatory diff review before writing to disk. |
| **Tier 3: Execution** | Sandbox | `run_command` | **HITL Required**: Shell command and working dir must be approved by operator. |
| **Tier 4: Remote Sync** | Git / VCS | `git_sync` (commit, push, pull, PR) | **HITL Required**: Commit message and target branch confirmed by operator. |

## 2. Human-in-the-Loop (HITL) Protocol
When a Tier 2-4 tool is planned:
1. Agent enters `AgentLoopState.AwaitingApproval(toolCall, detail)`.
2. UI opens the approval sheet displaying:
   - Tool name, target path, and risk level badge.
   - For file writes: A unified diff showing red deletions (`-`) and green additions (`+`).
   - For shell commands: The exact command line and working directory.
3. Operator selects one of the following decisions:
   - **Approve**: Tool executes as proposed.
   - **Edit Before Applying**: Operator edits the patch text directly; the edited content is written instead.
   - **Reject**: Operator supplies feedback text explaining why the patch was rejected; agent reads feedback and revises.
   - **Auto-Allow Session**: Temporarily auto-approves subsequent tool calls during the current session.
   - **Always Allow**: Persistently relaxes approval prompt (with prominent indicator banner and one-tap turn off).

## 3. Path Sanitization & Workspace Isolation
- All paths received from LLM tool arguments must be sanitized against directory traversal attacks (`../`, symlinks to `/etc`, `/sys`, etc.).
- Restrict file modifications strictly to the active project's scoped directory.
- Refuse operations attempting to overwrite sensitive system keystores, application binaries, or hidden credentials.
