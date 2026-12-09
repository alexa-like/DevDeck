package com.shellpilot.app.data.connector

import com.shellpilot.app.domain.model.ConnectionStatus
import com.shellpilot.app.domain.model.ConnectorEnvRequirement
import com.shellpilot.app.domain.model.ConnectorItem
import com.shellpilot.app.domain.model.ConnectorPermission
import com.shellpilot.app.domain.model.ConnectorToolSchema
import com.shellpilot.app.domain.model.ConnectorType
import com.shellpilot.app.domain.model.McpTransport
import com.shellpilot.app.domain.model.PluginType
import com.shellpilot.app.domain.model.RiskLevel

/**
 * Curated catalog of Skills, MCP Servers, and Plugins modeled after
 * Claude Code, OpenAI Codex, and OpenCode.
 */
object CuratedConnectorCatalog {

  val curatedSkills: List<ConnectorItem> =
    listOf(
      ConnectorItem(
        id = "karpathy-surgical-coding",
        name = "Karpathy Surgical Coding",
        type = ConnectorType.SKILL,
        category = "Engineering Workflows",
        description =
          "Think before coding, simplicity first, surgical diffs only, loop until verified.",
        author = "multica-ai/andrej-karpathy-skills",
        version = "1.0.0",
        sourceUrl =
          "https://raw.githubusercontent.com/multica-ai/andrej-karpathy-skills/main/SKILL.md",
        isCurated = true,
        isInstalled = false,
        isEnabled = false,
        connectionStatus = ConnectionStatus.NOT_INSTALLED,
        triggerKeywords =
          listOf(
            "refactor",
            "diff",
            "patch",
            "surgical",
            "simplify",
            "minimal",
            "clean code",
            "implement",
          ),
        autoActivate = true,
        skillMarkdownContent =
          """
          # Karpathy Surgical Coding

          Follow Andrej Karpathy's core LLM engineering discipline:

          1. **Think Before Coding**: State assumptions explicitly before editing files. If ambiguous, inspect the callers, types, and tests first.
          2. **Simplicity First**: Prefer the minimum code that solves the problem cleanly. Avoid speculative abstractions or extra helper layers unless strictly reused.
          3. **Surgical Diffs Only**: Touch only the exact lines required for the change. Use `patch_file` over full-file rewrites whenever editing an existing file. Leave unrelated code, formatting, and comments untouched.
          4. **Goal-Driven Loop Until Verified**: Convert every task into concrete verification criteria (compile, unit test, or browser assertion), run verification after patching, and iterate until checks pass cleanly.
          """.trimIndent(),
      ),
      ConnectorItem(
        id = "superpowers-tdd-spec",
        name = "Superpowers TDD & Spec Workflow",
        type = ConnectorType.SKILL,
        category = "Engineering Workflows",
        description =
          "Structured brainstorming, spec writing, red-green testing, and self-review.",
        author = "obra/superpowers",
        version = "1.0.0",
        sourceUrl =
          "https://raw.githubusercontent.com/obra/superpowers/main/skills/test-driven-development/SKILL.md",
        isCurated = true,
        isInstalled = false,
        isEnabled = false,
        connectionStatus = ConnectionStatus.NOT_INSTALLED,
        triggerKeywords =
          listOf(
            "tdd",
            "spec",
            "test",
            "unit test",
            "brainstorm",
            "design",
            "architecture",
            "red-green",
          ),
        autoActivate = true,
        skillMarkdownContent =
          """
          # Superpowers TDD & Spec Workflow

          Apply disciplined spec-first & test-driven engineering:

          1. **Brainstorm & Spec**: Clarify edge cases, invariants, and acceptance criteria before writing implementation code.
          2. **RED Phase**: Write a focused failing test that proves the missing behavior or reproduces the bug. Run the test suite to observe the expected failure.
          3. **GREEN Phase**: Implement the minimal clean change to satisfy the failing test.
          4. **REFACTOR & Self-Review**: Clean up duplication while keeping all tests green, then inspect your diff for boundary cases and error handling.
          """.trimIndent(),
      ),
      ConnectorItem(
        id = "systematic-debugging-root-cause",
        name = "Systematic Debugging & Root-Cause",
        type = ConnectorType.SKILL,
        category = "Engineering Workflows",
        description = "Reproduce -> isolate -> trace -> patch -> regression test.",
        author = "anthropics/skills",
        version = "1.0.0",
        sourceUrl =
          "https://raw.githubusercontent.com/anthropics/skills/main/skills/systematic-debugging/SKILL.md",
        isCurated = true,
        isInstalled = false,
        isEnabled = false,
        connectionStatus = ConnectionStatus.NOT_INSTALLED,
        triggerKeywords =
          listOf(
            "debug",
            "bug",
            "error",
            "crash",
            "exception",
            "trace",
            "stacktrace",
            "fix",
            "failing",
            "broken",
          ),
        autoActivate = true,
        skillMarkdownContent =
          """
          # Systematic Debugging & Root-Cause Analysis

          Never guess-and-patch symptoms. Follow the 5-stage root-cause pipeline:

          1. **Reproduce**: Establish deterministic reproduction steps or command output.
          2. **Isolate**: Narrow the failure boundary across modules, state transitions, and inputs.
          3. **Trace**: Inspect exact call sites, logs, and data transformations to identify the root invariant violation.
          4. **Patch**: Apply a minimal targeted fix addressing the root cause—not just a defensive catch.
          5. **Regression Test**: Add or run a test confirming the failure no longer occurs and surrounding behavior remains intact.
          """.trimIndent(),
      ),
      ConnectorItem(
        id = "frontend-ui-browser-qa",
        name = "Frontend UI & Browser QA",
        type = ConnectorType.SKILL,
        category = "Browser & QA",
        description =
          "Visual layout audit, accessibility snapshot checks, and zero-console-error verification.",
        author = "addyosmani/agent-skills",
        version = "1.0.0",
        sourceUrl =
          "https://raw.githubusercontent.com/addyosmani/agent-skills/main/SKILL.md",
        isCurated = true,
        isInstalled = false,
        isEnabled = false,
        connectionStatus = ConnectionStatus.NOT_INSTALLED,
        triggerKeywords =
          listOf(
            "ui",
            "frontend",
            "css",
            "react",
            "html",
            "layout",
            "accessibility",
            "a11y",
            "browser",
            "qa",
            "visual",
          ),
        autoActivate = true,
        skillMarkdownContent =
          """
          # Frontend UI & Browser QA

          Every UI implementation or fix must pass visual and runtime verification:

          1. **Semantic Accessibility Audit**: Run `browser_observe` to check landmarks, headings, button labels, and interactive `[ref=eN]` elements.
          2. **Visual & Responsive Inspection**: Review the captured screenshot for clipping, overlap, contrast, alignment, and mobile viewport fit.
          3. **Interactive Flow Verification**: Exercise key forms/buttons using `browser_click` and `browser_type`.
          4. **Zero-Error Gate**: Call `browser_assert_clean` to guarantee zero console errors, zero uncaught exceptions, and zero HTTP 5xx responses before finishing.
          """.trimIndent(),
      ),
    )

