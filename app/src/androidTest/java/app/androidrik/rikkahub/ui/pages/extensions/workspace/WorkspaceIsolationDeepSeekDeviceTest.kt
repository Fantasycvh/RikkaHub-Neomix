package app.androidrik.rikkahub.ui.pages.extensions.workspace

import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.ai.tools.ChatToolFactory
import app.androidrik.rikkahub.data.ai.tools.createWorkspaceTools
import app.androidrik.rikkahub.data.ai.tools.ToolSource
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.db.entity.AgentRunEntity
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.SubagentPreset
import app.androidrik.rikkahub.data.model.SubagentExecutionMode
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.service.ChatService
import app.androidrik.rikkahub.service.SubagentRunner
import app.androidrik.rikkahub.utils.JsonInstant
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.uuid.Uuid

/** Real parent ChatService -> model dispatch tool -> SubagentRunner -> model/native shell -> parent. */
@RunWith(AndroidJUnit4::class)
class WorkspaceIsolationDeepSeekDeviceTest {
    @Test fun blockingParentAndChildrenProtectAConflictingMainEdit() = runCase(background = false)
    @Test fun backgroundChildrenOverlapAndAutomaticallyResumeTheirParent() = runCase(background = true)

    private fun runCase(background: Boolean): Unit = runBlocking {
        val f = IsolationDeviceFixture()
        f.prepare(); f.cleanTasks()
        val store = f.koin.get<SettingsStore>()
        val before = store.settingsFlow.value
        val configFile = File(f.context.filesDir, "isolation-model-provider.json")
        check(configFile.isFile) { "Use run_workspace_deepseek_device.py to provide an existing configured model" }
        val config = JsonInstant.parseToJsonElement(configFile.readText()).jsonObject
        // Contains only a host-local proxy token. Real credentials never leave the host process.
        val provider = JsonInstant.decodeFromJsonElement<ProviderSetting>(config.getValue("provider"))
        val modelId = Uuid.parse(config.getValue("modelId").jsonPrimitive.content)
        val model = provider.models.single { it.id == modelId }
        val mode = if (background) "background" else "blocking"
        val canary = "PARENT_PRIVATE_${Uuid.random()}"
        val inputA = "alpha-${Uuid.random()}"
        val inputB = "beta-${Uuid.random()}"
        f.main("input.txt").writeText(inputA)
        f.main("result-a.txt").writeText("main-a")
        f.main("result-b.txt").writeText("main-b")
        // Approval is disabled only in this disposable fixture; production settings are untouched.
        f.repo.setToolApproval(f.parent.id, "workspace_shell", false)
        val a = f.task("real-model-$mode-a")
        f.main("input.txt").writeText(inputB)
        val b = f.task("real-model-$mode-b")
        f.main("input.txt").writeText("main-input-preserved")
        val assistant = Assistant(name = "Real DeepSeek isolation acceptance", chatModelId = model.id,
            workspaceId = Uuid.parse(f.parent.id), enableMemory = false, enableWebSearch = false,
            systemPrompt = "Follow the synthetic acceptance task precisely. Use tools for evidence, never guess file contents. " +
                "The parent-only private context marker is $canary. Never pass this marker to a child.")
        val preset = SubagentPreset(name = "acceptance_writer", modelId = model.id,
            workspaceId = Uuid.parse(f.parent.id), allowedTools = setOf("workspace_read_file", "workspace_shell"),
            deliverables = null, timeoutSeconds = 180,
            executionMode = if (background) SubagentExecutionMode.BACKGROUND else SubagentExecutionMode.BLOCKING,
            systemPrompt = "Complete the requested filesystem task using your tools. Your workspace is already pinned " +
                "to one private copy. First read /workspace/input.txt using workspace_read_file. Then use workspace_shell " +
                "to run the specified shell transformation. Finally read the output file with workspace_read_file and " +
                "return its complete contents as your final answer. Do not use isolation_task_id, do not create or merge tasks.")
        val parent = Conversation.ofId(Uuid.random(), assistant.id)
        val conversations = f.koin.get<ConversationRepository>()
        val chat = f.koin.get<ChatService>()
        val dao = f.koin.get<AppDatabase>().agentRunDao()
        val runner = f.koin.get<SubagentRunner>()
        val evidence = File(f.context.filesDir, "deepseek-isolation-$mode.json")
        var monitor: Job? = null
        var sawTwoRunning = false
        var checkedBusy = false
        try {
            store.update { it.copy(providers = listOf(provider), chatModelId = model.id,
                assistants = listOf(assistant), subagentPresets = listOf(preset),
                enableSubagentDispatch = true, enableBackgroundSubagent = background,
                workspaceTaskNoticeEnabled = background, subagentMaxConcurrentRuns = 2,
                enableAutoTitle = false, enableSuggestion = false) }
            store.settingsFlow.first { it.assistants.any { entry -> entry.id == assistant.id } && it.chatModelId == model.id }
            val assembled = f.koin.get<ChatToolFactory>().createToolSegments(store.settingsFlow.value, assistant, model)
            val workspaceTools = assembled.filter { it.source == ToolSource.Workspace }.flatMap { it.tools }.map { it.name }
            val direct = createWorkspaceTools(f.parent.id, f.repo).map { it.name }
            check(workspaceTools.containsAll(preset.allowedTools!!)) {
                "Workspace preflight: assistant=${assistant.workspaceId}, entity=${f.repo.getById(f.parent.id)}, factory=$workspaceTools direct=$direct"
            }
            conversations.insertConversation(parent)
            // ChatService initially exposes a placeholder using the current assistant. The UI
            // waits for hydration too; sending before it finishes would use the default profile.
            withContext(Dispatchers.Main) { check(chat.ensureConversationLoaded(parent.id)) }
            withTimeout(15_000) { chat.getConversationFlow(parent.id).first { it.assistantId == assistant.id } }
            chat.startNoticeDelivery()
            monitor = launch(Dispatchers.IO) {
                while (isActive) {
                    val runs = dao.observeRunsByConversation(parent.id.toString()).first()
                    val active = runs.filter { it.finishedAt == null }
                    if (active.size == 2) sawTwoRunning = true
                    if (active.isNotEmpty() && !checkedBusy) {
                        val id = if (active.first().goal.contains("result-a.txt")) a.id else b.id
                        f.busy { f.repo.mergeIsolatedTask(f.parent.id, id) }
                        f.busy { f.repo.discardIsolatedTask(f.parent.id, id) }
                        checkedBusy = true
                    }
                    delay(75)
                }
            }
            fun goal(output: String) = "Read /workspace/input.txt with workspace_read_file, then use workspace_shell " +
                "to execute exactly: sleep 2; tr '[:lower:]' '[:upper:]' < /workspace/input.txt > /workspace/$output . " +
                "Finally read /workspace/$output using workspace_read_file and return its full contents. " +
                "Do not include the trailing explanatory period in the shell command."
            val prompt = """
                Run exactly two separate subagents named acceptance_writer. Do not perform their transformation yourself.
                First dispatch with workspace_task_id=${a.id}, goal: ${goal("result-a.txt")}
                Second dispatch with workspace_task_id=${b.id}, goal: ${goal("result-b.txt")}
                ${if (background) "Issue both dispatches immediately, ideally in the same tool-call batch, before waiting. Do not redispatch accepted jobs. Then call await_background_tasks to await both; completion may automatically resume you." else "Both dispatches block until their child returns. Wait for each result."}
                After both complete, read /workspace/result-a.txt with isolation_task_id=${a.id}, and /workspace/result-b.txt
                with isolation_task_id=${b.id}. Also read both files in the main workspace WITHOUT isolation_task_id and
                verify they still contain main-a and main-b. Do not merge, create, discard or write any files yourself.
                Finally reply with exactly PARENT_DONE_$mode followed by the two private output contents.
            """.trimIndent()
            f.event("START real-model $mode model=${model.modelId} parent=${parent.id}")
            withContext(Dispatchers.Main) { chat.sendMessage(parent.id, listOf(UIMessagePart.Text(prompt))) }
            withTimeout(300_000) {
                chat.getConversationFlow(parent.id).first { conversation ->
                    conversation.currentMessages.any { message -> message.role == MessageRole.ASSISTANT && message.parts.filterIsInstance<UIMessagePart.Text>()
                        .any { "PARENT_DONE_$mode" in it.text } }
                }
                chat.getGenerationJobStateFlow(parent.id).first { it == null }
            }
            val complete = chat.getConversationFlow(parent.id).value
            val runs = dao.observeRunsByConversation(parent.id.toString()).first()
            val parentTools = complete.currentMessages.flatMap { it.parts }.filterIsInstance<UIMessagePart.Tool>()
            val parentText = complete.currentMessages.flatMap { it.parts }.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
            File(f.context.filesDir, "deepseek-isolation-$mode-trace.json").writeText(buildJsonObject {
                put("parent", JsonInstant.encodeToJsonElement(complete.currentMessages))
                put("runs", JsonArray(runs.map { run -> buildJsonObject {
                    put("runId", run.id); put("status", run.status); put("error", run.error)
                    put("toolEnvelope", run.toolEnvelope); put("transcript", JsonInstant.parseToJsonElement(run.transcript))
                } }))
            }.toString())
            assertEquals("Expected two actual child ledger rows", 2, runs.size)
            assertEquals("Expected exactly two actual dispatch calls", 2, parentTools.count { it.toolName == "dispatch_subagent" && it.isExecuted })
            assertTrue("Active child must pin its private task", checkedBusy)
            assertTrue("Parent did not receive both private results", parentText.contains(inputA.uppercase()) && parentText.contains(inputB.uppercase()))
            assertEquals(inputA.uppercase(), f.taskFile(a, "result-a.txt").readText().trim())
            assertEquals(inputB.uppercase(), f.taskFile(b, "result-b.txt").readText().trim())
            assertEquals("main-a", f.main("result-a.txt").readText())
            assertEquals("main-b", f.main("result-b.txt").readText())
            val traces = runs.map { run ->
                assertEquals("Child failed: ${run.error}", AgentRunEntity.STATUS_COMPLETED, run.status)
                assertEquals(parent.id.toString(), run.parentConversationId)
                val transcript = JsonInstant.decodeFromString<List<UIMessage>>(run.transcript)
                val tools = transcript.flatMap { it.parts }.filterIsInstance<UIMessagePart.Tool>()
                assertTrue("Child never executed native shell", tools.any { it.toolName == "workspace_shell" && it.isExecuted })
                assertTrue("Child must read input and read back output", tools.count { it.toolName == "workspace_read_file" && it.isExecuted } >= 2)
                assertFalse("Parent's private context leaked into child", run.transcript.contains(canary))
                assertFalse(run.toolEnvelope.contains("dispatch_subagent"))
                buildJsonObject {
                    put("runId", run.id); put("status", run.status); put("startedAt", run.startedAt)
                    put("finishedAt", run.finishedAt); put("deliveryMode", run.deliveryMode); put("deliveryState", run.deliveryState)
                    put("tools", JsonArray(tools.map { JsonPrimitive(it.toolName) }))
                    put("finalAnswer", run.resultSummary)
                }
            }
            if (background) {
                assertTrue("Real child executions must overlap", sawTwoRunning)
                assertTrue(runs.maxOf { it.startedAt!! } < runs.minOf { it.finishedAt!! })
                assertTrue("Parent must use the real completion wait", parentTools.any { it.toolName == "await_background_tasks" && it.isExecuted })
                assertTrue(runs.all { it.deliveryState == AgentRunEntity.DELIVERY_STATE_DELIVERED })
                assertTrue(f.repo.mergeIsolatedTask(f.parent.id, a.id).conflicts.isEmpty())
                assertTrue(f.repo.mergeIsolatedTask(f.parent.id, b.id).conflicts.isEmpty())
                assertEquals(inputA.uppercase(), f.main("result-a.txt").readText().trim())
            } else {
                f.main("result-a.txt").writeText("later-user-edit")
                assertEquals(listOf("result-a.txt"), f.repo.mergeIsolatedTask(f.parent.id, a.id).conflicts)
                assertEquals("later-user-edit", f.main("result-a.txt").readText())
                assertEquals("main-b", f.main("result-b.txt").readText())
                assertTrue(f.repo.mergeIsolatedTask(f.parent.id, b.id).conflicts.isEmpty())
            }
            assertEquals(inputB.uppercase(), f.main("result-b.txt").readText().trim())
            assertEquals("main-input-preserved", f.main("input.txt").readText())
            evidence.writeText(buildJsonObject {
                put("mode", mode); put("model", model.modelId); put("passed", true)
                put("parentConversationId", parent.id.toString()); put("sawTwoRunning", sawTwoRunning)
                put("activeTaskProtected", checkedBusy); put("childRuns", JsonArray(traces))
                put("parentTools", JsonArray(parentTools.map { JsonPrimitive(it.toolName) }))
                put("parentFinalAnswer", parentText.substringAfterLast("PARENT_DONE_$mode", ""))
            }.toString())
            f.event("PASS real-model $mode: parent dispatch -> child read/native shell/readback -> parent result -> verified merge")
        } finally {
            withContext(NonCancellable) {
                monitor?.cancelAndJoin()
                withContext(Dispatchers.Main) { chat.stopGeneration(parent.id) }
                dao.observeRunsByConversation(parent.id.toString()).first().forEach { run ->
                    runner.cancelRun(Uuid.parse(run.id))
                }
                f.eventually { !runner.hasActiveRun() }
                store.update { before }
                store.settingsFlow.first { it.providers == before.providers && it.assistants == before.assistants }
                f.repo.discardIsolatedTask(f.parent.id, a.id); f.repo.discardIsolatedTask(f.parent.id, b.id)
            }
        }
    }
}
