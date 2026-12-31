# UI 第五轮交互体验与界面复杂度设计稿：Yuihub × MineChat 形态融合方案

> **日期**：2026-12-25
> **状态**：**Phase 1–5 已实施并完成收口校验（2026-12-25）**（详见 [验收报告](../verification/ui-round5-yuihub-minechat-synthesis-2026-12-25.md)）
> **代码基线**：DB `v91`（`SCHEMA_VERSION = 91`）· 路由 88 条 · `AppSkin` 6 套设计语言 + 第四轮 UI 改造 + IM 模式双阶段已落地
> **上游参考**：[UI 精简核查快照](../../research/ui-simplification-proposal.md) · [Yuihub 启发抽屉与入口改造](design-ui-yuihub-inspired.md) · [MineChat 二轮吸收方案](../drafts/design-minechat-round2-adoption.md) · [会话级权限三档设计稿](../drafts/design-session-permission-modes.md) · [会话配置盒方案](design-chat-config-consolidation.md) · [第四轮 UI 改造设计稿](../drafts/design-ui-round4-chat-ia-visual-polish.md) · [IM 模式共存设计方案](design-im-mode-coexistence.md) · [AGENTS.md](../../../AGENTS.md)
> **外部参照**：`<work>\projects\Yuihub`（`3.0.1`，AGPL-3.0）· `<work>\projects\minechat-release-analysis`（MineChat `2026-11-22` 样本）
> **许可红线**：MineChat 为 AGPL 衍生却闭源分发，**严格零代码移植、零文案照搬**，仅在设计层吸收其交互形态与信息架构语义。

---

## 0. 理解锁定与总体架构拍板

### 0.1 现状基线与四大剩余复杂度痛点

第四轮 UI 改造、会话配置盒、`AppSkin` 6 套设计语言及 IM 模式双阶段均已落地，但路由规模已增长至 **88 条**，全应用仍存在四类结构性交互与复杂度痛点：

1. **双主壳割裂与入口重负**：经典模式（`ChatDrawer.kt` 顶部仍是低频的用户头像/问候 + 3 条入口 + `CHATS/GROUPS/FILES` + 文件夹条）与 IM 模式（`HomePage.kt` 仅「对话/助手」双 Tab，创作/任务/统计/设置全收进二级 `ProfilePage.kt`）各自承压、心智不统一。
2. **「会话配置」名实不符（最大心智负担）**：现行 `ChatConfigSheet.kt` 中的搜索、思考、工作区、MCP、8 件本地工具实际仍写回**全局助手**，临时调整会静默污染同助手的其他会话；顶栏切模型与输入栏模型按钮功能重叠；且会话级权限三档仍待评审未落地。
3. **设置与助手层级分散且存在超长巨石页**：设置首页 16 行（`SettingPage.kt`）+ 偏好 7 行（`SettingPreferencesPage.kt`）+ 扩展 7 行（`ExtensionsPage.kt`）+ 助手详情 9 子页（`AssistantDetailPage.kt`）；外观相关项撕裂在设置首页（颜色模式）、偏好→主题、偏好→界面与外观 3 处；`SettingThemePage.kt`（1263 行）与 `SettingPreferencesUIPage.kt`（1338 行）均远超 800 行红线。
4. **Agent 运行态未留在对话内**：后台作业、子代理、工具权限与请求构成仍需跳转至独立页查看，缺少“不离对话的副驾控制面”。

### 0.2 总体策略与形态分工

经对齐拍板，本轮采用 **「分层融合、双模式共存」** 策略，将两类外部形态优势按职责各安其位：

- **外壳 / 设置 / 助手 IA → 吸收 Yuihub 3.0 归拢减法**：抽屉顶部「助手身份卡」+ 底部等权 4 格动作栏、统一「外观中枢页」、设置首页内联实时搜索、助手详情头部直改与强调摘要。
- **对话内 Agent 控制面 / IM 主页 → 吸收 MineChat 工作台与收口形态**：真会话级覆盖 + 会话级权限三档 + 对话内嵌运行态控制台、中心圆环第二套输入交互逻辑（演化自中心胶囊）、IM 4 Tab 轻工作台及缩放回退转场。

### 0.3 备选架构比选（拍板：方案 A）

| 维度 | 方案 A：内核解耦 + 可插拔形态层（✅ 选定） | 方案 B：原地渐进叠加 | 方案 C：重度工作台激进重构 |
|---|---|---|---|
| **核心做法** | 单 JSON 列 `session_overrides` + 独立 `permission_mode`；独立 `ChatInputInteractionMode` 与 `ChatHubRingBar`；双壳并进 + 外观中枢拆解 | `Conversation` 逐列加 6 个覆盖列；`ChatInput.kt` 原位叠布尔开关；设置页只局部增删 | 顶栏改常驻 Agent 仪表盘；中心圆环升为跨页悬浮底舱；设置树彻底重建 |
| **架构清晰度 / YAGNI** | 高（单 JSON 覆盖 + 形态物理隔离） | 低（2⁴ 开关组合爆炸与逐列迁移膨胀） | 中（抽象偏重） |
| **老用户零回归保障** | 极高（现行模式零改动） | 中（同文件分支易误伤） | 低（默认布局剧变） |
| **超长文件治理收益** | 正向（拆解 `SettingThemePage` 与 `SettingPreferencesUIPage`） | 负向（推高 `ChatInput`/`ChatPage`） | 负向（全局大改） |
| **分期独立交付能力** | 极强（5 期可各自验收与回滚） | 弱（互相耦合） | 弱（需整体切换） |

### 0.4 明确非目标（范围红线）

