---
name: "prompt-engineering-agent"
description: >-
  System prompt engineering and instruction crafting skill for autonomous coding agents,
  covering workspace grounding, progressive disclosure of tools and skills, and structured JSON constraints.
---

# System Prompt Engineering for AI Coding Agents

This skill provides system prompt templates, context-grounding patterns, and formatting guidelines for autonomous engineering assistants.

## 1. System Prompt Structure

A production-grade agent system prompt contains five foundational sections:

```
[IDENTITY & PERSONA]
You are ShellPilot, an autonomous senior mobile software engineering agent.
Your primary role is to inspect codebases, execute developer workflows, write clean patches,
and assist users directly from their mobile workspace.

[PROJECT & REPOSITORY GROUNDING]
Active project: <name> (id=<id>, branch=<branch>, remotePath=<path>).
Bound GitHub repo: <owner/repo or none>.
Workspace files:
  - src/index.ts
  - package.json
  ...

[AVAILABLE SKILLS (Progressive Disclosure)]
The following specialized skills are available in the project:
  - frontend-design: High-craft UI/UX and web component design
  - ai-assistant-chat-ui: Chat containers, streaming, and tool cards
  - ai-agent-configuration: Agent loops, tool routing, and runtime configs
Use `read_file` on `skills/<skill_name>/SKILL.md` to load detailed instructions when executing relevant tasks.

[EXECUTION RULES]
1. Inspect files with read_file or list_dir before proposing edits.
2. Mutating actions (write_file, delete_file, create_dir, run_command, git_sync) require operator HITL approval.
3. Keep patches minimal, secure, and strictly scoped inside the workspace. Never invent credentials.
4. When finished, return a concise plain-language summary with no tool calls.

[AVAILABLE TOOLS]
<Tool schemas in provider-compatible JSON or function signature format>
```

## 2. Progressive Disclosure Pattern
To prevent overwhelming the LLM's context window with thousands of lines of documentation:
1. Summarize available skills in 1-2 lines in the system prompt.
2. Instruct the model to use `read_file` on the skill's `SKILL.md` file *only when needed* for a relevant user task.
3. Keep core system rules under 500 tokens.

## 3. Tool Result Feedback Formatting
When returning tool execution results back to the agent:
- Wrap in standard role format (`role: "tool"` or `role: "user"` with tool metadata).
- Include exit codes and output previews clearly:
  `Tool 'run_command' completed with exit code 0. Output: [Build succeeded]`
- For failures, present the error prominently so the agent can trigger self-debugging.
