# G07 有界轮询与主持人发言策略

日期：2026-12-03。基线：`faa882b479`。对应总规划 [design-companion-next-steps.md](../drafts/design-companion-next-steps.md) 的 G07 项。

## 一、首版范围与口径

本批实现以下已确认范围：

1. **发言策略模式**：在完整保留原有「点名回复 (`SELECTED`)」「依次回复 (`IN_ORDER`)」「多成员点名 (`CUSTOM`)」及「让 TA 发言」的前提下，新增两种可切换的有界多轮策略：
   - **有界轮询 (`ROUND_ROBIN`)**：按指定参与成员顺序循环执行固定轮数（1–6 轮），零额外路由请求，受四维预算约束。
   - **主持人模式 (`MODERATED`)**：从本群成员中指定一位主持人（复用其本群模型与覆盖参数），每步由主持人基于公开历史输出结构化 JSON 决定下一位发言者或结束讨论；支持配置是否允许主持人参与发言、是否允许结束前由主持人做一次总结收尾。
   - 受控自由发言（抢话/无固定主持人）留作 G07 后续批次，不在本批宣称已实现。
2. **四维预算上限**：因现有 `Model` 尚无通用 token 单价表，首版采用跨提供商通用的四维限制，覆盖整个讨论周期（跨成员、跨工具循环步骤、跨审批续跑、含主持调度与首次/轮间压缩请求）：
   - **总发言次数 (`maxTurns`)**：1–24，默认 6。
   - **总请求数 (`maxRequests`)**：1–64，默认 16（计入成员生成每次实际尝试、主持调度、重试/备用模型、首次及轮间自动压缩）。
   - **总 Token (`maxTotalTokens`)**：4,000–2,000,000，默认 120,000（优先采用提供商上报的 `promptTokens + completionTokens`，缺省时回退本地估算）。
   - **最长活跃时长 (`maxDurationSeconds`)**：15–1,800 秒，默认 180 秒（等待用户工具审批期间暂停计时，仅统计活跃执行时长）。
3. **可解释性呈现**：
   - 运行中在 `ChatStatusDock` 实时展示当前模式、发言/请求/Token/时长进度、当前发言者与本步决策理由，并提供「停止」按钮；结束后保留可关闭的结束原因摘要。
   - 在每条由 G07 策略调度产生的助手消息上持久化轻量注解 `UIMessageAnnotation.GroupTurnDecision`，消息头部下方以紧凑标签展示调度来源与理由，重启、归档与备份恢复后可回溯。

### 预算执行口径（审查修复）

- 在实际提供商请求入口检查并预占请求名额，重试、密钥轮换、备用模型、主持纠错和压缩均共用账本；工具执行循环次数不再作为请求数的替代。
- 每次请求结束立即累计用量。有有效 usage 时使用提供商返回值；成功但缺失 usage 的请求逐次估算实际输入、工具声明与输出（含推理/工具参数），不会因同轮其他请求返回 usage 而漏计。无输出的失败尝试仍占请求名额，未报告用量时不虚构 Token 花费；部分输出被取消时累计其已知/估算用量。
- Token 上限是请求之间的停止阈值：一旦已知用量达到上限，禁止下一次请求。当前响应的实际成本在返回前不可预知，可能使累计值超过阈值；缺失 usage 时使用估算，不宣称精确计费上限。
- 活跃时长从首次压缩准备开始计时，超时会取消进行中的压缩、主持或成员请求，终止原因是 `DURATION_LIMIT_REACHED`。审批等待暂停计时，续跑只使用剩余活跃时长。
- 审批续跑先检查剩余预算；存在请求名额时，为执行已批准工具单独保留一次不消耗模型请求的循环，再生成正文。预算耗尽则直接结束讨论。
- 主持 JSON 的对象/数组/null/布尔/数值字段均作为格式错误进入最多一次纠正重试；意外执行异常也会发布结束状态，避免状态栏停留在进行中。

## 二、持久化与隔离不变量