- 不推翻现有经典抽屉模式或 IM 模式（双模式共存，默认无破坏升级）。
- 不引入 SaltUI / miuix / compose-cupertino 等外部组件库，坚持 `MaterialExpressiveTheme + AppSkin + LocalMotionTokens` 单一主题权威。
- **MineChat 严格零代码移植、零文案照搬**（仅取交互形态与信息架构设计）。
- 本轮不引入 MineChat 的流程图 DAG 编排、桌宠、悬浮浏览器代理（Browser Use）与手机操控（Mobile Use）。
- 不牺牲长文本流式渲染（`bettertext` / `longtext`）增量性能。
- 不引入破坏性数据库迁移，不破坏默认皮肤（`builtin.default`）逐像素观感、旧路由与旧备份兼容性。

### 0.5 非功能约束与工程红线

1. **性能与动效**：中心圆环缩放/辐射菜单与对话↔主页缩放转场必须在 draw/placement 阶段驱动（`graphicsLayer` / `offset {}`），避免逐帧全树重组；严格接入 `LocalMotionTokens`（系统移除动画时归零/瞬切），复用既有 SDK 31/33 玻璃降级与 AMOLED 纯黑门控。
2. **兼容性与数据安全**：保留全部既有 88 条路由的向后兼容（旧入口以薄重定向承接）；DB 升级采用可空列/默认值增量迁移，旧备份宽容解码。
3. **代码与审计红线**：严守 [AGENTS.md](../../../AGENTS.md) IME 宿主五条规范（`audit_ime_trap.py` `A=0, A'=0, D=0`）、`CardGroup.supportingContent` 多块必包 `Column`、800 行超长文件治理四纪律（characterization test 先行、纯搬运与行为变更分提交）；新文案遵循三语本地化（`en` / `zh` / `zh-rTW`）与 `audit_hardcoded_zh.py` 门禁。
4. **安全边界**：`FULL` 权限档只短路动态审批，绝不绕过工作区可写根、二进制拒写、命令超时与轮次预算等不变守卫；降档立即终止在跑生成。
5. **可发现性与无障碍**：中心圆环禁止“背口诀盲操”，辐射扇区须显图标 + 短标签 + 触觉反馈，并配首次轻量提示与完整 TalkBack 语义动作。
6. **授权门禁**：本稿仅作设计规划落盘，**实施提交、推送与发版均须另行获得用户明确授权**。

---

## 1. 统一会话控制内核（Data Flow & Control Plane）

融合 Yuihub 3.0 的**真会话级覆盖**与 MineChat 的**会话级权限三档 + 对话内嵌运行态控制台**，从根源消除“配置盒静默污染全局助手”和“运行态散落页外”两类痛点。

### 1.1 数据模型与 DB `91 → 92`

在 `app/src/main/java/app/androidrik/rikkahub/data/db/entity/ConversationEntity.kt` 与 `app/src/main/java/app/androidrik/rikkahub/data/model/Conversation.kt` 仅新增 **2 列**（AutoMigration 免手写 spec，同步 `AppDatabase.kt` 中 `SCHEMA_VERSION = 92` 及既有 6 处逐列映射/查询/更新护栏点）：

| 列名 | SQL 类型 / 默认值 | Kotlin 映射 | 语义说明 |
|---|---|---|---|
| `session_overrides` | `TEXT NULL`（默认 `NULL`） | `SessionOverrides? = null` | `@Serializable` 单 JSON 列；`null` 表示全部继承助手默认，扩展新覆写项免再升库 |
| `permission_mode` | `TEXT NOT NULL DEFAULT 'guarded'` | `SessionPermissionMode = GUARDED` | 枚举 `{ PLAN, GUARDED, FULL }`；需被无头任务/查询直读故单列保留；未知串宽容回退 `GUARDED` |

`SessionOverrides` 字段设计（均带默认值，兼容旧备份宽容解码）：

- `enableWebSearch: Boolean? = null`
- `reasoningLevel: ReasoningLevel? = null`
- `reasoningPresetId: String? = null`
- `reasoningPresetCleared: Boolean = false`（区分“本会话显式清除了助手预设”与“未覆写预设”）
- `localTools: List<LocalToolOption>? = null`
- `mcpServers: Set<Uuid>? = null`
- `enabledSkills: Set<String>? = null`

> **为何合为单 JSON 列而非 Yuihub 式的 6 个独立列**：规避 `ConversationDAO` 逐列维护与重复升库；`permission_mode` 因无头调度与权限查询需要直接读取，单独保留为标量列。

### 1.2 单一解析器与写回语义

- **唯一真源**：新增纯函数 `resolveEffectiveSessionConfig(assistant, conversation): EffectiveSessionConfig`，逐项计算生效值并附来源标注（`OVERRIDE` / `INHERITED`）。`app/src/main/java/app/androidrik/rikkahub/data/ai/tools/ChatToolFactory.kt`、`GenerationHandler`、请求组装器与 `app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatConfigSheet.kt` 全部统一消费该解析器，杜绝双源漂移。
- **单列原子写回**：所有覆写与档位写入统一走 `app/src/main/java/app/androidrik/rikkahub/service/ConversationMetadataEditor.kt` 单列原子更新（未落库的新空会话暂存内存态，首条消息落库时合并写入），严禁整对象覆盖正在流式生成的会话。
- **`ChatConfigSheet.kt` 交互升级**：
  - **默认只改当前会话**，已偏离助手默认的项目显式标注「本会话已覆写」；
  - 存在任意覆写时，配置盒顶部展示轻操作条：**「恢复助手默认」**（一键清空 `session_overrides`）与 **「同步写回助手」**（显式二次确认，避免误污染同助手其他会话）；
  - 工作区绑定仍保持助手级，明确标「助手级」。

### 1.3 权限三档与对话内运行态控制台

- **权限三档**（合流 [会话级权限三档设计稿](../drafts/design-session-permission-modes.md)）：
  - `PLAN`：在 `ChatToolFactory` 组装点**不注册**写/执行类工具，`memory_tool` 走闭包级拒绝写 action（读/搜索保留）；附加只读系统引导。
  - `GUARDED`：维持现行 `ApprovalBaselines` 审批行为不变。
  - `FULL`：组装点短路动态审批闭包（`requiresApproval = false`），但工作区可写根、二进制拒写、写冲突校验、命令超时与轮次预算等**不变守卫**照常生效。
  - **状态纪律**：空会话锁档（发送首条消息前不可改档，防无感知全放行）；升档弹一次风险确认（说明降档可随时收回）；**降档立即调用既有 `stopGeneration` 终止在跑轮次**（已起的后台进程不强杀，但禁新起任务）。
