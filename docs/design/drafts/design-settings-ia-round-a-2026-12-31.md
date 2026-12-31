# 设置分级与适度整合（第一轮）：呈现层减负、全设置面统一与搜索索引清债规划

> **日期**：2026-12-31
> **状态**：**已实施并通过验收（2026-12-31，本地 commit，未 push）**。用户已明确授权按批次实施与本地分批 git commit；`git push` 与任何文档外部提交/发布均未执行。验收记录见文末 §13。
> **本轮边界**：只做**呈现层重排、分级、适度归拢与全局设置搜索清债**；不改字段、默认值、持久化结构、写回目标与继承优先级，不撤底层开关能力，不删旧执行分支。
> **相关文档**：[AGENTS.md](../../../AGENTS.md) · [设置搜索原设计](../completed/design-settings-search.md) · [会话配置盒方案](design-chat-config-consolidation.md) · [UI 第五轮方案](design-ui-round5-yuihub-minechat-synthesis.md) · [第三轮 IA 历史快照](../verification/ia-inventory-round3.md)

---

## 0. 理解锁定、非目标与显式假设

### 0.1 为什么做

本仓前几轮“设置 IA 减负”主要减少了**页面长度与入口撕裂**（外观中枢、摘要 chip、巨石页拆分），没有减少**用户要做的决定数**。同时，内部护栏/预算旋钮、形态回滚开关、跨作用域混合写入和手工维护的搜索索引不断叠加，造成“普通用户面对一屏开关无所适从，开发者自己也理不清”。

典型代码实证（行号仅作撰写时参考，后续以符号与结构定位；下列 928 行 / 27 Switch / 133 字段 / 4 处 `advancedGroup` 等数字均为 **2026-12-31 定稿前基线实测值**，实施后现值与结构见文末 §13）：

- [SettingPreferencesGeneralPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesGeneralPage.kt) 达 928 行、含 **27 处 `Switch` 调用**，把输入、滚动、动画、裁剪、长文本、音量键与重试、纯净请求、生成行为、Phone Use 速度、工具预算、应用锁、保活、护栏、后台任务混在“常规”一页。护栏代码注释直接写明“把此前写死的护栏/预算常量暴露为设置项”。
- **同一个 `RetrySetting` 被拆成两处、中间隔着“纯净请求”**：重试总开关/延迟/半截草稿在一个组，`GenerationBehaviorSettings`（首段等待、流中等待、每轮自动续写上限）改的也是 `settings.retrySetting`，却被放到后面的“生成行为”卡。
- **同一偏好重复挂载**：`IM_MODE_PREFERENCE` 同时以 Switch 出现在常规页与 [SettingAppearanceInteractionPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingAppearanceInteractionPage.kt) 的主壳模式 Pill 两处。
- **助手目录把核心能力藏进“高级”**：[AssistantDetailPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantDetailPage.kt) 的 `advancedGroup` 收起时 `hint` 缺省，`CardGroup` 默认只显示“共 N 项”（见 [CardGroup.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ui/CardGroup.kt)），把“记忆”和“扩展管理”链接藏住。
- **字段规模**：`Settings` 共 133 个字段（含 `@Transient init`，持久化 132 个、其中 `Boolean` 持久字段 30 个），`DisplaySetting` 99 个字段（51 个 `Boolean`，含一次性提示标记与待迁移旧布尔），`Assistant` 66 个字段（20 个 `Boolean`）。定义见 [Settings.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/datastore/Settings.kt)。
- **半个废弃的“开发者开关”残骸**：`developerMode` 字段与 DataStore 编解码存在，但全仓生产 Kotlin 没有任何运行时/UI 消费者。
- **折叠组件不能嵌套**：`CardGroup` 的可见性过滤只有一个顺序扫描的 `hiding` 布尔，内层折叠头会改写外层隐藏状态；全局 `ui/pages/setting` 业务代码当前只有 4 处 `advancedGroup(...)` 调用。

### 0.2 本轮范围与非目标（硬边界）

**做**：

1. 全设置面呈现层分级整合：全局设置树、提供商/模型等配置表单、助手详情及其全部子页、聊天内会话配置盒与经典回退面板/输入栏设置入口，外加全局设置内联搜索与独立全局设置搜索。
2. 手工搜索索引清债：修幽灵条目、错 Tab、页面顶部落点与旧代理重复索引；让条目落点可验证、由同文件清单驱动生成。
3. 文案与代码注释诚实纠偏：使作用域标签、提示文案和 KDoc 与真实写回目标一致，但**不改真实写回**。

**不做（全部留到下一轮另议）**：

- 撤下或删除底层开关能力、减少开关总类数（仅允许消除同一底层偏好的**重复界面挂载**，并保留可达的非 Switch 跳转行）。
- 改默认值、把底层多个布尔字段合并成新枚举、用自动策略收编内部参数、修改继承优先级。
- 删除旧执行分支、清理持久化字段（如清理 `developerMode` 残骸需另行走迁移流程）、改 Room Schema、改备份结构。
- 新建“开发者模式总开关”或全 App 统一的“高级设置大杂院”、强制新手引导、重做 IM/经典主壳导航结构。

### 0.3 双标尺与显式假设

- **首要受众（A1）**：不想读新手引导的普通聊天用户优先；酒馆、Agent、参数党的高级能力完整保留且可精准找到。
- **量化目标（A2）**：
  - 决策单元计数：一个 Switch、一个选择器、一组耦合参数表单各算 1；标题、纯说明、只读摘要、目录摘要链接行不算；禁止把 10 个开关塞进同一 `item {}` 刷数字。
  - 一级设置任务页未折叠主区目标 **4–6 个决策单元，常规上限 8 个**。
  - 寻路：常用核心项从设置首页 **≤2 次点击直接可见**（第 1 击到目标页、第 2 击展开同级折叠均符合）；全量设置项从设置首页浏览到达 **≤3 次点击**；提示词编辑文本框路径为“首页 1 + 展开折叠 1 + 点提示词行打开 Sheet 1 = 3 击”。
  - 折叠外可见性：折叠 `hint` 永远显示当前配置摘要，偏离默认的折叠有轻量标识；敏感值只显示“已配置/未配置”或数量。
- **非功能约束（A3，按审计脚本真实行为校准）**：
  - 兼容：旧 `Screen` 路由、DataStore key、备份导入导出与可移植清洗、`SettingsJsonMigrator`、WebSettingsDto 契约不变；`SettingsFieldGuardTest` 等现有守护测试全部通过。
  - 性能：约 200 条量级索引继续预解析并缓存，击键只跑 `searchPrepared`，不重扫 UI 树；滚动定位稳定且不被顶/底栏遮挡。
  - 隐私安全：搜索 `keywords` 与摘要只写常量/状态描述，绝不包含 Key、Token、密码、Header 值、提示词正文或用户自定义文本。
  - 顺序契约：提示词拼装顺序、上下文装配顺序、工具批次顺序、DataStore 迁移/编码顺序、`session_overrides` 解析顺序不变，以顺序断言钉死。

---

## 1. 四级分级标尺与通用呈现规则

### 1.1 四个分级轴（内部设计标尺，界面不显示 P0/P1）

| 分级轴 | 规则 | 落点 |
|---|---|---|
| 优先级 | 核心：首次必配或高频即时；常用调节：偶尔改但有明确默认值；高级微调：阈值/兼容/协议细节；风险诊断：放宽保护、不可逆清理、排障记录 | 核心进主区未折叠；常用调节进同页次级组（可见值）；高级微调进同级高级折叠并带当前值 `hint`；风险诊断在任务页深处折叠或专门诊断区，绝不进首页未折叠区 |
| 任务域 | 按“用户想完成什么事”归类，不按代码写在哪个文件归类 | 决定条目去哪个任务页，消灭“常规/连接”杂物抽屉 |
| 作用域 | 全局默认 / 助手模板 / 会话覆写 / 仅本会话字段 / 单次运行态 | 徽标与文案如实标注，不改写回目标 |
| 控件形态 | 独立二元即时状态用 Switch；已是枚举用 Pill；动作跳转不伪装成状态；同一偏好不重复放两个 Switch | 不改字段类型；纯视觉重复挂载合并为一个主控件 + 原处非 Switch 摘要跳转行 |

### 1.2 折叠与状态记忆

- **只用同级并列折叠，不嵌套**：不触发 `CardGroup` 单 `hiding` 扫描缺陷。
- **单开手风琴**：页面本地 `rememberSaveable` 持有 `activeFold: String?`（或 `foldId` 常量），打开一个自动收起兄弟折叠；映射到现有 `advancedGroup(expanded = activeFold == id, onToggle = { open -> activeFold = if (open) id else null }, ...)`，无需改 `CardGroup` 支持嵌套。
- 不写 DataStore：从详情返回上一页栈时现场保留；全新进入默认全收起；搜索 reveal 不受默认收起影响。
- 所有设置折叠使用包装组件 `settingAdvancedGroup`，其 `hint: String` **非空必填**，杜绝退化成“共 N 项”。

### 1.3 统一作用域标签与四类存储区分（聊天面板同样适用）

| 徽标枚举 `SettingScopeKind` | 中文展示 | 对应真实存储 | 顶部“恢复助手默认 / 同步写回助手”是否处理 |
|---|---|---|---|
| `INHERITED` | 继承助手默认 | `session_overrides` 对应字段为 `null`（未覆写） | 该项本来就是继承态 |
| `SESSION_OVERRIDE` | 本会话已覆写 | `session_overrides`（仅 5 组：联网搜索、思考档位/预设、本地工具、MCP、技能，见 [SessionControl.kt](../../../app/src/main/java/app/androidrik/rikkahub/data/model/SessionControl.kt)） | **是**（横幅只处理这 5 组） |
| `SESSION_LOCAL` | 仅本会话 | `Conversation` 自身字段：`permissionMode`、`memoryDisabled`、`workspaceCwd`、`customSystemPrompt`、`goal`、`modeInjectionIds/lorebookIds`（允许会话注入时）、订阅 `upstreamConfig.builtInSearch` | **否**（文案绝不暗示横幅能重置它） |
| `ASSISTANT` | 助手级 | `assistant` 字段：工作区绑定、快捷消息绑定、预设整组开关、未允许会话注入时的注入绑定、助手本地工具默认等 | **否**（影响该助手其他未覆写会话） |
| `GLOBAL` | 全局 | `Settings` / `DisplaySetting` 全局字段（如 `selectSearchService` 改 `searchServiceSelected`） | **否**（影响全 App） |
| `MODEL_BUILTIN_GLOBAL` | 全局（模型内置） | 非订阅 `BuiltInSearchSwitch` 直接修改 `settings.providers` 中的 `Model.tools`（[SearchPicker.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ai/SearchPicker.kt)） | **否**（改的是全局模型内置工具挂载） |

事实核实说明：`hasBuiltInSearch(provider)` 检查的是 `BuiltInTools.Search in tools`（[Model.kt](../../../ai/src/main/java/app/androidrik/ai/provider/Model.kt)），即模型内置搜索工具是否已挂载在 `model.tools` 中，**不是纯静态能力常量**。非订阅开关写全局 `Model.tools`，订阅开关经 `setBuiltInSearch` 写 `conversation.upstreamConfig.builtInSearch`（[ChatVM.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatVM.kt)）。

---

## 2. 全局设置信息架构与跨页归宿

### 2.1 设置首页目标结构：4 组、17 行带摘要入口

[SettingPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPage.kt) 现有 18 行链接中混杂纯中转页（偏好设置）、实现概念入口（MCP 挂在“连接与数据”）、可合并入口（日志、共享记忆、Web）。目标如下（`Screen` 名指现有路由，除特别说明外均不变）：

| 分组 | 首页入口（宿主路由） | 行尾摘要 chip 规则 |
|---|---|---|
| **对话与个性化** | 外观与个性化（`SettingAppearance`）<br>聊天与输入（`SettingPreferencesGeneral` 正名）<br>个人资料（保留原弹层入口与资料 Sheet）<br>助手（`Assistant`） | 皮肤名<br>回车发送 / 回车换行<br>昵称<br>助手数量 |
| **模型与生成** | 模型与生成（`SettingModels` 正名，原根标签“默认模型”同步对齐）<br>提供商（`SettingProvider`）<br>联网搜索（`SettingSearch`）<br>媒体与语音（`SettingMedia`） | 当前聊天模型名（复用紧凑模型名格式化）<br>已启用 n 家<br>当前搜索服务名<br>已配置服务数 |
| **记忆与能力** | 记忆与整理（**唯一新增全局路由** `Screen.SettingMemory`）<br>知识库（`SettingKnowledgeBase`）<br>工具与自动化（扩充现有 `Extensions`）<br>任务与定时（沿用当前按 `taskCenterEnabled` 指向任务中心或定时任务的逻辑） | 当前触发方式或提取开关状态<br>沿用现有摘要，不新造重查询<br>MCP/技能/插件计数摘要<br>入口当前状态 |
| **系统与数据** | 网络与远程访问（`SettingPreferencesNetwork` 扩充）<br>应用与系统（原纯链接页 `SettingPreferences` 改造为实体设置页）<br>数据备份（`Backup`）<br>存储与缓存（`SettingFiles`）<br>关于与诊断（`SettingAbout` 扩充，吸收原根目录“请求日志”行） | 直连 / 代理已配置<br>应用锁开/关 · 通知摘要<br>自动快照 / 提醒 / 手动（原摘要逻辑）<br>文件数与体积（原计算逻辑）<br>版本号 |

**首页顶部状态卡收敛**：

- `settings.isNotConfigured()`：保留 `ProviderConfigWarningCard` 在顶部完整显示（首次配置阻断项），配好后自然消失。
- `localNetworkPermission` 与 `notificationPermission` 缺失提示（当前在 [SettingPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPage.kt) 各自一整张卡）：合并为一个默认收起的**「系统权限提醒」**同级折叠，`hint` 列出缺失权限名；内部复用原权限状态与原授权跳转回调，不改权限申请逻辑。从系统设置授权返回后仍按现有生命周期机制刷新并消失。
- 皮肤 Hero / `FeatureShortcut` 逻辑保持原样。

