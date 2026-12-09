package com.shellpilot.app

import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.data.local.db.ChatMessageEntity
import com.shellpilot.app.data.local.db.MessageSerialization
import com.shellpilot.app.data.web.BraveWebSearchClient
import com.shellpilot.app.domain.agent.AgentToolDefinition
import com.shellpilot.app.domain.agent.AgentToolPlugin
import com.shellpilot.app.domain.agent.AgentToolRegistry
import com.shellpilot.app.domain.agent.FileToolExecutor
import com.shellpilot.app.domain.model.AgentMode
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.ExecutionPlan
import com.shellpilot.app.domain.model.ExecutionPlanStatus
import com.shellpilot.app.domain.model.ExecutionPlanStep
import com.shellpilot.app.domain.model.ExecutionPlanStepStatus
import com.shellpilot.app.domain.model.ToolExecutionResult
import com.shellpilot.app.domain.model.ToolRiskLevel
import com.shellpilot.app.domain.repository.KeyVaultRepository
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AgentHarnessFoundationTest {
  @get:Rule val tempFolder = TemporaryFolder()

  @Test
  fun `registered tools expose JSON schema and require approval before mutation`() = runTest {
    val plugin = TestPlugin(AgentToolDefinitionForTest.definition)
    val registry = AgentToolRegistry(listOf(plugin))
    val pending =
      AgentToolCall.Extension(
        id = "tool-1",
        toolName = plugin.definition.name,
        argumentsJson = """{"message":"hello"}""",
        riskLevel = ToolRiskLevel.MUTATING,
      )

    val schema =
      registry.definitionsFor(AgentMode.BUILD).single { it.name == plugin.definition.name }
        .toJsonSchemaObject()
    assertEquals(
      "string",
      schema.getJSONObject("properties").getJSONObject("message").getString("type"),
    )
    assertFalse(registry.execute("project", pending).success)
    assertTrue(
      registry.execute(
        "project",
        pending.copy(approvalStatus = ApprovalStatus.APPROVED),
      ).success
    )
  }

  @Test
  fun `extension tool call survives message serialization`() {
    val call =
      AgentToolCall.Extension(
        id = "tool-2",
        toolName = "custom_lookup",
        argumentsJson = """{"term":"status"}""",
        riskLevel = ToolRiskLevel.READ_ONLY,
        approvalStatus = ApprovalStatus.AUTO_PERMITTED,
      )

    val restored =
      MessageSerialization.deserializeToolCalls(
        MessageSerialization.serializeToolCalls(listOf(call))
      )
    assertEquals(listOf(call), restored)
  }

  @Test
  fun `execution plan survives Room metadata serialization`() {
    val plan =
      ExecutionPlan(
        id = "plan-1",
        goal = "Inspect the project",
        steps =
          listOf(
            ExecutionPlanStep(
              toolCallId = "tool-3",
              title = "read_file",
              detail = "README.md",
              status = ExecutionPlanStepStatus.COMPLETED,
            )
          ),
        status = ExecutionPlanStatus.COMPLETED,
        updatedAtMs = 1234L,
      )
    val entity =
      ChatMessageEntity(
        id = "project__plan-message",
        projectId = "project",
        chatId = "chat-default-project",
        sequenceOrder = 0L,
        isAgent = true,
        timestampLabel = "PLAN",
        body = "Execution plan",
        toolCallsJson = "[]",
        toolResultsJson = MessageSerialization.serializeToolResults(emptyList(), executionPlan = plan),
      )

    assertEquals(plan, MessageSerialization.run { entity.toDomain() }.executionPlan)
  }

  @Test
  fun `workspace search does not match content beyond bounded file prefix`() = runTest {
    val repository = LocalWorkspaceFileRepository(tempFolder.newFolder("search-workspace"))
    repository.ensureProjectInitialized("project")
    repository.writeFile("project", "large.txt", "a".repeat(256_000) + "\nneedle")

    val result =
      FileToolExecutor(repository)
        .dispatchToolCall(
          "project",
          AgentToolCall.SearchFiles(id = "search-1", query = "needle"),
        )

    assertTrue(result.success)
    assertEquals(0, JSONObject(result.jsonPayload).getJSONArray("matches").length())
  }

  @Test
  fun `Brave web search sends the configured key and parses bounded results`() = runTest {
    val server = MockWebServer()
    server.enqueue(
      MockResponse().setBody(
        """{"web":{"results":[{"title":"Kotlin docs","url":"https://kotlinlang.org/docs","description":"Official documentation"}]}}"""
      )
    )
    server.start()
    try {
      val keyVault =
        Proxy.newProxyInstance(
          KeyVaultRepository::class.java.classLoader,
          arrayOf(KeyVaultRepository::class.java),
          InvocationHandler { _, method, args ->
            if (method.name == "readSecret" &&
              args?.firstOrNull() == BraveWebSearchClient.BRAVE_SEARCH_KEY_ALIAS
            ) {
              "test-token"
            } else {
              throw UnsupportedOperationException(method.name)
            }
          },
        ) as KeyVaultRepository
      val client =
        BraveWebSearchClient(
          keyVault = keyVault,
          okHttpClient = OkHttpClient(),
          baseUrl = server.url("/res/v1").toString(),
        )

      val results = client.search("Kotlin docs", maxResults = 1).getOrThrow()
      val request = server.takeRequest()

      assertEquals(1, results.size)
      assertEquals("Kotlin docs", results.single().title)
      assertEquals("test-token", request.getHeader("X-Subscription-Token"))
      assertEquals("Kotlin docs", request.requestUrl?.queryParameter("q"))
    } finally {
      server.shutdown()
    }
  }

  private class TestPlugin(override val definition: AgentToolDefinition) : AgentToolPlugin {
    override suspend fun execute(projectId: String, arguments: JSONObject): ToolExecutionResult =
      ToolExecutionResult(
        toolCallId = "",
        toolName = definition.name,
        success = true,
        jsonPayload = JSONObject().put("message", arguments.getString("message")).toString(),
        summary = "Executed ${definition.name}.",
      )
  }

  private object AgentToolDefinitionForTest {
    val definition =
      AgentToolDefinition(
        name = "custom_lookup",
        description = "Test extension.",
        properties = mapOf("message" to "string"),
        required = listOf("message"),
        riskLevel = ToolRiskLevel.MUTATING,
      )
  }
}