- **对话内嵌运行态控制台**：新建 `app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatRuntimeConsoleSheet.kt`（新），直接订阅既有 `app/src/main/java/app/androidrik/rikkahub/data/task/TaskCenter.kt` 并按 `conversationId` 过滤，内含三段视图：
  1. **后台作业**：查看状态、退出码、实时输出摘要与终止作业；
  2. **子代理**：查看本会话派生 run 进度与一键跳详情；
  3. **请求构成**：对齐 Yuihub `RequestBreakdown` 与本仓 `PromptInspector`，直接审阅当前请求各分段 token 构成，无需跳离对话。

### 1.4 边界、容错与测试策略

- **失效引用过滤**：`mcpServers` / `enabledSkills` / `reasoningPresetId` 覆写若指向已被删除的资源，解析器自动过滤或回退助手默认，不崩不报错。
- **群聊隔离**：群聊沿用 `GroupConfigSheet` 与成员级配置，`SessionOverrides` 仅作用于单聊；`permission_mode` 群聊默认维持 `GUARDED`（群级覆盖留待二期评估）。
- **测试清单**：
  - `app/src/test/java/app/androidrik/rikkahub/data/model/EffectiveSessionConfigTest.kt`（新）：继承/覆写/预设清除标记/失效引用过滤/恢复默认/同步助手语义；
  - `app/src/test/java/app/androidrik/rikkahub/data/ai/tools/PermissionModeGuardTest.kt`（新）：`PLAN` 写工具穷举守卫、`memory_tool` 写 action 拒绝、`FULL` 短路、`GUARDED` 等价与降档终止；
  - `app/src/androidTest/java/app/androidrik/rikkahub/data/db/migrations/Migration_91_92_Test.kt`（新）：`v91 → v92` 升级保留旧会话且默认值正确，及单列写回守卫测试。

---

## 2. 第二套输入交互逻辑：中心圆环模式（`HUB_RING`）

将 MineChat 中心胶囊演化为与本仓上下文圆环自然融合的**中心枢纽环（Hub Ring）**，作为与现行输入栏物理隔离的第二套可选操作逻辑。

### 2.1 模式隔离与 IME 宿主边界

- 在 `app/src/main/java/app/androidrik/rikkahub/data/datastore/DisplaySettings.kt` 新增枚举 `ChatInputInteractionMode { STANDARD, HUB_RING }`（默认 `STANDARD`，旧 JSON 宽容回退；开关置于「外观与交互 → 玻璃与交互形态」及常规设置索引）。
- **`STANDARD` 零改动**：现行 `ChatInputActionRow` 与 `chatInputConfigBox` / `chatInputFloatingPill` / `chatInputIconFade` 行为保持完全不变。
- **IME 宿主不变**：`HUB_RING` 共用 `app/src/main/java/app/androidrik/rikkahub/ui/components/ai/ChatInput.kt` 的常驻 `TextFieldState` 宿主（切模式不丢草稿、不失焦点、严守 `audit_ime_trap.py` 红线），仅将底部动作行替换为独立伴生文件 `app/src/main/java/app/androidrik/rikkahub/ui/components/ai/ChatHubRingBar.kt`（新），不膨胀 `ChatInput.kt`（现 898 行）。

### 2.2 三段式底栏与中心圆环解剖

`HUB_RING` 模式下输入栏底部收敛为对称三段：

- **左段**：紧凑模型 Chip（点击直开 `ChatIdentitySwitcherSheet`，不再重复平铺搜索/思考/记忆零散钮）。
- **中段——`ChatHubRing`（视觉 44dp / 触控热区 52×48dp）**：一环承载三层信号：
  1. **外环进度弧**：复用 `app/src/main/java/app/androidrik/rikkahub/ui/components/ai/ContextUsageRingButton.kt` 的 `Canvas` 进度弧与 `CONTEXT_USAGE_WARNING_RATIO`（≥80% 预警变红）；
  2. **顶部 6dp 状态点 / 环色**：存在会话覆写或处于 `PLAN`（蓝）/ `FULL`（橙）偏离档时点亮；有活跃后台任务/子代理时慢脉冲呼吸（`LocalMotionTokens.isReduced` 下静止）；
  3. **环内中心**：默认常显 `+` 锚点图标；上下文占用 ≥70% 时切为整数百分比警示。
- **右段**：一体化「发送 / 入队 / 插队 / 停止」按钮（完全复用既有 `onSendClick`、`onInterruptSendClick` 与 ask-user 跳过发送分支）。
- **斜杠命令互补**：复用 `app/src/main/java/app/androidrik/rikkahub/ui/components/ai/completion/SlashCommandCompletionProvider.kt` 与 `app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatSlashCommandPolicy.kt`，补齐 `/plan`、`/guarded`、`/full`、`/tasks`，提供键入直达通道。

### 2.3 三手势状态机与环形辐射菜单

抽离纯状态机 `app/src/main/java/app/androidrik/rikkahub/ui/components/ai/HubRingGestureReducer.kt`（新）统一裁决手势状态转换：

