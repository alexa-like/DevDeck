#!/usr/bin/env node
/**
 * ShellPilot Claude Agent SDK Bridge
 *
 * Runs inside ShellPilot's Ubuntu PRoot environment over private NDJSON stdio.
 * Bridges the official `@anthropic-ai/claude-agent-sdk` (`query`, `canUseTool`,
 * `PreToolUse` hooks, `includePartialMessages`, `resume`, `createSdkMcpServer`)
 * to Kotlin's `ClaudeAgentEngine` without exposing secrets on command lines or UI.
 */

import fs from "node:fs";
import path from "node:path";
import readline from "node:readline";
import { query, tool, createSdkMcpServer } from "@anthropic-ai/claude-agent-sdk";
import { z } from "zod";

const pendingPermissions = new Map();
const pendingMcpCalls = new Map();
let activeAbortController = null;
let started = false;

function emit(event) {
  try {
    process.stdout.write(`${JSON.stringify(event)}\n`);
  } catch (err) {
    // Ignore broken pipe during shutdown
  }
}

function nextReqId(prefix) {
  return `${prefix}_${Date.now()}_${Math.random().toString(36).slice(2, 10)}`;
}

function resolveProjectRealRoot(cwd) {
  try {
    return fs.realpathSync(cwd);
  } catch {
    return path.resolve(cwd);
  }
}

function isPathWithinWorkspace(workspaceRealRoot, targetPath) {
  if (!targetPath || typeof targetPath !== "string") return false;
  const candidateRaw = path.isAbsolute(targetPath)
    ? path.resolve(targetPath)
    : path.resolve(workspaceRealRoot, targetPath);

  let resolvedCandidate = candidateRaw;
  try {
    resolvedCandidate = fs.realpathSync(candidateRaw);
  } catch {
    // Target might not exist yet; check deepest existing ancestor
    let probe = path.dirname(candidateRaw);
    while (probe && probe !== path.dirname(probe)) {
      try {
        const realParent = fs.realpathSync(probe);
        const tail = path.relative(probe, candidateRaw);
        resolvedCandidate = path.resolve(realParent, tail);
        break;
      } catch {
        probe = path.dirname(probe);
      }
    }
  }

  const normalizedRoot = workspaceRealRoot.endsWith(path.sep)
    ? workspaceRealRoot
    : `${workspaceRealRoot}${path.sep}`;
  return (
    resolvedCandidate === workspaceRealRoot ||
    resolvedCandidate.startsWith(normalizedRoot)
  );
}

function toRelativeWorkspacePath(workspaceRealRoot, targetPath) {
  if (!targetPath || typeof targetPath !== "string") return ".";
  const abs = path.isAbsolute(targetPath)
    ? path.resolve(targetPath)
    : path.resolve(workspaceRealRoot, targetPath);
  const rel = path.relative(workspaceRealRoot, abs).replace(/\\/g, "/");
  return rel === "" ? "." : rel;
}

function extractFilePathFromInput(input) {
  if (!input || typeof input !== "object") return null;
  return (
    input.file_path ||
    input.path ||
    input.notebook_path ||
    null
  );
}

function requestPermissionFromHost(payload, signal) {
  return new Promise((resolve) => {
    const requestId = nextReqId("perm");
    const onAbort = () => {
      pendingPermissions.delete(requestId);
      resolve({ behavior: "deny", message: "Execution aborted by operator.", interrupt: true });
    };
    if (signal?.aborted) {
      onAbort();
      return;
    }
    signal?.addEventListener("abort", onAbort, { once: true });
    pendingPermissions.set(requestId, (response) => {
      signal?.removeEventListener("abort", onAbort);
      pendingPermissions.delete(requestId);
      resolve(response);
    });
    emit({
      type: "permission_request",
      request_id: requestId,
      ...payload,
    });
  });
}