### 2.2 原常规页 `SettingPreferencesGeneralPage` 拆解（新页名“聊天与输入”）

宿主路由继续用 `Screen.SettingPreferencesGeneral`，可见标题改为“聊天与输入”。

- **未折叠主区（5 个决策单元）**：回车发送、会话配置盒、自动滚动（现有三态 Pill）、消息跳转器、粘贴长文本为文件。
  - `messageJumperOnLeft` 位置子项就近放在跳转器组内（保留原条件显示逻辑）；文案从名词“消息导航按钮位置”改为谓词**“消息跳转器靠左显示”**（改现有 key 的三语文案，不改 key 与字段）。
  - “会话配置盒”在 `chatInputInteractionMode == HUB_RING` 时追加提示：**“中心圆环模式始终启用配置面板，切回标准输入后按此开关生效”**。实际生效条件在 [ChatPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatPage.kt) 与 [FilesPicker.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ai/FilesPicker.kt) 中均为 `chatInputConfigBox || HUB_RING`，本轮不改逻辑。
- **同级折叠 1「阅读、附件与浏览细节」**：跳过图片编辑、长文本阈值（跟随父开关显示）、音量键翻页及滚动比例、启动时新建对话；`hint` 显示当前值摘要。
- **同级折叠 2「输入模式与外壳」**：
  - `chatInputInteractionMode`（标准输入 / 中心圆环）从 [SettingUiGlassSection.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/components/SettingUiGlassSection.kt) 的玻璃折叠迁入此处；圆环专属参数（如双击等现有项）随同一宿主就近放。
  - 主壳模式（经典/IM）唯一主编辑控件保留在 `SettingAppearanceInteraction` 的现有 Pill；本处只放一行**非 Switch 摘要跳转行**“主壳模式：经典 / IM ›”，消除常规页对 `IM_MODE_PREFERENCE` 的重复 Switch 挂载。
  - 设置首页“聊天与输入”的行尾摘要与内部折叠搜索落点同步更新。

**原常规页其余项去向**（全部保持原字段与原回调）：

| 原项 | 新归宿 |
|---|---|
| 生成时动效、App 图标风格加载指示器、生成触觉反馈 | 外观与个性化对应子页（消息外观 / 显示细节）同级折叠 |
| 失败重试全组（开关/延迟/保留半截/半截后重试/半截字数）+ `GenerationBehaviorSettings`（首段等待/流中等待/续写上限）+ 纯净请求（含保留工具子项） | **模型与生成 →「重试、超时与请求兼容」同级折叠**，把拆成两处的同一个 `RetrySetting` 合回一组 |
| 循环护栏开关/灵敏度/成功与失败阈值、规则提醒/灵敏度、工具 schema 压缩、`ToolContextBudgetSettingsCard` | **工具与自动化 →「工具预算与护栏」同级折叠** |
| `mcpDynamicSchemaLoading`、`nativeDeferredToolLoading`（含 `deferredToolScopes` 选择）——原在 [SettingMcpPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingMcpPage.kt) 顶部 | 迁入上述**「工具加载策略」同级折叠**（与工具预算护栏相邻分区）；MCP 页只留一行非 Switch 摘要跳转“工具加载策略 ›”，其余 6 处属于具体服务器/工具/证书的开关留在 MCP 上下文不动 |
| `enableToolAutoApproval`（原在模型页顶部） | **工具与自动化 →「工具审批」区**（附原隐私/注入风险说明），它是工具权限策略而非模型选择参数 |
| 子代理并发、后台任务时长、任务中心开关、按 run 隔离通知、动态并发门控、取消终止 shell、后台任务完成后自动处理、定时任务无头执行 | **工具与自动化 →「后台任务与自动化运行」同级折叠** |
| Phone Use 速度档 + Phone Use 单轮步数上限 | 合并进「后台任务与自动化运行」内相邻的 Phone Use 子区（保留 `PhoneUseManager.isSupported` 条件） |
| 后台保活组 | **应用与系统 →「通知与后台保活」同级折叠**（与原通知页 3 个通知开关团聚；保留 ON_RESUME 权限状态刷新与授权跳转） |
| 应用锁组 | **应用与系统**未折叠主区「隐私与安全」核心组 |

### 2.3 「应用与系统」（原 `SettingPreferences` 实体化）

[SettingPreferencesPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesPage.kt) 目前只是 5 条跳转链接加搜索按钮的中转页。改造为单一实体页“应用与系统”（旧 `Screen.SettingPreferences` 路由不变）：

- **未折叠主区**：「隐私与安全」组放应用锁组，以及从字体页迁入的 `exportRedactEnabled`（导出与 Web 凭据脱敏开关，原逻辑在 [SettingAppearanceTypographyPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingAppearanceTypographyPage.kt)，安全语义不应混在字体/模型名显示里）。
- **同级折叠「通知与后台保活」**：原通知页（`SettingPreferencesNotificationPage.kt`，实施时已并入本页并删除独立页面文件）的通知开关、悬浮窗与权限提示行 + 从常规页迁入的后台保活组（均承载于 [SettingPreferencesPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesPage.kt)）。
- **未折叠摘要链接小组「语言与应用标识」**：语言行（chip 当前语言包名 → 原 `SettingPreferencesLanguage` 页）与应用标识行（→ 原 `SettingPreferencesAppIdentity` 页）。语言包导入/导出等复杂表单保留在原页，不内嵌。
- 旧 `Screen.SettingPreferencesNotification` 路由在 `AppNavHost` 中保留，直接渲染“应用与系统”页并传入初始展开折叠 `通知与后台保活` 与滚动锚点，不做 `LaunchedEffect` 二次跳转。
- 字体页「导出显示」组移除 `exportRedactEnabled` 后只保留提供商/模型名等纯排版项（移出与移入同提交）。

### 2.4 「模型与生成」（`Screen.SettingModels`）单页手风琴

原 [SettingModelPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingModelPage.kt) 有底部“模型 / 提示词”双 Tab `HorizontalPager`（无对应独立 `Screen` 提示词路由）。本轮去掉底部 Tab 切换器，改为一个常驻 `Column + verticalScroll + imePadding`（主页无内联长文本输入；提示词编辑继续走原 `ModalBottomSheet`）。`PromptSettingsPage` 当前 Lazy item 内没有输入框（输入框在 Sheet 内），本身不违规，真正问题是**提示词与对应模型分处两个 Tab**。

新结构：

- **未折叠主区**：
  - 「核心模型」3 项：聊天模型、默认备用模型、快速模型。把原先“每项独立一张 `CardGroup` 加外置大段描述”的样式收敛为同组紧凑行（行标题 + 当前模型名/回落说明副标题 + 清除或箭头），选择器 Sheet 与 `onSelect/onClear` 回调不变。
  - 「上下文与压缩」核心组：自动压缩开关（保留原 `autoCompressEnabled` 写回与说明）；核心触发阈值等参数可紧邻条件展示或放进压缩折叠，不重复挂载。
- **同级单开折叠（每个折叠内聚“该任务的模型 + 提示词 + 专属参数”，折叠头 `hint` 显示当前模型/开关与提示词默认状态）**：
  1. **「标题生成」**：自动生成标题开关、标题模型、标题提示词行。
  2. **「聊天建议」**：启用聊天建议开关、建议模型、建议提示词行（保留关态隐藏选择器逻辑或统一就近组内条件展示，条件判断不变）。
  3. **「翻译」**：翻译模型、翻译推理强度（原在提示词 Tab 的 `translateThinkingBudget` 移回翻译旁边）、翻译提示词行。
  4. **「OCR 识别」**：OCR 模型、OCR 后端选择、DeepSeek OCR 参数（含识别模式、版面坐标、Provider/BaseUrl/页数上限等现有 Sheet 编辑项与**原有隐私与计费提示**）、OCR 提示词行。
  5. **「压缩与上下文窗口细节」**：压缩模型、保留比例/摘要目标 Token、上下文图片数、默认上下文窗口覆盖 + **底部的不可逆「删除已压缩的历史」**（保留二次确认、红色风险提示与全部安全守卫，绝不放入首页或未折叠主区）。
  6. **「重试、超时与请求兼容」**：从常规页搬入的合并 `RetrySetting` 与纯净请求组。
- **提示词行统一压缩样式**：每个任务的提示词一行，标题用任务名（如“标题提示词”“翻译提示词”），行尾 chip 只显示 **“默认” / “已修改”**（纯比较 `promptValue == defaultPrompt`），点击仍打开原 `PromptSettingItem` 的 `ModalBottomSheet` 编辑器；原 `rememberPersistedTextFieldState` 本地权威、去抖写出、重置先同步本地态再落盘的逻辑原封不动。
- **模型卡片大小 4 个滑杆**（模型选择弹窗/管理页/添加弹窗/提供商列表卡片大小）移到**外观与个性化 → 字体与缩放页的「列表与卡片密度」同级折叠**（同一提交内从模型页移出、在外观页移入）。
- 页内两个原折叠搜索标识 `MODEL_CONTEXT_LENGTH_OVERRIDE` 与 `MODEL_OCR_BACKEND` 通过旧 ID 别名映射继续可用，并升级为新 foldId/anchor 解析。

### 2.5 「记忆与整理」（唯一新增全局路由 `Screen.SettingMemory`）

- 新增 `data object SettingMemory : Screen` 并注册 `AppNavHost`（只加应用内导航路由，**不新增 Gradle 模块**，故无需改 `AGENTS.md` 的 Module Structure）。
- 页面收纳从 `SettingModels` 迁出的全部**全局记忆策略**：记忆注入预算、`MemoryConsolidationBudgetSettingsCard`（沿用其已有预设/高级数字输入组织）、对话后记忆归纳（开关、归纳模型、复用 Prompt Cache 等）、做梦模型与整理推理强度、整理触发方式区（把原 `SettingMemoryTriggerPage` 的触发内容纯抽取成 section 挂入此页）。
- 记忆整理的整理提示词与做梦模型/预算放在同一任务组或紧邻的同级折叠里，不再散落在提示词 Tab。
- 页面内放一张指向 `SharedMemories`（共享记忆库）的带摘要入口卡；“知识库”保留首页独立入口（直接管理知识库列表），不把两种对象硬揉进一个中转 hub。
- 旧路由 `Screen.SettingMemoryTrigger` 保留在 `AppNavHost`，直接渲染新的记忆页并定位/展开触发方式段。
- 助手记忆页原有的“整理触发方式”跳转行改指新 canonical `Screen.SettingMemory` 的触发段锚点（两者渲染同一页内容，只是更新导航落点）。

### 2.6 「工具与自动化」（复用并扩充 `Screen.Extensions`）

原 [ExtensionsPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/extensions/ExtensionsPage.kt) 是扩展目录，首页另有“MCP”与“常规”里的护栏/后台预算。目标：

- **未折叠「能力目录」**（带值摘要链接行，不是开关墙）：MCP 服务器（`SettingMcp`，chip 已启用 n/已选状态按全局口径）、技能（`Skills`）、工作区（`Workspaces`）、提示词与世界书（保留现有 `Prompts` 入口；`Worldbooks` 与 `Prompts` 实际共用 `PromptPage(initialWorldbooks = true)`，若原目录没有世界书直达行，可在同一目录组补一条带摘要链接到现有 `Screen.Worldbooks` 路由——属纯导航入口补齐，不改页面功能）、快捷消息（`QuickMessages`）、子代理预设（`SubagentPresets`）、插件（`Plugins`）。原 `taskCenterEnabled` 为 false 时的旧 Agent 列表兼容行逻辑保留。
- **同级折叠区**（收纳 2.2 表所列迁入项）：「工具加载与 Schema 策略」「工具预算与护栏」「工具审批」（含自动审批开关与原风险说明）「后台任务与自动化运行」（含 Phone Use 子区）。所有折叠默认收起并带当前值 `hint`；首页从“工具与自动化”点 1 次进本页，再点 1 次展开折叠即见控件。
- 页内保留任务中心/定时任务的交叉链接行，遵循已有“任务中心唯一主入口在首页、旧列表仅在回滚态可见”的原则，不重复挂同类主入口。

### 2.7 网络与远程访问、关于与诊断

- **网络与远程访问**（`Screen.SettingPreferencesNetwork`，原 [SettingPreferencesNetworkPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesNetworkPage.kt)）：主区保留全局代理、HTTP/1.1、User-Agent（注意 TextField 宿主与本地权威写出规则不变）；页面底部放“远程访问（Web 服务）”带摘要跳转行（显示运行中端口或已停止）指向原 `SettingWeb` 页，以及局域网权限相关状态/入口链接（承接首页权限提醒的上下文语义）。`Screen.SettingWeb` 路由与页面本体保留。
- **关于与诊断**（[SettingAboutPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingAboutPage.kt)）：增加正常可见的**「诊断与日志」**分组：
  - 「请求与日志记录」行 → `Screen.Log`（chip 显示记录开关状态摘要；日志文件记录 `logToFileEnabled` 与请求记录 `recordRequestsEnabled` 开关保留在 `LogPage` 内不动，从首页到此开关 2 击）。
  - 「调试工具」行 → `Screen.Debug`（原仅在关于页**长按版本号**才可进的彩蛋路由，现提供正常可见入口；长按手势保留兼容）。
  - 版本、系统信息、GitHub、License 行与彩蛋动效保持不变。

### 2.8 旧路由兼容与搜索禁入规则

- **旧 `Screen` 全部保留**在 `Screen.kt` 与 `AppNavHost.kt`（含 Nav3 返回栈序列化兼容），兼容方式统一为：**在旧 `entry` 中直接渲染 canonical 目标 Composable 并传初始 Tab/折叠/分区参数**，不用 `LaunchedEffect` 再 `navigate` 一次。
- `SettingPreferencesTheme` 继续直接渲染 `SettingThemePage`；`SettingPreferencesUI` 不再依赖 `peekRoute` 猜目标页——旧 reveal 请求在请求源头就由 `LegacyRevealRouteMap` 转成 canonical 路由，`Screen.SettingPreferencesUI` 普通进入时落 `SettingAppearance` 中枢（保留 `UI_GLASS`、`UI_CODE_DISPLAY` 旧常量别名映射，兼容直接调用旧 API 的代码直至清尾）。
- 搜索条目的 `target.route` **严禁**使用 `legacyAliasRoutes`（如 `SettingSpeech`、`SettingStorage`、`SettingPreferencesUI`、`SettingPreferencesNotification`、`SettingMemoryTrigger` 等兼容路由），统一用 canonical 路由加显式 Tab/fold 参数。