| 手势 | 触发条件 | 动作结果 |
|---|---|---|
| **点按（Tap）** | 单指轻点 | 打开纯附件面板（`ChatFilesPickerSheet`，仅 6 项附件来源） |
| **双击（Double-Tap）** | 220ms 双击窗口内连点（可设关闭以换取 0ms 即时点按） | 触发统一空间退场：IM 单栏缩放回 `HomePage`；IM 双栏收键盘并定位当前会话；经典模式打开 `ChatScalingDrawer` |
| **长按滑选（Long-Press）** | 按住 ≥320ms + 震动反馈 | 以圆环为圆心向上呈扇弧展开 **3 枚带图标与短标签的扇区**（非盲猜口诀）：<br>• **左 · 配置**：打开 `ChatConfigSheet`（含真会话覆盖）<br>• **中 · 语音**：复用 `LocalASRState`，**滑入即录、滑回圆心取消、松手识别填回输入框**（未配置 ASR 时提示并直达语音设置）<br>• **右 · 运行态**：打开 `ChatRuntimeConsoleSheet`（顶部嵌权限三档快切） |
| **原地松手兜底** | 长按展开后未发生滑动位移即松手 | 自动转为**停留点击态**（再次轻点任一扇区生效，点空白关闭），照顾单手与非拖拽习惯用户；滑回圆心或空白区松手取消 |

### 2.4 群聊、无障碍、动效与测试

- **群聊适配**：左扇区自动切为 `GroupConfigSheet`，右扇区仅展群任务/子代理（隐藏单聊权限切档）。
- **可发现性与无障碍**：首次启用 `HUB_RING` 展示一次性轻提示条（「点按附件 · 双击回主页 · 长按开工具环」）；TalkBack 挂 5 条 `CustomAccessibilityAction`（附件 / 返回主页或抽屉 / 会话配置 / 语音输入 / 运行态与权限），全能力零手势障碍直达。
- **性能与测试**：辐射扇区位移/缩放在 `graphicsLayer` draw 阶段驱动（零逐帧重组），系统关动画时瞬间显现；补齐 `app/src/test/java/app/androidrik/rikkahub/ui/components/ai/HubRingGestureReducerTest.kt`（新）全覆盖状态机分支，并配仪器测试验证模式切换与长按滑选下 IME 焦点与草稿不丢。

---

## 3. 双主壳升级与统一空间转场

经典抽屉吸收 Yuihub 的减法与高频信息前置，IM 主页吸收 MineChat 的 4 Tab 轻工作台，并通过统一的缩放空间转场与中心圆环双击打通。

### 3.1 经典抽屉升级（Yuihub 形态 + `AppSkin` 对齐）

改造 `app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatDrawer.kt`（现 1179 行，改造后净减）与 `app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/DrawerChrome.kt`（零目的地流失，首屏净省约 100dp 高度给会话列表）：

- **顶部换「助手身份卡 `DrawerAssistantCard`」**：替换现行低频的“用户头像/问候”占位，显示**当前助手头像 + 名称 + 当前模型副标题 + 右侧切换钮**（整卡点击直进 `Screen.AssistantDetail`，点切换钮弹 `AssistantPickerSheet` 并保留助手管理直达）；用户头像/昵称编辑退回个人页与设置→通用。
- **快捷入口行减半（2 行 → 1 行）**：将原「聊天历史/搜索 + 媒体创作/翻译」两行收敛为单行（`聊天历史` + 行尾 44dp `搜索` 钮 + 紧凑 `AI 翻译` 钮），释放一整行垂直空间。
- **底部升格为等权动作栏 `DrawerActionBar`**：用单一 `AppSkinPanelSurface` 容器承载 4 个等宽**「图标在上、小字在下」**动作栈（`媒体创作 / 收藏 / 统计 / 设置`，每格 `minimumInteractiveComponentSize ≥ 48dp`），不依赖长按 Tooltip 即可自解释；`助手` 已上提至顶部身份卡，底栏不再重复。
- **克制运行态提示（YAGNI）**：不搬入 Yuihub 抽屉内子代理树（避免列表嵌套与重组膨胀），仅在存在运行中后台作业或子代理时，于对应会话行尾挂紧凑运行中点标。

### 3.2 IM 主页升级为 4 Tab 轻工作台（MineChat Hub 形态）

升级 `app/src/main/java/app/androidrik/rikkahub/ui/pages/home/HomePage.kt`（现 434 行）与 `app/src/main/java/app/androidrik/rikkahub/ui/pages/home/ProfilePage.kt`（现 335 行），解放当前全埋在头像二级页里的创作与任务入口：

- 底部 `AppFloatingToolbar` 扩为 **4 个顶层页签**（仅在 `对话` / `助手` 页签时联动显示「新建会话」主键，`工作台` / `我的` 页签自动隐去保持轻盈）：
  1. **对话**：沿用现有跨助手时间流、群聊筛选、草稿与消息预览；仅当存在活跃后台任务/子代理时，顶部浮出一条紧凑运行态胶囊直达 `TaskCenter`（无任务零占位）。
  2. **助手**：沿用现有助手网格与助手管理入口。
  3. **工作台（新建 `app/src/main/java/app/androidrik/rikkahub/ui/pages/home/HomeHubTab.kt`（新））**：顶部轻量**今日用量摘要卡**（复用 `Stats` 数据源：今日消息数 / Token），下方双列磁贴直达 **媒体创作 / 任务中心（带运行计数）/ AI 翻译 / 历史 / 收藏 / 统计**（不引入桌宠与流程画布）。
  4. **我的**：内嵌 `ProfilePage(embedded = true)` 主体（头像昵称编辑 + 备份提醒卡 + 常用模式快切如 IM/经典、输入模式 + 直达「设置」卡片）；保留 `Screen.Profile` 独立路由向后兼容。
- **宽屏双栏兼容**：依托 `app/src/main/java/app/androidrik/rikkahub/ui/pages/home/HomePane.kt` 与 `ListDetailSceneStrategy`，4 个 Tab 全部运行于 `listPane`，切换页签不销毁右侧已展开的 `detailPane` 会话。

### 3.3 统一空间转场契约（`SpaceReturnTransition`）

