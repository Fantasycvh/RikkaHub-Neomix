package app.androidrik.rikkahub.service

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「轮」边界的**接线守卫**：取消一轮生成时，这一轮起的后台任务必须被一起收掉。
 *
 * 这条链跨三个文件、四步，每一步单独看都「看起来正常」，而漏一处的后果是**静默的**
 * （进程继续在设备上跑到 30 分钟看门狗，模型拿不到结果、用户也不知道）：
 *
 * 1. `WorkspaceTaskRegistry.start(context, owner)` 在**启动那一刻**记下归属
 *    （不能靠工具结果里的 taskId：进程已启动、结果还没回填就被取消的窗口里没有 id）；
 * 2. `ChatToolFactory` → `createRunBackgroundTool` 把本轮令牌一路传到仓库；
 * 3. `ConversationSession.setJob` 在**注册时**捕获令牌、并且只在**取消**时回调——
 *    取消回调是唯一同时覆盖「点停止 / 插队 / 重新生成 / 继续生成 / 顶掉前任 / 清理会话」
 *    且发生在「确实停了之后」的挂点；
 * 4. `ChatService` 的 `onTurnCancelled` 落到 `killBackgroundTasksByOwner`。
 *
 * 行为层能证伪的是 3 的「取消才回调 + 令牌在注册时捕获」（`ConversationTurnCancellationTest`）
 * 与 1 的归属过滤（`WorkspaceBackgroundTasksTest`）；2 与 4 的接线用源码钉住。
 */
class TurnBackgroundTaskCancelGuardTest {

    private fun locate(vararg candidates: String): File =
        candidates.map(::File).firstOrNull { it.exists() }
            ?: error("找不到 ${candidates.first()}（测试工作目录=${File(".").absolutePath}）")

    private fun source(relative: String): String = locate(relative, "app/$relative")
        .readText()
        .replace("\r\n", "\n")

    @Test
    fun `the turn token reaches the background launcher`() {
        val tools = source("src/main/java/app/androidrik/rikkahub/data/ai/tools/WorkspaceTools.kt")
        assertTrue(
            "workspace_run_background 必须把轮次归属传给仓库，否则任务没有 owner、取消时收不掉",
            "startBackgroundCommand(workspaceId, command, cwd, owner = turnOwner, noticeTarget = noticeTarget)" in tools,
        )

        val factory = source("src/main/java/app/androidrik/rikkahub/data/ai/tools/ChatToolFactory.kt")
        assertTrue(
            "装配点必须把 turnOwner 透传到工作区段",
            "readyWorkspacesOf(assistant, workspaceCwd, workspaceOverrideId)" in factory &&
                "noticeTarget?.copy(workspaceId = bound.id)" in source("src/main/java/app/androidrik/rikkahub/data/ai/tools/WorkspaceTargets.kt") &&
                "workspaces, workspaceRepository, turnOwner, workspaceNoticeTarget," in
                factory.substringAfter("val workspaceTools = createWorkspaceTools(").substringBefore(")"),
        )

        val service = source("src/main/java/app/androidrik/rikkahub/service/ChatService.kt")
        val adapters = source("src/main/java/app/androidrik/rikkahub/service/ChatServiceKoinAdapters.kt")
        val factories = source("src/main/java/app/androidrik/rikkahub/service/ChatCoordinatorFactories.kt")
        val module = source("src/main/java/app/androidrik/rikkahub/di/ChatServiceModule.kt")
        val requestFactory = source("src/main/java/app/androidrik/rikkahub/service/ChatGenerationRequestFactory.kt")
        assertTrue(
            "真正装配请求工具的地方必须把本轮令牌还原成 ExecutionScope",
            "turnOwner = app.androidrik.workspace.ExecutionScope.parse(session.backgroundTaskOwner)" in requestFactory,
        )
        val toolGatewayBlock = adapters.substringAfter("internal class DefaultGenerationToolGateway(")
        assertTrue(
            "DefaultGenerationToolGateway 必须把请求工厂里的 turnOwner 透传给 chatToolFactory.createTools",
            "chatToolFactory.createTools(" in toolGatewayBlock &&
                "turnOwner = request.turnOwner," in toolGatewayBlock,
        )
        assertTrue(
            "ChatServiceModule、ChatCoordinatorFactories 与 ChatService 必须完整串联 DefaultGenerationToolGateway",
            "DefaultGenerationToolGateway(" in module &&
                "generationToolGatewayFactory.create(" in factories &&
                "coordinators.createGenerationRequestFactory(" in service,
        )
        assertTrue(
            "onTurnCancelled 必须接到按 owner 收尾的实现上",
            "onTurnCancelled = ::killBackgroundTasksOfCancelledTurn," in service &&
                "onTurnCancelled = onTurnCancelled," in source("src/main/java/app/androidrik/rikkahub/service/ChatSessionLifecycle.kt"),
        )
        assertTrue(
            "收尾必须真的调用仓库的 killBackgroundTasksByScope（P3 类型化 scope）",
            "turnTasks.killBackgroundTasksOfCancelledTurn(owner)" in service &&
                "killBackgroundTasksByScope(scope)" in source("src/main/java/app/androidrik/rikkahub/service/ChatTurnTasks.kt"),
        )
    }