---

## 3. 助手详情子树设计（全子页路由保留）

### 3.1 助手详情首页：3 组 × 3 个可见摘要入口

去掉 [AssistantDetailPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantDetailPage.kt) 里隐藏“扩展管理/记忆”链接的“高级”折叠，9 个入口直接可见（路由参数与目标全部不变）：

| 分组 | 入口（现有路由） | 行尾摘要 chip 修正 |
|---|---|---|
| **人设与生成** | 基础与模型（`AssistantBasic(id)`）<br>提示词与模板（`AssistantPrompt(id)`）<br>自定义请求（`AssistantRequest(id)`） | 模型名或“跟随全局”<br>提示词字数或正则数（简短一项）<br>自定义项 n 项（`requestOverrideCount`） |
| **记忆与上下文** | 记忆（`AssistantMemory(id)`）<br>注入与扩展（`AssistantInjections(id)`，原“扩展管理”标题正名）<br>知识库（`AssistantKnowledgeBase(id)`） | **关闭时显示“已关闭”**（不再用含糊的“无”）；开启时显示“全局共享”/“本助手独立”<br>已绑定 n 项<br>已绑定 n 个 |
| **工具与权限** | 本地工具与审批（`AssistantLocalTool(id)`）<br>MCP（`AssistantMcp(id)`）<br>生图工具（`AssistantImage(id)`） | **固定“已开 n 项”**（不再被 `workspaceName` 顶掉；工作区名移到“基础与模型”副标题或工作区折叠摘要）<br>“已选 n 个”（区分全局启用与助手勾选）<br>限额摘要，开启审批时标明“需审批” |

页底说明改为：**“此处设置该助手的默认模板；已在单条对话中覆写的项目保持会话自己的值。”**（不加无上下文目标的“跳当前会话”按钮。）

### 3.2 助手各子页内部分组（不改 TextField 宿主拓扑）

含 TextField 的子页保持原 `Column + verticalScroll + imePadding` 或原 `ModalBottomSheet` 编辑结构；绝不把输入框搬进新的 Lazy item。折叠全部使用同级 `settingAdvancedGroup` 与单开手风琴；Switch 行不叠同值 chip；非默认摘要放折叠 `hint`。

| 子页 | 未折叠主区 | 同级折叠 / 次级组（`hint` 带当前值） |
|---|---|---|
| **基础 `AssistantBasicPage`**（原 716 行混杂身份/工作区/采样/卡片/背景） | 「模型与回复」4 个决策单元：聊天模型、流式输出、思考预算、温度（保留原“启用自定义开关 + 滑杆”结构） | ①「备用模型与生成上限」：备用模型、Top P（含原开关）、上下文消息限制、最大 Token 数。<br>②「名称、标签与工作区」：名称输入（副文案注明顶部可直接改名）、标签、默认工作区绑定。<br>③「外观与背景」：使用助手头像、渐变背景 + 背景透明度（保留原条件）。<br>④「卡片与可视化呈现」：HTML/SVG 卡片模式四档 Pill、可视化卡片引导三档 Pill（两者已有“跟随全局”，作为分层正面范例保留） |
| **提示词 `AssistantPromptPage`**（[文件](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantPromptPage.kt)） | 原系统提示词主编辑区与状态摘要 | ①「允许单会话自定义」：`allowConversationSystemPrompt` 与 `allowConversationPromptInjection` 两个开关，说明它们控制聊天面板是否提供对应入口；注入开关注明“关闭后单会话注入暂停生效并回落助手绑定，已保存的单会话选择不会被删除”（与 `ExtensionSelector` 的 `useConversationInjections` 一致）。<br>②「消息与系统模板」：用户消息模板、系统消息模板（原 `{{ message }}` 缺失警告与预览不动）。<br>③「开场白与角色卡字段」：预设聊天消息、备用开场白替换、卡片字段排序与开关；“用这些字段重新生成系统提示词”单独放折叠底部覆盖动作区，与持久开关视觉分开。<br>④「正则转换规则」：原正则列表与新增入口；`hint` 显示“启用 x / 共 y 条”。 |
| **记忆 `AssistantMemoryPage` 与 `AssistantFileMemoryContent`** | 保留“浏览记忆 / 管理与设置”既有切换与 `memoryId/storeId` 参数语义；在管理与设置放「记忆与写入审批」：`enableMemory`、`useGlobalMemory`（副文案解释跨助手共享 vs 本助手独立）、创建审批、修改审批（标“助手级”） | ①「自动整理（做梦）」：整理开关、允许调整类型、整理范围、全局触发方式跳转行（标“全局：当前模式”，跳 `SettingMemory` 触发段）。<br>②「历史参考与时间提醒」：参考历史聊天记录、时间提醒与间隔。<br>**一次性动作独立分组**：“固化记忆”“整理一下”放“立即执行（一次性动作）”标题下，使用按钮/动作样式，不与 Switch 混排。`FileMemorySwitch` 增加可选 `scopeHint` 参数（默认 `null`），审批开关靠齐标“助手级”。 |
| **本地工具 `AssistantLocalToolPage`**（[文件](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantLocalToolPage.kt)）——**先分作用域，再分用途** | 页首静态说明：“助手工具”只改当前助手，“设备级共享设置”对本机所有助手生效。未折叠放 4 个最直观的轻工具：时间信息、日历、剪贴板、询问用户 | 同级折叠，`hint` 统一“已开 x/y”（审批组显示“未启用 / 已启用 · 审批 n/3”）：<br>①「表达、脚本与屏幕」：TTS、JavaScript 引擎、图表显示、屏幕时间。<br>②「计划与目标连跑」：`TodoPlan`、`Goal`。<br>③「AI 管理定时任务」：`taskManageEnabled` + 创建/修改/删除审批 3 开关（保留 `enabled = taskManageEnabled`）。<br>④「手机操控（此助手）」：Phone Use 工具开关、`phoneUseApproval`、服务未开启红字警告（均保持助手级写回与系统版本判断）。<br>⑤ **独立分组「设备级手机操控设置（所有助手共用）」**（同级折叠，默认收起，`hint` 显示目标模式与黑名单数）：把 `PhoneUseTargetModeSelector`、`PhoneUseExperimentSetting()`、`phoneUseIntentEnabled` Switch、被禁应用入口移入。将它们的渲染移出当前助手 `phoneUseEnabled` 条件——只改可见条件，写 `DisplaySetting` 的回调原封不动，并加醒目标识。 |
| **其余子页** | 对象列表不强塞进折叠 | **自定义请求**（[AssistantRequestPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantRequestPage.kt)）：去掉光秃秃的分隔线，改为带计数摘要的两个标题组「自定义 Headers」「自定义 Body」，页首标“助手级 · 随请求发送”，摘要只显数量不显值。<br>**生图**：主区“生图模型”，次级组“生图审批 + 张数/超时限额”，统一标“助手级”。<br>**MCP / 知识库**：保留紧贴对象的勾选控件，补页首“此助手的默认绑定”与 `已选 n / 共 m`。<br>**助手扩展管理**：给共享 `ExtensionSelector` 传只读展示参数 `scopeContext = ASSISTANT_TEMPLATE`（可选参数，默认不影响其他调用方），Tab 横幅统一显示助手级范围。 |

---

## 4. 聊天面板、输入栏、圆环与群聊设计

### 4.1 配置盒根页与子页调整（不改回调）

- **顶部覆写横幅**（`SessionOverrideActionBanner`）：标题、按钮与现有确认逻辑不动，修改 `session_control_override_banner_desc` 三语文本，明确写清：
  > “仅包含搜索、思考、本地工具、MCP、技能这 5 类覆写；权限模式、记忆开关、目录等单会话设置不受影响。”
- 底部生效字符串 `session_control_scope_note` 改为四类存储图例简述。已确认 Kotlin 无引用的旧字符串 `chat_config_sheet_scope_note` 与 `_v2` 不做顺手删除，保持提交聚焦；文档与注释统一以新图例为准。
- **生成组**：
  - 外部搜索 Switch（写 `session_overrides.enableWebSearch`）：按 `effectiveConfig.webSearchSource` 显示 `INHERITED` 或 `SESSION_OVERRIDE`。
  - 订阅内置搜索 Switch（写 `conversation.upstreamConfig.builtInSearch`）：显示 `SESSION_LOCAL`（“仅本会话”）。
  - 非订阅内置搜索 Switch（内部直接写全局 `Model.tools`）：显示 `MODEL_BUILTIN_GLOBAL`（“全局（模型内置）”），副标题补“会修改此模型在所有会话中的内置搜索工具”；**不再用 `setting_model_page_chat_model`（“聊天模型”）充当来源标签**。
  - 思考档位行保留 `ReasoningInlinePicker` 与现有 override 来源徽标（统一用 `INHERITED` / `SESSION_OVERRIDE`）。
- **会话组**：
  - 权限模式卡加“仅本会话”标识；空会话锁档、群聊锁档、降档终止在跑生成的现有规则与说明不改。
  - “本对话不使用记忆”保留原 `memoryDisabled` 反向布尔与 Switch（不翻转字段），副文案注明“开启后仅本对话停用记忆；不受顶部‘恢复助手默认’影响”。
  - **两列 Tile 重排顺序**：前排放设定编辑入口（会话系统提示、目标——保留“已设置”角标），后放一次性动作（定时任务、压缩上下文、固化记忆、提示词预览）。所有 `ConfigTileSpec` 的回调不变。
- **环境折叠头**：当前 `CollapsibleHeader` 没传 `hint`，补上摘要，如 `工作区：xxx / 未绑定 · MCP n · 扩展 m`，有 MCP/技能会话覆写时再标“已覆写”。工具折叠头已有 `n/8` 与来源提示，保留并对齐词汇。
- **子页修正说明文案与作用域横幅（不加二层 Sheet，沿用当前 Sheet 内子视图切换）**：
  - **Search（[SearchPicker.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ai/SearchPicker.kt)）**：开关写会话覆写，但 `onUpdateSearchService` 调 `vm.selectSearchService` 直接改全局 `searchServiceSelected`（[ChatVM.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatVM.kt)）。在服务选择列表上方加标题与说明：**“选择默认搜索服务（全局生效）——会更改所有会话默认使用的搜索服务”**；搜索开关上方标“本会话开关”。所有调用方共享此真实提示。
  - **MCP**：顶部标“已选服务器写入本会话覆写，可通过面板顶部横幅恢复”（对应现有 `onUpdateMcpServers` 拦截）。
  - **Extensions（[ExtensionSelector.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ui/ExtensionSelector.kt)）**：保留内部 4 Tab，新增可选参数 `scopeBanner: (@Composable (ExtensionTab) -> Unit)? = null`（默认 `null` 不影响其他调用方）。`ChatConfigSheet` 按当前 Tab 传入动态横幅：
    - 快捷消息：**助手级**（改 `assistant.quickMessageIds`）。
    - 模式注入：允许会话注入时显示**“条目勾选：仅本会话；预设整组开关：助手级”**（对应代码中条目走 `onUpdateConversation`、预设组开关固定走 `assistant.promptPresetIds`）；不允许会话注入时整条标**助手级**。
    - 世界书：按 `useConversationInjections` 动态标“仅本会话”或“助手级”。
    - 技能：按 `enabledSkillsSource` 标“继承助手默认 / 本会话已覆写”（走 `session_overrides.enabledSkills`）。
  - **Workspace（[ChatWorkspaceSection.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatWorkspaceSection.kt)）**：磁贴加“助手级”标识；选择页顶部显眼说明**“更换工作区会修改此助手的默认绑定（影响该助手的其他会话），并清空本会话已单独设置的目录”**（对应 `applyWorkspaceSelection` 中 `onUpdateAssistant` 并清 `workspaceCwd` 的真实逻辑）。CWD 页标“仅本会话”。

### 4.2 经典附件面板、圆环与群聊可达矩阵

**不改** [ChatInputSlotPolicy.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ai/ChatInputSlotPolicy.kt) 的槽位计算规则，也不改 [ChatInput.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ai/ChatInput.kt) 中 `ChatComposerActionBar` 的分支渲染；只在文案/注释批次把过时注释更新为当前真实分支（注释原写“关盒 = 回到 pre-box”，需补充前提“标准输入模式；圆环走 `ChatHubRingBar` 与 `configBox || HUB_RING`”）。

- **经典面板 `FilesPicker`**：在 B1 先把 `!pureAttachmentsOnly` 内的现有配置行原样抽成 `ClassicPanelConfigRows`（P 类原位调用）；B4 再在同一份列表内加分组小标题并重排顺序：
  - 「会话与环境」：工作区行、工作区 CWD（移到工作区正下方相邻）、原 `Row` 的 MCP + 定时任务双格组合（不拆改原双格权重）、扩展行。
  - 「对话与动作」：会话系统提示（原条件）、会话目标（原条件）、压缩上下文、提示词预览。
  - 顶部 6 个内容附件按钮、所有条件守卫与全部回调保持不变。