- **经典模式**：中心圆环双击 → 调用 `onOpenDrawer()`，触发既有 `ChatScalingDrawer`（主页以左缘为轴缩至 95% + 22dp 圆角）。
- **IM 模式（单栏）**：在 `app/src/main/java/app/androidrik/rikkahub/AppNavHost.kt` 的 `Screen.Chat` IM 分支接入缩放转场——进聊 `scaleIn(0.94f) + fadeIn`，退回主页/双击中心圆环 `scaleOut(0.92f) + fadeOut` 配合主页 `0.96f → 1f` 迎出，并与预测性返回手势对齐。
- **IM 模式（宽屏双栏）**：中心圆环双击不 pop 右侧详情页（避免右侧变成空占位），改为收起键盘并在左侧列表高亮定位当前会话。
- **性能与降级**：纯 `graphicsLayer` scale/alpha 合成（不抓硬件位图截图，规避硬件位图坑族）；`LocalMotionTokens.current.standardMs == 0` 时退化为无动画瞬切。

### 3.4 验证要点

- 经典抽屉 4 动作栏与助手身份卡在 1.0× / 1.6× 字号下不折行、不溢裁，`ChatDrawerNavigationTest` 同步覆盖全部 10 个目的地可达；
- IM 4 Tab 切换保持列表滚动位置与 `HomeVM` 状态，宽屏双栏切换页签不冲掉右侧会话；
- 缩放转场在 `ReduceMotion = true` 下瞬切、在 6 套 `AppSkin`（含浅色/深色/玻璃/AMOLED）下无底色露缝。

---

## 4. 设置与助手详情 IA 减负（Yuihub 3.0 归拢 + 超长文件拆解）

### 4.1 统一「外观中枢页」`SettingAppearancePage`（消除外观撕裂 3 页）——已实施并经 IA-RoundA 校准

> 本节已按 **2026-12-31 当前代码** 重写（原 2026-12-25 规划数值与页名见 git 历史）。

外观中枢页 `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingAppearancePage.kt` 与路由 `Screen.SettingAppearance` 已落地。在现行设置首页 `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPage.kt` 中，它作为「对话与个性化」组第 1 行（锚点 `home.appearance`）进入；设置首页现行结构为 **4 组 17 行**（对话与个性化 4 行 / 模型与生成 4 行 / 记忆与能力 4 行 / 系统与数据 5 行），顶部为内联实时搜索。

- **顶部主卡**：颜色模式 `SegmentedPill`（跟随系统 / 浅色 / 深色，`appearance_hub.color_mode`）+ 实时迷你外观预览条（皮肤名、气泡不透明度/显隐、`uiScale` 百分比）。
- **4 个正交子页**（均为 canonical 路由，`legacyAliasRoutes` 不含它们）：
  1. **主题与配色**（`Screen.SettingTheme` → `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingThemePage.kt`）：保留动态色/AMOLED/自定义主题/角色覆写；巨石页已拆解，`SettingThemePage.kt` 现 **417 行**（原 1263 行，<550 目标达成）。
  2. **皮肤与消息外观**（`Screen.SettingAppearanceMessage` → `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingAppearanceMessagePage.kt`）：承接 `AppSkin` 皮肤、聊天外观预设、消息显示、头像框/思考链方案、用量显示；现 **680 行**（<800）。
  3. **字体、缩放与代码**（`Screen.SettingAppearanceTypography` → `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingAppearanceTypographyPage.kt`）：承接自定义字体与 CJK / Latin 字体分设、`uiScale`、代码/终端字号、HTML/代码渲染与导出方案；现 **851 行**，已在 `scripts/longfile_decisions.json` 登记 `split` 裁决（IA-RoundA B6）。
  4. **玻璃、模糊与主壳模式**（`Screen.SettingAppearanceInteraction` → `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingAppearanceInteractionPage.kt`）：**只保留** `SettingUiGlassSection`（玻璃/模糊、浮动胶囊 `interaction.chat_input_pill` 及 `ui_glass` 高级折叠内的图标淡出、玻璃主题、顶栏模糊、页面玻璃主题）与「主壳模式」卡（`interaction.shell_mode`，经典抽屉 / IM 工作台 `SegmentedPill`）。**输入交互模式（`STANDARD / HUB_RING`）已不在本页**——IA-RoundA B3-3A 将其迁入「聊天与输入」（`Screen.SettingPreferencesGeneral`，标题资源 `setting_chat_input_title`）的 `chat.input_mode_shell` 折叠（条目 `chat.input_interaction_mode`，同折叠内还有条件出现的 `chat.hub_ring_double_tap` 与带主壳模式 chip 的跳转行 `chat.im_mode_link` 反向跳到本页）。因此 `IM_MODE_PREFERENCE` 不再以 Switch 在两页重复挂载，本页只保留 `SegmentedPill` 主壳入口；搜索「输入交互模式」由 `ChatInputPageSpec` 直接展开 `chat.input_mode_shell` 定位到 `chat.input_interaction_mode`（本页 `interactionPageSpec` 也只声明玻璃与 `interaction.shell_mode` 条目）。
- **「偏好设置」索引页已实体化为「应用与系统」，不再是 5 行/7 行索引**（IA-RoundA B3-3E）：`app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesPage.kt`（281 行）保留宿主路由 `Screen.SettingPreferences` 不变，页标题改为「应用与系统」（`setting_system_page_title`），内容为：
  - 未折叠「隐私与安全」：应用锁组（`AppLockSettingGroup`）与导出脱敏开关 `system.export_redact`；
  - 同级折叠「通知与后台保活」（`system.notification_keepalive`）：合并原通知设置与后台保活，折叠头带通知/保活状态摘要；
  - 「语言与应用标识」组：`system.language_link`（跳 `Screen.SettingPreferencesLanguage` 并带语言包名 chip）与跳 `Screen.SettingPreferencesAppIdentity` 的入口行。
  网络与「聊天与输入」不再经该中间页绕行：设置首页「系统与数据」组直挂「网络」（`home.network` → `Screen.SettingPreferencesNetwork`），「聊天与输入」直挂 `home.chat_input`。
