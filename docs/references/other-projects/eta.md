# Eta（Mangi-11/Eta）借鉴评估

> 评估：**2026-12-06**（首轮，全量面）。许可证 **GPL-3.0**（仓库根 `LICENSE`，README 标注；文本未逐字核对）。本仓 AGPL-3.0：结论仍是**不摘代码、只取设计**，下文标「纯逻辑」的小件也需按本仓风格重写，不复制源文件。
> 定位：Android 系统级 AI 助手 / 手机 Agent。把 Coding Agent 的自主规划执行（Agent Loop、Subagent、终端与 Linux、Skills、MCP）与「厂商助手」式的系统入口、个人上下文、GUI 操作合进同一个 Runtime。
> 本地副本：`<work>\projects\Eta`（独立克隆，HEAD `33be0314b1cbbfdc93504b26425d48f937b9db80`，2026-11-28，579 提交、1010 个 `.kt` 文件）。
> 证据级别：`文档+源码抽样` —— 全量读了 `docs/AGENT_RUNTIME.md`（86 KB）、`docs/TECHNICAL.md`（53 KB）、`docs/WHY_ETA.md`，并按 `agent/` 目录逐个核对了本文引用到的文件；**未装机、未运行，运行期行为不背书**。本仓侧结论均有 grep / 读文件取证。
> 返回 [索引](../../research/peer-apps-benchmark.md)。

## 〇、规模与证据级别

| 项 | 值 | 口径 |
|---|---|---|
| 自有源码 | 单模块 `:app`，`agent/` 下约 280 个 `.kt`、含测试共 ~1010 文件 | `git ls-files "*.kt"` |
| 单测 | **180 个测试文件对 ~200 个源文件** | `app/src/test/kotlin/.../agent` 递归列举 |
| 设计文档 | 9 篇 `docs/*.md`，`AGENT_RUNTIME.md` 单篇 86 KB | 文档目录 |
| minSdk / 形态 | 34；单进程 Runtime + 可分离 UI 进程（Binder/Messenger IPC） | `README.md`、`AGENT_RUNTIME.md` §代码边界 |

**最值得学的是工程形状，不是功能清单**：它把每个不变量拆成 0.3–2 KB 的契约文件（`ToolExecutionDecision.kt` 257 B、`ObservationReferencePolicy.kt` 479 B、`SignedToolContext.kt` 1.3 KB、`AgentToolBatchRecovery.kt` 1.5 KB、`ExecutionLeaseRegistry.kt` 1.8 KB），一文件一职责、配同名测试。本仓已有 LoopGuard / 预算 / 审批 / 压缩阶梯等更重的机械，缺的恰是这类**边界型小契约**。

## 一、它是什么

单模块 Android App，`agent/` 覆盖：Agent Loop 与四协议 Provider、Runtime 进程与 IPC、checkpoint/outbox 归档、终端（Android Shell / Alpine / Debian PRoot / Root chroot）、结构化文件工具、MCP 客户端、Subagent、定时任务、Skills、`MEMORY.md` 长期记忆、酒馆角色卡、个人上下文检索、GUI/无障碍/虚拟屏、语音、生图、网页搜索。

与本仓的关系：**同为 Kotlin/Compose 的 BYOK 多协议客户端，但产品轴相反**——本仓是「聊天 + 工作区 + 插件」的工作台，Eta 是「系统助手 + 设备操作」的 Agent。所以可借的几乎全部落在**运行时纪律**上；设备操作、ROM 集成、Xposed 一类整体不适用。

## 二、值得借鉴（按价值排序，均未实施）

### 2.1 候选池