- **群聊两个配置 Sheet 消歧**：`GroupChatControls` 的滑杆按钮打开 `showGroupConfigSheet`，而圆环 `onOpenConfig` 在群聊下打开 `showGroupCapabilities`（[ChatPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatPage.kt)）。将两者的标题与 `contentDescription` 改为明确不同的名字（补三语 key 或复用准确现有 key）：**“群聊发言与规则”** 与 **“群聊能力与扩展”**，并在各自页底注明另一入口管什么；回调不变。
- **全组合可达矩阵测试**：穷举 `(输入模式 STANDARD / HUB_RING) × (chatInputConfigBox 开/关) × (单聊 / 群聊)`，叠加思考支持、助手开记忆、有工作区、有 MCP、允许会话系统提示、非空会话等维度：
  1. **行为快照断言**：现有槽位纯函数与回调行为符合基线。
  2. **可达性底线断言**：每个现有设置/动作入口至少出现在一个正常可见容器里（输入栏、圆环面板、`ChatConfigSheet`、群聊两个 Sheet 或 `+` 面板）。
  3. **唯一条件性 B 类修复**：只有矩阵证明“群聊 + 圆环”下因 `pureAttachmentsOnly` 第一支未排除群聊而隐藏的行在群聊 Sheet 也找不到入口时，才在**独立 `fix` 提交**中修正 `pureAttachmentsOnly` 显示条件（与注释“群聊下保持原样”对齐）。若矩阵证明已全覆盖，则一行不改。

### 4.3 盒入口非默认小圆点与状态读数分工（独立 B 类提交）

- 现状：[ChatInput.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ai/ChatInput.kt) 通过 `settings.getCurrentAssistant()` 读取外层传入的 `effectiveSettings`（已投影 `effectiveAssistant`），所以输入栏拿到的 reasoning/MCP 是合并会话覆写后的有效值；但旁边的 `showConfigDot` 由 `hasConfigOverrides` 计算，把“继承助手默认开搜索/思考”或“模型已挂载内置搜索工具”也算成圆点亮起，违背其 KDoc“只认会话级改动、避免恒亮”的本意（[ChatInputSlotPolicy.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ai/ChatInputSlotPolicy.kt)）。
- 分工明确：
  - 旁边已有的 `configSummary` 文字胶囊 = **当前生效配置读数**（搜索开、非 AUTO 思考/预设、隐身记忆、MCP 数等当前有效状态）。
  - 小圆点 `showConfigDot` = **本会话是否存在偏离助手默认的自定义**。
- 用参数语义不会传错的新函数替换旧签名：
  `hasSessionConfigDeviations(hasSessionOverrides: Boolean, memoryDisabled: Boolean, permissionModeDeviated: Boolean): Boolean = hasSessionOverrides || memoryDisabled || permissionModeDeviated`
  三个参数直接取 `effectiveSessionConfig.hasAnyOverride`、`conversation.memoryDisabled`、`permissionModeDeviated`。不再拼入 `enableSearch`、`assistant.reasoningLevel` 或 `builtInSearch` 挂载状态。因为改变了指示器显示逻辑，放在**独立 `fix(chat)` 提交**中并同步重写对应真值表测试。

---

## 5. 共享展示原语（组件层最小改动）

### 5.1 `SettingScopeBadge(kind: SettingScopeKind)`

- 非点击 `Surface` + `Text(labelSmall)`，圆角走 `appSkinRoundedShape`，颜色用 `MaterialTheme.colorScheme` 的低强调角色（`surfaceVariant` / `secondaryContainer`），**不用 `FilterChip`**（避免读屏播报成可切换控件）。
- 单行省略，放在 `supportingContent` 的 `Column`/`Row` 内；徽标只说“改谁”，不重复 Switch 的“开/关”状态。
- 字符串优先复用现有三语 key（`session_control_source_inherited`、`session_control_source_override`、`chat_config_sheet_scope_assistant` 等），新增少量缺失 key 时同步补齐 `values`、`values-zh`、`values-zh-rTW`。

### 5.2 `CardGroupScope.settingAdvancedGroup(...)` 与 `CardGroup` 两处小增强

- 包装现有 `advancedGroup`，参数 `title`、`hint: String`（非空必填）、`foldId: String`、`expanded`、`onToggle`、`highlighted` 默认 `false`、`content`。
- 对 [CardGroup.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ui/CardGroup.kt) 仅做两处默认兼容的小增强：
  1. 折叠头副标题 `Text` 增加 `maxLines = 1, overflow = TextOverflow.Ellipsis`。
  2. 折叠头 `ListItem` 增加本地化展开/收起 `stateDescription`，让 TalkBack 读出展开状态（箭头 `contentDescription` 仍为 `null`，避免重复）。
- 如确实需要在折叠头挂锚点，可给 `advancedGroup` 增加可选参数 `headModifier: Modifier = Modifier`（默认 `Modifier` 不破坏现有调用方）；兜底锚点优先放在未折叠父行或页首未折叠行上。

### 5.3 锚点与原生行高亮（替代自绘 overlay）

不采用在卡片外自绘矩形的 overlay（连续卡片中间行的圆角裁剪难对齐），改用 `CardGroup.item` 已有的 `colors: ListItemColors?` 通道：

- `Modifier.settingAnchor(anchorId: String)`：通过 `CompositionLocal` 拿到页面 `SettingAnchorRegistry`，内部 `remember(anchorId) { BringIntoViewRequester() }`，`DisposableEffect` 注册/注销，`.bringIntoViewRequester(requester)` 挂载；**不画额外图层、不污染 `testTag` 或读屏文本**。
- `@Composable settingAnchorColors(anchorId: String): ListItemColors?`：当该 `anchorId` 属于当前活动高亮请求时，返回与折叠头高亮一致的 `ListItemDefaults.colors(containerColor = primaryContainer.copy(alpha = 0.35f))`（颜色过渡沿用 `MaterialTheme.motionScheme` 或 `LocalMotionTokens` 规范，动效令牌不跨模块引用应用私有常量）；否则返回 `null`（走行原有 `colors`）。
- 高亮持续 1200ms（复用现有高亮时长常量），到期只复位对应请求的高亮状态；Compose 测试用 `mainClock.advanceTimeBy` 虚拟时钟验证。
- 兜底锚点与主锚点都指向真实 `CardGroup.item` 行；页面顶部兜底锚点放第一个未折叠 `CardGroup` 的首行。折叠内目标高亮时不高亮折叠头，避免双块同时变色。

### 5.4 纯函数摘要构建器与非默认小圆点

- 沿用 [ChatInputSlotPolicy.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/components/ai/ChatInputSlotPolicy.kt) 中 `ChatConfigSummary` 的成功模式：composable 先把本地化标签通过参数传给纯 Kotlin 函数，纯函数返回 `tokens: List<String>` 与 `overflowCount: Int`，并提供 `format(separator)`；**构建器内部不调用 `stringResource`、不依赖 `Context`**，可直接写 JVM 单测。
- 折叠 hint 最多 3 个短 token，超出用 `+k`；`hint` 永远给出当前值线索，不只写“已自定义”。
- 折叠标题旁可放一个 6dp 小圆点（仅 `hasNonDefault == true` 时显示）：表示“里面有偏离默认的改动”。读屏附加“含已修改项”描述或并入状态描述。
- **非默认基线显式传入**：禁止拿 `Settings()` 当默认基线（如 `chatModelId = Uuid.random()` 每次构造都变）。模型 ID 显示模型名或回落说明（“跟随快速模型”“跟随当前对话模型”）；提示词比各自 `DEFAULT_*_PROMPT` 常量；带“跟随全局”语义的枚举用其 `FOLLOW_GLOBAL` 值判断。
- **敏感值保护**：Key、密码、Token、Secret、代理密码、自定义 Header 值在 hint/chip/keywords 中一律只显示“已配置/未配置”或数量；提示词只显示“默认/已修改”，不截正文片段。

### 5.5 触控、无障碍与场景快捷入口

- **Switch 标题谓词化**：检查所有 Boolean 行，标题满足“打开时这句话成立”。如 `messageJumperOnLeft` 改“消息跳转器靠左显示”。只改文案资源文本，不改 key、字段、回调。
- **触控目标 ≥48dp**：`ChatConfigSheet` 的 `CollapsibleHeader` 当前 `.clickable(...).padding(horizontal = 8.dp, vertical = 4.dp)` 高度仅约 28dp；加入 `minimumInteractiveComponentSize()`（或把 `heightIn(min = 48.dp)` 放在 `clickable` 之前使整块高度可点）。`CardGroup` 折叠头为 M3 `ListItem`，测试中统一断言。
- **全局设置唯一主入口 vs 场景快捷入口**：全局设置树内同一偏好只保留一个主编辑控件，其余为带值跳转行。`ProfilePage`（IM“我的”页）的快速模式切换属于明确的场景快捷入口，保留与全局设置同步读写同一字段，只统一文案术语。

---

## 6. 搜索清债与精准定位架构

### 6.1 现状病灶与幽灵审计结果

[SettingSearchMatcher.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingSearchMatcher.kt) 顶部 KDoc 还写“v1 只跳到页面，不滚动……逐页接锚点收益不抵成本”，中途又打了 5 个 `advancedSection` 补丁（[SettingSearchReveal.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingSearchReveal.kt)）。当前 `SettingSearchIndex` 有 198 个 `entry(...)` 块、1359 行，并存在：

1. **3 个幽灵条目**（只读交叉核对：标题字符串在所有其他生产 Kotlin 文件中引用数为 0）：
   - `setting_retry_auto_continue_title` → `Screen.SettingPreferencesGeneral`（代码中亦无 `retryAutoContinue`）。
   - `setting_skin_section_title` → `Screen.SettingAppearanceMessage`。
   - `setting_files_page_clean_title` → `Screen.SettingFiles`。
2. **条件子项无兜底**：如 `paste_long_text_threshold_title`（仅父开关开启才组合）被当独立无锚点条目索引。
3. **测试反向绑架索引路由**：`SettingSearchIndexIntegrityTest` 要求 `Screen.SettingSpeech`、`Screen.SettingStorage` 等旧代理路由必须出现在索引 route 集合中 → 7 条语音设置继续挂旧路由靠 `initialTab = 2` 救场；S3 的 7 条索引想落 Tab 1，但 `SettingMedia` 是 `data object` 不能带 Tab，测试只认 route → 全部落到默认 Tab 0“提供商”（[SettingMediaPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingMediaPage.kt) 中 Tab 0 提供商、Tab 1 素材存储、Tab 2 语音）。
4. **38 条索引指向 `SettingPreferencesGeneral`**：目标页不消费普通锚点 → 全部落 928 行页面顶部。

### 6.2 搜索覆盖边界

**只索引两类**：

1. 修改 `Settings` 或 `DisplaySetting` 全局默认的无歧义设置行/选择器（含本次迁入新 canonical 全局页的全局项）。
2. 无参数的全局管理入口（提供商、助手列表、语言包管理、MCP 服务器管理、技能、插件、知识库、备份、存储等），且落点也是明确的列表标题锚点。

**坚决不进全局搜索**（测试守护）：

- `permission_mode_title`（延续现有测试红线）及其他 `SESSION_ONLY` 项（本对话记忆开关、CWD、会话系统提示等）、依赖打开会话的一次性动作（立即压缩、固化记忆、提示词预览等）。
- 助手实例内部开关（无无歧义 `assistantId` 目标，只索引“助手”顶层入口）。
- 参数化对象内部细节（特定提供商 Key/Header、特定 MCP 服务器表单等；全局模型分工与 OCR 全局后端等无参数项照常索引）。
- 任何从用户数据动态提取的 `keywords`（禁止把服务器 URL、Header 名、提示词、文件路径或 Key 放进索引关键词）。

### 6.3 强类型落点与条目模型

用 `target: SettingDestination` 替代 `route + advancedSection`（迁移完成后直接机械更新全部构造与测试调用方，不留永久双字段兼容层）：

```kotlin
interface SettingTabTarget {
    val index: Int // 显式声明，禁止依赖 enum ordinal 隐式顺序
}

data class SettingDestination(
    val route: Screen,                 // 仅 canonical 路由
    val tab: SettingTabTarget? = null,
    val foldId: String? = null,
    val anchorId: String,
    val fallbackAnchorId: String,
)

data class SettingItemSpec(
    val id: String,                    // 稳定业务键，如 "settings.retry.delays"
    val title: Int,                    // @StringRes
    val description: Int? = null,
    val keywords: List<String> = emptyList(), // 仅编译期常量
    val target: SettingDestination,
    val backingFields: Set<String> = emptySet(),
    val visibleWhen: (Settings) -> Boolean = { true }, // 纯函数：只决定主/兜底锚点，绝不改设置
    val parentSwitchTitle: Int? = null,
)
```

- **Tab 类型化**：`MediaTab { PROVIDERS(0), ASSET_STORAGE(1), SPEECH(2) }`、`StorageTab { FILES(0), CACHE(1) }` 等页面自己的枚举实现 `SettingTabTarget`。每个 `SettingPageSpec` 声明 `supportedTabs: Set<SettingTabTarget>` 与 `folds: Set<String>`、`sectionAnchorIds: Set<String>`，JVM 单测断言条目的 `tab`、`foldId`、锚点都属于目标 spec 声明集合。
- **`backingFields` 防重复**：普通单字段行声明控制的字段名；复合行声明其字段集合或显式独立 `id`。JVM 测试断言所有 `id` 全局唯一、非空 `backingFields` 不跨普通条目重复，杜绝同一字段换名出现两次。
- **条件子项确定性落点**：例如“文本长度阈值”，主 `anchorId` 为阈值行，`fallbackAnchorId` 为父开关行，`visibleWhen = { it.displaySetting.pasteLongTextAsFile }`，`parentSwitchTitle` 为父开关标题资源。跳转时纯读 `Settings` 决定落点：父开关关则落父行高亮，结果列表该条副标题显示“需先开启××”。**绝不自动打开父开关**。

### 6.4 清单与 UI 同源放置

- **Section 级**：每个抽取出的 section composable 与其 `SettingSectionSpec` 放在同一文件，内部定义 `foldId`、锚点常量与 `items: List<SettingItemSpec>`；composable 的 `advancedGroup` 与 `CardGroup.item` 直接引用同一份常量/锚点标识，不手抄第二遍字符串。无独立标题行的裸表单以 section 头部恒存在行作为兜底锚点。
- **Page 级**：每个 canonical 全局页声明 `SettingPageSpec(route, pageTitleRes, supportedTabs, folds, anchorIds, items)`，汇总本页各 section spec。
- **全局目录**：顶层只读 `canonicalSettingPageSpecs` 列表惰性汇总一次，生成 `SettingSearchCatalog.entries`。最终产物只有纯聚合（删除 1359 行手抄列表及临时 `entry` 适配后 <100 行）。索引最终名称统一为 `SettingSearchCatalog`，所有引用一次性更新，不留未使用的旧别名。