- **旧路由兼容全部保留**（`app/src/main/java/app/androidrik/rikkahub/AppNavHost.kt` 实测）：`Screen.SettingPreferencesTheme` 直接渲染 `SettingThemePage()`；`Screen.SettingPreferencesUI` 渲染薄壳 `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesUIPage.kt`（14 行，直接调用 `SettingAppearancePage(vm)`，旧折叠意图由 `LegacyRevealRouteMap` 在源头解析，不在兼容页 `peekRoute`）；`Screen.SettingPreferencesNotification` 直接渲染 `SettingPreferencesPage` 并传 `initialFoldId` / `initialAnchorId` 在页内本地滚动定位，不做二次跳转；`Screen.SettingPreferencesLanguage` / `Screen.SettingPreferencesAppIdentity` / `Screen.SettingPreferencesNetwork` 独立子页路由也均保留。

### 4.2 设置首页内联实时搜索与入口去重（搜索部分已于 IA-RoundA B5 切流）

- **内联实时搜索**：`app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPage.kt` 顶部为 `rememberTextFieldState` 实时搜索（严守 IME 宿主与单向状态流），输入即原地展示顶层页面与具体设置项结果，点击直达强类型落点、按需切 Tab/展开折叠并滚动高亮具体行（1200ms），清空或返回即恢复原 4 组入口。独立路由 `Screen.SettingGlobalSearch` 保留向后兼容，页面在 `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingGlobalSearchPage.kt`。
- **唯一目录 `SettingSearchCatalog`，不再有第二套手抄索引**：早期手抄 `SettingSearchIndex`（`SettingSearchIndex.kt`）已于 IA-RoundA B5（commit `d046eb792e`）删除。现行唯一目录 `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingSearchCatalog.kt` 的 `canonicalSettingPageSpecs` 汇总 **20 个 `SettingPageSpec`**（覆盖外观中枢 4 子页、聊天与输入、模型与生成、记忆与整理、应用与系统、工具与自动化等），经 `buildSettingSearchCatalogEntries` 纯聚合出 245 条 `SettingSearchEntry`（`section` 为 null，面包屑只显页面名），并按 `settings.taskCenterEnabled` 过滤任务中心条目；两处搜索 UI（首页内联 + 独立搜索页）共用 `SettingSearchCatalog.entriesFor(...)`。每个条目的落点是强类型 `SettingDestination(route, tab, foldId, anchorId, fallbackAnchorId)`（定义在 `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingDestination.kt`），配合 token `StateFlow` 总线 `SettingSearchReveal` 与页面执行器 `rememberSettingRevealHost` 完成切 Tab、展开手风琴折叠、`bringIntoView` 滚动与原生 `ListItem.colors` 高亮（详见 [设置搜索现行设计](design-settings-search.md)）。
- **旧代理路由禁入索引**：`legacyAliasRoutes`（`SettingSpeech` / `SettingStorage` / `SettingPreferencesUI` / `SettingPreferencesNotification` / `SettingMemoryTrigger` / `SettingPreferencesTheme`）严禁出现在 `PageSpec.route` 或任何 `item.target.route` 中，兼容跳转与旧折叠意图统一经 `LegacyRevealRouteMap` 归一。
- **完整性守护测试**：`app/src/test/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingSearchIndexIntegrityTest.kt` 断言 20 个 PageSpec、20 条唯一路由、`validateSettingCatalogSpecs` 零错误且不含 legacy 路由；`app/src/test/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingSearchMigrationGateTest.kt` 配合 `app/src/test/java/app/androidrik/rikkahub/ui/pages/setting/search/LegacySearchMigrationMap.kt` 核验旧手抄 198 条记录精确划分为 193 条映射（落到 168 个目标项、15 组 `mergeWhitelist` 合并白名单）与 5 条退役记录，且全部 198 条的 keywords（含退役 5 条经 `retiredKeywordSink` 汇入承接真行的别名）零丢失，保证输入交互模式、会话权限说明及所有迁移项搜索召回不回退。
- **扩展页与任务中心边界**：`SettingPage.kt` 在「记忆与能力」组保留任务中心/定时任务入口（`home.task_or_schedule`，按 `taskCenterEnabled` 跳 `Screen.TaskCenter` 或 `Screen.SettingScheduledTasks`）；`app/src/main/java/app/androidrik/rikkahub/ui/pages/extensions/ExtensionsPage.kt` 标题已正名为「工具与自动化」，承载工具自动化与扩展目录能力。

### 4.3 助手详情页轻量化与状态透明化（B4-4A 已撤高级折叠，改三组九可见入口）

`app/src/main/java/app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantDetailPage.kt` 现行结构（IA-RoundA B4-4A，commit `8135382033`）：**保留全部 9 条子页路由，撤除原 `advancedGroup` 高级折叠**，改为 **3 个普通 `CardGroup`（全部默认展开、恒可见，非折叠）× 每组 3 个入口 = 3×3 九可见入口**：

- **人设与生成**（`assistant_detail_group_persona_gen`）：
  - **基础与模型**（`assistant_detail_entry_basic_title` → `Screen.AssistantBasic`）：chip 显示自定义模型名（缺省「跟随全局」并弱化强调），副文案在工作区非空时附工作区名；
  - **提示词与模板**（`assistant_detail_entry_prompt_title` → `Screen.AssistantPrompt`）：chip 显示提示词字数；
  - **自定义请求**（`assistant_page_tab_request` → `Screen.AssistantRequest`）：chip 显示请求覆写项计数。
- **记忆与上下文**（`assistant_detail_group_memory_context`）：
  - **记忆**（`assistant_page_tab_memory` → `Screen.AssistantMemory`）：chip 显示「共享/独立」记忆模式或「已关闭」；
  - **注入与扩展**（`assistant_detail_entry_injections_title` → `Screen.AssistantInjections`）：chip 显示扩展绑定计数；
  - **知识库**（`assistant_page_tab_knowledge_base` → `Screen.AssistantKnowledgeBase`）：chip 显示绑定知识库数。