| # | 项 | Eta 实现 | 本仓现状（取证） | 量级 / 判定 |
|---|---|---|---|---|
| 1 | **中断工具批次补桩** | `model/AgentToolBatchRecovery.kt`（31 行）：恢复时扫描 transcript，凡有 `tool_calls` 而无对应 `tool` 结果的 id，补一条 `{ok:false, code:"TOOL_INTERRUPTED", message:"…执行状态未知，请先核实，不要自动重放"}`；批次以「连续 tool 消息」为界。`AgentRunCheckpointStore.list()` 读出时即调用 | `data/task/AgentRunReconciler.kt` 只把上个进程遗留的 run 标 `STATUS_INTERRUPTED`（`:36`），**不碰会话内容** ⇒ 会话里会留下「assistant 带 tool_calls、其后无 tool 结果」的断口，下一次请求要么被严格 provider 拒绝，要么诱使模型重放已产生副作用的工具 | **P2，~半天，纯逻辑**。与已有 `ToolResultBalancingTransformer` 相邻但不重叠：那个管「配平」，这个管「未知状态必须显式声明、禁止自动重放」 |
| 2 | **敏感工具按身份瞬态化** | `model/AgentSensitiveToolPolicy.kt`（1.7 KB）：以**工具名**声明「原始参数与结果不得进入持久会话」，涵盖全部 `mcp_*`、个人数据检索、`memory_get/write`、设置读写；`AgentConversationCodec` 落库时整条替换为操作类型/计数，运行事件只留状态码 | `data/ai/Redactor.kt` 是**内容正则三层**（私钥块 / 登记密钥 / 高置信白名单），作用面仅「压缩 prompt + 导出/备份」（`docs/design/completed/design-redaction-pipeline.md`）——**落库、UI、普通聊天历史都不脱敏** | **P2，~1 天**。与 #21 脱敏管线互补：那条是内容识别，这条是**工具身份的默认白名单**；实现是一个 `Set` + codec 分支 |
| 3 | **签名工具回合禁止压缩** | `model/SignedToolContext.kt`（1.3 KB）+ `AgentContextSession.compact()` L71-92：Anthropic / Gemini 有「已发出工具调用、签名尚未回传」时，自动压缩直接跳过，强制压缩抛 `*_THINKING_CONTEXT_LOCKED`，避免前缀被改写导致下一轮回传签名校验失败 | 本仓已定「签名推理块禁止编辑」，但压缩侧守卫 grep 0 命中（`hasPendingToolResponse\|THINKING_CONTEXT_LOCKED\|SIGNATURE.*LOCK`）；现有压缩边界守卫（OpenHands #19 的原子区间）保的是 tool call↔result 配对，**不含「签名待回传」这一更细的时序条件** | **P2，~2–3 小时，纯逻辑**。分支只对 Anthropic/Gemini 生效，本地可单测 |
| 4 | **AlarmManager 单闹钟调度** | `scheduler/ScheduledTaskAlarmScheduler.kt`（68 行）：**始终只向系统注册最近一个到期点**，理由是「多任务各占一个闹钟会抢 Doze 配额，实测 Android 17 `allow_while_idle_quota=72/h`」；`setExactAndAllowWhileIdle` 取不到精确权限时降级非精确；进程重启由冷启动/广播重新 sync | `data/scheduled/ScheduleSpec.kt:29` 明确「INTERVAL 下限 15（WorkManager 粒度）」——分钟级 / 整点 cron 不可达 | **P2/P3 视产品需求，~半天**。若不做分钟级任务则记判据即可；要做，「单闹钟 + 只注册最近一点」是正解，不是每任务一闹钟 |
| 5 | **运行权限单向收敛** | `runtime/AgentRuntimePolicy.kt`（123 行）：入口请求传来的布尔**只用来缩小**，真值一律由 Runtime 读本地偏好裁决；关闭 thinking 时**递归剥离** custom body 里的 `thinking/reasoning_*` 覆盖键（含嵌套 JSON 与 JSONArray） | 本仓单进程无 IPC 入口授权问题，但 `customBody` 的「关掉思考后清理 reasoning 覆盖键」是真实缺口（本仓有自定义 body 能力）；「每轮执行前重读开关」本仓工具侧已有等价 | **P3，~2 小时**。只取 `stripThinkingOverrides` 这半边，入口裁决那半边不适用 |

### 2.2 设计参照（不是独立候选，供在审设计稿对照）

