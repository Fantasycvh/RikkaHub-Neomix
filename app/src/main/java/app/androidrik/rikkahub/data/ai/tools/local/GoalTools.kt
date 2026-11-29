package app.androidrik.rikkahub.data.ai.tools.local

import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.core.Tool
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.GoalRunController

const val GOAL_SET_TOOL_NAME = "goal_set"
const val GOAL_COMPLETE_TOOL_NAME = "goal_complete"

/**
 * goal 连跑工具对（design-minechat-round2-adoption.md 批次 1）。
 *
 * 工具本体只做**校验 + 确认文本 + 运行态变更**；目标文本的持久化（`Conversation.goal` 单列）
 * 走装配点注入的 [onPersistGoal]（ChatService 的统一元数据入口），工具层不直接摸仓库——
 * 与记忆工具「execute 只管结果、副作用在装配期注入」的同款形态。
 *
 * 仅在聊天主路径装配（`ChatToolFactory` 收到非空 [controller] 才给）：子代理/无头 run 不传
 * ⇒ 天然没有这两个工具（目标语义属于会话，不属于 run）。
 */
fun buildGoalSetTool(
    controller: GoalRunController,
    onPersistGoal: suspend (String?) -> Unit,
): Tool = Tool(
    name = GOAL_SET_TOOL_NAME,
    description = """
        Set the long-term goal for the current conversation and start autonomous multi-round execution.
        After calling this, keep working toward the goal; when a round of work finishes and the goal is
        not yet complete, the system will automatically start the next round for you (up to max_rounds).
        Call goal_complete when the goal is achieved. Re-calling goal_set replaces the current goal.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("goal", buildJsonObject {
                    put("type", "string")
                    put("description", "The long-term goal, phrased as a concrete verifiable outcome")
                })
                put("max_rounds", buildJsonObject {
                    put("type", "integer")
                    put("description", "Max autonomous continuation rounds (default 5, hard cap 20)")
                })
            },
            required = listOf("goal"),
        )
    },
    execute = { args ->
        val obj = args.jsonObject
        val goal = obj["goal"]?.jsonPrimitive?.contentOrNull
            ?: error("goal is required and must be a string")
        if (goal.isBlank()) error("goal must not be blank")
        val maxRounds = obj["max_rounds"]?.jsonPrimitive?.intOrNull
        onPersistGoal(goal)
        controller.start(goal, maxRounds)
        listOf(UIMessagePart.Text("""{"status":"set","goal":"$goal","max_rounds":${controller.state.value?.maxRounds},"round":0}"""))
    },
)

fun buildGoalCompleteTool(
    controller: GoalRunController,
    onPersistGoal: suspend (String?) -> Unit,
): Tool = Tool(
    name = GOAL_COMPLETE_TOOL_NAME,
    description = """
        Mark the current long-term goal as achieved and stop autonomous continuation.
        Call it ONLY when the goal set by goal_set is truly done; then give your final summary.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("result", buildJsonObject {
                    put("type", "string")
                    put("description", "Short summary of what was accomplished")
                })
            },
            required = listOf("result"),
        )
    },
    execute = { args ->
        val result = runCatching { args.jsonObject["result"]?.jsonPrimitive?.contentOrNull }.getOrNull()
            ?: error("result is required and must be a string")
        controller.complete()
        onPersistGoal(null)
        listOf(UIMessagePart.Text("""{"status":"completed","result":"$result"}"""))
    },
)
