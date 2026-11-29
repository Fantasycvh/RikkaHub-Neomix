package app.androidrik.rikkahub.data.ai

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * **goal 连跑运行态**（design-minechat-round2-adoption.md 批次 1）。
 *
 * 模型经 `goal_set` 设定长期目标后，每个自然轮末（模型宣告结束且目标未完成）注入一条
 * 合成续跑消息自动连跑，直到 `goal_complete` 或轮次上限。上限到达不视为失败：发
 * [GenerationNotice.GoalRoundLimitReached] 后留用户接管（目标文本仍在 `Conversation.goal`）。
 *
 * 挂在 [app.androidrik.rikkahub.service.ConversationSession] 上，与护栏家族（LoopGuard /
 * RuleEngine / WorkspaceTurnBudget）同款挂载理由：一次「轮」跨多次 `generateText`（审批续跑），
 * 轮次计数必须跨审批累积；[app.androidrik.rikkahub.service.ConversationSession.beginNewTurn]
 * （新一轮用户消息 / 重新生成 / 续写）清空 = **用户接管即停**。
 *
 * 刻意不持久化：进程死亡运行态即丢，`Conversation.goal` 文本仍在（UI/`/goal` 命令可见），
 * 重启后不自动续跑——静默自动连跑横跨进程重启反而是风险（用户可能已离开）。
 *
 * 互斥语义（设计稿 §二.2）：goal 续跑属**受控自唤醒**，不走 LoopGate Retry 通道，
 * 也不 reset LoopGuard——连跑轮之间的新工作是常态，护栏照常累计；护栏优雅停止的出口
 * 在自然出口**之前** break，不会触发续跑。
 */
class GoalRunController {

    data class State(
        /** 目标文本（与 `Conversation.goal` 同源；仅作展示/续跑指令用，权威在会话列） */
        val goal: String,
        /** 已注入的续跑轮数（0 = 刚设定，尚未自唤醒过） */
        val round: Int,
        /** 续跑轮次上限 */
        val maxRounds: Int,
    )

    sealed interface Verdict {
        /** 无进行中目标（未设定 / 已完成 / 已被接管），自然出口照常 break */
        data object Idle : Verdict

        /**
         * 继续连跑：注入第 [round]/[maxRounds] 轮续跑消息（调用方负责 append + continue）。
         */
        data class Continue(
            val goal: String,
            val round: Int,
            val maxRounds: Int,
        ) : Verdict

        /**
         * 轮次上限已到：本轮照常结束，目标挂起（goal 文本保留在会话上，运行态清空）。
         */
        data class LimitReached(
            val goal: String,
            val rounds: Int,
            val maxRounds: Int,
        ) : Verdict
    }

    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state.asStateFlow()

    val isRunning: Boolean
        get() = _state.value != null

    /** `goal_set`：初始化/重设运行态。maxRounds 钳制到 [MIN_ROUNDS]..[MAX_ROUNDS]。 */
    fun start(goal: String, maxRounds: Int?) {
        require(goal.isNotBlank()) { "goal must not be blank" }
        _state.value = State(
            goal = goal,
            round = 0,
            maxRounds = (maxRounds ?: DEFAULT_MAX_ROUNDS).coerceIn(MIN_ROUNDS, MAX_ROUNDS),
        )
    }

    /** `goal_complete`：目标完成，清运行态（goal 文本的清除由持久化回调负责）。 */
    fun complete() {
        _state.value = null
    }

    /** 用户接管（新一轮用户消息 / 重新生成 / 续写）：清运行态，不自动续跑。 */
    fun clear() {
        _state.value = null
    }

    /**
     * 模型自然出口（无工具调用的轮末）调用：
     * - 无目标 → [Verdict.Idle]
     * - 还有续跑余量 → 计数 +1，返回 [Verdict.Continue]（第 round/max 轮）
     * - 已达上限 → 返回 [Verdict.LimitReached] 并清运行态（此后 Idle，直到重设/完成）
     */
    fun onTurnEnd(): Verdict {
        val current = _state.value ?: return Verdict.Idle
        val next = current.round + 1
        return if (next <= current.maxRounds) {
            _state.value = current.copy(round = next)
            Verdict.Continue(current.goal, next, current.maxRounds)
        } else {
            _state.value = null
            Verdict.LimitReached(current.goal, current.round, current.maxRounds)
        }
    }

    companion object {
        /** `max_rounds` 缺省值（设计稿 §二.1：默认 5） */
        const val DEFAULT_MAX_ROUNDS = 5
        const val MIN_ROUNDS = 1
        /** 防御性上限：模型把 max_rounds 写成 10^9 时也不至于无限连跑 */
        const val MAX_ROUNDS = 20
    }
}

/**
 * 轮末合成续跑消息（设计稿 §二.2：复用 scheduled withGoal 自唤醒的文案模式）。
 * 目标全文随消息带上：中途压缩可能把早前设定目标的轮次收进摘要，续跑轮不能靠记忆干活。
 */
internal fun goalContinuationPrompt(goal: String, round: Int, maxRounds: Int): String =
    "继续当前目标（第 $round/$maxRounds 轮）：$goal\n" +
        "上一轮工作已收束，请继续推进；若目标已完成，调用 goal_complete 收尾并给出总结。"