- **工具与权限**（`assistant_detail_group_tools_perm`）：
  - **本地工具与审批**（`assistant_detail_entry_local_tool_title` → `Screen.AssistantLocalTool`）：chip 显示本地工具「已开 n 项」；
  - **MCP**（`assistant_page_tab_mcp` → `Screen.AssistantMcp`）：chip 显示已选 MCP 数；
  - **生图工具**（`assistant_detail_entry_image_title` → `Screen.AssistantImage`）：chip 显示单次上限/超时参数，开启审批时显示「需审批」并强调。

- **头部直改**：`AssistantHeader` 中点击 `UIAvatar` 直接更换头像（`vm.updateAvatar`），点击名称弹出 `AssistantRenameDialog` 单行改名框（`rememberTextFieldState` 本地持有编辑态，`AppOutlinedTextField(state = ...)`，确认时一次性 `vm.updateName` 写回，不在输入过程中回写），无需为改名/换头像跳入子页。
- **不点进即可读的摘要**：9 个入口全部带 `CardGroupValueChip` 实时摘要与随 `AppSkin` 色调（`AssistantIconTone`）自适应的轻彩色图标，不存在收起高级组后只显示「共 N 项」而藏住记忆/扩展入口的问题。
- **作用域互链提示**：页底显示说明（`assistant_detail_scope_note`）：「此处设置该助手的默认模板；已在单条对话中覆写的项目保持会话自己的值。」与配置盒会话覆写形成闭环。

### 4.4 超长文件治理表与重构四原则（行数为 2026-12-31 实测）

| 文件 | 现行行数 | 治理状态与目标 | 约束纪律 |
|---|---:|---|---|
| `app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatPage.kt` | 2404 | 仍超标；本轮 B4/B5 新增能力均落伴生文件，本页仅薄接线 | 新 Sheet/控制台逻辑一律落独立伴生文件 |
| `app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatDrawer.kt` | 1110 | 仍超标（<1179 原基线）；继续向抽屉伴生组件收口 | 顶卡/底栏收口进伴生文件 |
| `app/src/main/java/app/androidrik/rikkahub/ui/components/ai/ChatInput.kt` | 896 | 已从 1073 降至 896，仍 ≥800，B6 台账登记 `split` | `HUB_RING` 独立 `app/src/main/java/app/androidrik/rikkahub/ui/components/ai/ChatHubRingBar.kt`；`TextFieldState` 常驻宿主不动 |
| `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingThemePage.kt` | 417 | **已达标（<550，脱离超标清单）** | characterization test 先行 → 纯搬运独立提交 |
| `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesUIPage.kt` | 14 | **已达标（14 行薄兼容壳，原 1338 行巨石已拆解归入 4 子页）** | 纯搬运 → IA 调整，兼容壳不做路由猜测 |

---

## 5. 五期路线图、验收矩阵、风险登记与决策日志

### 5.1 五期解耦路线图（每期独立验收、可单独回滚）

| 阶段 | 交付范围 | DB / 风险 | 独立回滚策略 |
|---|---|---|---|
| **Phase 1：统一控制内核** | `SessionOverrides` JSON + `permission_mode`（DB `91 → 92`）；`resolveEffectiveSessionConfig`；`ChatConfigSheet` 真会话覆写（恢复默认 / 同步助手）；权限三档 + 降档终止；`ChatRuntimeConsoleSheet`（后台作业 / 子代理 / 请求构成） | DB `91 → 92` / 中 | 新列默认 `null` / `guarded`，继承行为与现行 100% 等价 |
| **Phase 2：中心圆环 `HUB_RING`** | `ChatInputInteractionMode` 枚举；`ChatHubRingBar` + `HubRingGestureReducer` + 3 扇区辐射菜单（配置 / 滑入录语音 / 运行态）；原地松手停留点击态；`/plan` `/guarded` `/full` `/tasks`；TalkBack 5 动作 | 无 / 中 | 默认 `STANDARD`，现行 `ChatInputActionRow` 物理隔离零改动 |
| **Phase 3：双主壳与空间转场** | 经典抽屉 `DrawerAssistantCard` + 单行快捷 + 4 格 `DrawerActionBar`；IM 主页 4 Tab 轻工作台（对话 / 助手 / 工作台 / 我的）+ 宽屏双栏兼容；`SpaceReturnTransition` 缩放转场 | 无 / 低-中 | 保留 `Screen.Profile` 与既有双模式开关；缩放转场独立 metadata 可降级 |
| **Phase 4：设置与助手 IA 减负** | characterization test 先行 → 纯搬运拆解 `SettingThemePage`（1263 → <550）与 `SettingPreferencesUIPage`（1338 → 4 子页）→ 上线 `SettingAppearancePage` + `SettingPage` 内联搜索 + `AssistantDetailPage` 头部直改与 `CardGroupValueChip` 摘要 | 无 / 低 | 全部旧路由（`SettingPreferencesTheme` / `SettingPreferencesUI` / `SettingGlobalSearch`）保留重定向 |
| **Phase 5：收口验收与归档** | 三语本地化（`en` / `zh` / `zh-rTW`）补齐；全量单测 + 静态审计五件套；真机全矩阵验收并输出 `docs/design/verification/` 验收报告 | 无 / 极低 | — |

### 5.2 统一验收门禁（每期收尾必过）

- **构建与测试**：`:app:compileDebugKotlin`、对应 JVM 单测 + Room 迁移测试、`:app:generateDebugI18nBaseline`（零重复 string key）。
- **静态审计五件套**：
  - `python scripts/audit_ime_trap.py`（`A=0, A'=0, D=0`）+ `python -B scripts/test_audit_ime_trap.py`
  - `python scripts/audit_app_skin.py`（零新增豁免）
  - `python scripts/audit_hardcoded_zh.py`（零新增生产硬编码中文）
  - `python scripts/audit_longfile.py`（零新增 >800 行；Phase 4 净减 ≥2 个超标巨石页）
  - `python scripts/audit_docs_status.py --strict`（`L=0, N=0`，新增路径均已标注）
