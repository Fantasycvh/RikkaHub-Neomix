# Rikkahub-DC（director4168/Rikkahub-DC）借鉴评估

> 评估：**2026-12-29**（首轮，全量面）。许可证 **AGPL-3.0**（仓库根 `LICENSE` 与 `README.md` 标注，与本仓一致）：结论为**不摘代码、只取设计**（少量小件按本仓规范独立重写）。
> 定位：基于上游 `rikkahub/rikkahub` 的独立包名改版 fork（包名 `com.re.rikkahub.DCarter`，tag `DCv3.5.0-beta--3.4.1`），核心增量是「主 / 审查 / 子 Agent」规划执行流的多 Agent 群聊。
> 本地副本：`<work>\projects\Rikkahub-DC`（`HEAD = 3a1dfbd99fc78386e36a006d86f03f1cdcbac2a4`，2026-12-28，3283 提交）。
> 证据级别：`源码` —— 已做包名归一化（`me.rerere.rikkahub` → `com.re.rikkahub.DCarter`）后的全量语义 diff 扫描，并对全部非样板实质改动文件及新增文件逐一核对源码；**未编译、未装机，运行期行为不背书**。本仓侧结论均有 grep / 读文件取证。
> 返回 [索引](../../research/peer-apps-benchmark.md)。

## 〇、谱系与改动规模

| 项 | 值 | 口径 |
|---|---|---|
| 上游基底 | `1792d746`（2026-12-27，`feat(memory): 支持导出和导入记忆`） | 较本仓 `upstream/master`（`a8857476b4`）**落后 5 个上游提交**（含 `ad431bc5b7` 多工作区锚点之前 3 个），**无新上游补丁** |
| 自有提交 | 4 个：`4e50bf88` / `c72a94bb`（删 workflow）、`59b5d011`（DC 改版主体）、`3a1dfbd9`（版本号/日志） | `1792d746..HEAD` |
| 实质改动面 | 排除纯包名与版权注释头替换后，实质修改约 35 个文件 + 新增 13 个 Kotlin 源码/测试文件 | Python 归一化 diff 扫描 |
| 存储变更 | Room `version 35 → 36`，`conversationentity` 新增 `group_chat` 列 | `AppDatabase.kt`、`ConversationEntity.kt` |

**总评**：整体借鉴价值**偏低**。本仓多 Agent 群聊在架构隔离、权限治理、硬预算与上下文压缩上已明显领先；DC 可取之处集中在若干**低成本小件与交互形态**，其群聊编排与自动审批实现则属于**明确不照搬的负面样本**。

## 一、它是什么

在保持上游 RikkaHub 其余能力基本不变的前提下，加入一套面向「任务分派」的多 Agent 群聊：

- **角色**：主 Agent（必选，负责规划/派活/检查/汇总）、审查 Agent（可选，审查规划 + 自动审批工具调用）、子 Agent（多个，并行执行任务）；成员可选现有助手或直接选模型。
- **流程**：主 Agent 调 `assign_task` / `pause_agent` 制定规划 → （可选审查最多 2 轮）→ `awaiting_plan` 等用户确认或编辑 → `supervisorScope` 并行跑子 Agent（工具审批交审批 Agent 自动判 `APPROVE`/`DENY:`）→ 主 Agent 检查并最多返工 2 轮 → 汇总回复。
- **配套 UI 与命令**：新建群聊弹窗、群聊模板（增删改）、8 项可编辑角色提示词（`{{self}}`/`{{members}}`/`{{main}}`/`{{reviewer}}`/`{{subs}}`）、任务管理页（增删改、跳过、拖动排序、手动执行）、Agents 管理页、子 Agent 折叠摘要卡、顶栏阶段与运行人数、`/stop` `/plan` `/clear` `/retry` `/tasks` `/pause` `/resume` 与 `@成员` 直接点名、全局搜索角色标签。
- **非群聊改动**：工作区 `@` 文件补全全局索引缓存 + 变更版本号失效、崩溃日志写入设备/应用/时间元信息头与邮件附件反馈按钮、软件内离线许可查看页、长标题 `basicMarquee()`、关于/赞助页改版与移除彩蛋音效。