### 6.5 旧关键词无损迁移与幽灵清理

- 迁移期用测试台账记录“旧 `titleRes` → 新 spec `id`”映射：
  - 每条非退役旧条目的 `keywords` 并入目标新 `SettingItemSpec.keywords`（并集去重），非冗余 `description` 同步保留，确保拼音、英文、俗称零丢失。
  - 门禁测试断言：非退役旧条目 100% 映射且目标存在；每个旧条目的所有 `keywords` 都包含在新条目 `keywords` 中；多条旧记录映射到同一新条目时必须在显式合并白名单且 `backingFields` 一致。
- 退役集合初始为且仅为经审计确认的 3 个幽灵条目标题（若实施时证明某旧条目其实对应另一个已改名真行，也只把其有效 `keywords` 迁到真行，仍退役旧错路由记录）；任何新增退役必须显式改测试并写理由。
- `SettingSearchIndexIntegrityTest` 改写：删掉“`SettingSpeech` / `SettingStorage` / `SettingPreferencesUI` 等旧代理路由必须出现在索引中”的断言，改为显式 `legacyAliasRoutes: Set<Screen>` 并断言**所有索引 `target.route` 均不属于它**；保留并扩充 `sessionOnlyTitles` 黑名单测试。
- 两处搜索 UI（[SettingPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPage.kt) 内联搜索与 [SettingGlobalSearchPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingGlobalSearchPage.kt)）共用 `SettingSearchCatalog`、面包屑格式、条件提示副文案与统一函数 `openSettingSearchResult`。

### 6.6 Reveal 通道：token 化 `StateFlow`

不改任何 `Screen` 签名。新通道取代 `peekRoute` / `consumeRoute`：

```kotlin
data class SettingRevealRequest(val token: Long, val target: SettingDestination)

class SettingSearchRevealChannel {
    private val counter = AtomicLong(0)
    private val _pending = MutableStateFlow<SettingRevealRequest?>(null)
    val pending: StateFlow<SettingRevealRequest?> = _pending

    fun request(target: SettingDestination) {
        _pending.value = SettingRevealRequest(counter.incrementAndGet(), target)
    }

    fun complete(token: Long) {
        _pending.update { current -> if (current?.token == token) null else current }
    }
}
```

- 线程安全写：只通过 `MutableStateFlow` 原子更新，Compose 侧用 `collectAsStateWithLifecycle()` 读取，不在后台线程直接写 Snapshot 状态。
- 每次点击产生新 token 覆盖旧请求；目标页 `LaunchedEffect(pending?.token)` 监听，新请求自动取消旧滚动协程。
- `complete(token)` 在**滚动与高亮启动后**调用，且只清除匹配的 token：旋转中断由新组合接手完成；完成后再次旋转/返回不会重播劫持滚动；同一搜索项连点两次 token 不同，照样重新定位高亮。
- 统一入口 `openSettingSearchResult(navController, currentRoute, entry, clearInlineQuery)`：
  1. `SettingSearchReveal.request(entry.target)`。
  2. 若 `entry.target.route != currentRoute` → `navController.navigate(entry.target.route)`；若已在目标路由（典型：首页内联搜索命中首页自身用户资料折叠）→ 不再重复 push 首页，清空内联查询（`setTextAndPlaceCursorAtEnd("")` 本地权威）让结果列表收起，由当前页直接响应 reveal。
- 迁移期旧签名 `request(route, advancedSection)` 通过纯函数 `LegacyRevealRouteMap.resolve` 转成 canonical `SettingDestination`（例如 `SettingPreferencesUI + UI_GLASS` 直接映射为 `SettingAppearanceInteraction` 路由加 fold/anchor，无需 `peekRoute` 分支）；清尾时所有内部调用方切到 `target` 后删除旧重载与 `peekRoute/consumeRoute`。

### 6.7 页面执行器与六步管线

页面侧统一挂 `rememberSettingRevealHost(spec, settings, onSelectTab, onExpandFold, pageTopAnchorId)`：

- `onSelectTab` 由页面注入对 `selectedTab` 状态的**真实 setter**（如 `selectedTab.intValue = tab.index`）。**不能只改 `initialTab` 参数**：媒体页与 [SettingStorageHubPage.kt](../../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingStorageHubPage.kt) 均用 `rememberSaveable(initialTab) { mutableIntStateOf(initialTab) }`，组合后改参数不会改状态。Tab 切换用瞬切（Pager 场景用 `scrollToPage` 而非长动画）。
- `onExpandFold` 注入页面手风琴 setter；执行器归属只看 `target.route == spec.route`，因此即便页面当前由旧 `Screen` 兼容 key 渲染，也能处理指向 canonical `spec.route` 的 reveal。

执行步骤：

1. **纯校验与目标解析（无副作用）**：`route` 不等于 `spec.route` 忽略；`tab` 不在 `supportedTabs` 或 `foldId` 不在 `folds` 则走兜底；否则按 `visibleWhen(settings)` 选主锚点或兜底锚点。
2. **先切 Tab**：需要时调 `onSelectTab(tab)`，用 `withTimeoutOrNull(1500ms)` 包 `snapshotFlow` 确认 `currentTab` 已更新。
3. **再展开折叠**：需要时调 `onExpandFold(foldId)`。`CardGroup.advancedGroup` 是 `Column` 成员过滤而非 Lazy 回收，下次组合即生成成员。
4. **等锚点注册**：`snapshotFlow { registry.get(anchorId) }.first { it != null }` 外包 `withTimeoutOrNull(1500ms)`；拿到 `BringIntoViewRequester` 后再等 **2 帧**（`withFrameNanos` ×2）完成首轮布局。
5. **滚动与高亮**：`requester.bringIntoView()`（显式重抛 `CancellationException`，绝不用裸 `runCatching` 吞取消；其他异常记非 PII 警告）；设置高亮行 1200ms；调用 `complete(request.token)`。
6. **失败降级链**：
   - 主锚点超时但兜底锚点已注册 → 直接落兜底锚点高亮。
   - 仍失败或声明非法 → **立即 `complete(request.token)` 清脏请求**，尽力滚到恒存在的 `pageTopAnchorId` 行并输出一次非 PII 警告；生产不弹技术错误 Toast，测试环境通过执行器暴露的 `lastResolutionError` 让测试直接断言原因。
   - 全过程**绝不修改任何 Switch 值**。

生命周期行为表：

| 场景 | 行为 |
|---|---|
| 旋转发生在定位完成前 | 旧协程取消，token 未清，新组合接手完成定位与高亮 |
| 定位完成后再旋转或返回上一页再回来 | token 已清，尊重用户后续手动位置，不自动跳回 |
| 快速连点结果 A → B | A 协程取消，最终停 B；A 迟到的 `complete(A)` 无法清掉 B |
| 父开关关导致子项未渲染 | 直接选父行兜底锚点；前后 `Settings` 快照完全相等 |
| 进程被杀恢复页面 | 内存通道不持久化 → 正常开默认页，不崩溃、不误展开 |
| 目标靠近底栏/顶栏 | 目标页滚动内容正确应用 Scaffold `innerPadding`；测试中检查目标 bounds 与顶/底栏不交叠 |

### 6.8 缓存与匹配性能

- `SettingSearchMatcher` 的打分、AND 分词、`DEFAULT_LIMIT` 与 `searchPrepared` 逻辑不变（现有 `SettingSearchMatcherTest` 全保留），只更新过时 KDoc。
- 抽纯 JVM 助手 `SettingSearchPreparer` 缓存预解析结果，缓存键为 `(resources, entries, activeLanguagePackId + version)`。每次击键只跑 `searchPrepared`；语言包切换或资源配置变更才重新解析字符串。
- **确定性无 flaky 测试**：用计数器包装 `titleOf` / `descriptionOf`，断言同缓存键连续 50 次搜索后解析函数调用次数恒为 `条目数 × 1`，换语言键后才重新解析一次。不写墙钟毫秒断言。

### 6.9 平滑迁移与避免中间提交结果翻倍

- **B2 一次性切换全部旧 reveal 宿主**：旧通道消费方只有 5 个文件（`SettingPage`、`SettingAppearanceInteractionPage`、`SettingAppearanceTypographyPage`、`SettingModelPage`、兼容页 `SettingPreferencesUIPage`），在 B2 全部切到新通道，禁止双总线并存。旧 `SettingSearchIndex` 条目在 B2 由 helper 自动包成 `SettingDestination`（未迁移页暂时落该页页首锚点或旧 fold 别名对应的 fold）。
- **索引增量公式**：
  `当前目录 = 已迁移页面的 canonical specs 条目 + 剩余未迁移 legacy entries.filterNot { 它所属页已在已迁移集合中 }`。
  按页自动过滤旧条目，杜绝手删 1359 行列表漏一行导致结果翻倍，也保证任何中间提交搜索都可用。
- 全部页面迁移完后 `remainingLegacyEntries` 为空，在 B5 一次性删除旧列表、临时 helper 与适配器。

### 6.10 搜索测试矩阵

| 层级 | 覆盖与断言 |
|---|---|
| **JVM：目录完整性** | `id` 唯一；非空 `backingFields` 不跨条目重复；所有 `route` 不在 `legacyAliasRoutes` 且已在 `AppNavHost` 注册；`tab ∈ supportedTabs`、`foldId ∈ folds`、主/兜底锚点均在 spec 声明集合；`sessionOnlyTitles`（含 `permission_mode_title`）零命中 |
| **JVM：迁移对照（迁移期）** | 旧 198 条非退役条目 100% 映射；`keywords` 逐条包含在新条目 `keywords` 中；3 个幽灵退役集合固定，新增退役必须显式改测试说明 |
| **JVM：通道与决策纯函数** | token 覆盖、旧 token 迟到 `complete` 不清新 token、错页不消费、幂等；`visibleWhen` 两态主/兜底选择与“需先开启”提示正确且不改输入 `Settings` |
| **JVM：缓存与别名** | 缓存计数器测试；`LegacyRevealRouteMap` 无环且结果都指向合法 canonical `PageSpec` |
| **Compose `androidTest`：全条目逐一定位** | **每个 canonical `PageSpec` 一个测试，在“所有折叠初始全部收起”状态下**，对该页每条 item 在父开关全开与全关两种 `Settings` 夹具下逐个 reveal：断言实际落点 == 期望主/兜底锚点，bounds 与可见视口相交且不与顶/底栏重叠，Tab 与折叠状态正确，**reveal 前后 `Settings` 快照完全相等**。默认全折叠起步能直接抓出漏填/错填 `foldId` |
| **Compose `androidTest`：重点场景** | S3 7 条落 `MediaTab.ASSET_STORAGE`；TTS 落 `SettingMedia` 的 `SPEECH`；首页内联搜索与独立搜索页分别点击；旧 `SettingPreferencesUI`、`UI_GLASS`、`UI_CODE_DISPLAY`、`SettingMemoryTrigger`、`SettingSpeech`、`SettingStorage` 落点；模型各新折叠与提示词行点击进编辑 Sheet；首页原地 reveal 不重复压栈 |
| **Compose `androidTest`：并发与生命周期** | A→B 连点只停 B；`activityScenario.recreate()` 前/中/后行为符合生命周期表；模拟清内存通道后开默认页 |
| **人工/真机复核** | 浅色/深色与多皮肤下原生 `colors` 高亮不糊字、`ScopeBadge` 不挤压标题、读屏不重复播报、48dp 触控区达标 |

---

## 7. 防漏项总账本（`SettingOwnershipLedger`）与表征测试基线

### 7.1 所有权台账（测试源码集纯数据）

B0 建立 `SettingOwnershipLedger`，覆盖本轮迁移的所有**用户可见设置行**（不仅是 Switch，还包括滑杆、Pill、数值输入、模型选择行），每条包含：

- `ownershipKey`（稳定业务键）与 `scope`（GLOBAL / ASSISTANT / SESSION_ONLY）。
- 预期 `canonicalRoute`、预期 `foldId?`、主/兜底锚点、`backingFields`。

**显式排除并注明原因的内部字段**：一次性提示标记（`chatInputConfigBoxHintShown`、`hubRingFirstRunHintShown`）、墓碑/迁移标记（`removedBuiltInProviderIds`、`legacyDefaultAssistantMerged` 等）、强制恒真的安全不变量（`webServerJwtEnabled`，测试与 `SettingsFieldGuardTest` 已明确写死恒 true）。

**JVM 机械断言**：

1. 所有 canonical section/page spec 声明的 `ownershipKeys` 与台账 GLOBAL + ASSISTANT 集合**完全相等**（少行报丢失，多行报私增）。
2. 每个 `ownershipKey` 在所有设置 section spec 中**恰好出现一次**（唯一 canonical 宿主）。
3. `scope == GLOBAL` 中可全局搜索项出现在全局搜索 spec 中；`SESSION_ONLY` 与助手实例内部行绝不出现在全局搜索。
4. 每个条目 spec 的 `route/foldId/anchor` 与台账一致——由台账驱动搜索落点测试，搬家后不会页面改了、索引还指旧处。

### 7.2 Characterization 测试（先写、引用本规划小节号）

docstring 标注如 `SPEC IA-RoundA §2.2`：

1. **字段级写回契约**：对所有要跨页搬家的 section，用测试夹具触发回调/转换，断言改的是预期字段、走预期 store/channel（`SettingsStore.update` transform / `updateAssistantControls` / `updateSessionOverrides`），不串改兄弟字段。
2. **会话存储边界**：钉死 `SessionOverrides` 仅 5 组，`clearSessionOverrides` 不动 `permissionMode` / `memoryDisabled` / `workspaceCwd` / `customSystemPrompt` / `goal` / 注入绑定；钉住 `applyWorkspaceSelection` 写助手并清 CWD、`selectSearchService` 写全局的现状（作标签依据）。
3. **运行时顺序与持久化契约**：提示词 transformer 与工具装配顺序断言；保留 `SettingsFieldGuardTest`、`SettingsPreferencesCodecTest`、`SettingsJsonMigratorTest`、`SettingsCompatDecoderTest`、`WebSettingsDtoTest`、`SettingPhase4CharacterizationTest` 等全部现有基线测试通过。
4. **旧搜索 `keywords` 对照夹具**：固化当前 198 条索引的 `titleRes → keywords`，用于迁移完整性门禁。
5. **可达矩阵现状画像**：跑出各组合当前真实可见容器分布，确定“群聊 + 圆环”是否存在真正无入口项，供独立 B 类修复决策。