function invokeHostMcpTool(toolName, args, signal) {
  return new Promise((resolve) => {
    const callId = nextReqId("mcp");
    const onAbort = () => {
      pendingMcpCalls.delete(callId);
      resolve({
        success: false,
        summary: "Aborted by operator.",
        jsonPayload: JSON.stringify({ tool: toolName, status: "aborted" }),
      });
    };
    if (signal?.aborted) {
      onAbort();
      return;
    }
    signal?.addEventListener("abort", onAbort, { once: true });
    pendingMcpCalls.set(callId, (result) => {
      signal?.removeEventListener("abort", onAbort);
      pendingMcpCalls.delete(callId);
      resolve(result);
    });
    emit({
      type: "mcp_tool_call",
      call_id: callId,
      tool_name: toolName,
      arguments: args ?? {},
    });
  });
}

function makeZodShapeFromSchema(schemaObj) {
  const shape = {};
  if (!schemaObj || typeof schemaObj !== "object") return shape;
  const requiredSet = new Set(Array.isArray(schemaObj.required) ? schemaObj.required : []);
  const props = schemaObj.properties && typeof schemaObj.properties === "object"
    ? schemaObj.properties
    : {};

  for (const [key, spec] of Object.entries(props)) {
    const specObj = spec && typeof spec === "object" ? spec : {};
    let fieldSchema;
    if (Array.isArray(specObj.enum) && specObj.enum.length > 0 && specObj.enum.every((v) => typeof v === "string")) {
      fieldSchema = z.enum(specObj.enum);
    } else {
      switch (specObj.type) {
        case "integer":
        case "number":
          fieldSchema = z.number();
          break;
        case "boolean":
          fieldSchema = z.boolean();
          break;
        case "array":
          fieldSchema = z.array(z.any());
          break;
        case "object":
          fieldSchema = z.record(z.any());
          break;
        default:
          fieldSchema = z.string();
          break;
      }
    }
    if (typeof specObj.description === "string" && specObj.description.length > 0) {
      fieldSchema = fieldSchema.describe(specObj.description);
    }
    if (!requiredSet.has(key)) {
      fieldSchema = fieldSchema.optional();
    }
    shape[key] = fieldSchema;
  }
  return shape;
}

function buildShellPilotMcpServer(bridgeTools, abortSignal) {
  if (!Array.isArray(bridgeTools) || bridgeTools.length === 0) {
    return null;
  }
  const sdkTools = bridgeTools
    .filter((t) => t && typeof t.name === "string" && t.name.length > 0)
    .map((spec) => {
      const shape = makeZodShapeFromSchema(spec.parameters || {});
      return tool(
        spec.name,
        spec.description || spec.name,
        shape,
        async (args) => {
          const result = await invokeHostMcpTool(spec.name, args, abortSignal);
          const content = [];
          if (result.imageBase64) {
            content.push({
              type: "image",
              data: result.imageBase64,
              mimeType: result.imageMimeType || "image/png",
            });
          }
          content.push({
            type: "text",
            text: result.jsonPayload || result.summary || "{}",
          });
          return {
            content,
            isError: !result.success,
          };
        }
      );
    });

  if (sdkTools.length === 0) return null;
  return createSdkMcpServer({
    name: "shellpilot",
    version: "1.0.0",
    tools: sdkTools,
  });
}

function readExistingTextSafe(absPath) {
  try {
    if (!fs.existsSync(absPath)) return "";
    const stat = fs.statSync(absPath);
    if (!stat.isFile() || stat.size > 512 * 1024) return "";
    return fs.readFileSync(absPath, "utf8");
  } catch {
    return "";
  }
}

function buildSystemPromptAppend(config, workspaceRoot) {
  const lines = [
    `You are operating inside ShellPilot's Ubuntu ARM64 PRoot project workspace rooted at: ${workspaceRoot}.`,
    "Strictly operate only on files inside this workspace directory.",
    "Never read, modify, or exfiltrate secrets or environment credentials.",
  ];
  if (config.mode === "PLAN") {
    lines.push(
      "Plan Mode is active (read-only): inspect files and architecture cleanly; do NOT modify code or run mutating shell commands (only Markdown docs/plans if needed)."
    );
  }
  if (Array.isArray(config.extraToolHints) && config.extraToolHints.length > 0) {
    lines.push(
      `ShellPilot host tools are available via MCP server 'shellpilot': ${config.extraToolHints.join(", ")}. Prefer browser_observe / browser_assert_clean when verifying web previews.`
    );
  }
  return lines.join("\n");
}