- **零数据库迁移**：`GroupReplyMode` 新增 `ROUND_ROBIN`、`MODERATED`；`GroupChatConfig` 新增带默认值的 `discussion: GroupDiscussionConfig`；`UIMessageAnnotation` 新增 `GroupTurnDecision`。Room 仍为 v87，旧群 JSON 反序列化自动沿用默认值。
- **成员变更保护**：`GroupChatConfig.withMembers` 同步裁剪 `discussion.participants` 中的已移除成员；若显式指定的主持人被移除，清空 `moderatorId` 并在当前模式为 `MODERATED` 时安全退回 `SELECTED`，绝不静默把另一位成员升为主持人或按名字匹配。
- **入队冻结**：发送消息时在 `QueuedMessage` 中冻结 `groupReplyMode`、`groupDiscussion`、`groupSpeakers` 与全部参与成员（含主持人）的 `GroupTurnParameters`。讨论进行中或排队期间修改 UI 策略只影响下一次发送。
- **数据隔离**：
  - 主持人决策仅接收公开群成员名单（ID 与名称）、剩余预算与最近发言序、公开正文投影（含群摘要）及（已启用时的）群公开记忆只读文本；所有对话文本均显式标记为非信任对话数据。
  - 主持人不接收任何成员的私聊历史、私聊记忆、推理链、签名或工具内部轨迹；主持请求不挂载任何工具。
  - 工具与群记忆不是开启有界轮询或主持人模式的必要前提。

## 三、防无限互相唤醒与终止语义

以下任一条件触发即**立即终止整场讨论**，不唤醒下一位成员：

1. 用户点击停止、插队发送或切入新一轮发送（`stopGeneration` / `beginNewTurn`）。
2. 工具审批被用户拒绝（当前成员完成拒绝收尾后终止讨论）。
3. 成员生成失败、产生新会话错误、裸断流（`finishIncomplete`）或空回复。
4. 主持调度请求失败，或返回非合法 JSON、未知/已删除成员 ID、非候选成员 ID、违反防连续同人发言约束（最多允许 1 次严格格式纠正重试，仍无效即终止；绝不按助手名称猜测）。
5. 达到任一预算上限（发言次数、请求数、总 Token 或活跃时长）。
6. 下一位成员或主持人上下文超预算且开启自动压缩后仍无法适配（或预算已不足以执行压缩）。
7. 进程重启：讨论运行态与预算账本仅驻留 `ConversationSession` 内存，重启后不自动续跑。

## 四、验证范围

- JVM 单元测试覆盖：
  - `GroupChatConfig` / `GroupDiscussionConfig` 校验、成员增删裁剪、主持人移除退回与归档/JSON 往返。
  - `GroupDiscussionLedger` 四维预算判定、审批暂停计时与各终止原因。
  - `GroupDiscussionPlanner` 有界轮询计划与主持人 JSON 解析（合法决策、代码块提取、非法 ID/连说拦截、防同名猜测、收尾总结判断）。
  - `GroupDiscussionRunner` 完整状态机（轮询多轮、主持多步、收尾总结、预算截断、停止取消、成员失败不继续、工具拒绝不继续、主持解析重试上限）。
- 代码静态与构建回归：
  - `python scripts/audit_ime_trap.py` 与 `python -B scripts/test_audit_ime_trap.py`
  - Gradle `:ai:test` / `:app:testDebugUnitTest` 编译与单测通过。
- 真机仪器测试：
  - 隔离构建脚本：`scripts/verification/build_group_chat_g07_host.py`；
  - 设备用例：`app/src/androidTest/java/app/androidrik/rikkahub/ui/pages/chat/GroupDiscussionDeviceTest.kt`；
  - PJX110 实机验收记录（本地回环夹具，主用例 + `force-stop` 冷启）：[G07 真机验收记录](../verification/group-chat-g07-device-acceptance-2026-12-03.md)；线上真实模型接口与受控自由发言留待后续批次。