---

## 8. 提交纪律与分批实施路线

### 8.1 P / F / B 三类提交严格分开

- **P 类（纯抽取/拆分）**：把私有 section composable 搬到伴生文件，**调用方留在原页面、原位置、原先后顺序、原条件分支**。不改文案、不加折叠、不改颜色/log/提示词。一次只动一个子包一个提交，旧入口签名保持稳定。
- **F 类（IA / 搜索 / 文案变更）**：把 B1 已抽好的 section **改挂新宿主**、设置新标题/分组/折叠/摘要/`ScopeBadge`，同步更新该页 `PageSpec` 与台账测试。**同一字段的“旧宿主移出 + 新宿主移入”必须在同一个 F 提交完成**，任何中间提交都不能让开关消失或非计划双挂（第 5.5 节明确保留的 `ProfilePage` 场景快捷入口除外）。
- **B 类（独立展示 bug 修复）**：仅装圆点判断修正与（仅当矩阵证实不可达时的）`pureAttachmentsOnly` 显示条件最小修正，各自独立测试、独立提交，绝不混进 P 或大 F。
- **注释与文档边界**：KDoc 逻辑纠偏、设计文档更新放在对应 F/B5/B6 提交，不污染 P 类纯移动提交。
- **授权红线**：下列为**逻辑提交切分方案**，不授权自动执行 `git commit`。只有用户明确批准某批本地提交时才 commit；**不 push、不做文档外部提交或发布**。每个提交点必须可独立编译并通过相关测试。

### 8.2 分批路线（B0–B6）

| 批次 | 内容 | 提交类型与切分 | 完成判据 |
|---|---|---|---|
| **B0 规划草案与基线测试** | 保存本草案到 `docs/design/drafts/`（仅本地文件，不提交不推送）；写第 7 节全部表征测试与 `SettingOwnershipLedger` 基线数据 | 测试提交 0A（仅测试代码）；文档保存须经用户授权，commit 另行授权 | JVM 基线测试全绿；审计基线记录；`L=P=N=0` |
| **B1 section 纯抽取（全 P）** | **1A `setting` 子包**：从常规页（928 行）、模型页（1371 行）原位抽出各 section 到伴生文件，卡片尺寸组原位抽出；提示词编辑组件原样平移。<br>**1B `assistant/detail` 子包**：抽出 Basic、Prompt、LocalTool、Memory 管理与设置各块，入口签名不变。<br>**1C 聊天面板纯抽取**：`FilesPicker` 的 `!pureAttachmentsOnly` 配置行原样抽成 `ClassicPanelConfigRows` 原位调用；`ChatPage.kt` 只减不增 | 每个子包独立 P 提交 | 调用顺序零变化；常规页与模型页壳显著瘦身并朝 `<800` 收敛；`audit_ime_trap.py` 通过；无新增 pending 长文件 |
| **B2 新搜索底座与总线一次切换** | 落地落点模型、`MediaTab`/`StorageTab` 枚举、spec 模型、`AnchorRegistry`、新 token 通道与执行器、`settingAdvancedGroup` 与原生行高亮；**5 个旧 reveal 消费文件一次性全部切新总线**；旧搜索条目通过 helper 自动包装目标并按页去重接入增量公式 | 独立 F/refactor 提交（机械模型更新与测试一起，确保单提交绿） | 老 198 条搜索仍跳对页面/原 5 个折叠；token/Tab/缓存 JVM 测试全绿；所有新文件 `<800` 行 |
| **B3 全局任务域 IA 切片** | **3A 聊天与输入 + 外观承接**（常规页正名重组、`chatInputInteractionMode` 迁入、IM 去重留跳转行、外观小项迁入）。<br>**3B 模型与生成**（去底部双 Tab 改单页手风琴、任务模型+提示词+参数就近折叠、Retry 两半+纯净请求合组、卡片尺寸滑杆同提交移入外观、工具自动审批按 3D 边界处理——注意该开关移入工具页与移出模型页必须同一提交，故将 `enableToolAutoApproval` 的移动放在 3B 与 3D 中**先建目标分组的那个提交**一次完成，或独立一个跨两页移动的小切片 3B-2）。<br>**3C 记忆与整理**（新增 `Screen.SettingMemory`、迁入全局记忆 blocks 与整理提示词、触发段与共享记忆链接卡、旧 `SettingMemoryTrigger` 委托）。<br>**3D 工具与自动化**（`Extensions` 扩充、MCP 顶部两个全局策略迁入、护栏/预算/后台/PhoneUse 迁入、MCP 留跳转行）。<br>**3E 应用与系统 + 首页骨架**（网络页接 Web 摘要行；`SettingPreferences` 改实体页承接 AppLock/通知保活/语言应用标识/`exportRedactEnabled`；旧通知路由委托；关于页加可见诊断日志；首页 4 组 17 行与权限折叠收敛） | 每个切片独立 F 提交（小边界如 `enableToolAutoApproval` 移入+移出单独成小切片，绝不跨提交悬空） | 每片首页立即可达新页；每片 `ownership` 本片断言与全局搜索零重复通过；逐片更新根目录对应入口，3E 做首页最终分组收口；主战场页逐步 `<800` |
| **B4 助手与聊天面板 IA 切片** | **4A（F）**：助手首页 3×3 与摘要修正、各子页分组折叠/`ScopeBadge`/动作分区、PhoneUse 设备级块独立显示条件（回调不变）。<br>**4B（F）**：聊天配置盒四类徽标、横幅与 footer 文案、Environment `hint`、Tile 重排、`ExtensionSelector` 动态 `scopeBanner`、`SearchPicker` 全局源提示、Workspace 副作用提示、内置搜索徽标、`CollapsibleHeader` 48dp。<br>**4C（F）**：经典面板两组排序与小标题、群聊两个配置 Sheet 命名消歧。<br>**独立 B 类提交**：圆点改 `hasSessionConfigDeviations`；仅当矩阵证明缺失时才做的 `pureAttachmentsOnly` 最小修正 | 4A/4B/4C 三个 F 提交；B 类各自独立 `fix` 提交 | 助手 9 路由入口全可见；面板徽标与写回一致；矩阵测试全过；TextField 中文输入法注入不丢字；`ime_trap` A/A'=0 |
| **B5 搜索切流收尾与旧清单删除** | 补齐剩余页面 spec；S3 7 条指 canonical `SettingMedia` + `ASSET_STORAGE`，TTS 指 `SPEECH`；旧 `keywords` 全并入；清理 3 个幽灵；确认旧剩余列表为空后删除 1359 行手抄列表与临时适配器；删除 `peekRoute/consumeRoute` 与简化 `SettingPreferencesUIPage`；更新 `SettingSearchEntry` KDoc | 独立 F/cleanup 提交（测试同步更新） | `keywords` 对照测试 100% 过；索引零 legacy 路由、零幽灵、零重复字段；全条目默认全折叠 `androidTest` 全过且 `Settings` 不变 |
| **B6 文档对齐、台账收口与全量验收** | 重写受影响活文档（`design-settings-search.md`、`design-chat-config-consolidation.md`、`design-ui-round5...` 对应失效段）；`ia-inventory-round3.md` 顶部标注“2026-11-15 历史时点快照，行号不作现行依据”并清越界/失效链接；收口 `longfile_decisions.json` 中本轮触碰项；验收回填 | 文档/台账提交（需用户授权 commit） | 5.6 全部门禁与真机矩阵通过；`L=P=N=0`；按仓库习惯归档验收记录 |

### 8.3 长文件台账策略（对齐真实脚本行为）

当前运行 `python scripts/audit_longfile.py` 输出：**阈值 800，命中 65，待裁决（pending）53，已裁决 12**。`--fail-on-new` 在代码里检查的是 `pending` 非空即 exit 1，因此**当前全仓跑 `--fail-on-new` 必败**，不能拿它冒充本轮“无新增”证明。

本轮采用以下可执行规则：

1. 基线记录开工前 `pending` 路径集合；每批用 `python scripts/audit_longfile.py --format json` 断言**当前 `pending` 集合 ⊆ 基线集合**（零新增未裁决）。
2. **所有新建 `.kt` 文件必须 `< 800` 行**（section 文件目标 150–450 行，宿主薄壳 <600 行）。
3. **主战场重构文件必须降到 `<800` 并退出超标列表**：`SettingPreferencesGeneralPage.kt`（928）、`SettingModelPage.kt`（1371）、旧 `SettingSearchIndex.kt`（1359→聚合薄文件）、`AssistantMemoryPage.kt`（1473）、`AssistantPromptPage.kt`（1066），以及触及拆分的 `SettingAppearanceTypographyPage.kt`（860，迁出 `exportRedactEnabled` 与卡片尺寸落点调整后需核算；若仍超 800 则按规则登记明确 `split` 原因而非放 keep）。
4. 触碰的其他 `>800` 文件行数只减不增（有 `split` 裁决的 `ChatPage.kt` 严格净减）；原本 `pending` 但被本轮实际修改的超标文件在 `scripts/longfile_decisions.json` 登记 `"split"` + 本轮已抽部分与后续拆分边界理由，不写缺乏依据的 `keep`。不为顺手治理无关大文件（如 `ProviderConfigure` 内部整页重写）扩大范围：参数化提供商/模型多态表单本轮只统一可见分组、摘要和必要锚点，不强改成通用数据驱动表单。

---

## 9. 验收门禁、真机矩阵与回滚

### 9.1 自动化门禁（按脚本真实退出码执行）

```bash
# 1. 单元测试与构建（使用项目配置的 JDK 工具链）
./gradlew :app:testDebugUnitTest :app:assembleDebug

# 2. IME 陷阱（脚本自身对 A / 未豁免 A' exit 1）
python scripts/audit_ime_trap.py

# 3. 硬编码中文（必须 --strict 才 exit 1；严禁 --write-baseline 冲洗基线）
python scripts/audit_hardcoded_zh.py --strict

# 4. 文档一致性（--strict 管 L 的退出码；另用 JSON 输出显式断言 L=0、P=0、N=0）
python scripts/audit_docs_status.py --strict --format json

# 5. 长文件本轮棘轮（输出 JSON 后由只读校验断言 pending 不增、新建文件 <800、触碰文件行数不增）
python scripts/audit_longfile.py --format json
```

补充说明：

- `audit_hardcoded_zh.py` 的自动基线前缀只覆盖 `ui/pages/setting`；本轮**所有新文案**（含助手详情、聊天面板、`ExtensionSelector`、`ScopeBadge`）均强制 `stringResource` + en / zh / zh-rTW 三语齐全，不依赖脚本目录范围兜底。
- `audit_docs_status.py` 中 N 检测 `Foo.kt:1234` 形式的反引号引用超过文件行数，`#L` 链接不触发 N 但对人可能失效，拆行时两者一并清理。规划文档提到尚未新建的文件时使用类名或裸文件名，不提前写完整 `app/...` 反引号路径，保持 `P=0`；严禁滥用 `scripts/docs_status_ignore.json` 掩盖未修问题。
- 文档内涉及本机路径一律写 `<work>` / `<home>` 占位，禁止本机用户名或绝对路径。

### 9.2 隔离真机 `androidTest` 与人工复核

- **自动化**：
  - 第 6.10 节全部搜索测试（默认全折叠逐条 reveal、双 `Settings` 夹具、`Settings` 前后相等、S3/TTS/旧路由/原地搜索/连续打断/旋转）。
  - 第 4.2 节 `(STANDARD / HUB_RING) × (box on/off) × (单聊 / 群聊)` 可达矩阵与行为快照测试。
  - 第 5 节高亮 1200ms 虚拟时钟、折叠头展开描述、≥48dp 热区、`ScopeBadge` 非按钮语义。
  - 关键表单页中文 IME 输入稳定性：重点覆盖搬迁后的重试延迟、上下文窗口覆盖、记忆预算数字输入与提示词编辑 Sheet，延续本仓 120ms/字符注入防旧值回灌与光标跳回归口径。
- **人工真机矩阵**：
  - 经典抽屉 / IM 四 Tab 双主壳下首页与个人快捷入口一致。
  - 标准/圆环 × 盒开/盒关 × 单聊/群聊逐个点开核对入口，确认两个群聊弹窗名称能区分。
  - 浅色/深色 + 至少两套差异皮肤（如默认 Expressive 与 Engineering/Minimal）检查行高亮、`ScopeBadge`、hint 对比度与省略。
  - 简中 / 繁中 / English 切换后搜索别名命中与折叠提示即时刷新，无缓存旧语言。
  - 权限未授予/已授予两态下首页权限折叠与跳转授权流程正常，系统设置返回后状态自动刷新。

### 9.3 回滚策略

- **零数据迁移**：无 DataStore key/默认值/类型变更、无 Room Schema 变更、无备份格式变更，代码回滚**不需要回滚用户数据**。
- **P 类（B1）** 可按子包独立 revert（调用点本就留在原处）。
- **F 类切片（B3/B4）** 是“宿主归属 + 对应 `PageSpec` + ownership 条目”的闭合单元，可按依赖逆序独立 `git revert`；每片根入口与该切片同进退，不会留下指向不存在页面的首页入口。实施提交说明里写明所依赖的前置切片编号，回滚依赖它的后续切片后再回滚它。
- 新 reveal 通道只是内存 `StateFlow`，不含持久化数据；即使回滚 F 批次，旧签名兼容映射也能承接，不会污染磁盘状态。

---

## 10. 风险登记与对策