function buildTextPromptWithPrefix(config) {
  const parts = [];
  if (typeof config.webSearchContext === "string" && config.webSearchContext.trim().length > 0) {
    parts.push(config.webSearchContext.trim());
  }
  parts.push(String(config.prompt || ""));
  return parts.join("\n\n");
}

async function handleStart(config) {
  if (started) {
    emit({ type: "error", message: "Bridge already running a task." });
    return;
  }
  started = true;
  activeAbortController = new AbortController();
  const signal = activeAbortController.signal;

  const cwd = path.resolve(config.cwd || process.cwd());
  const workspaceRealRoot = resolveProjectRealRoot(cwd);

  const mergedEnv = {
    ...process.env,
    ...(config.env && typeof config.env === "object" ? config.env : {}),
  };
  if (config.env && typeof config.env === "object") {
    Object.assign(process.env, config.env);
  }

  const mcpServer = buildShellPilotMcpServer(config.bridgeTools, signal);
  const mcpServers = mcpServer ? { shellpilot: mcpServer } : undefined;
  const mcpToolNames = Array.isArray(config.bridgeTools)
    ? config.bridgeTools.map((t) => `mcp__shellpilot__${t.name}`)
    : [];

  const fileToolNames = new Set(["Read", "Edit", "MultiEdit", "Write", "Glob", "Grep", "NotebookEdit"]);
  const mutatingBuiltinTools = new Set(["Write", "Edit", "MultiEdit", "NotebookEdit", "Bash"]);
  const trackedToolCalls = new Map();

  const queryOptions = {
    cwd,
    env: mergedEnv,
    abortController: activeAbortController,
    includePartialMessages: true,
    permissionMode: config.mode === "PLAN" ? "plan" : "default",
    maxTurns: Number.isFinite(config.maxTurns) ? config.maxTurns : 25,
    systemPrompt: {
      type: "preset",
      preset: "claude_code",
      append: buildSystemPromptAppend(config, workspaceRealRoot),
    },
    settingSources: ["project"],
    ...(config.model ? { model: String(config.model) } : {}),
    ...(config.resumeSessionId ? { resume: String(config.resumeSessionId) } : {}),
    ...(config.thinkingEnabled === false ? { maxThinkingTokens: 0 } : {}),
    ...(mcpServers ? { mcpServers, allowedTools: mcpToolNames } : {}),
    hooks: {
      PreToolUse: [
        {
          matcher: "Read|Edit|MultiEdit|Write|Glob|Grep|NotebookEdit",
          hooks: [
            async (hookInput) => {
              const toolName = hookInput?.tool_name || "";
              const toolInput = hookInput?.tool_input || {};
              if (fileToolNames.has(toolName)) {
                const candidatePath = extractFilePathFromInput(toolInput);
                if (candidatePath && !isPathWithinWorkspace(workspaceRealRoot, candidatePath)) {
                  return {
                    hookSpecificOutput: {
                      hookEventName: "PreToolUse",
                      permissionDecision: "deny",
                      permissionDecisionReason: `Access denied outside project workspace (${workspaceRealRoot}): ${candidatePath}`,
                    },
                  };
                }
              }
              return {};
            },
          ],
        },
      ],
    },
    canUseTool: async (toolName, input, context) => {
      if (signal.aborted) {
        return { behavior: "deny", message: "Execution aborted by operator.", interrupt: true };
      }

      // Workspace confinement check for file/directory tools
      if (fileToolNames.has(toolName)) {
        const target = extractFilePathFromInput(input);
        if (target && !isPathWithinWorkspace(workspaceRealRoot, target)) {
          return {
            behavior: "deny",
            message: `Path '${target}' escapes the authorized workspace (${workspaceRealRoot}).`,
          };
        }
      }

      // Enforce read-only Plan mode invariants
      if (config.mode === "PLAN" && mutatingBuiltinTools.has(toolName)) {
        const target = extractFilePathFromInput(input);
        const rel = target ? toRelativeWorkspacePath(workspaceRealRoot, target) : "";
        const isMarkdownDoc =
          (toolName === "Write" || toolName === "Edit") &&
          (/(?:^|\/)[^/]+\.md$/i.test(rel) || /(?:^|\/)README$/i.test(rel));
        if (!isMarkdownDoc) {
          return {
            behavior: "deny",
            message: `Plan mode is read-only; switch to Build mode before running '${toolName}'.`,
          };
        }
      }

      // Bridge MCP tools run inside Kotlin where PermissionGateManager / HITL already govern them
      if (toolName.startsWith("mcp__shellpilot__")) {
        return { behavior: "allow", updatedInput: input };
      }

      if (!mutatingBuiltinTools.has(toolName)) {
        return { behavior: "allow", updatedInput: input };
      }

      const rawTarget = extractFilePathFromInput(input);
      const relativePath = rawTarget ? toRelativeWorkspacePath(workspaceRealRoot, rawTarget) : null;
      const absTarget = rawTarget
        ? path.isAbsolute(rawTarget)
          ? path.resolve(rawTarget)
          : path.resolve(workspaceRealRoot, rawTarget)
        : null;
      const originalContent = absTarget ? readExistingTextSafe(absTarget) : "";

      const decision = await requestPermissionFromHost(
        {
          tool_use_id: context?.toolUseID || nextReqId("tu"),
          tool_name: toolName,
          relative_path: relativePath,
          original_content: originalContent,
          input,
        },
        signal
      );

      if (decision && decision.behavior === "allow") {
        // Capture pre-edit checkpoint cleanly right before approved Write/Edit executes
        if (relativePath && (toolName === "Write" || toolName === "Edit" || toolName === "MultiEdit")) {
          emit({
            type: "checkpoint_capture",
            relative_path: relativePath,
          });
        }
        return {
          behavior: "allow",
          updatedInput: decision.updatedInput && typeof decision.updatedInput === "object"
            ? decision.updatedInput
            : input,
        };
      }

      return {
        behavior: "deny",
        message: decision?.message || "Operator denied tool execution.",
        ...(decision?.interrupt ? { interrupt: true } : {}),
      };
    },
  };

  let sessionId = config.resumeSessionId || null;
  let finalText = "";
  let totalInputTokens = 0;
  let totalOutputTokens = 0;
  let durationMs = 0;
  let resultEmitted = false;

  try {
    const response = query({
      prompt: buildTextPromptWithPrefix(config),
      options: queryOptions,
    });

    for await (const msg of response) {
      if (signal.aborted) break;
      if (!msg || typeof msg !== "object") continue;

      if (msg.session_id) {
        sessionId = msg.session_id;
      }

      if (msg.type === "system" && msg.subtype === "init") {
        emit({
          type: "init",
          session_id: msg.session_id || sessionId,
          model: msg.model || config.model || null,
          tools: Array.isArray(msg.tools) ? msg.tools : [],
        });
        continue;
      }

      if (msg.type === "stream_event" && msg.event) {
        const ev = msg.event;
        if (ev.type === "content_block_delta" && ev.delta) {
          if (ev.delta.type === "text_delta" && typeof ev.delta.text === "string" && ev.delta.text.length > 0) {
            emit({ type: "delta_text", text: ev.delta.text });
          } else if (ev.delta.type === "thinking_delta" && typeof ev.delta.thinking === "string" && ev.delta.thinking.length > 0) {
            emit({ type: "delta_thinking", text: ev.delta.thinking });
          }
        }
        continue;
      }

      if (msg.type === "assistant" && msg.message && Array.isArray(msg.message.content)) {
        for (const block of msg.message.content) {
          if (block.type === "tool_use") {
            const rel = extractFilePathFromInput(block.input)
              ? toRelativeWorkspacePath(workspaceRealRoot, extractFilePathFromInput(block.input))
              : null;
            trackedToolCalls.set(block.id, {
              name: block.name,
              relativePath: rel,
              input: block.input || {},
            });
            emit({
              type: "tool_use",
              tool_use_id: block.id,
              tool_name: block.name,
              relative_path: rel,
              input: block.input || {},
            });
          } else if (block.type === "text" && typeof block.text === "string" && block.text.length > 0) {
            finalText = block.text;
          }
        }
        continue;
      }

      if (msg.type === "user" && msg.message && Array.isArray(msg.message.content)) {
        for (const block of msg.message.content) {
          if (block.type === "tool_result") {
            const tracked = trackedToolCalls.get(block.tool_use_id);
            const rawText = Array.isArray(block.content)
              ? block.content
                  .map((c) => (typeof c === "string" ? c : c?.text || ""))
                  .filter(Boolean)
                  .join("\n")
              : typeof block.content === "string"
                ? block.content
                : "";
            emit({
              type: "tool_result",
              tool_use_id: block.tool_use_id,
              tool_name: tracked?.name || "tool",
              relative_path: tracked?.relativePath || null,
              is_error: Boolean(block.is_error),
              output: rawText.slice(0, 8000),
            });
          }
        }
        continue;
      }

      if (msg.type === "result") {
        resultEmitted = true;
        durationMs = Number(msg.duration_ms || 0);
        if (msg.usage) {
          totalInputTokens = Number(msg.usage.input_tokens || 0);
          totalOutputTokens = Number(msg.usage.output_tokens || 0);
        }
        if (typeof msg.result === "string" && msg.result.length > 0) {
          finalText = msg.result;
        }
        const isErr = Boolean(msg.is_error) || (msg.subtype && msg.subtype !== "success");
        const errorText = Array.isArray(msg.errors) && msg.errors.length > 0
          ? msg.errors.join("; ")
          : typeof msg.result === "string"
            ? msg.result
            : msg.subtype || "Agent execution failed";

        emit({
          type: "result",
          session_id: msg.session_id || sessionId,
          is_error: isErr,
          subtype: msg.subtype || "success",
          result_text: isErr ? "" : finalText,
          error_message: isErr ? errorText : null,
          num_turns: Number(msg.num_turns || 0),
          duration_ms: durationMs,
          input_tokens: totalInputTokens,
          output_tokens: totalOutputTokens,
          total_cost_usd: msg.total_cost_usd ?? null,
        });
      }
    }

    if (!resultEmitted) {
      if (signal.aborted) {
        emit({
          type: "aborted",
          session_id: sessionId,
          partial_text: finalText,
        });
      } else {
        emit({
          type: "result",
          session_id: sessionId,
          is_error: false,
          subtype: "success",
          result_text: finalText,
          error_message: null,
          num_turns: 1,
          duration_ms: durationMs,
          input_tokens: totalInputTokens,
          output_tokens: totalOutputTokens,
          total_cost_usd: null,
        });
      }
    }
  } catch (err) {
    if (signal.aborted || err?.name === "AbortError") {
      emit({
        type: "aborted",
        session_id: sessionId,
        partial_text: finalText,
      });
    } else {
      emit({
        type: "error",
        session_id: sessionId,
        message: err?.message ? String(err.message) : String(err),
      });
    }
  } finally {
    // Unblock any pending waits safely before exiting
    for (const [, cb] of pendingPermissions) {
      cb({ behavior: "deny", message: "Bridge stopped." });
    }
    pendingPermissions.clear();
    for (const [, cb] of pendingMcpCalls) {
      cb({ success: false, summary: "Bridge stopped.", jsonPayload: "{}" });
    }
    pendingMcpCalls.clear();
    rl.close();
  }
}

const rl = readline.createInterface({
  input: process.stdin,
  crlfDelay: Infinity,
});

rl.on("line", (line) => {
  const trimmed = line.trim();
  if (!trimmed) return;
  let msg;
  try {
    msg = JSON.parse(trimmed);
  } catch {
    return;
  }

  switch (msg.type) {
    case "start":
      handleStart(msg).catch((err) => {
        emit({
          type: "error",
          message: err?.message ? String(err.message) : String(err),
        });
        process.exit(1);
      });
      break;

    case "permission_response": {
      const cb = pendingPermissions.get(msg.request_id);
      if (cb) {
        cb(msg);
      }
      break;
    }

    case "mcp_tool_result": {
      const cb = pendingMcpCalls.get(msg.call_id);
      if (cb) {
        cb(msg);
      }
      break;
    }

    case "cancel":
      if (activeAbortController) {
        activeAbortController.abort();
      } else {
        process.exit(0);
      }
      break;

    default:
      break;
  }
});

rl.on("close", () => {
  if (activeAbortController && !activeAbortController.signal.aborted) {
    activeAbortController.abort();
  }
});