- **执行租约与停止队列**：`ExecutionLeaseRegistry.kt` 给每个用户任务登记 `owner + onStop`，通知里的「停止」**只消费自己登记的任务**，不接管 Root daemon；`drainOwner` 只清属于旧服务实例的租约。`ExecutionStopQueue.kt` 用独立单线程 daemon executor 保证「服务销毁只封闭新提交，已接纳的停止回调必须执行完」。对照本仓 `data/task/TaskCenter.kt`：状态机已有，缺「归属隔离 + 停止回调不随服务取消」这一层。
- **出站 tool_call ID 修复**：`model/ChatToolCallHistory.kt`（81 行）只在**请求副本**里修重复/缺失的 call id，且只修「assistant 后紧跟完整一一配对」的批次；**有歧义就保持原样**，绝不回写持久历史。对照本仓 `ToolCallCompat.kt`，值得核对其边界是否同样保守。
- **MCP 目录冻结与容量纪律**：每 run 开始时**冻结**启用目录与 Bearer Token，后续设置变化不改在跑的 schema；游标视为不透明、重复游标即止；2048 工具 / 64 页 / 200 万字符预算，超限显式提示截断原因；超大目录用分块表持久化。本仓有 `McpDynamicSchema` 的「桥 + 折叠」（为保前缀缓存，思路更强），但「每 run 冻结」与「截断原因显式化」可对照。
- **压缩快照顺序与三量对账**：`AgentContextSession` 先 `publishSnapshot(candidate)` 成功才替换内存 messages，失败回滚 `compacted` 标志；`AgentContextSnapshot` 带 `coveredUserTurns / consumedUserTurns / consumedTranscriptMessages`，恢复时据此判断哪些增量已消费。对照本仓压缩检查点，核两点：快照是否先落盘再替换、增量边界是否可对账。
- **摘要复用主调查前缀**：摘要请求沿主轮次的系统约束 / 工具目录 / sessionId，只追加一段只读摘要指令（`enableCacheReuse`），以命中前缀缓存；`tool_choice=none` 禁工具，Anthropic 则保持原 `tool_choice` 以免 `messages` 缓存失效，靠指令与流式拦截兜底。本仓多遍压缩是否复用同一前缀值得核对。
- **GUI 控制权协调器**：`runtime/GuiControlCoordinator.kt`（7 KB）：整机 GUI 只有一个所有者；FIFO 等待可取消；取得所有权后**再查一次权限**；用户暂停 = 整机交还（暂停持有者、阻止其他 GUI 任务进入，且不自动恢复）；控制权变化或暂停后旧观察失效，必须先重新 `observe_screen`。对照本仓 `PhoneUseTool` / 虚拟屏：预算与脱敏已有，多 run 之间的控制权仲裁值得对照。
- **终端三入口分层**：`terminal`（run 内，结束即回收）/ `terminal_job`（跨回复，完成通知）/ `terminal_daemon`（跨 run 常驻）；后台命令不占 run 的进程回收范围，完成通知只带任务说明与结果、不带原始命令与日志。本仓 `workspace_run_background / _status / _kill` 覆盖前两层，**无 daemon 层**；若要做常驻服务，这套分层是可用的形状。
- **Skills 安装恢复日志**：`skill/SkillRecoveryJournal.kt`（18 KB）按 `backupCompleted → newTargetCommitted → registrySnapshot` 三段记录，进程异常退出后在下一次变更前恢复；GitHub 冲突替换绑定 repo+commit+path+skillId，可在同一 run 精确重试。本仓 `SkillManager` 有 staging+rename+backup，缺「持久恢复日志」。
- **一不变量一测试**：`runtime/RuntimeRunRegistryTest`、`ExecutionLeaseRegistryTest`、`AgentToolBatchRecovery` 配套、`SkillRecoveryJournalTest`、`TerminalExecutionContextTest`、`AgentSensitiveTranscriptTest` 等，测试名就是契约名。这是本轮**最该抄的工程纪律**（抄形状，不抄代码）。

## 三、已有等价（勿立项）

