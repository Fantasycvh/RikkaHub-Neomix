package app.androidrik.rikkahub.data.ai.tools

import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.core.TOOL_NO_APPROVAL
import app.androidrik.ai.core.Tool
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.ENTRY_MEMORY_TOOL
import app.androidrik.rikkahub.data.ai.requiresSharedMemoryWriteApproval
import app.androidrik.rikkahub.data.ai.tools.local.GOAL_COMPLETE_TOOL_NAME
import app.androidrik.rikkahub.data.ai.tools.local.GOAL_SET_TOOL_NAME
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantMemory
import app.androidrik.rikkahub.data.model.SessionPermissionMode
import app.androidrik.rikkahub.data.repository.MemoryFileRepository
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionModeGuardTest {

    private fun dummyTool(
        name: String,
        needsApproval: (kotlinx.serialization.json.JsonElement) -> Boolean = { true },
    ) = Tool(
        name = name,
        description = name,
        parameters = { InputSchema.Obj(properties = buildJsonObject { }) },
        needsApproval = needsApproval,
        execute = { emptyList() },
    )

    @Test
    fun `plan omits external tools and rejects mutations even on replay`() = runBlocking {
        val calls = mutableListOf<String>()
        fun tracked(name: String) = dummyTool(name).copy(execute = {
            calls += it.jsonObject.getValue("action").jsonPrimitive.content
            emptyList()
        })
        val segments = listOf(
            ToolSegment(ToolSource.McpDynamic, listOf(dummyTool("mcp_tool_call"))),
            ToolSegment(ToolSource.McpServer("srv"), listOf(dummyTool("custom"))),
            ToolSegment(ToolSource.Plugin("plugin"), listOf(dummyTool("external"))),
            ToolSegment(ToolSource.Local, listOf(tracked("clipboard_tool"), dummyTool("todo_write"), dummyTool("text_to_speech"))),
            ToolSegment(ToolSource.Workspace, listOf(tracked("workspace_isolation"))),
        )
        val tools = applyPermissionModeToSegments(segments, SessionPermissionMode.PLAN).flatMap { it.tools }
        assertEquals(listOf("clipboard_tool", "workspace_isolation"), tools.map { it.name })
        for ((tool, actions) in tools.zip(listOf(listOf("read"), listOf("list", "diff")))) {
            val schema = tool.parameters() as InputSchema.Obj
            assertEquals(actions, schema.properties.getValue("action").jsonObject.getValue("enum")
                .let { it as kotlinx.serialization.json.JsonArray }.map { it.jsonPrimitive.content })
            for (action in actions + listOf("write", "create", "merge", "recover", "discard", "unknown")) {
                val args = buildJsonObject { put("action", action) }
                assertFalse(tool.needsApproval(args))
                val result = tool.execute(args)
                if (action !in actions) assertEquals(PLAN_MODE_READ_ONLY_ERROR_CODE, (result.single() as UIMessagePart.Text).text)
            }
        }
        assertEquals(listOf("read", "list", "diff"), calls)
    }

    @Test
    fun `every default-approved workspace mutation tool is excluded in plan mode`() {
        val defaultApproved = WorkspaceToolDefaultApprovals
            .filterValues { it }
            .keys
        val missing = defaultApproved - planModeExcludedWorkspaceTools
        assertTrue(
            "WorkspaceToolDefaultApprovals 中默认需审批的工具必须列入 planModeExcludedWorkspaceTools：$missing",
            missing.isEmpty(),
        )
    }

    @Test
    fun `applyPermissionModeToSegments keeps guarded intact, short-circuits full, and strips writes in plan`() {
        val writeApproval: (kotlinx.serialization.json.JsonElement) -> Boolean = { true }
        val segments = listOf(
            ToolSegment(
                ToolSource.Workspace,
                listOf(
                    dummyTool("workspace_read_file", TOOL_NO_APPROVAL),
                    dummyTool("workspace_write_file", writeApproval),
                    dummyTool("workspace_shell", writeApproval),
                    dummyTool("workspace_run_background", writeApproval),
                    dummyTool(STAGE_SKILL_TOOL, writeApproval),
                    dummyTool("workspace_present_file", TOOL_NO_APPROVAL),
                ),
            ),
            ToolSegment(
                ToolSource.SkillInstall,
                listOf(
                    dummyTool("install_skill", writeApproval),
                    dummyTool("save_skill", writeApproval),
                ),
            ),
        )

        val guarded = applyPermissionModeToSegments(segments, SessionPermissionMode.GUARDED)
        assertSame(segments, guarded)

        val full = applyPermissionModeToSegments(segments, SessionPermissionMode.FULL)
        assertEquals(2, full.size)
        assertTrue(full.flatMap { it.tools }.all { it.needsApproval === TOOL_NO_APPROVAL })

        val plan = applyPermissionModeToSegments(segments, SessionPermissionMode.PLAN)
        assertEquals(1, plan.size)
        assertEquals(listOf("workspace_read_file"), plan.single().tools.map { it.name })
    }

    @Test
    fun `plan mode excludes goal and image mutations and narrows subagent envelope`() {
        val segments = listOf(
            ToolSegment(
                ToolSource.Local,
                listOf(
                    dummyTool("time_info", TOOL_NO_APPROVAL),
                    dummyTool(GOAL_SET_TOOL_NAME, TOOL_NO_APPROVAL),
                    dummyTool(GOAL_COMPLETE_TOOL_NAME, TOOL_NO_APPROVAL),
                ),
            ),
            ToolSegment(
                ToolSource.Image,
                listOf(dummyTool(IMAGE_TOOL_NAME, TOOL_NO_APPROVAL)),
            ),
            ToolSegment(
                ToolSource.Workspace,
                listOf(
                    dummyTool("workspace_read_file", TOOL_NO_APPROVAL),
                    dummyTool("workspace_write_file"),
                    dummyTool("workspace_shell"),
                ),
            ),
            ToolSegment(
                ToolSource.SkillInstall,
                listOf(dummyTool("install_skill")),
            ),
        )

        val planSegments = applyPermissionModeToSegments(segments, SessionPermissionMode.PLAN)
        val parentPlanEnvelope = planSegments.flatMap { it.tools }.map { it.name }.toSet()
        assertEquals(setOf("time_info", "workspace_read_file"), parentPlanEnvelope)

        assertEquals(SessionPermissionMode.PLAN, effectiveSubagentPermissionMode(SessionPermissionMode.PLAN))
        assertEquals(SessionPermissionMode.GUARDED, effectiveSubagentPermissionMode(SessionPermissionMode.GUARDED))
        assertEquals(SessionPermissionMode.GUARDED, effectiveSubagentPermissionMode(SessionPermissionMode.FULL))

        // Subagent preset with allowedTools = null or explicit write tools cannot escape parent PLAN envelope
        assertEquals(
            setOf("workspace_read_file"),
            resolveSubagentEnvelope(planSegments, allowedTools = null, parentToolEnvelope = parentPlanEnvelope),
        )
        assertEquals(
            setOf("workspace_read_file"),
            resolveSubagentEnvelope(
                planSegments,
                allowedTools = setOf("workspace_read_file", "workspace_write_file", "workspace_shell", "install_skill"),
                parentToolEnvelope = parentPlanEnvelope,
            ),
        )
    }

    @Test
    fun `requiresSharedMemoryWriteApproval is skipped in plan mode and enforced otherwise`() {
        assertFalse(
            requiresSharedMemoryWriteApproval(
                permissionMode = SessionPermissionMode.PLAN,
                sawSharedMemory = true,
                toolName = ENTRY_MEMORY_TOOL,
                action = "create",
            ),
        )
        assertFalse(
            requiresSharedMemoryWriteApproval(
                permissionMode = SessionPermissionMode.PLAN,
                sawSharedMemory = true,
                toolName = ENTRY_MEMORY_TOOL,
                action = "edit",
            ),
        )
        assertTrue(
            requiresSharedMemoryWriteApproval(
                permissionMode = SessionPermissionMode.GUARDED,
                sawSharedMemory = true,
                toolName = ENTRY_MEMORY_TOOL,
                action = "create",
            ),
        )
        assertTrue(
            requiresSharedMemoryWriteApproval(
                permissionMode = SessionPermissionMode.FULL,
                sawSharedMemory = true,
                toolName = ENTRY_MEMORY_TOOL,
                action = "edit",
            ),
        )
        assertFalse(
            requiresSharedMemoryWriteApproval(
                permissionMode = SessionPermissionMode.GUARDED,
                sawSharedMemory = true,
                toolName = ENTRY_MEMORY_TOOL,
                action = "read",
            ),
        )
    }

    @Test
    fun `memory_tool in plan mode allows read and search but refuses mutations without approval prompt`() = runBlocking {
        var writes = 0
        val tool = buildMemoryTools(
            json = Json { ignoreUnknownKeys = true },
            onCreation = { _, _, _ -> writes++; error("should not run") },
            onUpdate = { _, _, _, _ -> writes++; error("should not run") },
            onDelete = { writes++; error("should not run") },
            onRead = { id -> AssistantMemory(id = id, content = "hello", description = "desc") },
            onSearch = { _, _ -> listOf(AssistantMemory(id = "m1", content = "found", description = "desc")) },
            needsApproval = { true },
            planMode = true,
        ).single()

        for (action in listOf("create", "edit", "delete", "complete", "drop")) {
            val input = buildJsonObject { put("action", action) }
            assertFalse("PLAN 档写 action=$action 不应弹审批", tool.needsApproval(input))
            val result = (tool.execute(input).single() as UIMessagePart.Text).text
            val obj = Json.parseToJsonElement(result).jsonObject
            assertEquals("false", obj["ok"]?.jsonPrimitive?.content)
            assertEquals(PLAN_MODE_READ_ONLY_ERROR_CODE, obj["code"]?.jsonPrimitive?.content)
        }
        assertEquals(0, writes)

        val readResult = (tool.execute(buildJsonObject {
            put("action", "read")
            put("id", "m1")
        }).single() as UIMessagePart.Text).text
        assertTrue(readResult.contains("hello"))

        val searchResult = (tool.execute(buildJsonObject {
            put("action", "search")
            put("query", "found")
        }).single() as UIMessagePart.Text).text
        assertTrue(searchResult.contains("found"))
    }

    @Test
    fun `file memory tool in plan mode refuses writes without prompting`() = runBlocking {
        val tool = buildFileMemoryTool(
            repository = allocateUninitializedRepository(),
            storeId = "s1",
            assistant = Assistant(memoryCreateApproval = true, memoryModifyApproval = true),
            planMode = true,
        )

        for (action in listOf("create", "edit", "append", "replace", "delete")) {
            val input = buildJsonObject {
                put("action", action)
                put("path", "notes.md")
                put("content", "x")
                put("revision", "r1")
            }
            assertFalse("PLAN 档文件记忆写 action=$action 不应弹审批", tool.needsApproval(input))
            val result = (tool.execute(input).single() as UIMessagePart.Text).text
            val obj = Json.parseToJsonElement(result).jsonObject
            assertEquals(PLAN_MODE_READ_ONLY_ERROR_CODE, obj["code"]?.jsonPrimitive?.content)
        }
    }

    /**
     * Pure JVM tests cannot instantiate RoomDatabase; PLAN-mode writes return before touching repository.
     */
    private fun allocateUninitializedRepository(): MemoryFileRepository {
        val unsafeClass = Class.forName("sun.misc.Unsafe")
        val field = unsafeClass.getDeclaredField("theUnsafe").apply { isAccessible = true }
        val unsafe = field.get(null)
        val allocateInstance = unsafeClass.getMethod("allocateInstance", Class::class.java)
        return allocateInstance.invoke(unsafe, MemoryFileRepository::class.java) as MemoryFileRepository
    }
}