## 二、值得借鉴（首轮评估，实施进度见第六节）

| 优先级 | 项 | DC 实现（外仓路径） | 本仓现状与建议 |
|---|---|---|---|
| **中** | **工作区 `@` 文件补全全局缓存 + 变更失效** | `ui/components/ai/completion/WorkspaceCompletionProvider.kt` 用 `ConcurrentHashMap` 按 `(workspaceId, cwd)` 全局共享索引，TTL 由 5s/60s 提至 120s/300s、上限由 500/80 提至 1200/150；`data/repository/WorkspaceRepository.kt` 维护 `fileMutationVersion`（`AtomicLong`），在 `writeText` / `importFile` / `createDirectory` / `writeAbsoluteText` / `deleteFile` / `executeCommand` / `startBackgroundCommand` 时递增触发失效。 | 本仓 `app/src/main/java/app/androidrik/rikkahub/ui/components/ai/completion/WorkspaceCompletionProvider.kt` 仍为实例级 5s/60s 缓存（上限 500/80）、无变更失效。可独立重写该机制，并修正两处粗糙点：补充重命名/移动与多工作区挂载维度，且后台命令应在**完成时**而非启动时递增版本。 |
| **中** | **群聊模板 & 复制群聊** | `data/model/GroupChat.kt` 定义 `GroupTemplate(id, name, members)`；`ui/pages/home/NewGroupChatSheet.kt` 支持保存/重命名/删除与一键套用；`ChatService.duplicateGroupConversation` 仅复制成员配置（清空 `phase` / `planMessageId` / `tasks`）。 | 本仓目前无群聊模板。可在 `GroupChatConfig` 上增量支持；**套用模板时必须剥离 MCP/Skill/工作区/Linux 等敏感授权，由用户重新确认**。 |
| **中低** | **群聊任务协作 UX（仅借界面形态，不借编排）** | ① 规划消息的「编辑规划 + 任务跳过/排序/附加要求」确认卡（`ui/components/message/ChatMessage.kt`、`ui/components/ai/GroupTasksPicker.kt`）；② 子 Agent 工作过程折叠摘要卡（运行中 spinner / 完成或失败标记 / 首行预览 / 耗时 / token）；③ `@成员` 直接点名补全与路由（`ui/components/ai/completion/GroupMentionCompletionProvider.kt`）；④ 群聊管理页按成员累计 token 用量展示。 | 本仓群聊聚焦讨论/主持人路由，尚缺“规划确认卡 + 子任务折叠摘要 + 群内 `@成员` 点名”。后续若拓展任务协作模式，可借鉴这些 UI 形态，但底层编排仍须走本仓授权、预算与压缩管线。 |
| **低** | **崩溃日志元信息头** | `utils/CrashHandler.kt` 写入 `Brand / Model / Device / Android (API) / ABI / Package / Version / Time / Thread`，且 `clearCrashed` 后保留日志文件供邮件 `ACTION_STREAM` 附件反馈。 | 本仓 `app/src/main/java/app/androidrik/rikkahub/utils/CrashHandler.kt` 已有脱敏堆栈、内存 log ring 与最近 5 份轮转，只需按需补充数行设备/版本元信息头；是否加反馈按钮视分发需求而定。 |
| **低** | **软件内离线许可查看页** | `ui/pages/setting/SettingLicensePage.kt` 从 `assets/licenses/` 读取并分 Tab 展示 `LICENSE.txt`（AGPL-3.0）与 `THIRD_PARTY_LICENSES.txt`。 | 本仓 `app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingAboutPage.kt` 目前点击开源许可直接外跳 GitHub URL。 |
| **低** | **全局搜索群聊发言者标注 & 标题跑马灯** | `ui/pages/search/SearchPage.kt` 显示主/审查/子 Agent 标签；会话列表与顶栏长标题改用 `basicMarquee()`。 | 已落地：搜索使用群聊发言者轻投影，避免 N+1 全量加载；会话标题仅在可见、允许动效且文字溢出时滚动。 |