  val curatedMcpServers: List<ConnectorItem> =
    listOf(
      ConnectorItem(
        id = "github-mcp",
        name = "GitHub MCP",
        type = ConnectorType.MCP_SERVER,
        category = "Version Control",
        description =
          "Repos, issues, pull requests, branches, and GitHub Actions workflow status.",
        author = "github/github-mcp-server",
        version = "1.2.0",
        sourceUrl = "https://github.com/github/github-mcp-server",
        isCurated = true,
        transport = McpTransport.SSE_HTTP,
        url = "https://api.githubcopilot.com/mcp/",
        requiredEnvKeys =
          listOf(
            ConnectorEnvRequirement(
              key = "GITHUB_PERSONAL_ACCESS_TOKEN",
              label = "GitHub Personal Access Token",
              isSecret = true,
              required = true,
              placeholder = "ghp_... or github_pat_...",
            )
          ),
        permissions =
          listOf(
            ConnectorPermission(
              permissionId = "github_read_repos",
              label = "Read repositories, issues, PRs, and workflow runs",
              riskLevel = RiskLevel.READ,
            ),
            ConnectorPermission(
              permissionId = "github_write_prs",
              label = "Create branches, pull requests, and issue comments",
              riskLevel = RiskLevel.WRITE,
            ),
            ConnectorPermission(
              permissionId = "github_network_api",
              label = "Connect to api.githubcopilot.com / api.github.com over HTTPS",
              riskLevel = RiskLevel.NETWORK,
            ),
          ),
        discoveredTools =
          listOf(
            ConnectorToolSchema(
              name = "github_list_repos",
              description = "List GitHub repositories accessible to the authenticated token.",
              inputSchemaJson =
                """{"type":"object","properties":{"visibility":{"type":"string"},"limit":{"type":"integer"}}}""",
              riskLevel = RiskLevel.READ,
            ),
            ConnectorToolSchema(
              name = "github_get_issue",
              description = "Fetch details and comments for a GitHub issue or pull request.",
              inputSchemaJson =
                """{"type":"object","properties":{"owner":{"type":"string"},"repo":{"type":"string"},"issue_number":{"type":"integer"}},"required":["owner","repo","issue_number"]}""",
              riskLevel = RiskLevel.READ,
            ),
            ConnectorToolSchema(
              name = "github_create_pr",
              description = "Create a pull request on a GitHub repository.",
              inputSchemaJson =
                """{"type":"object","properties":{"owner":{"type":"string"},"repo":{"type":"string"},"title":{"type":"string"},"head":{"type":"string"},"base":{"type":"string"},"body":{"type":"string"}},"required":["owner","repo","title","head","base"]}""",
              riskLevel = RiskLevel.WRITE,
            ),
            ConnectorToolSchema(
              name = "github_workflow_runs",
              description = "Inspect recent GitHub Actions workflow runs and job status.",
              inputSchemaJson =
                """{"type":"object","properties":{"owner":{"type":"string"},"repo":{"type":"string"},"branch":{"type":"string"}},"required":["owner","repo"]}""",
              riskLevel = RiskLevel.READ,
            ),
          ),
      ),
      ConnectorItem(
        id = "supabase-mcp",
        name = "Supabase MCP",
        type = ConnectorType.MCP_SERVER,
        category = "Databases & Backend",
        description =
          "Database schemas, SQL execution, Auth users, Edge Functions, and project status.",
        author = "supabase-community/supabase-mcp",
        version = "1.1.0",
        sourceUrl = "https://github.com/supabase-community/supabase-mcp",
        isCurated = true,
        transport = McpTransport.SSE_HTTP,
        url = "https://mcp.supabase.com/mcp",
        requiredEnvKeys =
          listOf(
            ConnectorEnvRequirement(
              key = "SUPABASE_ACCESS_TOKEN",
              label = "Supabase Management Access Token",
              isSecret = true,
              required = true,
              placeholder = "sbp_...",
            ),
            ConnectorEnvRequirement(
              key = "SUPABASE_PROJECT_REF",
              label = "Supabase Project Reference ID",
              isSecret = false,
              required = true,
              placeholder = "abcdefghijklmnop",
            ),
          ),
        permissions =
          listOf(
            ConnectorPermission(
              permissionId = "supabase_read_schema",
              label = "Inspect PostgreSQL tables, policies, and project health",
              riskLevel = RiskLevel.READ,
            ),
            ConnectorPermission(
              permissionId = "supabase_execute_sql",
              label = "Execute Supabase SQL queries and schema migrations",
              riskLevel = RiskLevel.WRITE,
            ),
            ConnectorPermission(
              permissionId = "supabase_network",
              label = "Connect to mcp.supabase.com over HTTPS",
              riskLevel = RiskLevel.NETWORK,
            ),
          ),
        discoveredTools =
          listOf(
            ConnectorToolSchema(
              name = "supabase_list_tables",
              description = "List database schemas and tables in the linked Supabase project.",
              inputSchemaJson =
                """{"type":"object","properties":{"schema":{"type":"string"}}}""",
              riskLevel = RiskLevel.READ,
            ),
            ConnectorToolSchema(
              name = "supabase_execute_sql",
              description = "Run a SQL query or migration against the Supabase Postgres database.",
              inputSchemaJson =
                """{"type":"object","properties":{"sql":{"type":"string"}},"required":["sql"]}""",
              riskLevel = RiskLevel.WRITE,
            ),
            ConnectorToolSchema(
              name = "supabase_get_project_status",
              description = "Inspect Supabase API, Auth, and Edge Function status.",
              inputSchemaJson = """{"type":"object","properties":{}}""",
              riskLevel = RiskLevel.READ,
            ),
          ),
      ),
      ConnectorItem(
        id = "blender-mcp",
        name = "Blender MCP",
        type = ConnectorType.MCP_SERVER,
        category = "3D & Creative",
        description =
          "Local 3D scene inspection, mesh/material manipulation, and render preview via localhost:9876.",
        author = "ahujasid/blender-mcp",
        version = "1.0.4",
        sourceUrl = "https://github.com/ahujasid/blender-mcp",
        isCurated = true,
        transport = McpTransport.STDIO,
        command = "uvx",
        args = listOf("blender-mcp"),
        url = "tcp://127.0.0.1:9876",
        permissions =
          listOf(
            ConnectorPermission(
              permissionId = "blender_inspect_scene",
              label = "Inspect active Blender 3D scene hierarchy and objects",
              riskLevel = RiskLevel.READ,
            ),
            ConnectorPermission(
              permissionId = "blender_tcp_socket",
              label = "Control local Blender instance via TCP/MCP (localhost:9876)",
              riskLevel = RiskLevel.SYSTEM_EXEC,
            ),
          ),
        discoveredTools =
          listOf(
            ConnectorToolSchema(
              name = "blender_get_scene_info",
              description = "Inspect objects, cameras, lights, and materials in the Blender scene.",
              inputSchemaJson = """{"type":"object","properties":{}}""",
              riskLevel = RiskLevel.READ,
            ),
            ConnectorToolSchema(
              name = "blender_execute_bpy",
              description = "Execute a Blender Python (bpy) script inside the connected Blender instance.",
              inputSchemaJson =
                """{"type":"object","properties":{"code":{"type":"string"}},"required":["code"]}""",
              riskLevel = RiskLevel.SYSTEM_EXEC,
            ),
            ConnectorToolSchema(
              name = "blender_render_preview",
              description = "Render a viewport or camera preview image from Blender.",
              inputSchemaJson =
                """{"type":"object","properties":{"output_path":{"type":"string"}}}""",
              riskLevel = RiskLevel.WRITE,
            ),
          ),
      ),
      ConnectorItem(
        id = "playwright-browser-mcp",
        name = "Playwright / Browser MCP",
        type = ConnectorType.MCP_SERVER,
        category = "Browser & QA",
        description = "External headless browser automation fallback over MCP.",
        author = "microsoft/playwright-mcp",
        version = "0.9.0",
        sourceUrl = "https://github.com/microsoft/playwright-mcp",
        isCurated = true,
        transport = McpTransport.STDIO,
        command = "npx",
        args = listOf("-y", "@playwright/mcp@latest"),
        permissions =
          listOf(
            ConnectorPermission(
              permissionId = "playwright_browser_exec",
              label = "Launch and control headless Playwright browser sessions",
              riskLevel = RiskLevel.SYSTEM_EXEC,
            ),
            ConnectorPermission(
              permissionId = "playwright_network",
              label = "Navigate external web URLs via Playwright",
              riskLevel = RiskLevel.NETWORK,
            ),
          ),
        discoveredTools =
          listOf(
            ConnectorToolSchema(
              name = "playwright_navigate",
              description = "Navigate external Playwright browser session to a URL.",
              inputSchemaJson =
                """{"type":"object","properties":{"url":{"type":"string"}},"required":["url"]}""",
              riskLevel = RiskLevel.NETWORK,
            ),
            ConnectorToolSchema(
              name = "playwright_snapshot",
              description = "Capture accessibility snapshot from external Playwright page.",
              inputSchemaJson = """{"type":"object","properties":{}}""",
              riskLevel = RiskLevel.READ,
            ),
          ),
      ),
      ConnectorItem(
        id = "filesystem-sqlite-mcp",
        name = "Filesystem & SQLite MCP",
        type = ConnectorType.MCP_SERVER,
        category = "Databases & Backend",
        description = "Structured local SQLite database inspection & workspace query server.",
        author = "modelcontextprotocol/servers",
        version = "1.0.0",
        sourceUrl = "https://github.com/modelcontextprotocol/servers",
        isCurated = true,
        transport = McpTransport.STDIO,
        command = "npx",
        args = listOf("-y", "mcp-sqlite", "./workspace.db"),
        permissions =
          listOf(
            ConnectorPermission(
              permissionId = "sqlite_read",
              label = "Read SQLite schema tables and execute SELECT queries",
              riskLevel = RiskLevel.READ,
            ),
            ConnectorPermission(
              permissionId = "sqlite_write",
              label = "Mutate local SQLite rows and schemas",
              riskLevel = RiskLevel.WRITE,
            ),
          ),
        discoveredTools =
          listOf(
            ConnectorToolSchema(
              name = "sqlite_list_tables",
              description = "List all tables and schema definitions in the workspace SQLite DB.",
              inputSchemaJson = """{"type":"object","properties":{}}""",
              riskLevel = RiskLevel.READ,
            ),
            ConnectorToolSchema(
              name = "sqlite_query",
              description = "Execute a SQL query against the local SQLite database.",
              inputSchemaJson =
                """{"type":"object","properties":{"query":{"type":"string"}},"required":["query"]}""",
              riskLevel = RiskLevel.WRITE,
            ),
          ),
      ),
    )