    /**
     * 「轮」的边界只允许有一个入口。
     *
     * 若某个调用点又自己写回 `session.toolLoopGuard.reset()` 那四行，它会**编译通过、
     * 行为看起来也对**，但后台任务归属不会换新 ⇒ 那一轮的取消会把上一轮的任务一起杀掉。
     * 这类漏项只能在源码层拦住。
     *
     * 群聊的「单个发言者轮」是唯一的例外：它只清回复级护栏、**不**换归属令牌（一次群聊
     * 发言序列属于同一个用户轮），所以走 session 上的 [ConversationSession.beginGroupSpeakerTurn]
     * 而不是 `beginNewTurn`。例外也必须留在 session 里，否则同样的漏项会在群聊路径重演。
     */
    @Test
    fun `turn boundaries only go through beginNewTurn`() {
        val service = source("src/main/java/app/androidrik/rikkahub/service/ChatService.kt")
        val groupCoordinator = source("src/main/java/app/androidrik/rikkahub/service/GroupDiscussionCoordinator.kt")
        val messageDispatcher = source("src/main/java/app/androidrik/rikkahub/service/ChatMessageDispatcher.kt")
        val combined = "$service\n$groupCoordinator\n$messageDispatcher"

        assertEquals(
            "ChatService / GroupDiscussionCoordinator / ChatMessageDispatcher 里不应再有直接的护栏 reset——轮的边界统一走 session.beginNewTurn()",
            0,
            combined.countOccurrences("session.toolLoopGuard.reset()"),
        )
        assertEquals(
            "群聊发言者轮也不许直接 reset 单个护栏——统一走 session.beginGroupSpeakerTurn()",
            0,
            Regex("""session\.(ruleEngine|thinkingGuard|toolLoopGuard|workspaceTurnBudget)\.reset\(\)""")
                .findAll(combined).count(),
        )
        assertTrue(
            "群聊发言者轮边界必须留在 session（否则护栏清单会与 beginNewTurn 漂移）",
            combined.countOccurrences("session.beginGroupSpeakerTurn()") >= 2,
        )
        assertEquals(
            "beginNewTurn 的调用点应恰好六处：队列派发、重新生成、继续生成、工作区 Notice 续跑、群成员点名回复、失败卡重试",
            6,
            // P0.5 起队列派发那条带归属令牌参数（session.beginNewTurn(queued.turnOwner)），
            // 故只匹配签名前缀，不限定无参形式。
            combined.countOccurrences("session.beginNewTurn("),
        )
        // 异步启动点都必须在 appScope.launch 之前同步调用：协程体可能晚于 session.setJob(job) 才开始跑，
        // 那时令牌还没换新，setJob 捕获到的就是上一轮的令牌。
        val launchMarkers = listOf(
            "ChatMessageDispatcher.kt" to (messageDispatcher to "private fun sendQueuedMessage"),
            "ChatService.kt" to (service to "fun regenerateAtMessage"),
            "ChatService.kt" to (service to "fun continueMessage"),
            "ChatService.kt" to (service to "fun retryGenerationFailure"),
            "ChatService.kt" to (service to "fun startWorkspaceContinuation"),
            "GroupDiscussionCoordinator.kt" to (groupCoordinator to "fun requestGroupReply"),
        )
        for ((fileName, sourceAndMarker) in launchMarkers) {
            val (targetSource, marker) = sourceAndMarker
            val start = targetSource.indexOf(marker)
            assertTrue("$fileName 里找不到 $marker", start >= 0)
            val body = targetSource.substring(start, minOf(targetSource.length, start + 1_500))
            val turnAt = body.indexOf("session.beginNewTurn(")
            val launchAt = body.indexOf("appScope.launch")
            assertTrue("$marker 里没调用 beginNewTurn：$body", turnAt >= 0)
            assertTrue(
                "$marker 必须在 appScope.launch 之前换令牌（否则 setJob 捕获到上一轮的令牌）",
                turnAt < launchAt,
            )
        }
    }