| Eta 能力 | 本仓对应 |
|---|---|
| Agent Loop：turn = 响应 + 工具批次、串行批次、轮中 steering 不打断当前请求 | `data/ai/GenerationHandler.kt` `runLoop` / `tryConsumeMidTurnSteering` |
| cancel / pause / steer 三态分离 + 唯一终态提交 | `GenerationHandler` 取消路径 + `AgentRunEntity` 状态机 + `AgentRunDAO.finishRun` 条件 UPDATE |
| 工具审批三档 / 能力裁剪（`AgentToolRequirements`） | `tools/ApprovalBaselines.kt` + `ShellCommandApproval.kt`，命令级分档已落（L3Hub `80a7bf684b`） |
| `finish_reason=length` + 工具调用不执行截断参数 | `data/ai/ContinuationPolicy.kt` + 截断压缩重试（`GenerationHandler` L1177-1244） |
| 实际 usage 触发压缩（85%） | `CompressionPlanner`（usage 锚点优先、默认 80%、C0–C4 阶梯、中途压缩）——本仓更细 |
| 压缩边界不切工具配对、超窗撤回最大工具结果 | `CompressionLadder` 覆盖率闸 + `OverflowToolEvictor` |
| 结构化文件工具（read/write/edit/stat/list/glob/grep + revision/游标） | `tools/WorkspaceTools.kt`（`expectedSha256/expectedMtimeMs`、`ReadFileWindow`、三级替换器） |
| MCP 客户端（Streamable HTTP、tools/list、tools/call、OAuth） | `data/ai/mcp/`（SDK transport + `McpDynamicSchema` 折叠桥） |
| 长期记忆 + revision 冲突（SHA-256） | `tools/MemoryTools.kt` `expected_revision` CAS + `FileMemoryTool` + 整理器/做梦线 |
| 并发 Subagent + 内置 profile + 轻量副模型 | `tools/SubagentTools.kt` + `service/SubagentRunner.kt`（信封交集、禁嵌套、Phase 1 串行、并发池可配） |
| 定时任务（单次/周期/Cron、仅变化时提醒） | `data/scheduled/`（WorkManager + FollowUp）+ `design-scheduled-ai-tasks.md` |
| Skills 安装 / 索引 / 按需读取 | `data/files/SkillManager.kt` + `SkillsTools/SkillInstallTools` + 内置技能 |
| 酒馆角色卡 / 世界书 / 独立剧情记忆 | `design-card-lorebook-import.md` + lorebook 注入链（导入器 + 激活质量） |
| GUI Agent / 无障碍 / 虚拟屏 / 屏幕常亮 | `tools/local/PhoneUseTool.kt` + `design-phoneuse-*`（网格坐标、支付银行黑名单、截图脱敏、常亮） |
| 终端 PRoot / Root / Linux 发行版安装 / 后台任务 | `workspace/` 双后端 + `terminal/` + `design-workspace-background-tasks.md` |
| 四协议（Chat/Responses/Anthropic/Gemini）+ Codex/Grok 订阅 | `ai/provider/providers/*` + `data/ai/account/*` + `design-codex-subscription-login.md` |
| models.dev 目录导入 / 远端模型同步 | `data/ai/catalog/ProviderModelCatalogRepository.kt` |
| 会话分支、历史检索（recent → search → read） | `design-conversation-tree-branching.md` + `tools/ConversationTools.kt` |
| 会话分页加载、Room 大文本存储 | `model/ConversationLoadWindow.kt` + `design-conversation-lazy-load.md`（在审） |
| 前缀缓存纪律（system 只放稳定事实） | 本仓**更强**：`PromptAssembly` / `PromptInspector` / `PromptDebugState` / 量化记忆（真机 98% 命中口径） |
| 生图 / 搜索 | `mediagen/` + `search/` + `KeyRoulette` |

## 四、不照搬

| 方向 | 理由 |
|---|---|
| Xposed/LSPosed Hook、原生数字助理入口、ColorOS/HyperOS ROM 集成、小布记忆直连 | 依赖 root/框架与厂商私有接口，合规与维护边界完全不同；本仓无系统级入口诉求 |
| 个人上下文（通知/短信/相册/健康/账单/行程） | 域外 + 高敏数据；本仓隐私定位是本地优先的聊天工作台 |
| 后台受信任虚拟屏（Root/LSPosed 创建 display） | 本仓虚拟屏方案走自有路径，不引入特权依赖 |
| Runtime 进程拆分 + Binder/Messenger IPC + PFD 传大载荷 | 本仓单进程，拆分收益不抵复杂度；PFD 只读 fd 的做法留在判据里 |
| 语音悬浮服务 / 一段式语音面板 | 域外；本仓 `speech/` 已覆盖 TTS/ASR |
| Miuix UI / 系统级胶囊与流光 | 本仓有 `AppSkin` + 动效令牌体系，不混两套设计语言 |
| 「单次 run 不设回合上限或总时限」 | 与本仓 LoopGuard / `WorkspaceTurnBudget` / `ContextBudgetGuard` 的主动收口相反，属产品取舍，不跟 |
| 不做通用 JSON Schema 预检、参数原样交执行器 | 方向与本仓接近（宽松修复 + 工具内校验），但它的「完全不做预检」不应成为本仓放弃现有宽松修复的理由 |

## 五、建议顺序

1. **P1（半天内，均为纯逻辑 + 单测）**：#1 中断工具批次补桩 → #3 签名待回传禁止压缩。两项都直接消除「静默错状态」，且不触碰 UI。
2. **P2（约 1 天）**：#2 敏感工具身份级瞬态化（先定 `Set`，再接落库 codec，最后补 UI 展示摘要）；同时核对 2.2 的「压缩快照先落盘」「tool_call ID 修复只动出站副本」两点是否已是本仓现状。
3. **P3（按需 / 拍板）**：#4 AlarmManager 单闹钟（取决于是否要分钟级任务）；Skills 恢复日志；MCP 目录冻结；执行租约与停止队列；GUI 控制权仲裁。
4. **不排期但记判据**：180 测试对 200 源文件的「一不变量一测试」密度；0.3–2 KB 边界契约文件的拆分习惯。

## 六、落地记录

（无。本轮**只评不施**，未修改任何代码。）