## 三、已有等价 / 本仓已领先（勿替换）

| 域 | 本仓现状（取证） | 对比结论 |
|---|---|---|
| **群聊模型与安全隔离** | `app/src/main/java/app/androidrik/rikkahub/data/model/GroupChat.kt` 与 `GroupDiscussion.kt`：2–8 成员、`SELECTED / IN_ORDER / CUSTOM / ROUND_ROBIN / MODERATED` 五模式、四维硬预算（发言数/请求数/Token/时长）、公共群记忆、MCP/Skill/工作区/Linux 细粒度授权、JSON 引述式 `untrusted dialogue` 防注入、独立 `DrawerPanel.GROUPS` 抽屉及群聊感知压缩 | **本仓显著领先**，无需替换 |
| **群聊存储结构** | 本仓将群配置收口于 `upstreamConfig.groupChat` 并派生 `conversationKind()` 索引列 | 比 DC 新增 Room 列（v35→36）更利于备份互通与上游兼容 |
| **无工具轮次隔离** | DC 在 `data/ai/ChatRequestFactory.kt` 规划/汇总等无工具轮次清空 `workspaceId`，防止提醒器注入不可用工具说明；本仓 `forGroupChat` 已统一置空 `workspaceId` / `extraWorkspaceIds` 与相关能力 | **已有等价** |
| **崩溃现场留存** | 本仓 `CrashHandler.kt` 支持敏感文本脱敏、`Logging` 内存 ring 附加与 `MAX_CRASH_FILES = 5` 轮转 | **本仓更完善** |

## 四、不照搬（负面样本、隐患与源码级 Bug）

1. **LLM 自动审批工具调用（安全红线）**：`service/ChatService.kt` 的 `autoApprovePendingTools` + `data/ai/ChatRequestFactory.kt` 的 `decideToolApproval` 将 `planText` 与 `tool.input` 原文拼入提示词，仅解析首行 `APPROVE` / `DENY:` 即自动放行工具。既易被工具参数或规划文本提示注入劫持，也直接违反本仓「参数指纹审批 + 高危子集禁永久授权 + 模型不得代人审批」红线。
2. **并行子 Agent 共享同一可写工作区且无写隔离**：`followMainWorkspace` 直接让多个并行子 Agent 共用主 Agent 的同一可写工作区，缺乏路径锁或按车道串行约束，存在并发写覆盖风险。
3. **群聊直接禁用自动压缩**：`service/ChatService.kt` 中 `if (conversation.group != null) return null`，长群聊必然超窗。
4. **`PauseSubAgentSheet` 存在 ID 错配 Bug**：`ui/pages/chat/ChatPage.kt` 弹窗传入 `val agentId = assistant?.id`，而 `pauseSubAgent` 对比的是 `member.id`（`UUID.nameUUIDFromBytes("${role.name}:${assistantId ?: modelId}")`），按成员 ID 无法命中。
5. **“折叠状态持久化”名不副实**：`ui/components/message/ChatMessage.kt` 的 `GroupMessageCollapseState` 仅为进程级 `mutableStateMapOf<Uuid, Boolean>()`，杀进程即丢失（其 `README.md` 与 `_CHANGELOG.md` 描述为持久化）。
6. **`GroupMember.id` 派生冲突**：由 `role + (assistantId ?: modelId)` 哈希派生，导致同角色无法添加两个相同模型，且切换成员配置会改变历史归属 ID。
7. **搜索结果角色标签 N+1 全量加载**：`ui/pages/search/SearchVM.kt` 的 `loadRoleLabels` 对命中结果的每个会话调用 `getConversationById` 拉取整棵消息树仅为了提取角色文案。
8. **备份旧包名迁移做全局裸替换**：`data/sync/BackupManager.kt` 对整段 JSON 执行 `replace("\"me.rerere.rikkahub.", "\"com.re.rikkahub.DCarter.")`，可能误伤消息正文或提示词中的同名字符串。
9. **群聊提示词硬编码英文默认且无不可信边界封装**：与本仓将其他发言者文本以 JSON 结构化包裹并标明 `untrusted dialogue` 的隔离强度差距较大。

