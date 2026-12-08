---
name: "ai-assistant-chat-ui"
description: >-
  Frontend engineering skill for building production-grade AI assistant chat interfaces,
  including 60fps streaming token rendering, message list virtualization, thinking/reasoning
  accordions, tool execution cards, HITL approval sheets, and responsive composer input bars.
---

# AI Assistant Chat UI Engineering

This skill provides comprehensive frontend guidelines and reference patterns for building responsive, high-performance chat interfaces for autonomous AI agents and coding assistants.

## 1. Core Architecture Principles

1. **Virtualization & Scroll Performance (60fps Target)**:
   - Use virtualized lists (`LazyColumn` in Jetpack Compose, `@tanstack/react-virtual` in React).
   - Only animate-scroll when a *new* message bubble is appended.
   - During streaming token updates (30-60ms intervals), snap-scroll *only* if the user is already at the bottom (`index >= lastIndex - 1`). Never hijack scroll when the user is reading history above.
   - Decouple rapid token streaming state from expensive full-list recompositions using memory buffering and throttle flushes (50ms window).

2. **Message Hierarchy**:
   - **User Bubbles**: Distinct surface, right-aligned (or prominent card), compact padding, high contrast.
   - **Assistant Bubbles**: Left-aligned, transparent/subtle background, clean typography, containing optional reasoning blocks, rich markdown, and interactive tool call cards.
   - **System / Status Dividers**: Subtle centered timestamp markers (`Today · Session active`) and warning banners (`No API key bound`, `Auto-allow active`).

3. **Thinking & Reasoning Disclosure**:
   - Render agent thinking/chain-of-thought blocks (`reasoning` or `<think>` tags) inside a collapsible accordion.
   - Collapsed state: Show single-line truncated summary (`"Thinking process · Reviewing workspace files..."`) with expand chevron.
   - Expanded state: Monospaced or secondary muted text with dedicated background tint.
   - Auto-collapse thinking process when final response streaming begins or completes.

4. **Tool Execution & Status Cards**:
   - Render each tool call as a discrete structured card:
     - **Header**: Tool icon, tool name (`read_file`, `write_file`, `run_command`), risk badge (`AUTO`, `PENDING_APPROVAL`, `APPROVED`, `REJECTED`).
     - **Content**: Collapsible payload preview (file path, line range, shell command).
     - **Execution Result**: Green checkmark for exit code 0 / ok status, red indicator for non-zero exit code or error trace with one-tap copy.

5. **Human-in-the-Loop (HITL) Approval Sheet**:
   - For mutating actions (`write_file`, `delete_file`, `run_command`), display a dedicated bottom sheet or inline modal.
   - Present a clear line-by-line unified diff (red background for deletions, green for additions).
   - Provide distinct operator actions:
     - `Approve`: Execute immediately.
     - `Edit Before Applying`: Open live file editor to tweak patch before applying.
     - `Reject`: Provide optional operator feedback string to guide agent retry.
     - `Auto-allow session`: Elevate trust for the active session.

6. **Composer & Input Bar**:
   - Multiline expandable text input with IME keyboard insets handling (`navigationBarsPadding()`, `imePadding()`).
   - Quick action triggers:
     - Context attachment menu (`Browse Workspace Files`, `Skills Catalog`, `Sandbox Settings`).
     - Model selector pill (switch between Auto, Gemini, Claude, OpenAI, Local models).
     - Thinking effort pill (Low, Medium, High) and Mode toggle (Plan vs Build).
     - Abort/Stop button: Highlighted red with pulse when agent is running; switches to Send when idle.