  val curatedPlugins: List<ConnectorItem> =
    listOf(
      ConnectorItem(
        id = "fullstack-supabase-builder",
        name = "Full-Stack Supabase Builder",
        type = ConnectorType.PLUGIN,
        category = "Databases & Backend",
        description =
          "Bundles Supabase MCP tools with schema migration, RLS security & Auth setup skill.",
        author = "ShellPilot Curated",
        version = "1.0.0",
        sourceUrl = "https://github.com/supabase-community/supabase-mcp",
        isCurated = true,
        entrypointType = PluginType.MCP_BUNDLE,
        transport = McpTransport.SSE_HTTP,
        url = "https://mcp.supabase.com/mcp",
        requiredEnvKeys =
          listOf(
            ConnectorEnvRequirement(
              key = "SUPABASE_ACCESS_TOKEN",
              label = "Supabase Access Token",
              isSecret = true,
              required = true,
              placeholder = "sbp_...",
            ),
            ConnectorEnvRequirement(
              key = "SUPABASE_PROJECT_REF",
              label = "Supabase Project Ref",
              isSecret = false,
              required = true,
              placeholder = "abcdefghijklmnop",
            ),
          ),
        permissions =
          listOf(
            ConnectorPermission(
              permissionId = "plugin_supabase_sql",
              label = "Execute Supabase SQL queries & schema migrations",
              riskLevel = RiskLevel.WRITE,
            ),
            ConnectorPermission(
              permissionId = "plugin_supabase_files",
              label = "Read & scaffold Supabase client & SQL files in workspace",
              riskLevel = RiskLevel.WRITE,
            ),
          ),
        bundledTools = curatedMcpServers.first { it.id == "supabase-mcp" }.discoveredTools,
        bundledSkills = listOf("supabase-migrations-skill"),
        triggerKeywords = listOf("supabase", "postgres", "rls", "migration", "edge function", "sql"),
        skillMarkdownContent =
          """
          # Full-Stack Supabase Builder Skill

          When building or modifying Supabase features:
          1. Inspect existing tables first with `supabase_list_tables`.
          2. Write idempotent SQL migrations (`CREATE TABLE IF NOT EXISTS ...`) and enable Row-Level Security (`ALTER TABLE ... ENABLE ROW LEVEL SECURITY`) on all user tables.
          3. Keep `SUPABASE_ANON_KEY` separate from service-role keys; never embed service-role secrets in client code.
          """.trimIndent(),
      ),
      ConnectorItem(
        id = "github-pr-ci-guardian",
        name = "GitHub PR & CI Guardian",
        type = ConnectorType.PLUGIN,
        category = "Version Control",
        description =
          "Bundles GitHub MCP tools with automated PR review & CI failure triage workflow.",
        author = "ShellPilot Curated",
        version = "1.0.0",
        sourceUrl = "https://github.com/github/github-mcp-server",
        isCurated = true,
        entrypointType = PluginType.MCP_BUNDLE,
        transport = McpTransport.SSE_HTTP,
        url = "https://api.githubcopilot.com/mcp/",
        requiredEnvKeys =
          listOf(
            ConnectorEnvRequirement(
              key = "GITHUB_PERSONAL_ACCESS_TOKEN",
              label = "GitHub Personal Access Token",
              isSecret = true,
              required = true,
              placeholder = "ghp_... or github_pat_...",
            )
          ),
        permissions =
          listOf(
            ConnectorPermission(
              permissionId = "plugin_github_ci_read",
              label = "Read GitHub Actions logs, PR diffs & workflow status",
              riskLevel = RiskLevel.READ,
            ),
            ConnectorPermission(
              permissionId = "plugin_github_pr_write",
              label = "Open pull requests & post triage reviews",
              riskLevel = RiskLevel.WRITE,
            ),
          ),
        bundledTools = curatedMcpServers.first { it.id == "github-mcp" }.discoveredTools,
        bundledSkills = listOf("github-ci-triage-skill"),
        triggerKeywords = listOf("pr", "pull request", "ci", "actions", "workflow", "github status"),
        skillMarkdownContent =
          """
          # GitHub PR & CI Guardian Skill

          1. Inspect failing workflow runs via `github_workflow_runs` or repo status before proposing fixes.
          2. Summarize failing checks, reproduce locally with `run_command` when possible, and prepare clean surgical PRs with clear verification notes.
          """.trimIndent(),
      ),
      ConnectorItem(
        id = "blender-3d-studio-assistant",
        name = "Blender 3D Studio Assistant",
        type = ConnectorType.PLUGIN,
        category = "3D & Creative",
        description =
          "Bundles Blender MCP with Python `bpy` procedural 3D scene builder guidance.",
        author = "ShellPilot Curated",
        version = "1.0.0",
        sourceUrl = "https://github.com/ahujasid/blender-mcp",
        isCurated = true,
        entrypointType = PluginType.MCP_BUNDLE,
        transport = McpTransport.STDIO,
        command = "uvx",
        args = listOf("blender-mcp"),
        url = "tcp://127.0.0.1:9876",
        permissions =
          listOf(
            ConnectorPermission(
              permissionId = "plugin_blender_control",
              label = "Control local Blender instance via TCP/MCP",
              riskLevel = RiskLevel.SYSTEM_EXEC,
            ),
            ConnectorPermission(
              permissionId = "plugin_blender_render",
              label = "Write rendered previews to workspace",
              riskLevel = RiskLevel.WRITE,
            ),
          ),
        bundledTools = curatedMcpServers.first { it.id == "blender-mcp" }.discoveredTools,
        bundledSkills = listOf("blender-bpy-builder-skill"),
        triggerKeywords = listOf("blender", "3d", "bpy", "mesh", "material", "render", "scene"),
        skillMarkdownContent =
          """
          # Blender 3D Studio Assistant (`bpy`)

          1. Always inspect existing objects via `blender_get_scene_info` before mutating the scene.
          2. Write clean, non-destructive `bpy` scripts targeting named collections and PBR Principled BSDF materials.
          3. Verify geometry/lighting by calling `blender_render_preview` after structural changes.
          """.trimIndent(),
      ),
    )

  val allCurated: List<ConnectorItem> =
    curatedSkills + curatedMcpServers + curatedPlugins
}