| 风险 | 等级 | 对策 |
|---|---|---|
| 跨宿主搬家与活跃新功能撞车产生合并冲突 | 中 | B1 纯抽取与 B3 各切片紧凑连续推进；每片独立可编译可发布，不拉长期大爆炸分支；每个字段移入/移出同提交 |
| 把参数化提供商/模型表单的复杂继承（`null` 跟随）误当普通开关强抽象 | 中 | `ProviderConfigure` 与模型表单本轮只做分组/摘要/必要锚点，不强抽统一数据驱动表单；提供商重试覆写组件不硬套全局 `RetrySetting` section |
| 搬迁 TextField 导致中文 IME 丢字、光标跳回 | 高（历史四次事故） | 宿主拓扑严格保留 `Column + verticalScroll + imePadding` 或 `ModalBottomSheet`；`rememberPersistedTextFieldState` 与 `resetKey` 不变；禁止 Lazy item 内联表单；跑 `audit_ime_trap.py` 与真机注入回归；不新增豁免 |
| 全条目逐一定位真机测试慢或 flaky | 中 | 按页面拆测试类/方法；用 `waitUntil` / `snapshotFlow` 条件等待替代固定 sleep；高亮计时用 `mainClock` 虚拟时钟；失败直接打印条目 `id` 与 `lastResolutionError` |
| 拆行导致旧文档行号与结论失真 | 中 | 每拆一批即跑 `audit_docs_status.py`；活文档重写失效结论段落，历史快照显式标历史时点；收尾 `L=P=N=0` |
| 中间批次出现重复搜索结果或重复字段控件 | 中 | B2 起目录用 `migrated + remainingLegacy.filterNot(已迁移)` 自动按页去重；`ownershipKeys` 唯一与 `backingFields` 唯一 JVM 测试每次提交必跑 |
| 写 scope 徽标时凭印象贴错标签 | 高（认知核心） | 徽标只从 `ConfigValueSource` 或显式声明的写入通道映射；表征测试直接断言每个入口的真实写入目标；代码评审逐行对照台账 |

---

## 11. 决策日志（Decision Log）

| ID | 决策（已拍板） | 备选与否决理由 |
|---|---|---|
| **D1** | **第一轮只做呈现层分级整合 + 手工搜索索引清债**；撤开关、改默认、自动策略收编、删字段留到下一轮另议 | 深度删字段/分支（迁移与上游成本高）；只换分组不碰索引（用户明确要求含搜索债） |
| **D2** | **画布覆盖全设置面**：全局设置树、提供商/模型表单、助手详情及子页、聊天内配置盒与经典面板/输入栏设置入口；参数化对象内部字段不进全局无参搜索 | 只覆盖部分面（留下标签与作用域漂移）；给助手实例开关做无参搜索（不知改哪个助手） |
| **D3** | **首屏决策负荷与寻路步数双标尺**：主区 4–6（上限 8）决策单元；常用 ≤2 击、全量 ≤3 击；同级单开手风琴消化低频项，不靠大量三级子页 | 只压首屏（套娃加深）；只压点击（Tab 墙） |
| **D4** | 主路线选**方案一：任务域归位 + 页面级 `SettingPageSpec` 驱动搜索**，复用并正名现有宿主 | 方案二场景大页+Tab（重构大、Tab 墙与跨 Tab 状态复杂）；方案三原位折叠（不改错位分类，只把乱盖住） |
| **D5** | **不建全 App“高级设置大杂院”，不加“开发者模式总开关”**；高级项跟随各任务域折叠 | 加总开关藏开关（本身又加开关，且 `developerMode` 已有无人读的残骸）；集中高级页（新垃圾场） |
| **D6** | 折叠**同级不嵌套**、页内**单开手风琴**；展开态用 `rememberSaveable` 不写 DataStore | 嵌套折叠（`CardGroup` 单 `hiding` 变量缺陷）；持久化展开（下次进来又是墙） |
| **D7** | 不改字段/默认值/持久化/写回/继承优先级；**允许合并同一底层偏好的重复界面挂载**，原处留非 Switch 摘要跳转行 | 留两处 Switch（误以为两个东西）；改数据模型统一（超本轮范围） |
| **D8** | `SettingPreferencesGeneral` 正名**“聊天与输入”**（5 主区决策单元 + 两个同级折叠）；`SettingPreferences` 纯中转页实体化为**“应用与系统”**（AppLock 主区 + 通知保活折叠 + 语言/应用标识入口 + `exportRedactEnabled`）；旧通知路由委托渲染 | 留纯链接过路费页；把通知/AppLock 揉进聊天页 |
| **D9** | `SettingModels` 正名**“模型与生成”**，去底部双 Tab 改单页折叠：**任务模型 + 提示词 + 专属参数就近合并**，提示词行只显“默认/已修改”、编辑仍走原 Sheet；重试两半与纯净请求合组；卡片尺寸滑杆移外观；`enableToolAutoApproval` 移工具域 | 留独立提示词 Tab（与模型分离）；每项一张大独立卡（占屏重复） |
| **D10** | 新增**唯一全局路由** `Screen.SettingMemory` 作“记忆与整理”页，收纳全局记忆模型/预算/提取/触发/整理提示词并链接共享记忆库；知识库保留独立根入口；旧 `SettingMemoryTrigger` 直接渲染新页触发段 | 把记忆与知识库硬揉成中转 hub（任务不同类）；继续堆在模型页（细化修正初稿 hub 设想） |
| **D11** | 复用扩充 `Screen.Extensions` 为**“工具与自动化”**：承接原“扩展”与根“MCP”入口、全局工具加载/schema 策略、护栏/预算、`enableToolAutoApproval`、后台运行与 Phone Use 速度步数；`SettingMcp` 保留专管服务器并留摘要跳转行 | MCP 继续挂“连接与数据”（工具能力非普通网络连接）；另造新工具路由（无必要） |
| **D12** | 助手详情撤藏链接的“高级”折叠，改 **3×3 可见摘要入口**（9 路由保留）；记忆关显“已关闭”、本地工具 chip 不被工作区顶掉、MCP 写“已选 n” | 维持隐藏入口（核心记忆/注入难发现） |
| **D13** | 助手子页按任务折叠、开关与一次性动作分区；`AssistantLocalToolPage` **先分作用域再分用途**：写 `DisplaySetting` 的 Phone Use 设置独立成“设备级共享”折叠，显示不再依赖本助手 `phoneUseEnabled`（回调不变） | 把全局字段改助手字段（数据迁移超范围）；继续混在助手开关里误导用户 |
| **D14** | 聊天面板按**四类真实存储**打徽标；横幅副文案与 footer 明确“横幅只重置搜索/思考/本地工具/MCP/技能 5 类”；`SearchPicker` 标选服务为全局，`ExtensionSelector` 按 Tab 动态横幅，Workspace 写明换绑清 CWD | 统称“本会话”（横幅重置不了记忆开关/CWD 必误导）；改横幅去重置全部会话字段（改行为） |
| **D15** | 不改 `ChatInputSlotPolicy` 与渲染分支；经典面板两组聚类排序回调不变；群聊两 Sheet 消歧；跑全组合可达矩阵，**只有实测证明群聊圆环下入口不可达才在独立 B 提交修 `pureAttachmentsOnly`** | 凭注释盲改条件；不做矩阵测试漏死角 |
| **D16** | 搜索用 **section/page 同文件 spec 汇总**：非空 `target`（canonical route、强类型 Tab、foldId、主+兜底双锚点）+ `visibleWhen` 纯谓词 + `backingFields` 防重；旧 `keywords` 无损并入后删 1359 行手抄列表；退役 3 幽灵；测试禁 legacy 路由入索引；会话专属与助手实例项不进全局搜索 | DSL 自动登记（侵入大）；继续手工 `entry()` 只补锚点（双份事实继续漂移） |
| **D17** | Reveal 用 **token 化内存 `StateFlow`**，`LaunchedEffect(token)`，**完成滚动高亮后按 token `complete`**；顺序校验 → 真实 `onSelectTab` → `onExpandFold` → 等注册+2 帧 → `bringIntoView`（重抛取消）→ 1200ms 高亮；失败清 token 兜底页首；B2 一次性切全部 **5 个消费宿主**；目录增量公式自动去重 | 首帧 `consumeRoute` 即清（Tab 未就绪丢目标）；`rememberSaveable(revealSection)` 防重（同项连点不滚） |
| **D18** | 共享原语：非空必填 `hint` 的 `settingAdvancedGroup`、**原生 `ListItem.colors` 行高亮（替代自绘 overlay）**、hint 单行省略与展开 `stateDescription`、非 `FilterChip` 的 `ScopeBadge`、纯函数摘要（≤3 token + `+k`、显式默认基线不比随机 UUID）、敏感值只显状态/数量、Switch 谓词标题、≥48dp 热区；圆点改只认会话偏离（独立 B 提交）；内置搜索按订阅/非订阅分别标“仅本会话”与“全局（模型内置）” | 自绘 overlay（圆角错位）；靠自觉传 hint（已实证漏传）；圆点拼原始值（恒亮）；内置搜索标“聊天模型”（撒谎） |
| **D19** | 提交纪律：**P 原位纯抽取（分包单提交）→ F 改挂宿主（同字段移入+移出同提交）→ B 展示修复独立小提交**；表征测试引 SPEC 小节；旧 `Screen` 路由保留直接渲染目标分区；唯一新全局路由 `SettingMemory`；草案用相对链接与 `<work>` 占位；未经授权不 `git commit`、不 push、不外部发布 | 跨页搬家冒充纯重构大提交；未经授权顺手 commit/push |
| **D20** | 门禁按脚本真实退出码校准：全仓 `--fail-on-new` 当前因 53 个无关 pending 必败，本轮改用 `pending ⊆ 基线` + 新建文件 `<800` + 触碰超标文件行数不增的本轮棘轮；`audit_hardcoded_zh.py` 必加 `--strict` 且不冲洗基线；`audit_docs_status.py --strict` 外加 JSON 断言 `L=P=N=0`；不顺手修改无关 53 个裁决或审计脚本本身 | 跑必败命令卡死收尾；跑缺 `--strict` 恒 exit 0 的命令假装通过；越权替无关文件拍裁决 |

---

## 12. 下一轮预留议题（本轮只记录、不实施）

以下问题在现状盘点中已经显露，但按用户拍板留到下一轮另行评估：

1. **互斥布尔合并为枚举/档位**：如循环护栏“开关 + 三档灵敏度 + 双阈值”收敛为策略档位（需改字段映射与迁移），半截草稿 `keepPartialOnFailure` / `retryAfterPartial` 组合梳理。
2. **自动策略与预设替代内部阈值**：把护栏/预算/后台步数等参数收编为有名字的策略预设，默认不向普通用户展示裸阈值。
3. **回滚/形态开关退役**：在一种形态稳定验收后，评估退役 `chatInputConfigBox`（关态旧面板分支）、`taskCenterEnabled` 等入口回滚开关，以及 `IM` 模式与经典模式的长期产品关系（属于产品形态决策，不在本轮）。
4. **持久化残骸清理**：未接消费者的 `developerMode` 字段及死索引遗留键的无损迁移清理（参照 V4 迁移“先映射、后删旧字段”模式）。
   - **落地状态（Round-B，2026-12-31）**：第 4 项部分已于 Round-B 落地：`developerMode` 与 `mode_injections` 已清，`enableDiagramRendering` 按契约保留。详见 [Round-B 规划](design-settings-round-b-2026-12-31.md) 与[验收报告](../verification/settings-round-b-acceptance-2026-12-31.md)。
5. **基础设施小修**：`audit_longfile.py --fail-on-new` 名称与“全仓零 pending”实现不一致的问题，以及 `--strict` 覆盖范围、硬编码中文门禁目录覆盖范围的完善（单独立项，不混入设置 UI 改动）。
   - **落地状态（Round-B，2026-12-31）**：第 5 项已于 Round-B 收口：`audit_longfile.py` 新增 `--baseline`/`--write-baseline` 并落盘基线，`audit_docs_status.py --strict` 卡 `L+N`，硬编码中文门禁扩至 `pages/setting`、`pages/assistant/detail`、`components/ui`。

---

## 13. 实施与本地验收记录（2026-12-31，本地 commit，未 push）

> 授权依据：用户在规划定稿后明确指令「提交后按批次开始实施，实施的进展可以分批提交但暂不推送」。据此，全部成果只执行本地 `git commit`，**未执行 `git push`，未做任何文档外部提交或发布**。本轮未改任何业务字段、默认值、Room Schema、备份编解码结构或既有继承/写回优先级（仅按 F 纪律移动既有字段的设置 UI 归属与新增唯一全局页路由 `Screen.SettingMemory`），未修改任何审计脚本。

### 13.1 提交链（规划提交 + 23 个实施/修复/测试提交 + 本收口提交，全部本地）

规划提交（本批实施起点）：

| 批次 | Commit | 说明 |
|---|---|---|
| 规划定稿 | `b9c99b12b3` | docs(settings): 制定设置分级整合第一轮规划草案 |

实施与修复提交（按时间先后；哈希为完整哈希前 10 位，可用 git log 查看完整值）：