    @Test
    fun `the session reports cancellation with the token captured at registration`() {
        val session = source("src/main/java/app/androidrik/rikkahub/service/ConversationSession.kt")
        val setJobAt = session.indexOf("fun setJob(")
        assertTrue("找不到 setJob", setJobAt >= 0)
        val body = session.substring(setJobAt, minOf(session.length, setJobAt + 3_000))

        // 令牌必须在 invokeOnCompletion 注册**之前**取出
        val captureAt = body.indexOf("val turnOwner = backgroundTaskOwner")
        val registerAt = body.indexOf("job?.invokeOnCompletion")
        assertTrue("setJob 没在注册回调前捕获令牌", captureAt >= 0)
        assertTrue("令牌捕获必须在注册回调之前（注册之后现读会拿到下一轮的）", captureAt < registerAt)
        assertTrue(
            "只有被取消且未主动保留任务才回调",
            "if (cause is CancellationException && !retainTasks)" in body && "onTurnCancelled(turnOwner)" in body,
        )
    }

    /**
     * 停在审批上的那一轮**没有活跃 Job**（等用户决定时生成协程已正常结束），
     * 取消回调不会触发。守卫核对门面与协调器的调用路径，行为由 GenerationStopCoordinatorTest 覆盖。
     */
    @Test
    fun `stop generation also covers the turn that stopped at a tool approval`() {
        val service = source("src/main/java/app/androidrik/rikkahub/service/ChatService.kt")
        assertTrue("stopCoordinator.stopGenerationLocked(" in service)
        val coordinator = source("src/main/java/app/androidrik/rikkahub/service/GenerationStopCoordinator.kt")
        val stopAt = coordinator.indexOf("\n    suspend fun stopGenerationLocked(")
        assertTrue("找不到 stopGeneration", stopAt >= 0)
        val body = coordinator.substring(stopAt).substringBefore("private suspend fun persistStoppedGeneration(")

        // 判定必须在收尾之前（finishInterruptedPendingTools 会把 pending 抹掉）
        val detectAt = body.indexOf("val awaitingApproval = hasPendingToolApproval(")
        val finishAt = body.indexOf("finishInterruptedPendingTools(")
        assertTrue("没判定「停在审批上」", detectAt >= 0)
        assertTrue("判定必须在收尾之前（收尾后 pending 已消失）", detectAt < finishAt)
        assertTrue(
            "停在审批上的一轮也要收掉本轮起的后台任务：$body",
            "if (!preserveTasks && jobs.isEmpty() && awaitingApproval)" in body,
        )
    }

    private fun String.countOccurrences(needle: String): Int {
        var count = 0
        var index = indexOf(needle)
        while (index >= 0) {
            count++
            index = indexOf(needle, index + needle.length)
        }
        return count
    }
}
