---
name: "ai-agent-configuration"
description: >-
  System skill for configuring autonomous AI coding agents in a software project,
  covering multi-provider LLM routing, ReAct state loops, tool definitions, token budgeting,
  and automated self-debugging execution.
---

# AI Agent Configuration & Architecture

This skill provides architecture specifications and configuration recipes for running an autonomous mobile/desktop coding agent.

## 1. Multi-Provider Model Routing
Support multiple AI providers seamlessly without vendor lock-in:
- **Google Gemini**: Models like `gemini-2.5-pro`, `gemini-2.5-flash`, `gemini-2.0-flash`. Native SSE streaming and structured function call endpoints.
- **Anthropic Claude**: Models like `claude-3-7-sonnet`, `claude-3-5-haiku`. Messages API with `tool_use` and `thought_process` blocks.
- **OpenAI & OpenAI-Compatible**: Models like `gpt-4o`, `o3-mini`, plus Groq, OpenRouter, DeepSeek, Together, Mistral, and local Ollama (`http://localhost:11434/v1`).
- **Dynamic Model Discovery**: Provide a "Fetch Models" endpoint using provider model list APIs so users can discover new models immediately without app updates.

## 2. The Autonomous ReAct State Loop
Implement the multi-step state machine:
```
           ┌──────────┐
           │   IDLE   │
           └────┬─────┘
                │ startTask(prompt)
                ▼
           ┌──────────┐
      ┌───►│ THINKING │◄────────────────────────┐
      │    └────┬─────┘                         │
      │         │ decides next action           │
      │         ├────────────────┐              │
      │         ▼                ▼              │
      │   ┌───────────┐   ┌──────────────┐      │
      │   │ EXECUTING │   │   AWAITING   │      │
      │   │   TOOL    │   │   APPROVAL   │      │
      │   └─────┬─────┘   └──────┬───────┘      │
      │         │                │ Operator     │
      │         │                │ decision     │
      │         ▼                ▼              │
      │    ┌─────────────────────────┐          │
      └────┤        OBSERVING        ├──────────┘
           └────────────┬────────────┘
                        │ no more tool calls
                        ▼
           ┌─────────────────────────┐
           │   COMPLETED / ERROR     │
           └─────────────────────────┘
```

## 3. Context & Token Management
1. **Sliding Conversation Window**: Retain system prompt + project context + last N turns of user/assistant interactions.
2. **File Content Truncation**: When reading files, enforce a max byte/line limit (e.g., 4000 chars preview) to preserve context.
3. **Turn Limits**: Cap autonomous turns (e.g., max 10 steps per user prompt) to prevent runaway loops.
4. **Token Estimation & Telemetry**: Track latency (ms), context window percentage, and estimated prompt/completion token consumption per turn.

## 4. Automated Self-Debugging Loop
When a mutating command or test command fails (exit code != 0):
1. **Diagnose Output**: Parse stderr / compiler output to locate the failing file and line number.
2. **Read File**: Automatically inspect the identified source file.
3. **Synthesize Patch**: Propose a fix patch to resolve the compilation or runtime error.
4. **HITL Review**: Present the auto-fix patch to the user for approval.
5. **Re-run Command**: Once applied, automatically re-run the verification command to confirm resolution.