- **真机验收矩阵（6 项核心）**：
  1. 会话覆写隔离同助手其他会话，且「恢复默认 / 同步助手」均按预期生效；
  2. 权限降档立即中止在跑生成，空会话锁档，升档仅弹一次确认；
  3. `HUB_RING` 三手势 + 原地松手停留态 + 连续中文 IME 注入不丢字、不丢焦点；
  4. 双击中心圆环缩放回主页 / 抽屉（含 `ReduceMotion` 瞬切）；
  5. 1.0× / 1.6× 字号 × 6 套 `AppSkin`（含浅/深/AMOLED/玻璃）下双壳无折行与底色露缝，宽屏双栏切 4 Tab 不冲掉右侧会话；
  6. 外观中枢 4 子页与设置首页内联搜索直达高亮锚定。

### 5.3 关键风险与缓解

| 风险 | 影响 | 缓解措施 |
|---|---|---|
| `HUB_RING` 双击等待（220ms）致单点附件延迟体感 | 高频传图觉慢 | 仅等待最小双击窗，并提供「关闭双击以 0ms 即时点按」选项 |
| 长按滑选单手误放触发错误项或静默消失 | 操作挫败感 | 扇区显图标 + 短标签 + 触觉反馈；原地未滑松手转为停留点击态；滑回圆心取消 |
| 会话覆写与 `ChatConfigSheet` 历史心智冲突 | 用户不知改的是本会话还是助手 | 配置盒顶条显式区分「本会话已覆写」与「恢复默认 / 同步助手」，助手详情页底补互链说明 |
| 拆解 1263 / 1338 行设置页引入导航或搜索断链 | 搜索失效 / 回退错乱 | 严守先 characterization test + 纯搬运独立提交；`SettingSearchIndexIntegrityTest` 钉死路由与锚点 |
| 许可合规边界（MineChat 闭源 AGPL 衍生） | 法律风险 | **严格零代码移植、零文案照搬**，仅在设计层吸收形态与交互语义 |

### 5.4 决策日志（Decision Log）

| # | 裁决项 | 备选方案 | 选定原因 |
|---|---|---|---|
| **D1** | **总体策略：分层融合、双模式共存** | 单一导航收编 / 只改局部 | 保护老用户经典模式与刚落地的 IM 双阶段成果，同时把 Yuihub 减法与 MineChat 控制面各安其位 |
| **D2** | **内核解耦架构（方案 A）** | 原位叠加（方案 B）/ 重度重构（方案 C） | 避免 4 布尔开关组合爆炸与超长文件失控，支持 5 期独立交付与回滚 |
| **D3** | **真会话覆写走单 JSON 列 `session_overrides` + 独立 `permission_mode`** | Yuihub 式 6 独立 DB 列 | 避免反复升库与 6 处 DAO 逐列护栏；`permission_mode` 需被无头任务/查询直读故单列保留 |
| **D4** | **输入栏 `HUB_RING` 走独立枚举与伴生文件** | 继续叠加 `chatInputHubRing` 布尔 | 现行 `STANDARD` 物理隔离零回归，且 `ChatInput.kt`（898 行）不膨胀 |
| **D5** | **MineChat 中心胶囊演化为中心圆环 + 原地松手转点击态** | 照搬盲操胶囊 / 仅传统按钮 | 融合本仓既有上下文进度环心智，一环三用；显式标签 + 停留点击态消除盲操门槛 |
| **D6** | **经典抽屉换 `DrawerAssistantCard` + 4 格 `DrawerActionBar`** | 保留用户头卡 + 无字底栏 | 高频信息（「跟谁聊」）前置，自解释底栏无须长按猜图标，且释放约 100dp 会话列表高度 |
| **D7** | **IM 主页扩为 4 Tab 轻工作台（对话 / 助手 / 工作台 / 我的）** | 维持 2 Tab / 照搬 MineChat 桌宠 | 解放被藏在头像二级页的创作与任务中心，同时恪守 YAGNI 不引入桌宠与流程画布 |
| **D8** | **新建统一 `SettingAppearancePage` + 首页内联搜索 + 助手头直改** | 保留分散 3 页 / 独立搜索页 | 一次根治外观撕裂与设置跳页开销，顺带把 1263 / 1338 行巨石拆回 800 行红线以内 |

### 5.5 实施提交与验收回填

| 阶段 | 提交号 | 关键验收结论 |
|---|---|---|
| **设计稿** | `e291bad1e3` | 第五轮融合方案落盘 |
| **Phase 1：统一控制内核** | `2e70d947fc` | DB `91 → 92`、`EffectiveSessionConfig`、权限三档与 `ChatRuntimeConsoleSheet` 落地（641 suites / 5008 tests） |
| **Phase 2：中心圆环 `HUB_RING`** | `c9453f4ea0` | `ChatInputInteractionMode`、`ChatHubRingBar`、`HubRingGestureReducer` 与斜杠命令落地（642 suites / 5017 tests） |
| **Phase 3：双主壳与空间转场** | `11339f7cb0` | 经典抽屉顶卡/底栏、IM 4 Tab 轻工作台与 `SpaceReturnTransition` 落地（643 suites / 5020 tests） |
| **Phase 4：设置与助手 IA 减负** | `92a29c7cb7` | `SettingAppearancePage` 四子页、内联搜索、助手详情直改与两巨石拆解（644 suites / 5025 tests，长文件 `59 → 57`） |
| **Phase 5：收口验收与归档** | 工作区待提交 | 三语 100% 齐平（`5326 / 5326 / 5326`）、静态审计全过、真机同包隔离宿主 **`16/16` 全通过**（`Time: 31.783s`，详见[验收报告](../verification/ui-round5-yuihub-minechat-synthesis-2026-12-25.md)） |