## 五、建议顺序

1. **优先（小成本、高回报）**：工作区 `@` 文件补全全局缓存 + `fileMutationVersion` 失效（补齐重命名/移动/多工作区与后台任务完成触发）。
2. **顺手**：`CrashHandler.kt` 补充设备/系统/ABI/包名/版本元信息头。
3. **按需立项**：群聊模板与复制群聊（剥离授权后套用）、群聊内 `@成员` 点名与任务折叠视图、软件内离线许可查看页、FTS 轻投影发言者标注。

## 六、落地记录

- **2026-12-29**：用户确认实施其中 7 项候选改进（已完成单测、Debug 构建、PJX110 真机验收并分批本地提交）：
  1. 工作区 `@` 文件补全全局缓存 + `fileMutationVersion` 变更失效（覆盖文件增删改/重命名/移动/合并恢复/挂载/命令及后台命令完成，支持单聊多工作区并区分来源；群聊不挂载个人助手工作区补全）。
  2. `CrashHandler` 崩溃文件新增 `===== environment =====` 元信息头（Brand/Model/Device/Android/API/ABI/Package/Version，空安全兼容 JVM 单测）。
  3. 群聊模板（保存/重命名/删除/套用）与复制群聊（空白历史），均强制剥离公开记忆、工具、MCP/Skill、工作区及 Linux 授权。
  4. 群聊 `@成员` 前导点名补全与路由（覆盖本条入队轮次且不改写群配置，支持多点名与含空格名称）。
  5. 群聊统一配置面板新增成员 Token 用量汇总（当前活跃分支口径）。
  6. 全局搜索结果新增群聊发言者轻投影标注（`message_node` 单节点按需解码，零 N+1，无 DB 迁移）。
  7. 聊天顶栏长标题接入 `basicMarquee()`，遵守 `LocalMotionTokens` / `rememberSystemReduceMotion()`。
  - **验收记录**：
    - 单元测试与构建：24 个目标单测套件共 169 项全部通过（0 失败 / 0 跳过）；`:app:assembleDebug` 构建通过；`audit_ime_trap.py`（`A=0, A'=0`，新增与修改文件无告警）及 `audit_docs_status.py`（`L=0, N=0`）通过。
    - 真机验收（`PJX110` / `app.androidrik.rikkahub.debug`，`app-arm64-v8a-debug.apk`）：`logcat` 全程零崩溃与零 `SQLiteException`，测试数据已清理。实测通过顶栏长标题 `basicMarquee()` 动画与布局、群聊模板保存/套用/重命名/删除与 IME 协同、顶栏及群聊列表复制群聊（空白历史与敏感授权未继承提示）、群聊前导 `@成员` 补全与插入（`当前选中` 标注，且未混入所绑工作区）、成员 Token 用量空态面板、以及 `SearchPage` 真实 SQLite FTS 查询。因设备无预存带消息群聊且既有工作区 `rikkahub_plus_ziyong` 的 `FILES` 根目录为空，单聊工作区文件补全弹层、非空成员 Token 用量累计、入队路由及搜索群聊发言者徽标渲染由前述单元测试与 `:app:assembleDebug` 覆盖验证。
  - 未做项：软件内离线许可查看页、规划确认流、LLM 自动审批、并行共享工作区。

- **2027-01-01**：补齐聊天侧栏和首页会话列表的长标题跑马灯，与顶栏共用 `conversationTitleMarquee()`。侧栏关闭、标题离开视口、页面不活跃、窗口失焦或开启减弱动效时，标题恢复单行省略。
  - Android 15 真机隔离同包测试 `conversationTitleMarqueeRespectsVisibilityAndReducedMotion` 通过，验证长标题在启用、停用和系统减弱动效切换时的排版。