| 批次 | Commit | 类型 | 说明 |
|---|---|---|---|
| B0 | `3dd9c8ffe6` | test | 增加第一轮 IA 整治表征测试与 `SettingOwnershipLedger` 所有权基线台账 |
| B1-1A | `cd459dcbea` | P 纯抽取 | 原位纯抽取常规与模型设置分区（常规页/模型页分区函数拆出，行为不变） |
| B1-1B | `5956b82c49` | P 纯抽取 | 原位纯抽取助手详情各设置块 |
| B1-1C | `516bb3b0d4` | P 纯抽取 | 原位纯抽取经典面板配置行 `ClassicPanelConfigRows` |
| B2 | `38769bcc17` | 底座 | 强类型 `SettingDestination`、token `StateFlow` 定位总线（`SettingSearchReveal`）与锚点高亮底座，5 个旧 reveal 消费宿主一次切换，无双总线并存 |
| B3-3C | `db5a24369a` | F 改挂 | 新增「记忆与整理」页（唯一新全局路由 `Screen.SettingMemory`）并迁入全局记忆设置 |
| B3-3B-2 | `ee48e264d1` | F 改挂 | 工具自动审批开关迁入「工具与自动化」 |
| B3-3B-1 | `a24fd40903` | F 改挂 | 「模型与生成」改单页手风琴，合入重试与纯净请求、卡片尺寸迁移落点 |
| B3-3D | `3514600b25` | F 改挂 | 「工具与自动化」页收纳加载/预算/护栏/审批与后台运行 |
| B3-3E | `a9a8d8cea6` | F 改挂 | 「应用与系统」实体化（复用 `Screen.SettingPreferences` 宿主），收敛网络/关于入口，设置首页改 4 组 17 行 |
| 测试守护修复 | `43117a9e8e` | test | 同步 B1 与 B3 前序搬家后遗留的 3 处源码守护测试路径断言（不改业务代码） |
| B3-3A | `3ec93f6384` | F 改挂 | 「常规」正名「聊天与输入」，迁入输入交互模式（`chat.input_interaction_mode`）、配置盒开关主卡落点（`chat.config_box`）与生成动效落点，消除 `IM_MODE_PREFERENCE` 双 Switch 重复挂载 |
| B4 fix（独立 B） | `f6131b5fe5` | B 展示修复 | 配置盒入口小圆点只按会话真实偏离点亮（`hasSessionConfigDeviations`），不再混入继承生效值 |
| B4 fix（独立 B） | `a42b04e795` | B 行为修复 | 群聊下经典面板配置行保持原样：`pureAttachmentsOnly` 增加 `groupChatContext == null` 条件，不因 HUB_RING/盒开关整体隐藏群聊面板配置行（圆环在群聊槽位缺口 0） |
| B4-4A | `8135382033` | F 改挂 | 助手详情撤高级折叠改 3 组 × 3 = 九可见入口并正名 5 个入口标题；助手各子页做分组折叠与作用域标注 |
| B4-4B | `a9782a2900` | F/展示原语 | 配置盒统一 `SettingScopeBadge` 作用域徽标与四类存储图例，重排两列磁贴；`SearchPicker`/`ExtensionSelector`/工作区子页标明真实写回作用域 |
| B4-4C | `61e9a7290e` | F/文案消歧 | 经典面板配置行分两组重排；群聊两弹窗正名「群聊发言与规则」「群聊能力与扩展」并互注 |
| B5 前 fix | `cfff959ecf` | fix(settings) | 真机定位验证发现的高亮 bug 修复：`complete(token)` 清空 `pending` 会重启 `LaunchedEffect(pending?.token)` 导致高亮协程自我取消、高亮永不消退；拆出独立 `LaunchedEffect(highlightTimerToken)` 计时并新增 `SettingRevealHighlightTimerTest` |
| B5 | `d046eb792e` | 搜索切流收尾 | 搜索目录切流至 20 个 `PageSpec` 纯聚合（`SettingSearchCatalog.kt` 88 行），keywords 零丢失迁移（198 条旧记录 = 193 条映射至 168 个目标项〔15 组 `mergeWhitelist` 合并白名单〕+ 5 条退役记录，退役项 keywords 经 `retiredKeywordSink` 汇入承接真行），删除 1359 行旧手抄索引（`SettingSearchIndex.kt` 已删；考古恢复：`git show 61e9a7290e` 下原路径），新增 `LegacySearchMigrationMap` / `SettingSearchMigrationGateTest` 与真机测试 `SettingSearchRevealDeviceTest`（6 用例），`hardcoded_zh_exceptions.json` 豁免仅剩 `SettingSearchKeywordData.kt` |
| B6 表征测试先行 | `8b6811b78c` | test | 按重构纪律在纯抽取前先提交 `SpeechAsrExtractionContractTest`（2 用例，在抽取前基线实测通过），钉住语音 `innerTabState`、ASR 头插与补默认选中、停用/删除当前选中回退、拖动落盘顺序、稳定 key 与 `media.asr_add_provider` 锚点 |
| B6 P 纯抽取 | `36747a7adf` | P 纯抽取 | 将 `ASRProviderList`、`AddASRProviderButton`、`ASRProviderItem` 逐字平移至同包伴生 `SpeechAsrProviders.kt`（仅 `private`→`internal` 与清理未用 import），`SettingSpeechPage.kt` 由 1068 降至 **704 行**（较本轮基线 1062 净减 358 行）、新文件 **427 行**，均 <800 脱离超标清单，满足 §9.1「触碰文件行数不增」棘轮 |
| B6 文档与台账收口 | 本文件所在提交（以 `git log -1` 为准，提交内不含源码改动） | docs/台账 | 新增 3 条 `split` 裁决、重写/校准 4 份活文档与 1 份历史快照标注、写入本 §13 验收记录 |

注：上表 commit 哈希均为本地完整哈希的前 10 位，可用 `git log --oneline b9c99b12b3~1..HEAD` 查看完整 10 位短哈希与拓扑。

### 13.2 关键交付摘要

- **全局 IA**：设置首页内联实时搜索 + 4 组 17 行入口；「常规」→「聊天与输入」、「偏好设置」实体化为「应用与系统」、「工具与自动化」承载护栏/预算/审批/后台与扩展目录；新增「记忆与整理」（`Screen.SettingMemory`）；「模型与生成」改单页手风琴。所有旧 `Screen` 路由保留并直接渲染目标分区（详见 §5 与 `AppNavHost`）。
- **助手子树**：详情页 3 组 9 可见入口（撤高级折叠）+ 头部头像/名称直改 + 摘要 chip + 作用域说明；子页任务化分组折叠；`AssistantLocalToolPage` 先按作用域分出「设备级共享」Phone Use 折叠。
- **聊天面板与群聊**：盒/子页统一 `SettingScopeBadge` 与四类存储图例；圆点只认会话偏离；经典面板分两组；群聊两弹窗消歧且面板配置行恒保留。
- **搜索清债**：`canonicalSettingPageSpecs` = **20 个 `SettingPageSpec`**（20 条唯一 canonical 路由，0 legacy 路由）→ `SettingSearchCatalog` 纯聚合 **245 条** `SettingSearchEntry`；旧 **198** 条手抄记录中 **193 条映射到 168 个目标 `SettingItemSpec`**（**15 组**多源合并经 `mergeWhitelist` 白名单校验 `backingFields` 一致）+ **5 条显式退役**（3 个零引用幽灵标题 + 2 个参数化详情边界项），**全部 198 条的 keywords 零丢失**（含退役 5 条经 `retiredKeywordSink` 汇入承接真行，由 `SettingSearchMigrationGateTest` 逐词断言）；全部条目使用强类型 `SettingDestination`（canonical route + 显式 `SettingTabTarget` + `foldId` + `anchorId` + `fallbackAnchorId`）与 `visibleWhen` 纯谓词（父开关关闭落 `fallbackAnchorId`、记 `parent_disabled`、绝不自动开 Switch）。兼容入口 `SettingSearchEntry` 旧构造、`request(route, section)`、`legacyEntryDestination`、`coveredLegacyTitles` 均已删除。

### 13.3 自动化测试与构建门禁结果（2026-12-31 本地实测）

| 门禁 | 命令 / 范围 | 实测结果 |
|---|---|---|
| 全量 JVM 单测 | `:app:cleanTestDebugUnitTest :app:testDebugUnitTest`（JDK 21，清理旧结果后全量重跑） | **通过 5623 项，跳过 2 项，失败 0**（746 个测试类 XML 汇总 `tests=5625 / skipped=2 / failures=0 / errors=0`；含 `SettingSearchMigrationGateTest`、`SettingSearchIndexIntegrityTest`、`SettingSearchRevealTest`、`SettingRevealHighlightTimerTest`、`SettingsOwnershipSliceTest` 与新增 `SpeechAsrExtractionContractTest`） |
| 默认 APK 构建 | `:app:assembleDebug`（无隔离 init-script） | **BUILD SUCCESSFUL**；`app/build/outputs/apk/debug/output-metadata.json` 实测 `applicationId = "app.androidrik.rikkahub.debug"`，默认 debug 包名与签名配置未改动 |
| IME 宿主门禁 | `python scripts/audit_ime_trap.py` | exit 0：**A=0 A'=0**（阻断项为 0）；存量告警 B=1 C=22 D=0 E=29 F=0 G=1（与本轮棘轮基线一致，无新增） |
| 硬编码中文门禁 | `python scripts/audit_hardcoded_zh.py --strict` | exit 0：`ui/pages/setting` 新增硬编码中文为 0；`hardcoded_zh_exceptions.json` 中本目录豁免仅剩 `SettingSearchKeywordData.kt` 1 个文件（未新增豁免） |
| 文档一致性门禁 | `python scripts/audit_docs_status.py --strict --format json` | **L=0 P=0 N=0**（B5 已顺手修掉 3 处引用已删索引文件的死链；B6 重写活文档后复核仍为零） |
| 长文件门禁 | `python scripts/audit_longfile.py --format json` + 基线对比 | 新建主源 `.kt` 文件全部 <800（最大为 `AssistantPromptContentSection.kt` 718 行，另有 `SpeechAsrProviders.kt` 427 行）；仍 ≥800 的 3 个触碰文件行数均较基线净减（`ChatInput.kt` 899→896、`SettingAppearanceTypographyPage.kt` 860→851、`SettingMcpPage.kt` 1517→1472），`SettingSpeechPage.kt` 经纯抽取由基线 1062 降至 704 脱离清单；全仓 ≥800 命中 59 个（`pending=44`、`kept=15`），`pending` 集合 ⊆ 基线 53 且 `pc - pb = ∅`（零新增 pending） |

### 13.4 真机验证（隔离包，未触碰用户常规包）

- **隔离环境**：使用仓库 `scripts/verification/build_workspace_isolation_host.py` 的 `--init-script` 同包隔离方案构建测试宿主，包名为 `app.androidrik.rikkahub.nativeverification.debug`（与正式/常规 debug 包名隔离；测试设备 serial `b311c10e1a7d`，MIUI + Thanox 环境）。
- **运行方式**：因该 ROM 拦截 `ActivityScenario` 从后台拉起 Activity，设备测试内通过 `createEmptyComposeRule` + `uiAutomation` 执行 shell `am start -W` 显式拉起被测 Activity（测试源码作为正常 `androidTest` 提交在 `app/src/androidTest/java/app/androidrik/rikkahub/ui/pages/setting/search/SettingSearchRevealDeviceTest.kt`）。
- **结果**：`SettingSearchRevealDeviceTest` **6/6 全部通过**（`OK (6 tests)`，耗时 15.618s），覆盖折叠自动展开、Tab 切换、条件子项父开关关闭降级（验证 `Switch` 未被自动修改且落到 `fallbackAnchorId`）、同源路由不重复压栈、1200ms 高亮出现并按时消退（由此发现并修复了 `cfff959ecf`）、同项连点重新高亮。测试 `finally` 块完整恢复生产 `SettingsStore` 原快照，未留测试写入。
- **用户常规包保护**：设备上用户常规包 `app.androidrik.rikkahub`、`app.androidrik.rikkahub.debug`、`me.rerere.rikkahub` 全程未安装、未覆盖、未启动或清除数据。

### 13.5 长文件治理与活文档收口（B6）

1. **本轮触碰后仍 ≥800 行且原 `verdict=pending` 的文件共 3 个**，已在 `scripts/longfile_decisions.json` 登记 `verdict = "split"`（`decided = "2026-12-31"`，理由含当前职责、拆分顺序、目标伴生文件与顺序/IME 契约，无无依据 `keep`）：
   - `SettingMcpPage.kt`（1472 行，基线 1517）：拆公共参数大表单与 JSON 导入 → 服务器编辑弹窗与工具/技能区；
   - `ChatInput.kt`（896 行，基线 899）：拆输入上方预览组合与 `TextInputRow`，`TextFieldState` 常驻宿主不动；
   - `SettingAppearanceTypographyPage.kt`（851 行，基线 860）：按 §9 要求登记 `split`，拆字体缩放区与导出方案区，保留全部 `anchorId`。
   第 4 个原触碰 pending 文件 `SettingSpeechPage.kt` 因 B5 锚点接入曾从基线 1062 增至 1068（+6 行），为严守 SPEC §9.1「触碰文件行数不增」棘轮，B6 按「表征测试先行（`8b6811b78c`）→ 纯搬运独立提交（`36747a7adf`）」将 ASR 三个私有 Composable 原样抽至 `SpeechAsrProviders.kt`，宿主降至 **704 行**脱离超标清单，故不再为它登记 `split`。
2. **其余本轮主战场文件均已 <800 或删除**（实测）：`SettingPreferencesGeneralPage.kt` 177 行、`SettingModelPage.kt` 463 行、`SettingThemePage.kt` 417 行、`SettingPreferencesUIPage.kt` 14 行（薄壳）、`AssistantDetailPage.kt` 500 行、`FilesPicker.kt` 527 行、`SettingSpeechPage.kt` 704 行，旧 `SettingSearchIndex.kt` 已删除。台账收口后全仓 `pending` 为 **44**（裁决前 48 → 3 个 `split` + 1 个抽离达标 = 44；⊆ 基线 53，新增 pending 为 0；`hit=59`、`kept=15` = 原有 12 条裁决 + 新增 3 条 `split`），其余未触碰的无关 pending 与原有 12 条 `keep`/`split` 裁决一律未动，审计脚本未改。
3. **活文档结论重写**：`docs/design/completed/design-settings-search.md` 已整体重写为现行 `PageSpec` 聚合 + 强类型 Reveal 架构（v1 仅留历史注记与恢复命令）；`design-chat-config-consolidation.md` 增加 2026-12-31 现行 IA 校准并就近修正冲突结论；`design-ui-round5-yuihub-minechat-synthesis.md` §4 按现行代码校准（输入模式归属「聊天与输入」、「应用与系统」实体页、20 PageSpec 目录、助手三组九可见入口与实测行数）；`docs/design/verification/ia-inventory-round3.md` L4 已标注为 2026-11-15 历史时点快照。
