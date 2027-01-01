# 上游变更分析（综合版，2.4.11 → 2.5.6+，2026-09-12 重写，2026-10-13 复核）

### 2026-12-25 实施复核

以下记录更新 12 月 20 日和 24 日的评估。旧表中的候选排序保留作当时的评估快照。

- **Gemini #2464、#2482**　[GoogleProvider](../../ai/src/main/java/app/androidrik/ai/provider/providers/GoogleProvider.kt) 按新回复的轮次和原始位置回放搜索调用、搜索结果及客户端函数调用。同一轮的客户端结果集中放进下一条 user 消息。缺少轮次信息的存量历史仍按原分组规则处理，无法可靠还原已经丢失的顺序。
- **OpenRouter #2477**　原评估高估了字符串匹配的覆盖范围。部分流式失败丢失了 HTTP 状态，通用 429 换密钥也会跳过等待。[错误解析](../../ai/src/main/java/app/androidrik/ai/util/ErrorParser.kt) 现在保留非 2xx 的状态、`Retry-After` 和限流来源。[重试策略](../../app/src/main/java/app/androidrik/rikkahub/data/ai/GenerationErrorPolicy.kt) 受当前重试开关和预算约束，准入限流不换密钥，缺少等待头时依次至少等 5、15、30 秒，随后维持 30 秒下限。服务器要求超过十分钟且长于当前配置时停止本轮自动重试。
- **Kelivo #1705**　聊天生成遇到 HTTP 524 时停止自动重发和备用模型切换。媒体创建沿用[提交结果待确认](../../app/src/main/java/app/androidrik/rikkahub/service/MediaInterruption.kt)机制，已有任务 ID 时继续通过该 ID 查询。

### 2026-12-31 晚 台账销账总回写（源码 + git 历史逐项核对）

> 本节回写晚于下方所有 12 月评估快照。已逐项回 HEAD 源码与 `git log` 核实，**当前实施状态以本节为准**；各轮原表与「本轮只评不施 / 未实施」字样保留作评估当时留痕，不逐格改写历史。仅做文档回写，未改业务源码。

#### A. 12-31 新候选 4 项（已于当日晚全部实施并本地提交，均未 push）

| 候选 | 实施提交 | 落地要点 |
|---|---|---|
| P2 `#2522` 编辑历史消息覆盖原输入草稿 | `2ef669ff48` | `EditingDraftState.previousDraft` 快照随草稿持久化（向后兼容）；首次进入编辑快照正文/附件/引用/技能，`exitEditingMode` 与提交编辑（单击/长按）恢复原草稿；暂存附件纳入 `referencedLocalFileUrls` 防清理误删 |
| P2 华灯 `b2dd7dea6` annotation 畸形字段容错 | `9171484858` | `ChatCompletionsStreamDecoder` 与 `ChatCompletionsAPI` 两处 `parseAnnotations` 全链 `jsonObjectOrNull`/`jsonPrimitiveOrNull`，非 object/缺 type/非 primitive type 跳过，`url_citation` 子字段畸形兜底 `""`，不再中断流或响应；附混合畸形测试 |
| P3 `#2517` 长附件按需读取开关 | `9773f8579d` | `Settings.documentOnDemandRead`（默认 `true` 保持现状），接入 Preferences 编解码与备份 `TOOLS` 分类；关闭时不装配 `read_document` 且转换器直接内联全文；模型设置「上下文与压缩」分组 + Round-B Spec/台账 + 三语字符串 |
| P3 搜索取消联动（华灯 `950485999` 触发） | `06f9678306` | `search` 与 `common.http` 两处 `Call.await()` 在 `enqueue` 前注册 `invokeOnCancellation { cancel() }`；Bocha/Zhipu/Exa/DeepSeek 残余阻塞 `.execute()` 全改异步 `.await()` 并透传 `CancellationException`；附不联网取消/先取消/正常返回测试 |

- 三份 12-31 评估文档已先单独提交归档为 `5d090d8e5c`。

#### B. 此前各轮标「未实施 / 需拍板 / 观察未接」但源码已落地的条目（销账）

| 原条目与文档旧标记 | 核实结论与实施提交 |
|---|---|
| `#2497` DeepSeek Search API 图片搜索（12-29 表原判「本仓搜索源未接，不主动跟」） | **原判断有误，正式销账**：`c7bbbd7661`（12-26，另有设计文档 `83a80fb164`）已落地——`DeepSeekSearchService` 支持以文搜图、以图搜图与区域框选，`SearchTools`/`SearchImageExecutor`/`SearchImageCache`/`ImageSearchEncoder`、`ImageSearchSheet`、`SearchImageToolUI`、`SettingSearchDetailPage` 与工具计费计数全链路接入，附单测与真机验收测试 |
| `#2469` 未知扩展上传白名单（原需拍板）与 `#2492` `.eml` 被拒（原强化拍板） | **已落地销账**：`c099d38624`（12-29，吸收上游 `f9b7ba02c`）去掉扩展名白名单，改按文件开头内容嗅探（`detectTextCharset`：UTF-16 BOM、零字节与控制字符占比 >2% 判二进制），选择/分享导入/纯文本读取共用；`.eml`、`.dat` 等文本附件均可上传 |
| `#2464` Gemini 内置搜索 + MCP 并行回传丢 `thought_signature`（12-20 P2 候选）及 `#2482`（Vertex 同族强化） | **已落地销账**：`6e5531d4b2`（12-25，文首 12-25 实施复核已记代码实现）——`GoogleProvider`/`GoogleContentParts`/`StreamChunkHandler` 按轮次和原始位置回放搜索与函数调用并保留签名；附 `GoogleSearchTraceReplayTest` 回放上游 trace `d3f128f34`/`14d60e44e` |
| `#2478` S3 自定义 prefix 与设备隔离（12-20 P3） | **主路径已落地销账**：`d0dd1bcdb3`（12-24）`S3Config.path` 自定义存放目录 + `backupPrefix()` + `containsBackup` 直属目录防越界；「每设备独立文件夹」由不同设备各填不同 `path` 实现（代码注释明示此用途），不再单加 `deviceTag` 文件名字段 |
| `#2463` 助手记忆导出/导入（12-20 P3） | **已落地销账**：`a67a95c89e`（12-25，`AssistantMemoryTransfer` + `MemoryImportExportDialogs`），`1792d746f8` / `84b5441cb9` 补强 |
| `7a8a55164` 工作区新建文件夹 + 多选导入、`12d343db0` safe-mode 报错复制提示（12-20 两条 P3） | **均已落地销账**：`7a8a551646`（并由 `a67a95c89e` 扩展目录创建后端）；safe-mode `9f378d791a`（`safe_mode_report_hint` 已接入页面） |
| 12-20 上游其余 P3 五件与悬浮窗需拍板 | **全部已落地**：HTTP/1.1 `6a4582876c`、`/tmp` 1777 粘滞位 + proot `.105` `d8cd94848f`、导出图思考链字体/缩放 `e7b19646dc`、Codex `0.177.4` `c2c3398256`、自研悬浮窗替换 FloatingX `61d87656e3` |
| 12-20 peer P3 三件（SavedState 闸门 / `reasoningTokens` / 瞬态错误文案） | **全部已落地**：`8dad2e6c43` / `7530f0c06e` / `4ea122e441` |
| 12-27 新候选 5 + 需拍板 4 中的 3 项 | **全部已落地**：DiffView 截断 `ef5f82e0fe`、remend 锁 `^1.5.3` `28a0e14a9d`、MCP 改 URL 清 OAuth `d9e8648a19`、Temperature/TopP 逗号小数 `3e67c182b0`、AnySearch `31df575925`；ChatGPT SIWC `1da6f23bd6`（后续加固 `867451ed04`/`02ea3de0a1`）、mcp4k `41900b8f47` + MCP 技能 `70b33a25df`、多工作区 `aba5430bcb`；仅 `#2488` API Key 保险库为用户拍板**不做**（非待办） |
| 12-29 上游新候选 6 + 需拍板 2 | **全部已落地**：压缩流式化与常驻失败卡 `96c3c28b0c`（加固 `ed998c1ebd`）、请求体流式 JSON 与节点分批 `2786e67859`、上传内容嗅探 `c099d38624`、长附件 `read_document` 按需读取 `36ac1697f2`、Google schema 白名单 `561f075747`（迁移 `9670c8aa40`）、提供商类别筛选 `7c945ea7f6`（修正 `c0a4ff45d6`）；云沙箱工作区 `439e2fd5e6`（重名异常 `fcdaa2606b`、交互终端 `3daa192038`）、快速模型自动审批 `f7c1160876`（范围与恢复加固 `14b8673d25`） |
| `#2519` MCP Custom Timeout（原列观察小项） | **已落地 `085226dfb4`（12-31 晚）**。按服务器 `McpCommonOptions.timeoutSeconds`（默认 120s，范围 10–3600s）配置工具请求超时。`McpManager` 在每次调用时读取目标服务器的配置，同时设置 SDK 请求超时和额外 60s 的外层余量（默认共 180s），改超时不断连。折叠桥与群聊 MCP 同步接入，编辑页提供三语输入项，JSON 导入支持 `timeoutSeconds`。 |
| `#2504` 对话内嵌 HTML 与网络 SVG（12-29 观察） | **HTML/卡片主体已有等价**：`#2467` 包 1–5（12-26 前已落地，统一自适应卡片引擎 + HTML/SVG 卡片）覆盖 HTML 卡片主体；仅「纯网络 SVG 直链图片在 Markdown 中直接渲染」维持样本观察，不列未接大项 |

#### C. 核实后仍未实施 / 维持观察的剩余项（防误销清单）

- **仍开的正式候选 / 需拍板（9 项；含 1 项暂缓、1 项 P2 校准与 1 项 P3 为 2027-01-01 专项评估新增待拍板）**：
  1. 敏感工具身份级瞬态化（Eta 首轮 #24 / §13.1 #3，P2，需先拍板敏感工具范围与默认开关）；
  2. 百炼 `fun-asr-realtime` DashScope 经典协议（`#2460`，P3，`DashScopeASRController` 仍只有 OpenAI Realtime 协议，需真实 API Key 联调）；
  3. 出站敏感文本过滤 / 落盘明文凭据治理（L3Hub `6fc592b62` + NMoi `64871d9`；2027-01-01 NMoi 专项补参考并扩落点）：仍需拍板策略边界，会改用户数据。NMoi `storage/src/validate.rs` 深度体检（四类文本保存面、只报 Warning/不回显）+ `heal.rs` 手动原地修复（同步重建归档 ref/哈希/引用/物化文件）可作落盘修复参考，但不是全盘扫描/安全擦除。其脱敏仅归档 capture、手动 FFI、库修复等窄路径，普通出站无现成 DLP；本仓候选扩列「工具输出写原输出副本/送去总结前先做凭据脱敏」，先核对调用链。详见 [nmoi-agent.md §13.11](../references/other-projects/nmoi-agent.md)；
  4. 大依赖批升级（12-09 起挂账，若做需按当前上游版本矩阵单开分支重评）；
  5. TodoWrite 回执瘦身（12-12 候选 7，用户拍板**暂缓**，`TodoTools.kt` 仍为全量回执）；
  6. **NMoi D648 持久化报错块（P2，2027-01-01 评估新增，待拍板）**：终态失败保留为可关闭的会话内 UI 提示（类别/状态码/文本不进模型上下文），补本仓仅内存、约 5 秒自动消失的错误卡；红线是出向请求跳过整条「只剩报错」的消息、取消/停止不记失败。证据与落点见 [nmoi-agent.md §13.10](../references/other-projects/nmoi-agent.md)；
  7. **NMoi D648 子代理状态查询（P3，2027-01-01 评估新增，待拍板/可选）**：按 `run_id` 只读查询运行终态与失败原因，本仓已有通知、`await_background_tasks` 与运行账本，不改成轮询、优先级低于报错块；证据与落点同上。
  8. **NMoi 自动压缩先扣固定开销（P2 校准项，2027-01-01 专项评估新增，待拍板）**：先核实本仓聊天自动压缩比例是否把系统提示、工具 Schema、常驻世界书当可压缩内容；若是，先扣最坏情况固定占用 + 输出预留，再以真实 usage 验证。NMoi 的 `Budget::with_reserve_fixed` 只在定义/测试，生产 FFI 未传入（固定成本为 0），缓存回本公式也未见生产闭环；借正确口径，不照搬未验证阈值/公式。证据见 [nmoi-agent.md §13.11](../references/other-projects/nmoi-agent.md)；
  9. **NMoi 四模态上下文清单（P3，2027-01-01 专项评估新增，待拍板）**：本仓 `ContextImageEvictionTransformer` 只管 Image；可扩展视频/音频/PDF 分类限额（NMoi 默认 20/4/4/4、硬顶 100、同类淘汰）、模型能力准入与转写/抽帧/换模型建议。NMoi 清单纯进程内存会丢「本轮媒体」状态，本仓需明确状态归属。同节另记流式退化只剪 reasoning 重复段为 P3 可选观察，不单列正式项。
  - 另：`#2488` 工作区终端 API Key 保险库为用户已拍板**不做**，不计待办。
- **Eta #22「中断工具批次补桩」持久化半边**：核心风险已由请求侧 `ToolResultBalancingTransformer`（`506f869012`）覆盖——对缺结果的工具调用合成 `"do not re-run it automatically, ask the user first"`（`_meta.synthesized=true`）防 provider 拒收与模型重跑副作用工具，`AgentRunReconciler` 标 run 中断。差异仅在「是否把补桩写回持久会话」，降为可选增强，不再计独立 P2 缺口。
- **观察且源码核实仍未做的小项**：`#2506` 端侧离线 TinyASR、`#2512` 日历修改/删除（`CalendarTool.kt` 现仅查询/创建）、`#2515` MCP 手动自定义图标、`#2480` SSH 工作区 skill 挂载、`#2483` 单 `~` 删除线、`#2485` Ateve / `#2495` Keenable 搜索源、`#2504` 纯网络 SVG 直链渲染样本观察。
- **`#2501` 自定义提供商语音模型**：部分已有等价——TTS `TTSProviderSetting.OpenAI` 支持自定义 `baseUrl`/`model`/`voice` 走 `${baseUrl}/audio/speech`，ASR `OpenAIRealtime` 支持自定义 `websocketUrl`/`model`；未统一立项的是「直接把任意聊天提供商的语音模型挂为 ASR/TTS」，维持观察不列候选。

---

> **本仓说明**：本文写于私有开发仓的开发过程中，恢复时已按本仓实际改写——提交短哈希已重映射到本仓历史中的对应提交（映射不上的说明该提交未随本仓发布）；`<work>` / `<device>` / `<tmp>` 等尖括号串是路径与设备信息的占位符。本仓基线 = 上游 `2c980642`（RikkaHub `2.4.5`），此后对上游修复/功能按需**人工评估吸收**（不做 ff-only 同步、改动不回推上游）；包名 `app.androidrik.rikkahub`、显示名 **Neomix**、发布分支 `master`、**已发首个正式版 `v1.0.27`**（当前源码 `1.0.28-beta.27 (331)`（预发布）；**自 `beta.7` 起随 release 提供 arm64-v8a APK 资产**，更早版本仅 tag、无资产；tag 触发的 CI 发版流水线自 `beta.14` 起启用）。

> **同步点（2026-12-31 更新）**：已评估到上游 **`80c0440ae`**（2026-12-31 16:50 +0800，`versionName` 仍 `3.5.1`）。12-30 已吸收至 `d5ff9163d` 之后代码仅 **2 提交**（`7e8ec7057` STA1N 换域名——本仓无内置 STA1N 源，不适用；`80c0440ae` README 赞助位改顶部横幅——不适用），**代码提交新候选 0**。issue 扫描新增 **`#2506–#2522`**（17 个，其中 5 个已 closed）：**新候选 2**——**P2×1**（`#2522` 编辑历史消息覆盖输入框未发送草稿、且持久化草稿同步覆盖原草稿）与 **P3×1**（`#2517` 长文件按需读取增加开关）；**不同构免疫/反向印证 1**（`#2518` 自定义 `LocalClipboard` 触发系统选择工具栏崩溃，反证本仓 12-30 不跟 `090f23017` 正确）+ **已有等价/已闭环 4**（含 `#2508` 世界书 sticky、`#2513` 软链删除已随 12-30 P0 落地）+ 观察若干。peer 24 克隆复检与 peer 侧候选见 [peer-verdicts §二十](../research/peer-verdicts-2026-11-08.md)。本轮**只评不施**，仅回写评估文档（未提交）。

> **同步点（2026-12-30 更新）**：已评估并分批吸收至上游 **`d5ff9163d`**（`versionName` `3.5.1`），补记前批 `4da52bd79..fa19282c3`（3 提交）与本批 `fa19282c3..d5ff9163d`（8 提交）。前批已吸收 `a676fe05c`（`214b313844`）与 `e9ced3b54` + `fa19282c3`（`ce8c690734`）；本批按 **P0 → P2 → P3** 分批落地 **4 条**：**P0** `5b0ce0008`（`287145bab6` 软链安全递归删除 + 本地 `SkillDirectoryScan`/`GroupWorkspaceStore`/`StorageUsageManager.deleteTree` 悬空软链补漏）、**P2** `94a1c7f2e`（`58eb8cf6f4` 工作区文件链接与图片三后端打开 + `WorkspaceFilePathTest`）、**P2/P3** `7c4d608b1`（`3daa192038` 云沙箱交互式终端，`AGENTS.md` 与 `LeasedTerminalTransport` / `SandboxSessions` 既有加固融合）、**P3** `c8a5486ce`（`b9dd2d68a6` 创建分支可选从上次压缩处开始，双轨检查点与稀疏/完整路径迁移适配）。**不跟/免疫/不适用 4 条**：`090f23017`（本地结构化引用与 `BetterText` 原生菜单选区已领先）、`1b76bd44d`（本地 `WorkspaceDetailVM.init` 已无条件 `loadWorkspace()` 免疫 `#2510`）、`f7f429f41` / `d5ff9163d`（版本号 `3.5.0` / `3.5.1` bump）。见「2026-12-30 同步与分批吸收」。

> **同步点（2026-12-29 更新）**：已评估到上游 **`4da52bd79`**（2026-12-29 17:05 +0800，`versionName` 仍 `3.4.1`），`ad431bc5b` 之后新增 **14 提交**（逐条见「2026-12-29 同步」）；issue 扫描新增 **#2496–#2505**。本轮**新候选 6**（**P2×4**：压缩流式化与失败错误卡常驻 `179cf36be`+`26c320077`、请求体流式 JSON 编码与节点分批写 `7b028a40c`、上传文件按内容嗅探 `f9b7ba02c`（回应 `#2469/#2492`）、长附件按需读取 `194e83f1b`；**P3×2**：Google 工具 schema 白名单 `559c1dafc`、提供商列表类别筛选 `db68fa6d4`）+ **需拍板 2**（云沙箱工作区 `439e2fd5e`+`a8857476b`、快速模型自动审批 `4da52bd79`）+ **不跟 1**（新希望商业推荐位 `051cadede`）+ **已有等价 1**（skill-creator 远端规避 `4768fe365`）。本轮**只评不施**；peer 侧复检见 [peer-verdicts §十九](../research/peer-verdicts-2026-11-08.md)。

> **同步点（2026-12-27 更新）**：已评估到上游 **`ad431bc5b`**（2026-12-27 17:47 +0800，`versionName` 仍 `3.4.1`），`3a6ee1224` 之后新增 **20 提交**（逐条见「2026-12-27 同步」）；issue 扫描覆盖 **#2485–#2495**（#2485 已在 12-24 记，新增 #2486–#2495 十件）。本轮**新候选 5**（**P2×3**：`ded60289b` DiffView 超长行崩溃截断（#2491）、`#2494` Web 公式内 `<` 被 remend 截断（本仓实测复现，`remend@1.5.3` 实测已修）、`0fd273067` 子集「MCP 改 URL 丢弃 OAuth 并取消进行中授权」；**P3×2**：`b9d502933` 残件 Temperature/TopP 接受逗号小数点、`9c2afcaa0` AnySearch 搜索源）+ **需拍板 4**（ChatGPT SIWC 三包 `52073b7f1`+`d02925f23`+`ee8079944` 更新 12-12 旧挂账、`ad431bc5b` 同时绑定多工作区、`abf370ac8` MCP 技能 SEP-2640、`#2488` 工作区终端 API Key 保险库）；`#2469` 白名单拍板项获 `#2492`（`.eml`）旁证强化。本轮**只评不施**。

> **同步点（2026-12-24 更新）**：已评估到上游 **`3a6ee1224`**（2026-12-22 12:14 +0800；**tag `3.4.1` = `52656fa1f`**，Release 2026-12-21 23:19 +0800），`00154fa00` 之后新增 **6 提交**（逐条见「2026-12-24 同步」），issue 扫描新增 **#2479–#2486**。**候选 5**：**P1** `a09e4dc54` 数据库报损坏不再删库 + FTS 索引损坏只重建（本仓 requery 工厂仍用默认 `onCorruption`，风险同构）；**P3×4** `8248807a0` S3 自定义存放路径（关闭 #2478）、`#2486` 透明度滑条小数逗号 locale、`#2484` Gemini 工具 schema `deprecated` 字段、`411cda2ca`+`52656fa1f` web 文件夹滚轮与发送后置顶（#2433）；**已有等价 1** `3a6ee1224` OpenRouter admission 429 自动重试（Fixes #2477，本仓 429 通用重试/换 key 已覆盖）；**不适用 2**（版本 bump、README 赞助商）。issue 侧 `#2482`（Vertex Gemini 搜索+记忆/搜索工具丢 `thought_signature`）与 `#2464` 同族、强化既有 P2 候选；`#2479` 老版本丢库 closed 佐证 DB 候选；`#2480`/#2481/#2483 观察，`#2485` Ateve 搜索源不跟/待拍板。peer 23 克隆 15 源有新增约 510 条（−merges 437）、8 源零新增，无新 peer 候选（L3Hub `d2e70bd65` 与 DB 候选同族、作旁证）。本轮只评不施。**2026-12-24 晚吸收实施（工作树未提交）**：候选 1/2/3/4 已落地并验证（真机 `MessageIndexCorruptionTest` OK (1 test)）；候选 5 仅移植文件夹栏滚轮与 `MessageDtoRole` 类型收窄，发送后置顶未移植（本仓无 `chatScrollMode` 设置，且此前已定保留三态、不移植用户消息置顶）。

> **同步点（2026-12-21 更新）**：已评估到上游 **`00154fa00`**（2026-12-21 01:25 +0800，版本仍 `3.4.0`），`7a8a55164` 之后追加 **3 提交**（均文档：`328d9b7fd` README 赞助商文案；`1f8672458`+`00154fa00` 新增 `docs/rust-server-migration/` 四篇设计提案），**#2478 之后无新 issue**。判决：README 不适用；Rust Server 迁移方案列**观察（架构路线，不跟、无代码）**，详见「2026-12-21 早间增量」。候选池不变（P2 `#2464` + P3×5 + 需拍板 `#2469`）。**本地进度**：12-20 落地 11 笔 + 12-20 晚至 12-21 早新增 **18 笔**（IM 模式阶段 1+2、性能批等）均已推送 `origin/master`（HEAD `b39e21b56d`）。本轮只评不施。

> **同步点（2026-12-20 更新）**：已评估到上游 **`7a8a55164`**（2026-12-20 16:41 +0800，版本仍 `3.4.0`）：`077924ae2c` 之后共 **10 提交**（逐条见「2026-12-20 同步」），`5ba2690245` 之后追加 **2 提交**（`12d343db0` safe-mode 提示、`7a8a55164` 工作区文件页新建文件夹+多选导入，Fixes #2471），并补扫 **issue #2451–#2478**（逐条见「2026-12-20 issue 扫描」）。**issue 新增候选 6**（P2×1：`#2464` Gemini 内置搜索+MCP 回传 parts 重排/拆消息；P3×5：`7a8a55164` 工作区新建文件夹+多选导入、`12d343db0` safe-mode 报错提示、`#2460` 百炼 Fun-ASR 经典协议、`#2463` 助手记忆导出/导入、`#2478` S3 前缀/设备标签）+ **需拍板 1**（`#2469` 未知扩展上传白名单）+ **已有等价 7**（`#2452`/`#2456`/`#2468` 已落地、`#2470`/`#2474`/`#2477`/`#1805`）。**提交候选 5（均 P3）**：`a257c2561` 强制 HTTP/1.1 开关、`5ba269024` /tmp 粘滞位、`7336c1857` proot 5.1.107.105（三者含 #2468）、`52c54de5d` 导出图片思考链字体缩放（正文已有等价）、`526cc33d9` Codex 0.177.4；**需拍板 1**：`dd4325200`+`f635764d4` 自研悬浮窗替换 FloatingX（新增 `:ui` 模块，本仓 5 处调用面 + Phone Use 虚拟屏）；**不跟 1**：`3e5c0f288` 砂糖酒馆推荐提供商；**已有等价 1**：`52c54de5d` 正文部分。peer 侧 23 克隆 13 源有新增约 1816 条、9 源零新增；判决见 [peer-verdicts §十六](../research/peer-verdicts-2026-11-08.md)。本轮只评不施。

> **同步点（2026-12-12 更新）**：已评估到上游 **`077924ae2c`**（版本号 `3.4.0`），`619fe7c753` 之后共 **9 提交**（逐条见「2026-12-12 同步」）；issue 扫描到 **#2450**。本轮评估后同日落地 P3×6（上游侧 `localeFilters` 补 `zh-rCN` / 月日日期格式 / 导出多选工具栏无障碍 / 块级公式复制，peer 侧同 id `tool_call_id` 隔离 / `BackupForegroundService` 改 `stopSelf(startId)`；提交 `db397df2e4` / `fbfc325ad0` / `de138305a7` / `8d1ff646a7` / `14ef95ce4b` + `46a4f79ae3` / `72bcc2ee1b`，已推送并随 `1.0.28-beta.29` 发布），任务清单回执瘦身暂缓，需拍板 2（ChatGPT 订阅登录迁移到官方 SIWC、IM 模式首页）搁置；peer 23 个克隆 13 个有新增约 506 条；另核实 6 条旧挂账已落地。

> **同步点（2026-12-09 更新）**：已评估到上游 **`619fe7c753`**（2026-12-08 17:24），`8dd1d5824` 之后共 **14 提交**（逐条见「2026-12-09 同步」）；issue 扫描到 **#2440**。本轮评估后同日落地 P2×4 + 简繁补丁（`ec478af9f1` / `a50eed2b66` / `aad62ad04a` / `0b12e7badb` / `e12a198ff5`），其余候选 6 + 依赖批 1（P2）未动；已有等价 4（compileSdk 37.2 / #2422 音量键 / #2425 模型目录 / #2415 日志摘要）；peer 19 个克隆 12 个有新增共 1385 条。12-05 四条候选与 12-06 四条候选均已在本地落地，Thinking Machines 图标仍挂账。

> **同步点（2026-12-05 更新）**：已评估到上游 **`496c6311d3`**（版本号已 bump 到 `3.3.4`），`c08d72003` 之后共 **19 提交**（逐条见「2026-12-05 同步」）；issue 扫描到 **#2420**。本轮**只评不施**：候选 4（P2 Realtime 听写末段丢失 + P3 节点 JSON 坏行隔离 / Gemini xhigh / MCP `instructions`）；已有等价：提交侧 4（草稿持久化 / 图片长边 / `conversation_search` 限助手 / Google 模型列表），issue 侧 5（#2415 / #2394 / #2396 / #2398 / #2419）；发送后滚动三连已由 12-01 / 12-03 专项覆盖。勘误：11-24 节「#2382 不适用」判错。

> **同步点（2026-11-18 更新）**：已评估到上游 **`41d77f1ed`**（2026-11-17），`bfac2440c` 之后共 **2 提交**（逐条见「2026-11-18 同步评估」）。**候选 2（均 P3、只评不施）**：`63a5192d8` 消息概览标出压缩点（本仓 ChatListPreview 有同构宿主，增量 = 压缩点卡片 + 摘要入搜索）、`41d77f1ed` 快速入门页（onboarding 线，若跟只取通用引导思路与未配置模型提示卡，DeepSeek tab 不跟——本仓导入线已更强）。peer 侧同轮判决见 [peer-verdicts §十](../research/peer-verdicts-2026-11-08.md)。

> **同步点（2026-11-14 更新）**：已评估到上游 **`64452581d`**（tag `3.2.0`），`90269e39d` 之后共 **5 提交**（逐条见「2026-11-14 同步评估」）；issue 扫描维持 #2312。**唯一吸收候选 `c1c3c4d12`（message_node 复合索引）已当日落地**（fork `0bf49eed4`，DB 68→69）；`66149047e` 不跟、`3adeba476` 等价、Phone Use 两件不适用；**#2271（Mistral 422）确认关闭——本仓修复与上游语义一致，挂账销账**。peer 侧同轮评估见 [peer-verdicts §七](../research/peer-verdicts-2026-11-08.md)。**同日晚复查：`upstream/master` 仍为 `64452581d`，无新增提交**（全量 peer 复检见 [peer-verdicts §八](../research/peer-verdicts-2026-11-08.md)。**2026-11-15 本仓独立修复两条上游相关项**：#2317 空候选整条消失（75e669636，含落库前拦截空回复）与 Gemini 独立 `thoughtSignature` part 容忍 + 禁用签名推理编辑（d6f8140d1，判据 #14「不改写带签名产出块」同族的容错面）；上游侧无新增提交。）

> **同步点（2026-11-17 更新）**：已评估到上游 **`bfac2440c`**（tag **`3.3.0`**），`64452581d` 之后共 **14 提交**（逐条见「2026-11-17 同步评估」）；issue 扫描 #2330–#2335（均由本批提交关闭，无新增 open 挂账）。**候选 5**：`fab0c077d` 工作区挂载共享存储（P2，与本仓草稿 `design-workspace-external-directories.md` 同题）、`27976e4da` 安全模式清超大设置（P2）、`f361bbc11` DeepSeek TTS/ASR（P3）、`cfb7d9613` 段落拆多气泡（P3）、Gemini trace 回归补用例（P3）；**已有等价 2**：`f93764e6a` DeepSeek 导入（本仓分支树/幂等/隔离更全）、`2898c3dea` thoughtSignature 兜底（本仓 d6f8140d1 同日独立修复）；**不同构免疫 1**：`a75f3f9cd` 弹窗宿主坑（本仓 CardGroup 常驻节点免疫）；**不适用 6**。本轮 fetch 方式变更：本机 7890 代理挂、https 全部连不上，改走 SSH fetch（Neomix 仓内临时 `upstream-fresh/master`，未改 remote 配置）。

> **同步点（2026-11-07 更新）**：已评估到上游 **`fe5a28f9a`**（2026-11-07，上游 HEAD，已发 `3.1.2`），`903e058b9` 之后共 **25 提交**（逐条见「2026-11-07 同步评估」）；issue 扫描到 **#2304**。**当日已吸收落地**：bettertext bump v0.1.5（#2285/#2301）、`3733bac8f` DAO/仓库部分（本仓确认 #2299 同构孤儿收藏 bug 后修复）、`6328f4a8d` 余额查询 POST+JSON、`b40d7a273` 顶栏胶囊（方案定案「两套共存加开关」，haze 维持 2.0.1）；**等价五条**：`e011970cb`（跳板机）、`dba9fa574`（收藏去重）、`ae599e8d7`（图片压缩缓存，本仓 MediaEncodingCache 覆盖热路径）、`e85c1d901`（压缩直填，NumericDialogField 领先）、`88dee920c`（世界书拖拽，本仓整页领先）；**大体等价**：`4ebfde221`+`27ef05ede`（后台任务三件套/任务中心/进程树杀本仓均已领先，唯一缺口「任务完成主动通知模型」挂账待专项批次）。用户拍板不跟：`bbae6d3a7`+`6687f636c` 推荐提供商弹窗线；`c512338d5` deps update 稍后。详见文末实施记录。

> **同步点（2026-11-10 更新）**：已评估到上游 **`8a837b27e`**（2026-11-10，上游 HEAD），`fe5a28f9a` 之后共 **16 提交**（逐条见「2026-11-10 同步评估」）；issue 扫描到 **#2310**。本批**只评不施**（未改源码、未提交）：**吸收 0 条**；**候选 8 条**——`bcc649abc` 一轮中途自动压缩（P2）、`5b7ca774b` 对话地图滑动卡顿（P2）、`921427f95` web 输入 token 取最后一次（P2，连带补 `UIMessage.lastUsage` 旧账）、`e1667163c` 的两处残件（P2：`signature_delta` 累加 / 非流式相邻 thinking 不合并）、`62d6acd31` 通知权限卡（P3）、`90fe936ed` 信任用户 CA（P3，需拍板）、`1c93ca72c` 500k token 调试对话（P3）、`9bc0fd658` 默认提供商全开（**用户 2026-11-10 已放弃，不再列为候选**）（P3，需拍板）；**已有等价 2 条**（`5863c4e4c` 地图搜索框悬浮、`0cd90ef12` 比例自动压缩——本仓压缩引擎更强，仅「压缩组装搬离主线程」留 P3 残件）；**不跟/不适用 6 条**（`25b70392a`+`ffb1c79e1` Phone Use 线、`da498cb2d` STA1N、`7691e385d`/`8a837b27e` i18n、`9135903d1` specialUse）。issue **#2306 多图上传跳过图片编辑＝本仓同构 bug（`ChatFilesPickerSheet.kt:125`）**，待用户拍板立项。

> **同步点（2026-11-11 更新）**：已评估到上游 **`90269e39d`**（2026-11-10 HEAD，已发 `3.2.0`），`8a837b27e` 之后共 **6 提交**（逐条见「2026-11-11 同步评估」）；issue 扫描到 **#2312**。本批评估阶段只评不施，随后按用户指令落地 `d3ef8174b`（Mistral 422 修复，本地未提交）。**吸收候选 2 条**——`d3ef8174b` Mistral 推理多轮 422（P2，已修 + 解析丢字同构风险实核）、`055faeb38` 快捷消息换行/长按替换（P3，即 11-10 轮 #2305 挂账项，源码已到手）；**已有等价 1 条**（`88a11a3b2` 模型面板手动刷新——本仓模型目录线刷新/错误/保留旧列表更强）；**不适用 3 条**（3.2.0 版本号、publish skill、README）。issue：**#2311 gpt-6 内置生图崩溃＝已关闭（2026-11-19 复核：结构性免疫，见「2026-11-19 issue 复核」）**；**#2312 自定义压缩提示词＝已有等价**（`Settings.compressPrompt` 全局可编辑 + `{content}`/`{target_tokens}`/`{additional_context}` 变量 + 手动压缩附加指令 + 一键重置；2026-11-11 复核修正原「无自定义位」误判）。

> **同步点（2026-11-03 更新）**：已评估到上游 **`903e058b9`**，`a5db9c9b7` 之后共 **3 提交**；issue 扫描到 **#2290**。按用户指定分四批落地：收藏重复 key 防崩、设置页局域网权限入口、OCR 配置失效明确报错、多关键词模型搜索。`20e9ddcc5`（配色库去 submodule）暂缓；后台 shell PR #2268 仍未合并，继续专项观察。详见文末「2026-11-03 同步评估与四批吸收」。

> **同步点（2026-10-31 更新）**：已评估到上游 **`a5db9c9b7`**（2026-10-29，上游 HEAD，版本 `3.1.1`+dev），本批 `ad2c4430d`..`a5db9c9b7` 共 **10 提交**（逐条见「2026-10-31 同步评估」）：**两条 P1 已吸收（fork `beb6fb1fb`）**——`1575d179d`（空 role 崩溃容错 + 3 条回归用例）、`79f4b6fb2`（SAF 导出防闪退两处）；**余吸收候选**：`a046505a6`（加号面板滚动，P2）、`a5db9c9b7`（Tinyfish purpose，P2）、`eb530b0ff` 的 LatexText 行距正则（P3）、`281c9525a`（停止后队列卡住，P2 待核）、`a1c61c3cb`+`fa5d5f3f6`+`20c24e7d3`（构建/依赖小件，P3 一批）；已等价 3 条（`2c4d1979c` 本仓 10-25 已修同根因、`50bb57857` 决策 8 覆盖更强、`4af510624` 前批已结）；不跟 4 条（BetterText 迁移、ANSI 色块等）。**未合入分支 `feat/background-shell` 两条（shell 后台命令 + 会话收件箱）记账观察**。issue 扫描至 #2275，**#2271（Mistral 422 reasoning_content，open）本仓同构风险**。
> **同步点（2026-11-01 更新）**：按用户指定吸收 2026-10-24 起挂起的最后一条候选 **`41ce12f66`（models.dev 模型元数据）**，fork **`b9a95f0d4`**——ai 侧 `ModelsDevCatalog` + 注册表 catalog 优先、app 侧 `ModelsDevUpdater` + 内置快照（每日 ETag 刷新）+ 本仓补上的 `contextLength` 消费全部落地。数据覆盖核对与取舍见文末「2026-11-01 models.dev 模型元数据落地」一节。
> **同步点（2026-10-16 晚间更新）**：逐条评估已跟进到上游 **`cfb503d8c`（2026-10-16 的 master HEAD）**，上游版本仍是 **`2.5.6`**（后续提交均未发版）。最新一节见下方「2026-10-16 同步」；再前一节为「2026-10-15 同步」。
> **同步点（2026-10-19 更新）**：已评估到上游 **`42896e5ad`**（本批 `aae986e55`..`42896e5ad` 共 29 提交，逐条结论见「2026-10-19 同步评估」一节）；上游同日 `bump version to 3.0.0`。**本批唯一缺口 `675e59f0d`（Responses API `function_call_output`）已于当日落地（fork `8b85aa3a4`）**，无遗留待吸收项。
> **同步点（2026-10-20 更新）**：已评估到上游 **`e5bb70730`**（本批 `42896e5ad`..`e5bb70730` 共 6 提交，见「2026-10-20 同步评估」）。3 条已吸收（`aaa8d2883` / `e53536283` / `d856ddf17`），版本号与发版 skill 两条跳过；**`318cffef6` OAuth 订阅登录（#2186）经评估后决定暂不做**，缺口清单记在该节专项表。
> **同日专项**：另**单独吸收**了更早未移植的 `5a90c0548`（用量统计流水表，DB v44），见「2026-10-20 专项吸收：用量统计流水」一节——它不在本批 fetch 区间内，是本仓 346 个「上游有、本仓无」存量里按用户指定方向挑的一条。
> **同步点（2026-10-20 晚，beta.5 发版前复核）**：`e5bb70730` 之后上游又有 4 个提交（HEAD `5203601f7`，上游已发 tag `3.1.0` / `eeef60b22`）。其中**又吸收 2 条**：`bc4a6f47e`（输入区图片预览 / 多图左右切换 / 预览内进画板，fork `15e3d8c9e`）、`17d06d26f`（新建/导入提供商后清空搜索并滚到新项，fork `1ddb87d8e`）。**尚余 3 条未评估**：`5203601f7`（全局禁用 overscroll 回弹）、`8bb488e3a`（工具步骤显示执行耗时）、`fe55bff7f`（提供商类型名与「订阅」类型）。本仓「上游有、本仓无」累计 **350** 个提交（含历史存量 346 + 本批未评估 3 + 刻意不做 1）。
> **同步点（2026-10-21 更新）**：已评估到上游 **`815e9c20b`**（`3.1.0-15-g815e9c20b`，2026-10-21 16:26），本批 `5203601f7`..`815e9c20b` 共 **10 提交**；10-20 遗留的 3 条一并结案：`5203601f7` **已与本仓等价**（`Theme.kt` 的 `LocalOverscrollFactory provides null`）、`fe55bff7f` **不适用**、`8bb488e3a` 列 P2 候选。10 条新提交里只有 **`2aafd708f`（技能删除/校验）** 值得考虑吸收；其余因架构/范围不跟（PDF 替换、渠道 flavor、赞助商、i18n 工具链、远程 SSH）。同期 issue 窗口 **60 条**（22 open / 38 新近 closed）评估见「2026-10-21 issue 评估」；本仓 `upstream/master..HEAD` = **1232**、`HEAD..upstream/master` = **360**。
> **同步点（2026-10-24 更新，master 跟进）**：上游 `43f1a5df2` 之后的 **10 提交全部结案**（同步点推进到上游 HEAD **`f267e8478`**）。其中 8 条由 `chore/remove-tikz` 分支先行吸收（悬浮窗两步 + 修复、`487e229f7`、`9dcb4fa44`），本日**移植回 master**——用户要求 master 保留 TikZ，分支的 TikZ 移除、纯 Kotlin PDF 提取、applicationId 共存改包、临时诊断 4 项**不随移植**；`2b4694ba7` 已随 FloatingX 3 迁移（`f066e3f64`）吸收。剩余 2 条本日直接吸收：`f267e8478`（JLatexMath keep 收窄）、`537f3b0ed`（Gradle 8g 并行）。`fcb4bfe4e`（Tavily）同日已按用户指定跟进吸收（`10689d1a5`），**本批仅剩 `41ce12f66`（models.dev，单独立项）一条候选**——**已于 2026-11-01 落地（fork `b9a95f0d4`）**，见文末「2026-11-01 models.dev 模型元数据落地」一节。移植清单与哈希重映射见「2026-10-24 master 跟进」一节，`fcb4bfe4e` 落地细节见「2026-10-24 Tavily answer 开关落地」一节。本仓 `upstream/master..HEAD` = **1303**、`HEAD..upstream/master` = **382**。
> **同步点（2026-10-23 晚更新）**：已评估到上游 **`e48db7bc7`**（2026-10-23 18:52），`43f1a5df2` 之后共 **8 提交**（逐条见「2026-10-23 晚追加评估」）：新增 2 条中 `f048bed65`（后台生成悬浮窗）**已分两步落地（`f066e3f64` / `19826434a`）**，`e48db7bc7` **不适用**（修的是上游文件式记忆，本仓不跟该方向）；此前 6 条未入库提交一并补记录（`487e229f7`、`9dcb4fa44` **已按用户选择吸收**，分别为 `86c158777` / `eb52fa82c`；其余维持候选/暂缓/不适用结论）。低风险小件及后续悬浮窗验证分别见本节末尾对应落地记录。本仓 `upstream/master..HEAD` = **1292**、`HEAD..upstream/master` = **380**。

> **同步点（2026-10-23 更新）**：已评估到上游 **`43f1a5df2`**（`3.1.0-27-g43f1a5df2`，2026-10-22），本批 `815e9c20b`..`43f1a5df2` 共 **12 提交**（逐条结论见「2026-10-23 同步评估」）：**吸收 5 条 + 部分吸收 1 条**——`90e48420f` 消息索引增量（`67ef193eb` / `1fd089a04`）、`2b522f990` libsimple 无 jieba（`446836328`）、`71dd98f88` 压缩对话框步进器（`beccde0ce`）、`e3d11e15f` 的 `-keepnames Throwable`（`ae6d23f83`）；`26454cc4d` / `80845dd9b` 已在 beta.6 吸收，`d8ba9cf67` 不适用（本仓已移除扫码）；`2a0a831e6` 裁图替换（`075067850`）、`43f1a5df2` 创作页重命名（`6a9d5bdec`）亦已吸收，P3 暂缓 `dbccc68c7`（体积），范围外 `070ff683c`（德语）/ `4e99510be`（perf skill 文档）。本仓 `upstream/master..HEAD` = **1275**、`HEAD..upstream/master` = **372**。
> **取数方式**：上一批（10-15 评估）时 bash 无外网，用 `gh api` 核对、本地 ref 因此停在 `b8d309e66`；**本次 `git fetch upstream` 已恢复可用**，把本地 ref 补到 `cfb503d8c` —— 于是 `git fetch` 一次报出 **22 个提交**的区间，其中 **17 个是 10-13/10-14/10-15 三批已评过的**，**真新只有 5 个**。
> **教训**：`git fetch` 的区间大小 ≠ 待评估量；判断「有没有欠账」要看**文档记录的评估点**（本节顶部的同步点），不是本地 ref。

> 本文档合并原 `upstream-2.4.11/2.4.14/2.4.16/2.5.0-analysis.md` 四份分析（已删除）。
> **本仓实际**：基线 = 上游 `2c980642`（RikkaHub `2.4.5`）；其后上游各版本（`2.4.6` → `2.5.x`）的修复/功能
> 均为**人工逐条评估后选择性吸收**（见下表的「吸收/不吸收」结论），本仓**不做 ff-only 同步**，也不回推上游。
> 下文按批次记录评估过程；文中「master 同步点」指**私有开发仓**当时的跟进位置，仅作历史参考。
>
> 逐条评估汇总见下方各表；如需了解某条改动是否已进本仓，可按下表给出的 git 短哈希在本仓历史中检索
> （哈希已重映射到本仓；映射不上的说明未随本仓发布）。
| 批次 | 范围 | 规模 | 核心主题 | 状态 |
|---|---|---|---|---|
| 2.4.11（36 提交） | `8824e0e8`..`1e3351f7` | 78 文件 +2691/-649 | 全局代理页（放弃）、终端多 Tab、R8/JWT、think 标签 | 已吸收核心件 |
| 2.4.12–2.4.14（38 提交） | `1e3351f7`..`7da69770` | 103 文件 +4842/-2196 | 后台生成稳定性（与自有方案重叠）、Gemini 工具共存、多 key/模型注册 | 已吸收核心件 |
| 2.4.16（17 提交） | `5662945c`..`08c2648b` | 54 文件 +839/-301 | TTS 重试、Gemini 混合工具后续 | 已吸收核心件 |
| 2.5.0（16 提交） | `b153028d`..`12ee935e` | — | 终端 Tab 标题、审批修复、**消息队列/语音/ASR（fork 自研落地）** | 核心功能已吸收/自研 |
| 2.5.0 后批（20 提交） | `12ee935e`..`6e0aa7d4` | 2026-09-09 | workspace 预览/Shell 兼容、时间提醒间隔、多选、工具详情/回执、模型注册 | 大半已吸收（见清单） |
| 2.5.1（3 提交） | `6e0aa7d4`..`a9b35ba2` | 2026-09-10 | DEV badge、翻译快捷方式 + RouteActivity 统一导航 | 已吸收（见清单） |
| 2.5.1 后（2 提交） | `a9b35ba2`..`2689e753` | 2026-09-11+ | deepseek-flash 注册、AGENTS.md 支持 | 均已吸收（`e46b4d69`/`6961a054`） |
| **2.5.1 后再 4 提交** | `2689e753`..`bd936caa` | 2026-09-13 | 依赖更新（Gradle/lib.versions）、非聊天请求 session-id 头修复 | **未同步**（2026-09-14 fetch 发现，见「待吸收」） |

## 已吸收（合并清单，**含 2026-09 全量**）

| 提交 | 内容 | 吸收提交 | 备注 |
|---|---|---|---|
| 2.4.8-2.4.10 批（约 13 个） | R8 keep/jlatexmath、Imggen override、流式 null 容错、reasoning max、加密推理、DashScope ASR、SAF、.agc、豆包搜索、句首大写、正则排序 | 分批 | 2026-08 |
| `e8293d35` / `b62d29d1` | 空 tool schema 归一化 / workspace stdin EOF | `739e0867` | 2026-09-04 |
| `942d0d28` / `6c6a8458` | 合成消息不参与模板 / fork 会话继承 folder+cwd | `afe8027f` / `a44004ff` | 2026-09-06 |
| `3a533a6a` | 终端多 Tab + 后台底座 | `86cd6a70` | 2026-09-03 |
| `104040df` + `1d86b3c1` | 终端 Tab 动态标题 + 手势/尺寸修复 | fork 移植 | 2026-09 |
| `5736c05e` | 代码块导出截断模式 | `c1aeed69` | 2026-09-05 |
| 933df9bb 等 5 提交 | TikZ mupdf SVG 桥（TEXT_AS_PATH）+ 缓存 | fork 会话 | 2026-09-08 |
| `85402745` / `54030ec4` | think 标签锚定 / Skill SnakeYAML | `34f1f57d` / `a1e263bd` | 2026-09-08 |
| `55506496` | 连续工具审批丢失 + 取消状态修复 | 09-08 批 | 2026-09-08 |
| `5902feab` / `ab8b6cc8` / `a61d116d` | 纯图片消息 / provider IO 调度 / 自定义 response API | 09-08 批 | 2026-09-08 |
| `e9b98a4b` | qwen tts 音色列表 | `2f518c70` | 2026-09-09 |
| `a8f8c3a1` | Exa 新鲜度证据 | `8123a1ef` | 2026-09-09 |
| `5403bc96` + `2f05019b` | TTS 合成自动重试 + 错误分类 | `cdb937d8` | 2026-09-09 |
| `9851d037` + `f7869e35` | Gemini 工具共存 + 混合错误修复（捆绑） | `61db6106` + `220d0f15`（fork 内联架构重实现） | 2026-09-09 |
| `77a58c2c` / `dee88dca` / `ab07ac1f` / `6e0aa7d4` | 统计 JSON 兜底 / edit_file 安全 cast / DeepSeek V4.1 Flash / 工具详情前置可开 | `b99a2e39`（B 批直套） | 2026-09-09 |
| 模型注册组（glm5.3 `5b58c957` / hy4 `86c85236`+`5b890d22` / kimi k3 / qwen3.8 `0826a3b9` / deepseek v4.1 flash / kimi icon `979cd169`） | 模型数据 | 早于 fork（直套）+ 本次缺口 `c73f8972`/`46cacf23`→`e46b4d69` | 代码等价核对（2026-09-12） |
| `fcb04126` / `3d75f83f` | web ask_user 多选 / 模型弹窗标签堆叠 | `70d3470b` | 2026-09-11 |
| `5b4d7895` | 自定义时间提醒间隔 | `aaad9563` | 2026-09-11，真机通过 |
| `a7ee362f` | 系统栏图标色退出恢复 | `e46b4d69` | 2026-09-12，真机通过 |
| `1a1e672e` | 模型/提供商名支持空格（保存去尾） | `7f0034d7` | 2026-09-12，真机通过 |
| `513b784c` | 翻译快捷方式 + RouteActivity 统一 Intent 导航 | `d2738268` | 2026-09-12，真机通过（四路径冷/热） |
| `321443d8` | tool-only 消息操作按钮可见 (#1689) | `321443d8` 补齐（`isEmptyUIMessage` 补 `ServerTool -> false` + 单测） | 2026-09-12 |
| `2689e753` | Workspace 读取 AGENTS.md 注入工作区指令 | `6961a054` | 2026-09-12 |
| `7b92f89e` | 禁用代码块连字 (#1623) | `a3c26f5f`（fork 核对为真缺口，grep 零命中 fontFeatureSettings） | 2026-09-12 |
| `aab5026e` | 通知小图标（#1782 状态栏胶囊无图标） | `3f80d936`（ic_stat_rikkahub 五密度 PNG + NotificationUtil 默认切换） | 2026-09-12 |
| `4fcb590a` | 测试连接对话框本地化 | `3f80d936`（标签 string 化 6 语言 5 key + 列宽 64→120dp） | 2026-09-12 |
| `42b933d8` | debug 启动图标 DEV 角标 | `3f80d936`（四 drawable + anydpi overlay，debug 变体） | 2026-09-12 |
| `d3a53e0a` | 图片选择改 PickVisualMedia (#1821 选图落 CR 文件夹而非相册) | ⚠️ **已于 2026-09-21 回退（`aa3c2ee7`）——吸收时漏看了上游两天前的 revert**。原记录：`20ffccf6`（fork 4 处图片入口；ChatPage 视频/音频保留 GetMultipleContents），2026-09-12。**事实更正**：上游 `4b36640a`（2026-09-02）已**自行 revert** 该改动，commit 名即「恢复图片选择器的文件浏览入口」、close #1821；且 `merge-base --is-ancestor 4b36640a a9b35ba2` = **YES** ⇒ 上游的最终决定在 09-09 同步点就已进入 fork master，09-12 评估时**只看到这条「fix」标题、没查它是否已被推翻**。回退理由：系统 Photo Picker 只给相册视图、无文件浏览入口，照片多时翻找很慢（用户实证反馈）。**注：此处是来回拉锯的取舍**——#1821 的诉求恰相反（某些 ROM 上 GetContent 落到文件管理器而非相册），故代码里已留注释标明「有意与上游 `d3a53e0a` 相反」，下次同步勿无脑吸收 |
| `aac6e963` | 统一内置搜索与外挂搜索行为 (#1666)：模型自带 `BuiltInTools.Search` 时不再注册外挂搜索 | `fb5254b9`（漏吸收补齐，工具注册 + 告警同口径 + 4 单测） | 2026-09-14 |
| 队列 `66de8b30` / 语音 `a621e277` / ASR `580e05d6` | 消息队列/语音模式/ASR 双向流 | **fork 自研落地**（`23e530cc`/`2adfc50e` / `fa8243ec`..`f016b517`） | 2026-09-09/10 |

## 已放弃 / 不跟

| 提交 | 内容 | 原因 |
|---|---|---|
| `986b9c39`+`3509406b` | 全局代理页 | 与 per-provider ProviderProxy 设计冲突（2026-09-08 决策） |
| `9365c297` | 移除独立标题/建议模型配置 | 保留独立配置（`1c709cb8`） |
| `c62f1eb1` | 生成期临时 FGS | 与自有 KeepAliveService 重叠 |
| `c16fe44f`+`41353567` | 固定 3 次重试 + 开关 | 自有 RetrySetting 是超集 |
| `fa0305ba`+`daae3749` | IME 修复 | UX 动画优化非 bug，ChatInput 定制深 |
| `05a85a09` | ask_user 自定义文本 | **已自有**（AskUserTool 描述明示支持自由文本，`29ff1f41` 复核） |
| `097cdb90` | ChatToolFactory 重构 | ~~不跟~~ **2026-09-14 已落地（`4f7feea6`，fork 适配）**：原判「零功能收益，除非出现第二个工具装配方」——**第二个装配方早已存在**（`GenerationHandler` 叠记忆工具），且用户明确要求重构，故实现。新增 `ChatToolFactory.createTools(settings, assistant, model, workspaceCwd)` 为**唯一装配点**（记忆+搜索+本地+对话+工作区+技能+MCP，顺序保持迁移前不变）；`GenerationHandler` 只透传 tools、去掉 `memoryRepo`；`ChatService` 以 `chatToolFactory` 取代 `localTools`/`skillManager`。**与上游差异（有意保留）**：MCP 名沿用 fork `McpNameSanitizer` 净化去重，而非上游 `InvalidMcpServerNamesException` 抛错——前者允许中文等非 ASCII 服务器名。同时把此前单独摘的 `shouldUseExternalWebSearch`（`fb5254b9`）迁入工厂包。**装配方盘点见下「注意点」第 9 条** |
| `b6df5f04` / `96fbe7e3` / `0533acde` | OAuth 重构 / videogen / 移除默认提供商 | 无实益：OAuth 抽包是纯结构搬迁（fork 功能已等价，且已吸收其后的 `8ea375a9` cloudflare 匹配 + `c49be6fe` 令牌刷新）；videogen 上游未接进 App（模块自 8/24 初始化后零提交，吸进来是死代码）；移除的是上游自家 rikka-ai.com 内置提供商 |
| `ef94834a` | MCP kotlin-sdk 换 client-only | 完整包 server 侧是 MCP host（⑥）依赖，待 ⑥ 立项时处理 |
| `7714f2bc` | chatbox v2 导入 | 按需 |
| `08c2648b` | 移除记忆 id 显示（close #1830） | **仍不吸收，但动机已被更好的方案取代（2026-09-14 `f16087d7`）**：该提交是单文件删 5 行的纯展示层改动，且对其自身目的是**半截修复**——`buildMemoryPrompt` 仍 `put("id", memory.id)`、工具 schema/示例仍暴露**自增编号**，故 duzhaokun123 的第一条理由「避免助手乱猜测记忆数量」未被修复（只治了「用户看着难受」）。**fork 改走 opaque id**：`MemoryEntity.public_id`（8 位十六进制随机）+ `AssistantMemory.id` 改 String + DB 27→28 + 工具 schema/提示词/UI 同步，**同时根治「空洞难看」与「泄漏条数」且永不需要重排**，并兼容历史消息里的旧编号引用。**本仓仍显示 `#` 前缀 id**（现为 token）——保留可见性以支撑审批核对「改/删的是哪条」。详见 `design-backup-workspace-files.md` §10.1 |

## 待吸收（现状真存量，按优先级）

> **2026-09-12 清仓**：第一批全部清空（`aab5026e`/`4fcb590a` 吸收、`74397a32` 放弃）；第二批仅剩搁置项；**第三批三个大改项也全部落地并真机验证通过**（`7038e981`→4bc0c483、`03246406`→c768fcc3、`3896b6d6`→5b9b6162，详见 roadmap）。待吸收剩余零。

### 第二批（值得吸收，需适配/手工合）

| 提交 | 内容 | 备注 |
|---|---|---|
| `20e552f9` | X-Session-ID 会话头 | 搁置（fork 无 sessionId 概念，无 opencode 端点）；**2026-09-14 核查**：上游随后 `bd936caa` 修的同机制后台请求缺头问题亦**不吸收**（见下「新发现」）——引入它才会需要后续修复，而 fork 无此功能故两者皆不做 |

### 第三批（大改/暂缓）

| 提交 | 内容 | 备注 |
|---|---|---|
| ~~`7038e981` / `03246406`~~ | workspace HTML 预览 / Shell 兼容模式+DB 迁移 | **已吸收（2026-09-12）**：4bc0c483（SVG 路由+预览/源码切换+WebView 隔离加载）、c768fcc3（DB 24→25 + shell_compatibility_mode + PROOT_NO_SECCOMP + 详情页开关 + 6 语言）；Shell 兼容模式在 KernelSU/proot 5.1.0 下有 getcwd/chdir ENOSYS 固有限制（默认 seccomp 模式正常，详见 roadmap） |
| ~~`3896b6d6`~~ | Imggen 长按多选 | **已吸收（2026-09-12）**：5b9b6162（长按多选+批量删除，适配 fork `GeneratedImage.id` 为 Int；另有 24351576 修点击穿透/全选去重，SVG 列表缩略图见 roadmap） |
| ~~`45275025` / `019c46ae`~~ 上下文限制文案 / /skills 免审批 | **已放弃（2026-09-12）**：用户决策——fork 该页/该白名单自有定制，不跟 |

### 2026-09-14 新发现：2.5.1 后再 4 提交（未同步）

`git fetch upstream` 后 `master..upstream/master` = 6 提交，其中前 2 个（`46cacf23`/`2689e753`）此前已手工吸收，**后 4 个为本次新发现**：

| 提交 | 内容 | 评估 |
|---|---|---|
| `bd936caa` | **fix: 修复部分非聊天请求不带 session id 头的问题**（`Provider.kt`/`GenerationLoop.kt`/`ChatService.kt` + 测试，close #1902） | **不吸收（2026-09-14 核查）**：它是 `20e552f9`（引入 `X-Session-ID` + opencode session 头，2026-09-08，**在 fork 同步点之后**）的后续修复——给 `sessionId` 默认 `Uuid.random()` + `backgroundTextGenerationParams` 补 `conversationId`，让标题/建议/压缩/OCR/翻译/连通性测试等后台请求也带上头。**fork 工作分支根本没有 `sessionId` 概念**（`TextGenerationParams` 无该字段、全仓无 `configureSessionHeaders`/`X-Session-ID`/`x-opencode-session`），属「从未引入」而非「漏改」，修的是 fork 里不存在的机制。**影响为零**：该头仅 `opencode.ai` 网关校验，fork 内置提供商是 `api.rikka-ai.com`。**理论窗口**：fork 保留了 opencode 的 reasoning 适配（`ChatCompletionsAPI.kt:430`）却无 session 头 → 用户若自定义 `opencode.ai` 端点，主聊天可用但后台请求会 `400 MissingSessionID`。**当前不处理**（低频 + 要修须连带整条 session-id 链）；若将来做 X-Session-ID 一并评估 |
| `d6ba728e` | 依赖更新（`FloatingWindow.kt`/`Theme.kt`/`common/build.gradle.kts`/lib.versions） | 低优先：`FloatingWindow`/`Theme` 是 fork 定制/曾对齐过的文件，需看具体依赖版本与改动 |
| `288a034c` + `bc9d2582` | 依赖更新 + **修复误删 `lib.versions.toml`**（后者是前者的事故回滚） | **不吸收**：纯依赖版本变动（含一次事故与修复），合并净效果有限；若需某依赖版本单独评估 |
| `2689e753` 起算的同步动作 | — | 同步方式仍是 ff-only（仅本地）：`git fetch upstream && git checkout master && git merge --ff-only upstream/master`（**不再 push origin**，origin 上的 master 镜像已删除） |

### 2026-09-16 新发现：上游已发 **2.5.2**（同步点后 6 提交）

`3428c60b` bump to 2.5.2。同步点 `a9b35ba2`（2.5.1）之后的全部提交：

| 提交 | 内容 | 评估 |
|---|---|---|
| `c8853531` | **fix(quickjs): 迁移到 quickjs-kt 并修复资源泄露**（close #1904；含依赖切换 + `search` 模块同改 + 两个新测试） | **部分吸收（2026-09-16，`54a635b1`）——只取防护，不迁引擎**。issue #1903 三点：fork ① 死循环挂起 ❌、② 无内存上限 ❌、③ context 未 destroy ✅（早已有）。**关键发现：fork 现用的 `wang.harlon.quickjs:3.2.3` 本身就提供 `setMemoryLimit`/`setMaxStackSize`** ⇒ ② 两行即可，无需迁依赖；① 该库无中断接口 ⇒ 独立线程 + `join(10s)`（超时路径**不 destroy**，否则 use-after-free）。顺带加固 `search` 的 `CustomJsSearchService`（同一库执行用户手写脚本，同样会拖崩 app）。**真机 instrumented 8/8 验证**（死循环返超时/大分配被拦且进程存活/深递归转 JS 异常）；纯 JVM 单测 10 项 |
| `5078ce19` | Refresh MiniMax regional and TTS defaults（#1911） | **真缺口（2026-09-19 核对）**：fork `TTSProviderSetting.kt:85` 默认仍是 `speech-2.6-turbo`，上游改 `speech-2.8-hd`（+配置页 placeholder 两行）。难度：小；注意只改默认值，已存 provider 不受影响 |
| `7ee13f2a` + `9a35e3f2` | **feat: 支持 blur/glass 2 种输入栏效果** + haze 版本升级（13 文件 108+） | **暂不吸收（2026-09-19 核对）**：fork 输入栏（`ChatInput.kt`）已重度自研定制（haze/glassHazeState 已用），上游效果是叠在新 haze API 上的外观选项，且捆绑音效资源（gangguan.mp3）。移植需在 fork 输入栏上重做效果分层，属外观增强非缺陷修复；若用户想要再评估 |
| `d47d13a6` | **fix: 完善所有语言的重新生成消息确认提示**（6 语言各 1 行） | **不吸收（2026-09-19 定评）**：fork 重生成已改为 **scope 对话框**（`6c9564db`，含「先导出再继续」等 fork 特有选项），上游文案对应的是其单步确认弹窗，语境不匹配；fork 文案自有一套 |
| `8e304bb1` | **feat: 火山引擎 TTS 支持**（+120 行 provider + 配置 UI + 测试） | **可吸收（2026-09-19 定评）**：fork `speech` 模块 provider 结构同构（`TTSProviderSetting` 密封类 + provider 实现 + 配置 UI），纯新增不碰既有面。难度：小–中（包名适配 + 配置页接线）。价值取决于用户是否用火山 TTS |
| `d6ba728e`/`288a034c`/`bc9d2582` | 依赖更新 + 一次 `lib.versions.toml` 误删事故回滚 | 不吸收（同前述判断） |
| `bd936caa` | 非聊天请求 session id 头 | 不吸收（fork 无 sessionId 概念，见上） |

### 2026-09-30 同步：2.5.5 后 4 提交（`00c8d53a` → `b2d73a65`）

master 已 ff-only 快进至 `b2d73a65`（同步于 09-30）。逐条评估：

| 提交 | 内容 | 结论 |
|---|---|---|
| `95fed05e` fork 对话标题序号递增 | fork 出的会话标题 `Chat(1)` 再 fork 会变成 `Chat(1)(1)`——解析已有 `(N)` 后缀递增而不是叠加 | ✅ **2026-10-01 已吸收（`5b47f34d`），真机验证通过**（三代连续分叉得 `rag测试(1)/(2)/(3)`，无 `(1)(1)`）。fork 版保留两处有意差异（空标题仍保持空、序号取首个未占用值）；单测 +5 项 |
| `d21265cb` MCP SDK 切 rikkahub fork `0.15.0-rikka.2` | `io.modelcontextprotocol:kotlin-sdk` → `com.github.rikkahub.mcp-kotlin-sdk:kotlin-sdk-client`（上游自己的 fork 版） | **暂缓**。fork 还在 `0.14.0` 原版（artifact 名也不同），跨 `0.14→0.15-fork` 两级跳；上游 fork SDK 的变更内容未核（需看 rikkahub/mcp-kotlin-sdk 仓库），且 fork 的 `McpManager`/`McpStatus` 是重改区。等有具体 SDK 层 bug 或功能需求时再一次性升级 |
| `b2525e7b` 模型列表按供应商折叠 | 点供应商标题折叠/展开，状态存 SharedPreferences，搜索时自动全展开；定位/偏移计算跟着 visible 列表走 | ✅ **2026-10-01 已吸收（`f1f8458d`），真机验证通过**（折叠/展开、搜索自动展开、落盘持久化）。**fork 多出两处上游没有的联动必须一起改**：底部供应商 Badge 条的 `providerPositions` 与初始定位 `selectedModelPosition` 都要改用 visible 列表，否则折叠后 Badge 点击跳转错位 |
| `b2d73a65` 导出对话支持不含思考过程 | `ExportOptions.includeReasoning` 开关（Markdown/图片生效）+ 修 Markdown 导出思考过程多行拼一行 + 修图片导出无论成败都提示成功 + 修 `indexOf` O(n²)；**Export.kt 改名 ConversationExport.kt** | **建议吸收功能、不跟改名（手工适配，中）**。fork 的 `Export.kt` 是重改区（导出留存/SAF 真落地/原子写，6160af12），逐块移植；改名不跟（fork 无同构历史，churn 无收益）。上游顺手修的三个 bug 需先核对 fork 是否同样存在（多行拼接疑似同样存在，fork :610 直接 `lines()` 处理路径需复核） |

**吸收优先级**：`95fed05e`（顺手修真 bug）→ `b2525e7b`（好功能）→ `b2d73a65`（三修一功能）；`d21265cb` 暂缓。

### 2026-10-02 同步：2.5.6 后 15 提交（`b2d73a65` → `4e4bfa62`）

master 已 ff-only 快进至 `4e4bfa62`（同步于 10-02）。**核心事件：上游自己修了 #1974 与 #1975——两项 fork 均已先行自研落地，且与上游实现等价或更优，零吸收负担**。逐条评估：

| 提交 | 内容 | 结论 |
|---|---|---|
| `cf79246b` **MCP `$defs`/`$ref` 内联展开（#1974）** | 新 `McpToolSchema.kt`（89 行）+ 153 行测试：任意 `#/` JSON Pointer（含 `#/definitions`）、循环引用回自身处只保留 `type`、同级键覆盖、只沿 schema 关键字遍历（literal 数据不动） | **已先行落地（`5b47f34d`），极端场景已于 2026-10-02 回吸收敛（`57b16d93`）**：循环引用截断保留 `type`、任意 `#/` 文档内指针解析（根文档=type+properties+$defs）、无 $defs 有 $ref 不再早退；常规路径零开销早退保留。单测 20 项 |
| `d5f0039b` **生成标题找不到快速模型给错误提示（#1975）** | 两处静默 `return@runCatching` → `throw IllegalStateException`（新文案） | **已先行落地且更优（`5b47f34d` 同批）**：fork 版本地化文案 + `addConfigErrorOnce` 错误卡 + 返回 `started` 让调用方补 toast（上游只弹错误卡） |
| `654a5e1f` 提供商自定义请求头（#1952） | `ProviderSetting.customHeaders` + 高级设置 tab + `Request.kt` `mergeCustomHeaders`（**提供商头优先级最低，被助手/模型同名头覆盖**）+ 49 行测试 | ✅ **已吸收（2026-10-02，`92074f15`）**：fork 本就有字段与 UI，本次只吸收**去重语义**——新增 `mergeCustomHeaders` + 单一应用入口 `applyCustomHeaders(providerSetting, requestHeaders)`（覆盖语义），19 个调用点统一改造，旧的追加式入口删除。另加 MockWebServer 真实链路测试 |
| `620e38cc` **JsonTree 弹窗长按崩溃（#1977）** | BottomSheet 在独立窗口，沿用外层 `SelectionRegistrar` 长按抛 hierarchy 异常 → sheet 内自包一层 `SelectionContainer` | ✅ **已吸收 `799522f2`（2026-10-02）**：fork 同样中招（`LogPage.kt:458` 在 `:384` 的 `SelectionContainer` 内），改法与上游逐字等价；未修版真机复现 FATAL、修复版长按正常 |
| `2d5c51bd` 复制过大请求体剪贴板闪退（#1980） | 复制按钮 try/catch `TransactionTooLargeException` + toast | **fork 已覆盖**：fork `LogPage` 请求体走 `JsonTree` 展示（无复制按钮，原崩溃路径不存在）；fork 的 `ContextUtil.writeClipboardText` 本就 `runCatching` + toast（RuntimeException 子类全兜住） |
| `4e4bfa62` **OpenAI 图片生成自定义分辨率被误丢弃（#1978）** | Grok 判断改解析 host（`x.ai` 及子域名，防中转域名 `xxx-max.ai` 误判）+ `size=auto` 不写入请求体 | ✅ **已吸收（2026-10-02）**：判定抽成纯函数 `isXaiHost`/`shouldSendImageSize`（+7 单测），fork 另把「auto 不写」同规则用于 `/images/edits`（上游未改）；真机请求体实测三例 |
| `3443dd45` 注册 Claude Opus/Sonnet 5.5，移除 Claude 3 | 5.5 两条注册（`notTokens` 排除 4 代、1M context）+ 删 3.5/3.7 | ✅ **已吸收（2026-10-02，`1df7cc44`）**：5.5 两条已注册（IN/ABILITY/1M context 三层断言）；**有意保留** 3.5/3.7——删掉会让 `claude-3.5-sonnet` 转投 `CLAUDE_SONNET_5` 并凭空拿到 1M 上下文，保留时更具体的 3.5 条目按匹配度取胜。另顺带补上此前漏吸收的 `aa487c8c`（Claude 5 两条） |
| `3a9ae690` 注册 Gemini 4，推理参数用 `thinkingLevel` | GEMINI_4 注册 + GoogleProvider 推理参数按模型切换 `thinkingLevel`/`thinkingBudget` | ✅ **已吸收（2026-10-02，`1df7cc44`）**：GEMINI_4 进 GEMINI_SERIES 与 ALL_MODELS；GoogleProvider 抽出 `useThinkingLevel = 3 系列 ∪ GEMINI_4` 后两处分支改用它——**这里 fork 与上游本就同形**（fork 早已有 `GEMINI_3_SERIES` 的 thinkingLevel 分支，只是没有 GEMINI_4），所以「thinkingLevel 是 fork 没有的 Model 概念」一说**完全不成立**（2026-10-02 复核明确）：上游全仓 grep 只有两类 `thinkingLevel` —— generateContent 请求体字段（fork 早已有）与 Interactions 请求体的 `thinking_level`（属 `2cd62ad2`，随它一起来），**上游从来就没有 Model 层面的这个概念**，本项无需引入任何新东西。`tokens("gemini","4")` 的吞噬面已用测试钉住（`04` 之类两位数 token 不算 4） |
| `7a53065a` OAuth 回调改 `localhost`（#1972，WAF 拦 IPv4 403） | redirect URI 主机 127.0.0.1 → localhost，回调服务器仍绑 127.0.0.1 | **不适用**：fork MCP OAuth 用自定义 scheme `rikkahub://mcp-oauth-callback`（无 loopback 服务器），请求体不含 IPv4 主机 |
| `4ba5d79f` + `b8e0fec4` MCP OAuth 增强（#1979） | 受保护资源元数据缺失回退 origin + 首次 401 触发 OAuth；CIMD 文档作 client_id | **暂缓（中）**：fork `McpOAuthCoordinator:138` 已有 protectedResource 发现，回退逻辑与 CIMD 是增量增强；fork OAuth 实现已与上游分叉（自定义 scheme），手工适配成本 > 收益，等有真实服务器撞上再说 |
| `2cd62ad2` **Gemini Interactions API (Beta)** | 新 API 面（576+289 行 API/解码器 + 499 行测试）：`store=false` 无状态、thought/function_call 签名按**新 key** 回传、支持搜索/URL context/图片输出、`thinking_level`（无 budget） | **暂缓（大）——但触发条件已明确（2026-10-02 复核）**。**为什么不现在做**：①上游自己是**开关 + 默认关闭 + Beta**（`useInteractionsApi`，Vertex 下不生效）；②fork 的 Gemini 流量基本走 OpenAI 兼容中转 ⇒ 中转不转发 `/interactions` 时该开关对本仓用户等于不可用，**前置条件是「有直连 Google 的 key」**；③fork `GoogleProvider`（855 行）是重定制区，新路径等于**同一套语义维护两份**，且上游首次接入就漏了三处本仓已有/必需的东西——**提供商级自定义头没带**（只 `.headers(params.customHeaders)`）、`sessionId`/`configureSessionHeaders` fork 根本没有这个字段、`ensureArrayItems` 是 fork 独有的 schema 净化（不加则带数组无 items 的工具 schema 在新路径上直接 400）；另有 `safety_settings` 在新 API 上不可用（上游 commit 明说，而 generateContent 路径两边都发）。**什么时候值得立项（命中任一）**：T1 需要**只有新 API 才有**的能力（Deep Research 的 `background=true` + 轮询、托管 Agent/沙箱、视频生成、Google 侧 file search/maps grounding/flex-priority）；T2 拿到直连 Gemini Developer API key 并确实要用；T3 `generateContent` 被弃用或目标模型只在 `/interactions` 提供（Google 已把新文档集中到 `/interactions` 且 2.5 及更早标为 legacy，这是「不得不做」信号）；T4 Beta 摘帽、breaking change 进入平稳期后再接（返工风险最低）。**立项时顺手要做的三件事**：把我们统一的 `applyCustomHeaders(providerSetting, params.customHeaders)` 用在 `buildRequest`、把 `ensureArrayItems()` 补进函数工具的 parameters、并决定 `safety_settings` 的处置（要么在开关打开时提示「安全设置仅 generateContent 生效」，要么隐藏该项）。 |
| `282b85f2` 复制助手可同时复制记忆 | `copyAssistant(assistant, copyMemories)` + `MemoryRepository.copyMemories` + AssistantPage UI | ✅ **已吸收（2026-10-02，`9e476287`）**：fork 照做了 UI 与接口；落库细节按 fork 的记忆表改造（**新的 publicId、保留 importance、updatedAt 取当下**，上游只搬 content 会写出坏数据：共用 token 会让审批指错行、丢重要度会让打分退化成纯时效）。+4 单测 + 真机验证 |
| `9435b8a2` / `447bb7e8` | skills 文档更新 / 版本 bump 2.5.6 | 不跟（master 同步已带入 .agents 文档；版本号体系无关） |

**吸收优先级**：~~`620e38cc`~~（已吸收 `799522f2`）→ ~~`4e4bfa62`~~（**已吸收**）→ ~~`3443dd45`/`3a9ae690`~~（**已吸收**）→ ~~`282b85f2`~~（**已吸收**）→ ~~`654a5e1f` 头去重语义~~（**已吸收**）→ `2cd62ad2`/`#1979`（暂缓）。

### 2026-10-02 二次同步：2.5.6 后 2 提交（`4e4bfa62` → `2267943a`，#1984 媒体生成）

master 已 ff-only 快进至 `2267943a`（同步于 10-02）。**⚠️ 更正（2026-10-03 发现）：当时的 ff-only 实际漏执行——本节记账时 master 仍停在 `4e4bfa62`，直到 10-03 同步 `a6dbb8cd` 时才一并快进。教训：报「已同步」前必须看 merge 命令的输出，不能只凭评估流程写到哪一步**。两个提交是一套：videogen 重构为 mediagen + 为其配套的 S3 presign。另发现上游新分支 `feat/media-gen`，核对后与 master 无差异（S3 提交已随 `2267943a` 合入，分支上是同内容的独立提交）。

| 提交 | 内容 | 结论 |
|---|---|---|
| `a26d1d55` **videogen → mediagen 重构（图像+视频统一）** | 模块改名 + 统一 `MediaGeneration*` 请求/任务/供应商接口；setting 改**厂商级**（只存凭据+models，模型带 kind 图像/视频）；新增 OpenAI 图像生成/编辑、火山 Seedream、阿里万相/千问适配器（同步接口直返终态任务）；阿里换带业务空间 ID 的新域名（新增 workspaceId）；`MediaGenerationManager.generate` 统一同步/异步轮询两链路；按厂商分包 + ~900 行单测 | **暂不吸收（维持 `96fbe7e3` 判定，且上游仍未接线）**。fork 无 videogen 无存量冲突，但**上游 app 至今零消费点**（`git grep mediagen 2267943a -- app/src` 只有 build.gradle 模块引用；4e4bfa62 同样无 videogen 消费）⇒ 现阶段吸收=死代码。fork 图像生成走 `OpenAIProvider.generateImages`（imggen 页），视频生成无功能。**前提已失效（2026-10-07 注）**：上游已由 `0450c4c1` 正式接线进 app，本条「零消费点=死代码」论据作废——专项迁移评估见 10-06 二次同步节末尾的 2026-10-07 块。原「重新立项的条件」：想要「厂商级媒体生成」（火山 Seedream/阿里万相这类 chat provider 之外的渠道）或上游把 mediagen 接进 UI 时再评估；届时注意 fork 的 per-provider 代理/key 轮换体系与其厂商级 setting 的关系。阿里的新域名/workspaceId 变更随模块走，fork 无直连阿里媒体生成，单独不适用 |
| `2267943a` 的 S3 部分：**presignGetUrl 带签名临时下载地址** | `AwsSignatureV4.presignGetUrl`（查询参数签名、只签 host、1s–7 天）+ `S3Client.presignGetUrl(key, expires)` + 顺手把主机/路径计算抽成 `requestHost`/`canonicalUri` 公用函数 + 106 行测试（AWS 文档示例值校验签名） | **可吸收（小，~80 行 + 测试），消费点暂缺**。fork 的 `data/sync/s3/` 三文件与上游同源；逐行 diff 核实：fork 内联的 host/canonicalUri 计算（含 pathStyle 与 host 已含 bucket 两分支）与上游新抽的 helper **功能等价**，fork 的 `S3Client` 另有分片上传/进度回调等扩展（上游无）⇒ 吸收 = ①先做无行为变化的 host/路径提取重构 ②加 presignGetUrl（fork 签名实现支持 queryParams，改造小）③测试直套。**现实用途**：备份文件生成临时分享链接（桶保持私有）；mediagen 的产物分享场景 fork 不存在。可选吸收，等有 UI 入口再做也行 |

### 2026-10-16 同步：`240deb5fe` → `cfb503d8c`（**真新 5 提交**）

> 上游 10-16 一天的 5 个提交：**2 条真修复/功能 + 3 条品牌与文档**。
> 注：`git fetch` 报出的区间是 22 个提交，但其中 17 个属 10-13/10-14/10-15 三批（已评），
> 只有 `240deb5fe` 之后的 5 个是本批新账。

**一句话结论**：**2 项可吸收、3 项不跟**。两处修复都**不能照搬补丁**，但**其中一条的同源缺陷在本仓可达**
—— 而且是**崩溃级**的，这是本批唯一的实质收获。

#### A. 建议吸收

| 提交 | 内容 | fork 核实 | 结论 |
|---|---|---|---|
| ✅ **`9f4a651a5` Wan 系列匹配 Qwen 图标** | 一行正则：`PATTERN_QWEN` 加 `wanx?[\d-]`，让 `wan3.0-video-prime` / `wanx2.1` 等也归到 Qwen 图标（同属阿里系视觉）| fork `utils/AIIconMatcher.kt:80` 的正则与上游**逐字相同**（`Regex("qwen\|qwq\|qvq")`），上下文一致 ⇒ **补丁可直接落** | ✅ **已吸收（一行）** |
| ✅ **`72747fc9e` 前台服务 `stopSelf(startId)`**（崩溃修复） | `ChatGenerationForegroundService` 的 `acquire`/`release` 从裸 `stopService()`/`stopSelf()` 改为 **`stopSelf(startId)`**。原因：该服务由 `startForegroundService()` 启动，系统要求**这次启动必须履约一次 `startForeground()`**；「生成结束」的释放请求若把**刚开始、尚未 `startForeground()` 的新一轮生成**一起停掉 ⇒ `ForegroundServiceDidNotStartInTimeException` **崩溃** | fork **没有这个类**（`service/` 下是 `KeepAliveService` / `WebServerService` / `ChatService` …）⇒ **补丁不可照搬**。<br>**但同源写法在两处可达**：<br>• `KeepAliveService.onStartCommand` **3 处裸 `stopSelf()`**（`ACTION_STOP` / `!isEnabled` / `startForegroundCompat()` 失败）—— 而它正是由 `startForegroundService()` 启动（`:86`），且「设置里关掉又立刻打开保活」或 `stop()`(`startService`) 与 `start()` 交错都能造出「更早的 stop 撞上更新的 start」<br>• `WebServerService` **4 处**（`RikkaHubApp.kt:318` 同样用 `startForegroundService()`），其中 1 处在**状态观察器**里、拿不到 `startId` | ✅ **已按 fork 形态修（2026-10-16）**：`KeepAliveService` 三处 → `stopSelf(startId)`；`WebServerService` 三处（`onStartCommand` 内）→ `stopSelf(startId)`，观察器那处**新增 `latestStartId` 字段**并用它（为 0 时**宁可不停**，也不退回裸 `stopSelf()`）。<br>**新增源码守卫 `ForegroundServiceStopSelfTest`**（2 项）：剥注释后断言这两个文件里不存在裸 `stopSelf()` + 守卫自身的剥注释反证。**已证伪**：把 `KeepAliveService` 那处改回裸 `stopSelf()` ⇒ 当场变红。<br>**未验**：真机没复现过这个竞态（它需要时序巧合），所以这是**按语义修的预防性加固**，不是「修了一个已发生的崩溃」 |

#### B. 不跟

| 提交 | 内容 | fork 核实 | 结论 |
|---|---|---|---|
| `ec48d0621` **应用图标 + 移除 DEV 角标 + 移除兔子加载动画**（49 文件，+10/−290） | 换应用/通知图标；删掉 debug 的 DEV 角标与兔子 `AnimatedVectorDrawable` 加载动画 | **三类改动全都与本仓「有意为之」相反**：<br>• **DEV 角标是本仓 2026-09-12 特意吸收的**（`42b933d8`，debug 变体启动图标角标，用于区分 debug/release）<br>• **兔子动画本仓保留并本地化**（`ui/components/ui/RabbitLoading.kt`，仍被 `ChatList.kt`、`CompressContextDialog.kt` 使用）<br>• 应用图标/通知图标：本仓是 **Neomix**，有自己的品牌资产 | **不跟**。⚠️ **这是最容易被盲目跟的一类**：上游**删掉的正是本仓特意加的**，diff 里全是删除 ⇒ 看着像「清理」，落下去等于把本仓的定制抹掉。以后遇到「上游删除」类改动，先在本仓历史里搜同一件事是否被**当作特性**加过 |
| `d2dd1ed6a` / `cfb503d8c` **README 改版**（宣传海报 / 徽章 / 赞助商表 / 捐赠渠道 Patreon→Ko-fi） | 纯文档：换海报截图、去 DeepWiki/zread 徽章、捐赠渠道改 Ko-fi | 本仓有自己的 README 与发布说明，且**不发预编译包**、赞助体系不同 | **不跟**（文档，与代码无关） |

#### C. 本批的方法论提醒（写给下次）

1. **`git fetch` 的区间 ≠ 待评估量**。本次 fetch 报 22 个提交，真新只有 5 个 —— 因为上一批的评估点是**文档里记的 `240deb5fe`**，而本地 ref 落后，fetch 会把「已评过的」一起吐出来。**判断欠账看文档同步点，不看 ref。**
2. **同一个 bug 的补丁不可照搬时，先找本仓的同源写法**。`72747fc9e` 的类本仓没有，但「裸 `stopSelf()` + `startForegroundService`」这个组合在本仓两处都在 —— **上游修的是症状所在的那个类，教训是那套语义**。
3. **「上游删除」要反向核对**（见 B 表 `ec48d0621`）。

### 2026-10-15 同步：`b8d309e66` → `240deb5fe`（2 提交）

> 上游 10-14 19:09 至 10-15 15:17 的 2 个提交：一次**纯包结构重构** + 一个**真 bug 修复**。
> 后者正是上一批在 issue 表里标着「**待核实**」的 **#2137**（该 issue 现为 closed，2026-10-11 提）。

**一句话结论**：本批**没有功能**。一条是纯结构整理（**不跟**，且补丁只有一半能落）；另一条是 **#2137 的修复** ——
核实的结论是「**缺陷同源可达，但补丁不能照搬**」：fork 在**外层三层早已自己守好**（且留着同因注释），
缺口在**内层 `parseMessage`**，而 fork 根本没有上游那个解码器。按 fork 形态做最小修即可。
顺带在同一函数里核出**另外 3 处「一点就炸」的点**（本批不修，留档）。

#### A. 建议吸收

| 提交 | 内容 | fork 核实 | 结论 |
|---|---|---|---|
| ✅ **`240deb5fe` 修复流式 `null` 导致解码崩溃**（#2137） | 上游 `ChatCompletionsStreamDecoder` 三处改为 null 容忍：①`data: null` 之类的**非对象行**直接跳过 ②`reasoning_details` 里的 **null 元素**跳过 ③`annotations` 的 **null 元素**与 **`url_citation: null`** 都跳过。symptom：第三方 OpenAI 兼容中转下偶发 `JsonNull is not a JsonObject` 并**中断整轮生成** | **fork 没有这个解码器**：`ai/.../providers/openai/` 只有 `ChatCompletionsAPI.kt` / `OpenAIImpl.kt` / `ResponseAPI.kt` / `ToolReasoningBackfill.kt` / `ResponseToolCallIdResolver.kt`，全仓 `StreamChunkDecoder` **零命中**，也**不解析 `reasoning_details`** ⇒ **补丁不可照搬**；但逐条对照后**同源缺陷确实可达**：<br>• ① **fork 已免疫**：`ChatCompletionsAPI.kt:237` 是 `.mapNotNull { json.parseToJsonElement(it).jsonObjectOrNull }` —— 非对象行在进 `forEach` 前就被丢掉；`:250`（`choices[0]` 为 null）与 `:252`（`delta` 为 null）也都已 `as? JsonObject ?: return@…` 守住，且代码里留着同因注释「部分 OpenAI 兼容接口会把 choices[0]/delta 显式写成 null，强制解析会中断整轮生成」。**这是 fork 此前自己修过的同一类问题**<br>• ② **N/A**：fork 不解析 `reasoning_details`<br>• ③ **可达 ✗（真缺口）**：`parseMessage` **在流式增量上就被调用**（`:260` `delta = parseMessage(message)`），而它内部 `parseAnnotations`（`:901`）是 `jsonArray.map { element -> element.jsonObject[...] }` —— **元素为 `JsonNull` 即抛**；`:907`/`:909` 的 `element.jsonObject["url_citation"]?.jsonObject` 更隐蔽：**`?.` 只防 null 引用、不防 `JsonNull` 值**，而**上游测试的第 3 条输入正是 `"url_citation":null`** ⇒ fork 即使收到不含 null 元素的注解也会在这条上炸 | ✅ **已吸收（2026-10-16，本提交）**：`:903`/`:907`/`:909` 三处换成 fork 已有的 `jsonObjectOrNull`（`common/http/Json.kt:8`）+ `map` → `mapNotNull`（跳 null 元素）；`:847` Mistral 那行同因一并改（`content:[null]` 可达）。`parseMessage` 提为 `internal`：同模块 test 可见，且**改名会编译报错**，比本仓现有的 8 处反射调 private 更安全。新增 `ChatCompletionsAPIResponseParseTest` **10 项**（上游那 3 条输入 + Mistral + images 三态 + 正向钉子「合法注解/正常 thinking 仍被解析」+ 「全 null 注解得空表」）。**5 处注入式反证各精确变红**：元素回到 `element.jsonObject` ⇒ 2 条红；`url_citation` 回到 `?.jsonObject` ⇒ 1 条红；images 回到 `require` ⇒ 2 条红；回到切前缀 ⇒ 1 条红；Mistral 回到 `?.jsonObject` ⇒ 1 条红。全量 **2047 项 0 失败**（全模块，此前报的 1558 只统计了 app 模块）|

#### B. 不跟

| 提交 | 内容 | fork 核实 | 结论 |
|---|---|---|---|
| `fffa6e82e` **整理 data 包结构**（49 文件） | 纯移动 + 改包名行：skills 从 `data/files/*` → `data/skills/`；`data/network/ProxyConfig` + `data/files/RemoteFileStore` + `data/api/{RikkaHubAPI,SponsorAPI}` → `data/remote/`；favorite 适配器 → `data/repository/`；非数据层移出（`data/export/ExportHooks` → `ui/hooks`、`data/provider/WorkspaceDocumentsProvider` → `service`）| fork 的 data 层正是上游**重构前**的形态：`data/files/SkillManager.kt` / `BuiltinSkills.kt` / `data/export/ExportHooks.kt` / `data/favorite/FavoriteAdapter.kt` / `data/provider/WorkspaceDocumentsProvider.kt` **都在原位**；而 **`ProxyConfig.kt` / `RemoteFileStore.kt` 在 fork 里零命中**（上游 S3/网络那支 fork 未吸收）⇒ 补丁**只有一部分能落**，剩下的是冲突 | **不跟**：纯结构、**无行为收益**；fork 的 `data/` 是最重定制区（`data/ai`、`data/image`、`data/sync`、`data/rag` 为 fork 独有或大改），49 文件重命名=拿最大冲突面换零收益。与 10-13 那批判据一致（「按职责拆 `PreferencesStore.kt`」= 纯结构重构、无行为收益 ⇒ 不做）|

#### C. 顺带核实：`parseMessage` 里另外 3 处「一点就炸」（**本批不修**，留档）

同一次核查把 `parseMessage`（`:833-898`）整条链过了一遍，除上面那两处外还有 3 处**中转一侧的畸形输入即抛**：

| 位置 | 触发 | 为什么本次不动 |
|---|---|---|
| ✅ `:888` `require(url.startsWith("data:image"))` | 中转把 `image_url` 写成 **https 链接**（OpenAI 兼容接口里很常见）⇒ `IllegalArgumentException` **杀掉整轮生成** | **已一并修掉（2026-10-16，用户点了「顺手处理」）**。查证后它不是产品约束，而是**与 fork 自己的编码器矛盾**：`FileEncoder.kt:75` 的 `encodeBase64` 本就支持 http（原样透传）、`:70` 支持 data URI；`FilesManager:290` 的 transformer 认 `data:image`。现在 `data:` 与 `http(s)` **原样存**、其余**跳过而不抛**。**顺带发现并修掉一个更隐蔽的**：原先 `substringAfter("data:image/png;base64,")` 切掉前缀后存的是**裸 base64**，而 transformer 只认 `data:image` 开头、`encodeBase64` 只认 file:/data:/http ⇒ **两边都不认**，那张图会在下一轮发请求时被静默换成空文本（看着像"图片解析成功"，实际什么都没传出去）|
| `:867` `error("tool call type not supported: $type")` | 未知工具类型（如 `computer_call`）| **"响亮失败"在此是对的**：静默丢弃一个工具调用会让模型以为自己调过了。保持 |
| `:834` `MessageRole.valueOf` / `:903` `error("type is null")` / `:914` `error("unknown annotation type: $type")` | 未知 role / 注解缺 `type` / 未知注解类型 | 同上一行；且**上游也保留了 `error("type is null")`**（它只加 null 元素跳过）⇒ 本仓不擅自比上游更宽容 |

> **判据**：`?` 与 `?:` 只处理**引用为空**，不处理 **`JsonNull` 这个值**；JSON 里的 `null` 到了 kotlinx 手里是**非空引用**。
> 本次两处缺口（`element.jsonObject`、`?.jsonObject`）都是踩在这一条上。**新写解析代码时，凡遇到来自外部的
> `JsonElement`，默认用 `jsonObjectOrNull` / `jsonArrayOrNull` / `jsonPrimitiveOrNull`（fork 已有这三个扩展），
> 而不是 `jsonObject` 系**。

### 2026-10-14 同步：`05b655bb` → `b8d309e66`（15 提交，上游版本仍未发版）

> 上游 10-13 23:26 至 10-14 18:48 的 15 个提交，以**功能与 MD3 Expressive 改造**为主，bug 类仅 3 个。
> 与本批直接相关的新 issue 只有 **#2151**（消息节点加载吞协程取消 ⇒ 事务内无限循环）与 **#2128**（复制 RootFS 路径）。

**一句话结论**：本批**有一个「上游自修的 fork 同款 bug」可以零成本收紧**（`923ad3d91` 的 #2151，fork 逐字同款缺陷），
外加两个小项（复制路径、toast 阻断输入）；其余是 **MD3 Expressive 大改**（各页 200–900 行重写）与
**架构级改动**（MCP 配置改独立详情页并引入 `PagerTabs`），按本仓「保持自有实现」的一贯取舍**不跟**。

#### A. 建议吸收（小，立即可做）

| 提交 | 内容 | fork 核实 | 结论 |
|---|---|---|---|
| ✅ **`923ad3d91` 加载消息节点不再吞协程取消**（#2151） | `loadMessageNodes` 的分页循环里，`CancellationException` 是 `IllegalStateException` 的**子类**，而 catch 顺序把 `IllegalStateException` 写在前面 ⇒ 协程被取消时落到 `offset += pageSize; continue` ⇒ **在 `withTransaction` 里无限循环**（事务不释放）。修法=在 `IllegalStateException` **之前**补 `catch (e: CancellationException) { throw e }`（仅 4 行） | **fork 逐字同款缺陷**：`ConversationRepository.kt` 的 `loadMessageNodes` 同样是 `while (true)` + `catch (SQLiteBlobTooBigException)` + `catch (IllegalStateException)`，**没有** `CancellationException` 分支（该函数内零命中）。触发面=节点分页读取期间被取消（切会话/退出/超时） | **建议吸收**：补 catch + 注释说明「子类顺序」这个坑。4 行、零接口变动 |
| ✅ **`927fdd51f` 工作区文件菜单「复制路径」**（#2128） | 菜单新增一项，复制 **RootFS 内的绝对路径**（`FILES` → `WorkspaceManager.ROOTFS_WORKSPACE_DIR + "/" + path`；`LINUX` → `"/" + path`），Android 13+ 由系统弹复制提示 | **fork 适用且很便宜**：fork 有同一页 `WorkspaceDetailPage.kt`（用 `DropdownMenu`/`DropdownMenuItem`，而非上游新抽的 `ItemActionMenu`）与现成工具 `utils.writeClipboardText`（`ClipboardTool.kt:59` 已在用）；`rootfsPath` 需要的 `WorkspaceManager.ROOTFS_WORKSPACE_DIR` fork 也有。**零命中=确实没做** | **建议吸收**：按 fork 的 `DropdownMenuItem` 形态加一项 + 1 个新字符串（6 语言）。价值=让用户把路径直接喂给 AI 工具/终端 |

#### B. 核实后「不跟」或「按需触发」

| 提交 | 内容 | fork 核实 | 结论 |
|---|---|---|---|
| ⚠️ `2e572c204` **聊天页标题栏遮罩不再盖住背景图/动态渐变** | 原来顶栏盖一层 `MaterialTheme.colorScheme.background` 的渐变 scrim，助手开了背景图时顶部成一条色带；改为**消息列表自己在顶部渐隐**（`Modifier.topFadingEdge`：`CompositingStrategy.Offscreen` + `drawRect(brush, blendMode = DstIn)`），露出真实背景 | **fork 适用（确实支持背景图）**：`Assistant.background`/`backgroundOpacity` 存在，`ChatPage.kt:425` 用 `AssistantBackground`。但 fork 顶栏是**自己的形态**：`enableTopBarBlur` 开关 + Haze 模糊（`ChatPage.kt:1090`），**不是**上游那种纯色渐变 scrim ⇒ **不构成「上游修的 bug fork 也有」** | **待视觉确认**：开背景图 + 开/关顶栏模糊，看顶部是否出现色带。若观感确实裂，再按 fork 的 Haze 形态单独修（**不照搬** `topFadingEdge`，fork 这条路径是模糊不是 scrim） |
| ⚠️ `4061537da` **用自实现 Toaster 替换 sonner**（修「toast 显示期间阻断输入」） | sonner 在 Android 上用**全屏 Popup 盖住页面再手动转发触摸** ⇒ toast 显示时输入框、手势、弹窗内点击都异常。新 Toaster 直接画在根布局最上层、不拦截 toast 以外的触摸 | **fork 仍是 sonner 0.4.0**（`libs.versions.toml:49`、`app/build.gradle.kts:266`），但**坐标不同**：fork 用 `io.github.dokar3:sonner`。是否与上游 `com.dokar.sonner` 同源同 bug **未核实** | **按需触发（先核实再定）**：若本机能体验「toast 在时点不动输入框」，才值得做；否则**不动**（上游那版是 ~10 文件替换 + 删依赖 + 新组件，中改动） |
| `7e2ec76c2` **`PagerTab` label 改 Composable getter + 调试页改用 `PagerTabs`** | 为 `b8d309e66` 的 MCP 独立详情页铺路 | fork `PagerTab` **零命中** ⇒ 该抽象在 fork 不存在 | **不跟**（无消费者） |
| `b8d309e66` **MCP 服务器配置改独立详情页 + `PagerTabs`** | 底部弹窗 → 独立页（基础设置 / 工具两 tab），`SettingMcpDetailPage.kt` 782 行新增 | fork 的 MCP 配置仍是**自有形态**（已有独立 `SettingMcpPage` 体系与 MCP 工具分层加载） | **不跟**：属「换配置页形态」的 UX 取舍、不是修复；要做应按 fork 现形态设计，不照搬 782 行 |
| `660571449` **侧边栏搜索入口并入「聊天历史」一行（行尾）** | `ChatDrawer.kt`，+45/-26 | fork 抽屉是**自有布局**（含 fork 特有入口） | **不跟**：纯 UX 取舍 |
| `93f231149` **翻译页 MD3 Expressive + 新增翻译历史** | 新增 `TranslationHistoryDAO` + Room **迁移 30** + 设置项 | fork 有**翻译能力**但不是上游那个翻译页；且 fork 的 DB 版本线**已与上游分叉**（fork 到 35+），**上游的 30.json 不能照搬** | **自研已落地（未移植上游改版）**：fork 保持自有翻译页形态，不吸收 MD3 Expressive 改版与翻译页设置项；「翻译历史」按 fork 版本线自研——DB **v45** 新增 `translation_history` + `AutoMigration(44→45)`，见 [design-translation-history.md](../design/completed/design-translation-history.md)。上游的 `30.json`/设置项仍未移植 |
| `06d59cc8c` / `c72fa6853` / `68826514d` **工作区/技能/快捷消息页、备份页/文件管理页、媒体/语音设置页改 MD3 Expressive** | 五批页面**大重写**（`WorkspaceDetailPage` 898 行、`SettingSpeechPage` 813 行、`S3Tab` 489 行…） | fork 这些页面是**自有实现且已有定制**（工作区多选导出、备份留存区、S3 分片等）。照搬=把 fork 定制全部推平 | **不跟**：这是**全仓 UX 改版工程**、不是修复；若要跟进须作为**独立设计任务**按 fork 页面逐个重建，逐条 cherry-pick 不可行 |
| `f6e3e49a4` **新增「自动生成对话标题」开关** | 关闭后对话结束不再自动生成标题 | **fork 早已具备**：`Settings.enableAutoTitle`（`PreferencesStore.kt:875`，默认 true）+ UI 开关（`SettingModelPage.kt:173`）+ 消费点（`ChatService.kt:1684`） | **不跟（已具备）** |
| `b69331473` **Markdown 引号内文字高亮开关** / `a6abed3be` **搜索引用角标暗色可读性** | 新增 `quoteHighlight` 开关；角标改实色背景 + 中等字重 | fork **零命中** `quoteHighlight`（含字符串），且 fork 的 Markdown/高亮链是**自有流式/公式定制**（`HighlightCodeBlock` 等） | **不跟**：属功能偏好项、非缺陷；fork 渲染链不宜为它改结构 |
| `c94237eaa` **移除 Lucide 图标依赖** | 全仓改用别的图标源 | fork **仍在用 Lucide**（`ExtensionContent.kt:33-35`，`libs.versions.toml:144`） | **不跟**（前提不成立：换图标源是独立工程） |

#### C. 分诊小结

- **本批可立即做**：`923ad3d91`（#2151，4 行，**真 bug**）+ `927fdd51f`（复制路径，小功能）。
- **待用户决策**：`4061537da`（sonner 阻断输入——需先确认坐标差异下是否同源同 bug）。
- **待真机视觉确认**：`2e572c204`（标题栏与背景图/顶栏模糊的关系，fork 形态不同）。
- **明确不跟**：MD3 Expressive 五批大改（独立设计任务）、MCP 配置页改版（自有形态）、
  PagerTabs/Lucide/引号高亮/抽屉布局（前提不成立或无消费者）。**已自研落地**：翻译历史
  （DB v45，fork 自有翻译页 + 新表，见 [design-translation-history.md](../design/completed/design-translation-history.md)；
  上游的翻译页 MD3 改版仍不跟）。**已具备**：自动标题开关。

### 2026-10-13 同步：`b64beeef6` → `05b655bb`（26 提交）+ 新 issue #2126–#2150（22 条）

> **范围**：上次评估收在 `b64beeef6`（10-06 23:49）。其后的增量 = **26 提交**（10-07 → 10-13）
> + **issue #2126–#2150 共 22 条**（另 #2122–#2125 属上一批，已评）。
> **上游版本仍是 `2.5.6`（versionCode 191）**——这 26 提交**尚未发版**，全在 master 上。
> 核查方式：每条先看 diff，再去 fork 里用符号/行为核实是否同款、是否已领先。

**一句话结论**：本批**没有「上游自修的 fork 同款 bug」可以零成本收紧**（与 #1974/#1975 那两批不同），
真正值得动手的只有 **1 个小修复**（连接测试推理等级，`ebbcf6377`）+ **1 个构建健壮性修复**（daemon JVM，`9f5b5b8ea`）；
其余是 **MD3 Expressive UI 大批**（维持不跟）、**上游自己的记忆库重写**（方向级、与本仓已落地体系冲突）、
**Markdown 收敛重构**（上游删掉的两套并行实现 fork 同样存在，但吸收需带上 fork 的流式/公式定制）——都属「知道就好，不跟」。

#### A. 建议吸收（小，立即可做）

| 提交 | 内容 | fork 核实 | 结论 |
|---|---|---|---|
| ✅ `ebbcf6377` **连接测试推理等级改 AUTO**（#2141） | 三处 `TextGenerationParams` 显式加 `reasoningLevel = ReasoningLevel.AUTO`，「与聊天默认行为一致，不再显式关闭推理」 | **fork 同款，且更严重**：`ProviderConnectionTester.kt:150/168/193`（非流式/流式/工具三个测试）都**没传** `reasoningLevel` ⇒ 吃 `TextGenerationParams.reasoningLevel` 的默认值 `OFF`（`ai/.../Provider.kt:63`）。`OFF` 在 `ChatCompletionsAPI.kt:319` 被翻成 `effort:"none"` ⇒ GLM-5.3 这类**始终思考**的模型直接拒绝（1210）。且 fork 的 `backgroundTextGenerationParams`（`ChatService.kt:166`）本就默认 `AUTO` ⇒ 此处是**漏网** | ✅ **已吸收**：三处各加一行 `reasoningLevel = ReasoningLevel.AUTO` + 一段「别删」注释（说明默认值是 OFF、1210 的因果）。**保留了 fork 差异**（仍是「图标 + 测试连接」`TextButton`，只加参数、未照搬整个文件）。**配套守卫** `ProviderConnectionTesterReasoningTest`（源码扫描，2 项：构造点数 == `AUTO` 数；并钉住三个入口仍在，防文件被移走后计数双零假绿）——已用**撤回一处 AUTO** 的方式实测该守卫会红。`:app` 全量 **1479 项 0 失败**。**真机待验**：用一个「始终思考」的模型（GLM-5.3 系）点「测试连接」应不再报 1210 |
| **`9f5b5b8ea` 移除 Gradle Daemon JVM 与 foojay —— 核实成立，但实测「直接照搬会在本机红测试」⇒ 本批只留档不动手** | 删 `gradle/gradle-daemon-jvm.properties`，移除 `foojay-resolver-convention`（文件里写死的 foojay 下载地址已失效，没装 JBR 21 的机器构建直接失败） | **fork 同款且逐字节相同**：fork 的 `gradle/gradle-daemon-jvm.properties` 与上游删除前那份**内容一致**（`toolchainVendor=JETBRAINS` / `toolchainVersion=21` / 同一批 foojay id）；`settings.gradle.kts:25` 仍挂 foojay 插件；`.github/workflows/daily-build.yml:48-49` 用 **Temurin 17**，正是「daemon 要 JBR 21、CI 装的是 17 → 去 foojay 下载」的失败组合。<br>**⚠️ 实测（2026-10-13，完整 bisect）**：删掉该文件后 Gradle 改用 `JAVA_HOME` 的 **Temurin 21.0.12**（此前用文件指定的**缓存的 JetBrains Runtime 21.0.10**），**`SettingsStoreResilienceTest` 立刻确定性红 2 项**（`Unable to rename settings.preferences_pb.tmp … multiple instances of DataStore` + `CorruptionException`）。已排除是本批代码改动：**只删该文件即复现（连跑 3 次全红）**、**恢复文件即绿（基线连跑 3 次全绿）**、**只删 foojay 插件不红**。⇒ 那是**测试自身跨 JVM 不稳**，被「钉死 JBR」这个配置掩盖着（根因方向：DataStore 实例未随测试结束释放、Windows 文件句柄未及时关闭，测试没 cancel 自己的 scope——上游 `FileStorage.kt:114` 的重命名失败）。 | **本批不动（留档 + 触发条件）**：问题真实（新机器 / 手动触发 daily-build 会撞死下载地址），但**直接采纳会带着 2 项确定性失败进来**。**采纳前置**：先让 `SettingsStoreResilienceTest` 在 Temurin/JAVA_HOME 的 JDK 下稳（修测试的 store 生命周期，而不是把 JVM 钉回 JBR）。本机是唯一验证环境，故不在本仓盲改 CI/JDK 配置 |

#### B. 核实后「不跟」或「按需触发」

| 提交 | 内容 | fork 核实 | 结论 |
|---|---|---|---|
| `c907608bc` **MCP SDK 0.15.0-rikka.4**（#2132/#2138/#2140/#2146/#2150） | 修「非标准工具 schema（根 `type` 为 `["object","null"]`）导致**整个 tools/list 解析失败**」；`ToolSchema.type` 由 `String` 变 `JsonElement?` | fork 是 `mcp = "0.14.0"`（`gradle/libs.versions.toml:53`），且坐标是**官方 Maven Central** `io.modelcontextprotocol:kotlin-sdk`；上游已换成 **JitPack 个人 fork** `com.github.rikkahub.mcp-kotlin-sdk:kotlin-sdk-client`（`settings.gradle.kts` 两方都已声明 jitpack 仓库）。**fork 确实同款崩溃——已在字节码层证实**：解包 `kotlin-sdk-core-jvm-0.14.0.jar` 后 `javap` 显示 `ToolSchema` 的 `type` 字段是 **`java.lang.String`**，其 `$serializer` 对该字段调的是 **`decodeStringElement`** ⇒ 服务端发 `"type": ["object","null"]` 时抛 `JsonDecodingException`（Expected JsonPrimitive, but had JsonArray）。**且没有隔离**：`McpSessionRegistry.mergeTools()`（`:518-530`）里的 `toSchema()` 调用**不在任何 per-tool/`runCatching` 内**（该文件唯一 `runCatching` 在 `:428` 关客户端处）⇒ 单个工具的非标准 schema 会掀掉**该服务器整个工具列表**，与上游报告一致。fork 自研的 `McpSchemaRefs.kt` 展开 `$defs`/`$ref`（`inlineSchemaRefs(rootType: String?)`，`McpSchemaRefs.kt:63-74`）与**本条修复不同轴**（一个治悬空 `$ref`，一个治 `type` 联合数组），**修不了这条** | **按需/单独立项**：需要接 modern-era 或 GitHub MCP 这类非标准 schema 服务端时再立项。**别顺手升**——①核心是「**跟不跟 JitPack 个人 fork**」的供应链决策（0.14.0 来自官方 Maven Central，上游改用了上游作者的个人 fork）②0.14→0.15 有一代 API 变化（`ToolSchema.type` 类型变更即其一）③须把自研 `$defs` 展开与 fork 的 schema 守卫一起回归 |
| `c9a159a5c` **记忆改文件库 Markdown + 对话后自动整理（#2130，已合并）** | 上游把记忆从 Room 表改为**按文件组织的 Markdown 记忆库**：`MemoryEntity` **整表删除** → `memory_file(assistant_id, path, content, updated_at)`；DB **27→28**（迁移里 `DROP TABLE IF EXISTS MemoryEntity`，旧记忆逐条拼进 `/profile.md`）→ **28→29** 加 `memory_consolidation` 表；新增 6 个工具（`memory_read/write/str_replace/append/delete/list`）替换原单一 `memory_tool`；70 文件 +6076/−489 | **fork 已自研等价体系（且是上游合并前版本的超集）**，另有三处硬阻塞：<br>**① 撞号（已坐实）**：fork 的 `Migration_27_28`（= 加 `public_id`）与 `Migration_28_29`（= 加 `importance`/`updated_at`）**已占用上游那两个类名与编号**，内容完全不同；fork DB 已是 **36**（`AppDatabase.kt:59`，迁移注册 `di/DataSourceModule.kt:77`，fork 无上游的 `AppDatabaseFactory.kt`）⇒ 照搬必须重写成 36→37 + 改名。<br>**② 迁移对上真机 54 条库是回归**：上游把旧记忆**无上限**塞进单个 `/profile.md`，**丢弃 `importance`/`public_id`**（这两者是 fork 打分与审批寻址的基础）。<br>**③ 上游零审批、且不认识 `Enableable`/会话级 `memoryDisabled`**：`c9a159a5c:MemoryConsolidator.kt` grep `Approval` 为空 ⇒ **10-08 评估的阻塞④（做梦必须尊重写入审批、否则 `memoryModifyApproval` 被架空）在最终合并版依然成立**。<br>**会丢/需自行移植的 fork 独有能力（11 项）**：importance 打分、read_count/last_read_at 遥测、读取信用进打分、两层渐进披露、记忆创建/修改双审批、`public_id` opaque id、200 条按分淘汰、提案（决策 B）、`description` 列、会话级 `memoryDisabled`、更严的内容兜底（`MemoryContentGuard` 104 行含 BIN 白名单 vs 上游 39 行纯 Luhn ⇒ **fork 领先**）。消费面 `AssistantMemory` **71 处 / 15 文件**，V4 还会连带改到 fork 的 skills（`SkillFrontmatterParser` 上游加了 `compose()`，fork 无） | **不跟（方向级）**，理由与 10-08 评估一致（四条硬阻塞**全部仍然成立**）。**「V4 换存储不用动调度器」经代码核实成立**：`MemoryConsolidationScheduler.kt:3-24` import 零存储类型、worker 接口只认 `memoryId`/`conversationIds`/`fullReview`，且 fork 自建的源码扫描守卫（`MemoryConsolidationSchedulerTest.kt:492-507`，**非抄自上游**——上游无此测试）会拦住回退。**但要写清边界**：守卫只扫 Scheduler.kt，真正要改的是 **worker + repository + UI**（`MemoryConsolidator.kt:31-38` 用的是 lambda 而非仓库；`MemoryConsolidation.kt` 仅引一个常量）。<br>**与 10-08 评估的差异**（评估时 head `80dc65089` → 合并版 `89c4c7731`，27 文件 +692/−152）：加了 frontmatter `title` + 编辑页拆「标题/摘要/别名/正文」+ `SkillFrontmatterParser.compose()`；`MemoryConsolidationRun` 去 `steps`/去 `conversationIds`、加 `duration`；**删掉 `automaticRuns`**（fork 保留了它并接进 `AppEvent.MemoryConsolidationFinished` → 侧栏/页面提示）；聊天页「记忆已更新」toast 改为侧边栏「做梦中…」；补齐 7 语言本地化（修掉了评估里「文案硬编码」那条）；自动整理步数 16→32。**触发点**：确认要「记忆可被用户直接当 Markdown 编辑/迁移」这一**存储形态**收益时，再把上游文件库当 V4 后端立项 |
| `942e09453` **为 SnakeYAML 补 `java.beans` R8 放行** | 因记忆库开始调 `Yaml.dump()`，SnakeYAML 的 JavaBean 内省变可达，R8 缺 `java.beans.*` 而 minify 失败 | fork **同款依赖**（`snakeyaml = "2.6"`，`app/build.gradle.kts:241`），但只用 `Yaml(SafeConstructor(options)).load()`（`SkillFrontmatterParser.kt:46`）、**全仓零 `dump()`** ⇒ JavaBean 内省不可达 ⇒ **当前 release 构建不失败**（与实测一致）；fork 的 `keepRules/rikkahub.keep` 已有 `-dontwarn java.beans.ConstructorProperties/Transient`，缺的正是上游补的 5 条 | **不跟进，但记账**：**它是「吸收 c9a159a5c 文件库」的前置件**——一旦跟记忆库（或任何用 `Yaml.dump()` 的代码）进来，必须同批补这 5 条 `-dontwarn`，否则 release minify 直接失败。属「知道就不会踩」型 |
| `c04365d6f` **Markdown 收敛到 `ui` 模块一套（业务无关组件）** | 新建 `ui` 模块的 Markdown（Markdown→HTML→Jsoup→不可变节点树，8 个新文件），插槽接代码高亮/图片/公式/表格；`Markdown.kt` **+145/−1071** 削成适配层；**删除 `MarkdownNew.kt`(1490 行) 与 `SimpleHtmlBlock.kt`(689 行)**；`DataTable` 移 ui | **fork 的技术债同款，但实为 5 条并行实现**（子代理逐处核实）：① `Markdown.kt:266 MarkdownBlock`（`:233 parseMarkdown`、`:376-395` 按 `hasHtml` 分派）② `MarkdownNew.kt:128`（HTML→Jsoup，被 `Markdown.kt:377` 调）③ `SimpleHtmlBlock.kt:45`（被 `Markdown.kt:761` 调）④ **fork 独有流式降级**：`Markdown.kt:272 streaming` + `:292-375` + `MarkdownParseCache`(LRU30) + `MarkdownStreaming.kt:95 splitStreamingBlocks`（调用方 `ChatMessage.kt:470/489/501`）⑤ `MarkdownWeb.kt:15`（预览用 WebView）。**三个硬缺口**：fork **没有 `:ui` 模块**（`settings.gradle.kts` 无 `:ui`，上游 ui 模块还带 `androidx.ink` 而 fork catalog 无 ink）；**删 `MarkdownNew.kt` 直接断编译**（`ui/pages/chat/Export.kt:94` import `generateMarkdownHtml`，用于 `:809/882/903`，上游对应实现已改）；**上游 ui `parseMarkdown` 不暴露 preprocessor**，而 fork 的 `LatexEnvironments.normalize` 必须跑在其内部 `normalizeLatexDelimiters` 之前（现挂 `Markdown.kt:136`/`MarkdownNew.kt:96`），且**流式降级在上游新组件里没有任何挂钩**（而被整体重写的正是 `Markdown.kt:292-375` 那段） | **暂不吸收，单独立项**（机制对、代价与冲突大）：吸收需①抽一个精简 `ui` 模块 ②把 fork 的流式/公式/TikZ 全部改写成上游「插槽」形态——上游是「**整篇转 HTML 再解析**」，fork 是「**流式按块分类 + 已渲染块跳过重组**」，属**两种架构**（后者正是 fork 治卡顿的成果）。**另注**：`highlight` 耦合**不是**障碍（`HighlightCodeBlock.kt:64-67,119` 可挂上游 `codeBlock` 插槽），TikZ 上游**零覆盖**（`git grep -i tikz c04365d6f` 零匹配）⇒ fork 在渲染链上整体领先。**触发点**：真要治「5 套并行」的维护成本时单独立项，别夹带 |
| `4a7a39c47` **删模型/编辑消息后仍显示模型名**（#2144/#1991） | 消息上加 `ModelSnapshot(modelId, displayName)` 快照，`snapshotModel()` 在查不到模型时还原展示用 `Model` | **fork 已等价领先**：`UIMessage.modelNameSnapshot`/`providerNameSnapshot`（`ai/.../Message.kt:33-34`）+ 保存时写入（`:282-283`）+ **编辑消息继承**（`ChatService.kt:2111`）+ 头像以快照兜底 | **零动作**。差异只在形态（fork 存两个扁平 string；上游存 `ModelSnapshot` 对象 + `snapshotModel()`），**功能覆盖相同**（fork 还多存 provider 名）。fork 版已真机验证（#1991 两条现象均修） |
| `0966502c` `4a70dd13` `39b986db` `9c599ec6` `4c1a668f` `3ff1a7b6` `cb66ba9e` `e2de6b8c` **MD3 Expressive 大批（8 提交）** | 设置页/关于页/偏好+扩展页/提示词注入页/服务商列表与详情页/默认模型页/助手列表与配置页/助手记忆页 全部改 MD3 Expressive 风格；聊天页标题栏改渐变遮罩透明样式；助手记忆页拆「管理记忆/设置」双 tab | **MD3 Expressive 整页照搬：维持不跟**（同 `db1ce811`/`80c6b07d` 结论：需先升 composeBom + material3 alpha，全 app 回归面）。fork 的 UI 是重度定制区（上下文容量面板、拼装预览、记忆页「整理一下」、**测试连接按钮**、玻璃三开关），整页照搬=覆盖 fork 功能。**记忆页 `e2de6b8cd` 尤其不能 patch**：fork 的 `AssistantMemoryPage.kt`（652 行，单一 `AssistantMemoryContent`）在 `:270-530` 内塞了 `CardGroup{11 项}` + 做梦「整理一下」`:377-438` + description `:601-610` + read_count `:618-635` + 审批双开关 `:312-353`，上游的 `PagerTabs + HorizontalPager` 双 tab 要**整体重写这段**⇒ 与「整页照搬」同罪。**⚠️ 一处更正（子代理核实）**：per-conversation「不使用记忆」**不在本页**——它在 `ConversationList.kt:409-425` + `ChatDrawer.kt:398-408` + `ChatVM.kt:368` + `ConversationDAO.kt:152-155`（来自 fork `e7efd306a`） | **整页不跟**，但两个可单独摘的小件：<br>**① `cb66ba9ed` 渐变遮罩顶栏（唯一推荐吸收的 UI 件）**：+26/−6、无依赖变化。fork **已有**透明顶栏（`ChatPage.kt:1082`）但**无**渐变遮罩（`drawWithCache` 全仓仅 `ChatMessageReasoning.kt:177`）；真吸收点是把上游的 `drawWithCache` 与 fork 已是同一节点的 `hazeBlur`（`ChatPage.kt:1076-1081`）**同挂**，并重排 `ChatList.kt:395`（外框 top padding）与 `:410`（LazyColumn `contentPadding`）的语义——fork 那层 Box 同时承载 `enableGlassTheme` 的玻璃兄弟层，**保留则双份留白、删掉则玻璃层变全屏且 scrim `+24.dp` 过冲段会盖住玻璃层与 `AssistantBackground`**（`ChatPage.kt:425`）⇒ 需手改 3 处、**最终观感未核实**（fork 的 `ContextUsageReadout` 在 `:1129`，不被覆盖）。<br>**② `PagerTabs.kt`（108 行新文件）**：通用 tab（`targetPage` 避免跨页跳转时按钮依次闪过 + 滑动后 `bringIntoView`）。fork 的等价物是内联 `SecondaryScrollableTabRow`（`ExtensionSelector.kt:95-108`）与 `SecondaryTabRow`（`AssistantExtensionsPage.kt:84-95`）⇒ **低风险去重**，但需改接口以容纳 fork `ExtensionTab`（`ExtensionContent.kt:55-66`，`labelRes` + `visible`、**无 icon**），上游 `ExtensionTab : PagerTab` 的迁移**套不上**。等哪次动该区域时顺手摘 |
| `0f34229ae` **输入框玻璃效果按主题选明暗** | 修「系统浅色 + 应用深色时发白」 | **N/A（子代理核实：缺陷与代码路径在 fork 均不存在）**：fork 的输入框只用 `hazeBlur`（`ChatInput.kt:251`，import `dev.chrisbanes.haze.blur.hazeBlur`），`hazeGlass` / `GlassStyle` / `whitePoint` / `BackgroundEffectType` 四个标识符**逐个 grep 全空**、无 `ChatInputHaze.kt`；依赖是 haze **2.0.0-alpha05**（`libs.versions.toml:60`），而上游该提交建立在 haze **2.0.1 + haze-glass(-material3)** 的 GLASS 背景特效上（`libs.versions.toml:56`，fork 的 catalog **无 haze-glass 条目**） | **不吸收（N/A）**：它修的是 fork 不存在的那条渲染路径；其基座 `7ee13f2af` 已被本文件判「暂不吸收」。**注**：fork 的玻璃三开关（`enableBlurEffect`/`enableGlassTheme`/`enableTopBarBlur`）走的是 haze-blur 路线，与上游 haze-glass 路线**不同物种**，不存在「同款待修」 |
| `535e25e80` **mediagen 预设模型换代** | `gpt-image-2` → `gpt-image-2.5-sunburst`/`-flare`、`qwen-image-3.0`、`doubao-seedance-2-5-260628` 等 | 改的是上游 **mediagen**（多厂商独立 provider 体系）；fork 走的是**自家 imggen**（复用 chat provider，模型来自注册表/用户手填） | **不适用**：fork 无 mediagen 轨道（迁移评估见 2026-10-07 专项块，触发点立项）。fork 的 imggen 模型由用户选 chat provider 的模型，**无内置图片模型名单需要换代** |
| `c907608bc` 之外的 MCP 相关 issue（#2132/#2138/#2139/#2140/#2146/#2150） | 均为同一根因族（非标准 schema / modern-era） | 见上 `c907608bc` 行 | 同一决策，不重复 |
| `4dbf303f8` `3462d9ee1` `735ade8a8` `640496127` **设置层重构与性能（4 提交）** | ①修改设置一律基于**最新值**（不再写回界面手里的快照）②写入以内存为准，修「快速输入/拖动 slider 丢更新」③`PreferencesStore.kt` 按职责拆文件 ④**设置解码移出主线程** + `launchCount` 拆成独立流（只有它变化时不重新解码设置）+ `BingLocalOptions` 改 data class（否则每次解码出的实例互不相等 ⇒ 任何一次写入都让读设置的界面重组） | **fork 同款，且被 fork 的改动放大**（逐项核实）：<br>① **解码/映射在主线程**——`SettingsStore` 用 `AppScope`（`RikkaHubApp.kt:399-402` = `Dispatchers.Main`）收集 `settingsFlowRaw`（`PreferencesStore.kt:300-309` 的 Preferences→Settings 逐字段映射）+ `settingsFlow`（`:496-559` 的 `distinctBy` 规整），**两段 `map` 都无 `flowOn`**（全文件零 `flowOn`）⇒ 冷启动与每次设置变化时在主线程跑。<br>② **fork 的映射比上游更重**：`settingsFlow` 里对 providers/assistants/modeInjections/lorebooks/quickMessages/promptPresets 逐个 `distinctBy`（`:504-550`）——这是 fork 自己的「悬空引用过滤」定制。<br>③ **`launchCount` 仍在 Settings 快照内**（`:895` 字段、`:423` 读、`:662` 写）——虽然 fork 的 `incrementLaunchCount()`（`:575`）已经很聪明地只 `edit` 一个 key，但该 key 变化仍会让 `settingsFlowRaw` 重新**整份解码**（无值级 diff）。<br>④ **`BingLocalOptions` 不是 data class**（`search/.../SearchService.kt:198`）⇒ 与上游同款等值坑，`distinctUntilChanged()` 挡不住。<br>**未核实**：③④ 各自在真机上的实际重组量（需 profiler/实测） | ✅ **已吸收 (a)(b) 两件**（2026-10-13）：**(a)** 在 `settingsFlowRaw` 链尾加 `.flowOn(Dispatchers.Default)`（放链尾而非每条流各加：所有消费者都只是接收映射结果；`settingsFlow` 自己的 `distinctUntilChanged()` 与 `MutableStateFlow.value =` 仍在 Main 执行 = 映射在后台、状态更新在主）+ 源码守卫 `SettingsThreadingWiringTest`；**(b)** `BingLocalOptions` 改 `data class`（`search/.../SearchService.kt`）+ `SearchOptionsEqualityTest` 3 项（含「字段不同必须不相等」的反向钉子，防有人把 equals 写成恒真让去重吞掉真实变化）。<br>**未采纳**：**(c)** `launchCount` 拆分（改动面大：三件套 + 备份 JSON 兼容 + 迁移，收益只剩避免一次整份重解码；fork 已用「只 edit 一个 key」缓解写侧）；**(d)** 按职责拆 `PreferencesStore.kt`（纯结构重构、无行为收益）。<br>**冲突风险（已按此执行）**：fork 的 `Settings` 是重度定制区 ⇒ 未照搬上游补丁；fork 那条「勿把 Mutex 插进本流链」的警示也守住了（守卫里先剥注释再断言，否则**源码里那条警示注释本身**会让断言误报——第一版正是这么挂的） |
| `9f5b5b8ea` `3ae5c1612` `3c1580ea6` `eebdea0bd` **构建/CI/文档/依赖** | 上表已列 daemon JVM 与 CI；其余为 AGENTS.md 设计语言改 MD3 Expressive、deps 更新 | 文档类不适用；`3c1580ea6` update deps 需单独看是否有 fork 关心的依赖 | **D 类（不跟）** |
| `35fbf61d5` **会话列表按创建时间排序**（#1995） | 加 `ConversationSortOrder{UPDATE_TIME,CREATE_TIME}` + `DisplaySetting.conversationSortOrder` + DAO 布尔 `sortByCreateTime` + `ChatDrawer` 排序按钮 | fork 已实现**更强**的「自定义手动顺序」（`design/completed/design-conversation-manual-order.md`，随 v1.0.23 发布）：`ConversationDAO` 排序常量 + `ConversationEntity.sortOrder` + `ConversationOrdering.kt` + `applyManualOrder` + `ChatDrawerVM` + 自己的排序/编辑顺序入口。**类型零交集但同一调用点被双方改写**（DAO 分页 / 仓库 / VM / FolderBar 同区域）⇒ cherry-pick 必冲突；强植 DAO 的 `CASE WHEN` 会**当场触发 fork 自己的护栏** `ConversationSchemaGuardsTest.kt:93-108`（任何 `ORDER BY` 必须用两个常量或 `guard-allow: order-helper`） | **零动作（fork 已领先）**。**⚠️ 一处更正（子代理核实，勿再沿用旧说法）**：fork 的「自定义手动顺序」**不含「按创建时间」这个显式维度**——设计稿 §一.7 恰恰写明**时间档排序已不再提供**（退路是「恢复默认顺序」= 回 `update_at`），§一.8 规定 AI 最近对话**保持按时间**、§七.7 规定搜索**刻意不跟随**自定义顺序。正确表述是：**fork 走的是另一条更强的路（手动顺序），#1995 的诉求不必再吸收**；不要写成「fork 的排序维度已含创建时间视角」 |

#### C. 新 issue 分诊（#2126–#2150，22 条）

**fork 已覆盖 / 已领先（无动作）**

| issue | 内容 | fork 现状 |
|---|---|---|
| #2141 | GLM-5.3 连接测试报「该模型始终思考」 | **fork 同款**，修复见上表 `ebbcf6377`（本批唯一建议动手的 bug） |
| #2144 | 聊天记录模型名消失 | fork 已修（快照体系，见上表 `4a7a39c47` 行） |
| #2135 | 想要「自动生成标题」开关 | **fork 已领先**：`enableAutoTitle`（`0d7bf5c3`，10-11，默认开 + 手动重生成不受影响） |
| #1995 / #2133（排序与文件夹） | 会话排序、新建会话不进当前文件夹 | fork 已落自定义顺序（v1.0.23）；#2133 需单独核实 fork 的文件夹归属逻辑 |
| #1997 | 向量化归档 + 按需召回 | **上游 closed 不做**；fork 走「RAG 知识库工具（`ff73e402`）+ 自动压缩检查点」另一条路 |
| #2145 | 后台会话回复完成提醒 | **fork 已有**：`ChatNotificationManager`（生成完成通知 + Live Update 进度通知，订阅 `AppEventBus`）——报告人未发现 |
| #2136 | 日志增强：响应体捕获 / 载荷过滤 / 自动换行 | **fork 大部分已有**：请求日志落盘（`files/logs`）+ 敏感头脱敏 + `JsonTree` 结构化查看 + LogPage 实时刷新（`ce1e45c5`） |
| #2125 / #2124 | 手动编辑聊天标题 / 透字 | 上游已闭环（`upstream-analysis` 10-06 批已评：编辑标题双方都有；#2124 属 UI 细节） |

**值得单独看的（fork 真缺口或有价值）**

| issue | 内容 | 评估 |
|---|---|---|
| #2127 | **清理历史文件时误删助手自定义头像** | ✅ **已修（本仓同日，见 roadmap 2026-10-13 第三刀）**：fork 同款确认——头像经 `filesManager.createChatFilesByContents()` 落进 `files/upload/`，而「设置→存储管理」的清理走 `FilesManager.deleteAll(folder)` → **整目录 `deleteRecursively()`**（调用点 `SettingFilesPage.kt:186`）⇒ 头像与聊天附件同处一个目录、同一次清理即被删，助手里的 `Avatar.Image` 引用变悬空。**修法（用户拍板「头像独立目录」）**：新增 `FileFolders.AVATARS` + `FilesManager.createAvatarImage()`，`UIAvatar` 改走它；存量由 `AvatarMigration` 在启动时搬迁（先落盘后改引用、失败保持原状）+ `avatars/` 一并进备份。**注**：上游本 issue 仍 OPEN，未修 |
| #2126 | **工作区同名图片预览显示旧内容** | ✅ **已修（本仓同日第五刀，纯代码侧判定后直接修）**：根因**不是** Coil 缓存键，而是**导出到 cache 的文件名只用了 `entry.name`**——工作区是目录树，`images/a.png` 与 `backup/a.png` 落到同一个 cache 路径互相覆盖；Coil 以**绝对路径**为缓存键，路径没变就直接命中上次的字节 ⇒ 预览串图。同 VM 的兄弟函数 `exportToCacheDir` 早已修过同一坑（注释：「同名文件在不同子目录会碰撞」），说明是**两个出口分叉**。修法=抽出共用判据 `workspaceCacheFileName(path)`（路径换分隔符、扩展名保留），两个出口都改用 |
| #2142 | 模型不输出被系统打断后，再发请求发不出去 | **待核实**：fork 有半截保留/重试分流/fallback（`design-partial-failure-draft.md` 已闭环 3/3）+ 流式 2s 检查点，可能已免疫；报告细节不足，等复现 |
| #2137 | 第三方 OpenAI 兼容接口流式偶发 `JsonNull is not a JsonObject` | **✅ 已核实（2026-10-16，见「2026-10-15 同步」A 节）：同源可达**。fork 的外层三层（非对象行 `:237`、`choices[0]` `:250`、`delta` `:252`）**早已自己守好**，缺口在内层 `parseMessage`：`parseAnnotations` 的 `element.jsonObject`（`:903`）与 `?.jsonObject`（`:907`/`:909`）都挡不住 `JsonNull`。上游修复**不可照搬**（fork 无该解码器）⇒ 按 fork 形态最小修 |
| #2129 | 终端开启后要前台服务 | 灵感级：fork 的 `KeepAliveService` 是**用户自己的开关**（常驻通知 + 电池白名单），与「终端专用前台服务」取舍不同（见 `design-workspace-background-tasks.md` 边界声明）。需产品决策，不是抄实现 |
| #2128 | 工作区文件菜单加「复制文件路径」 | **小缺口**：fork 的 workspace 文件卡片菜单无该项（终端里的 `file://` 点击已会 toast 复制路径，`WorkspaceTerminalSession.kt:352`）。小 UI，可随手加 |
| #2134 | 供应商自定义分组 | **closed / 未实现**：fork 的模型列表已有「按供应商分组」折叠（README「模型列表折叠」继承上游），但**供应商本身自定义分组/文件夹**没有。按需 |
| #2123 | 允许 Agent 用 toolcall 唤起图片生成 | 灵感级：fork 的 imggen 是**用户手动**入口；上游是与其 mediagen 接线配套的本地工具。fork 若做=「imggen 工具化」，须走工具审批 + LoopGuard（生成类工具）。按需 |
| #2143 | 添加照片无反应 | closed，信息不足；fork 的图片选择已改 `PickVisualMedia`（#1821）、裁剪有兜底（#1976）⇒ 大概率已覆盖 |
| #2150 / #2139 / #2138 / #2140 / #2146 | MCP modern-era / 非标准 schema 一族 | 与 `c907608bc` 同一决策（见上表） |
| #2132 / #2131 / #2122 / #2147 | MCP 联合数组 / 聊天内容消失 / 虚拟按键 / 关于页 UI | #2131 与 #1992 同族（fork 三层防护大概率免疫）；#2122 虚拟按键属 fork 已高度定制的 UI 区；#2147 小 UI |

**分诊结论**：22 条里 **8 条 fork 已覆盖或领先**、**3 条确认同款且均已修**（#2141 连接测试 → 同日第一刀；
**#2127 头像被清理误删** → 同日第三刀；**#2126 工作区同名图片串图** → 同日第五刀）、2 条待复现核实（#2142/#2137）、
其余为按需/灵感/不适用。**没有「上游已修而 fork 未修」的免费车**。

#### D. 本批吸收优先级（结论）

| 顺序 | 项 | 判定 | 成本 |
|---|---|---|---|
| 1 | ✅ `ebbcf6377` **连接测试推理等级改 AUTO**（#2141） | **已吸收**——fork 同款且更严重（三个测试入口全吃 `OFF` 默认值 ⇒ `effort:"none"`），GLM-5.3 系列直接报 1210；配套源码守卫已实测可红 | 一行 ×3 + 2 项守卫 |
| 2 | ✅ **#2127 头像被清理时误删** | **已修**——fork 同款（头像与聊天附件同处 `files/upload/`，`deleteAll` 整目录递归删）；新增 `FileFolders.AVATARS` + `createAvatarImage()` + `AvatarMigration` 存量搬迁 + 备份覆盖 | 小（1 新文件 + 5 处接线 + 6 项守卫） |
| 3 | `9f5b5b8ea` **移除 daemon JVM / foojay** | **建议吸收**——fork 文件与上游删除前**逐字节相同**，属潜伏构建故障（本机有 JBR 21 缓存故未暴露） | 删 1 文件 + 1 行插件 |
| 4 | ✅ `640496127` 设置层性能（**只跟了两小件**：补 `flowOn` + `BingLocalOptions` 改 data class） | **已吸收**——fork 的映射链确在主线程（`AppScope` = Main，全文件零 `flowOn`）且比上游更重（多组 `distinctBy`）；未采纳 `launchCount` 拆分与按职责拆文件（改动面大、收益小） | 小–中 |
| 5 | ⏸️ `9f5b5b8ea` 移除 daemon JVM / foojay | **核实成立但暂不动手**——删该文件会让测试 JVM 从缓存的 JBR 21 变成 JAVA_HOME 的 Temurin 21，`SettingsStoreResilienceTest` 确定性红 2 项（完整 bisect 见上表该行） | 采纳前置：先修该测试的跨 JVM 稳定性 |
| 5 | `cb66ba9ed` 渐变遮罩顶栏 | **可吸收（需手改 3 处）**——fork 已有透明顶栏、无渐变；但同一节点已被 `hazeBlur` 占用，`ChatList` 两处 top padding 语义要重排，**最终观感未核实** | 小（+26/−6 起） |
| 6 | `PagerTabs.kt`（从 `e2de6b8cd` 单独摘） | 顺手项——消 fork 两处内联 tab 的重复，需改接口适配 fork 的 `ExtensionTab` | 小 |
| — | `c907608bc` MCP SDK 升级（#2132/#2138/#2139/#2140/#2146/#2150） | **按需/单独立项**——见上表；核心是「跟不跟 JitPack 个人 fork」的供应链决策 | 中（含 0.14→0.15 适配） |
| — | `c9a159a5c` 文件库记忆、`c04365d6f` Markdown 收敛、其余 MD3 Expressive 整页、`35fbf61d5`、`0f34229ae`、`4a7a39c47`、`535e25e80` | **不跟**（理由逐条见上表；其中 `4a7a39c47`/`35fbf61d5` 是 **fork 已领先**，`0f34229ae` 是 N/A，`535e25e80` 不适用） | — |

### 2026-10-08 专项评估：PR #2130「记忆改为文件库 + 空闲后整理（做梦）」——**✅ 已于 2026-10-11 合并（`c9a159a5c`）**

> **⚠️ 本节是「合并前」的评估存档（2026-10-08 时点）**。该 PR **已于 2026-10-11 以 squash 提交 `c9a159a5c` 合并进上游 master**，
> 最终版与本节的四条硬阻塞结论见上方 **「2026-10-13 同步」节的 `c9a159a5c` 行**（含最终版差异、DB 撞号与迁移回归的核实）。
> 下文保留作**决策依据**（它把「为什么不能照搬」逐条论证过）。

**状态（评估时点）**：`rikkahub/rikkahub#2130`，**当时 OPEN、非 draft、0 review / 0 comment**，最后活动 2026-10-08 17:15（评估时分支 head `80dc65089`，基于 `eebdea0bd`）。3 提交 / 67 文件 / **+5529 −482**，其中 **29 个新文件**（核心件 + 约 1000 行新测试）。分支已 fetch 到本地 `upstream/feat/file-based-memory`。

**它是什么**（代码级核对，非 PR 文案转述）：

| 面 | 做法 |
|---|---|
| 存储 | `MemoryEntity` **整表删除** → `memory_file(assistant_id, path, content, updated_at)`；Markdown + frontmatter（name / description / aliases）；目录约定 `/profile.md`、`/preferences.md`、`/topics/*`、`/areas/*`、`/people/*`；单文件 48KB；内容 SHA-256 前 12 位当版本号 |
| 注入 | **只有 profile + preferences 全文注入**，其余文件只给一行清单（路径｜描述｜别名｜更新日），模型自己调 `memory_read`（渐进披露） |
| 写入 | **对话内默认不写**（仅用户明确「记住/忘掉」时写）；`memory_tool` 拆成 read / write / str_replace / append / delete / list；`if_version` 乐观锁，冲突时回传最新内容让模型合并重试 |
| 整理（做梦） | 独立 agent（快速模型、非流式、自动 ≤16 步 / 手动整理 ≤32 步）持记忆工具 + **限定本记忆库所属助手**的 `conversation_search`/`conversation_read`；只吃「上次整理后新增的轮次」 |
| 触发 | 空闲 2 分钟 / 攒够 6 轮 / 离开对话 / 切后台 / 启动补漏 / 手动「Dream now」；每记忆库一把锁；**失败不自动重试** |
| 保活 | `MemoryDreamForegroundService`（dataSync）；App 不可见时连「等空闲那 2 分钟」也占着 |
| 隔离 | `Assistant.memoryId` = 助手自己一份，`useGlobalMemory` 时共用 `__global__` |
| 纪律 | `[stated]` 测试（只记用户亲口说的；禁推断 / 禁工具结果 / 禁传闻）、陈旧性测试、「一次提及不算爱好」、敏感项单开一次写操作放最后、**禁止记录硬清单**（证件号 / 自伤 / 案底 / 未成年年龄…）、「要求无条件附和或扮演伴侣的偏好永不记录」、反注入声明（记忆内容是记录不是指令）；代码级 `MemoryContentGuard`（39 行）拦身份证（带校验位）/ SSN / 银行卡（Luhn）。**本仓 2026-10-09 拍板：后两条不采纳**（「附和/压制批评/扮演伴侣的偏好永不记录」+ 反注入声明）——本 app 的正当用法本就含人设/伴侣扮演，记忆层教模型无视这类偏好会与用户自己的助手配置打架；其余条款已按 V1 落地，见 `design/design-memory-discipline.md` §2.3 |

**在「ChatGPT Dreaming ↔ Claude 记忆」轴上的位置**：存储 / 透明 / 隔离 / 敏感 = **Claude 极**（分类 Markdown、全量可编辑、助手级项目隔离、敏感性硬清单 + 代码拦截）；**触发机制借用 Dreaming**（对话停下后后台自动整理）。且明确**拒绝做画像合成**——`[stated]` 测试的核心就是「不许推断、不许把你的建议写成用户的事实」。

**价值可拆四块，其中三块与文件模型无关**：

| | 内容 | 依赖文件模型 |
|---|---|---|
| V1 | 纪律与安全（上表提示词条款 + `MemoryContentGuard` 39 行纯函数） | 否 |
| V2 | 渐进披露（清单注入 + 按需 `memory_read`） | 否（本仓记录加 `description` 列即可当清单） |
| V3 | 做梦框架（`MemoryConsolidationScheduler` 285 行**只认 memoryId + worker 接口**、`memory_consolidation` 进度表、轮次切分/分批/预算、保活、失败策略） | 否（存储无关，可近乎照搬） |
| V4 | Markdown 文件库本身（frontmatter / 别名 / 目录 / 48KB / `if_version`） | **是** |

**照搬的四条硬阻塞（本仓事实，非推测）**：

1. **DB 版本撞号**：本仓已在 **33**；且 `Migration_27_28` / `Migration_28_29` 这两个**名字本仓已用于别的用途**（`public_id`；`importance` + `updated_at`）——上游的 27→28（记忆表→文件表）与 28→29（整理进度表）必须改写成 **33→34 / 34→35**，并同步 `DatabaseMigrationTracker` 与暂存备份校验共用的 `AppDatabaseFactory`。
2. **它的迁移对实测数据是回归**：旧记忆逐条 → 全塞一份 `/profile.md`，本仓的 `importance` / `public_id` 直接消失，而 profile 是**每次都全文注入**（PR 作者自曝「迁移没有套用单文件 48KB 上限…一份较大的 profile.md，而它每次都全文注入」）。本仓实测记忆库 54 条 / 60K 字符 ⇒ 那份 profile ≈ 40K token/请求，**并且交出了本仓的打分 + token 预算控制**（现在是 `DEFAULT_MEMORY_BUDGET_TOKENS = 8_000` 截断，代价是预算外条目**静默不可见**——V2 恰好把该代价换成「清单可见、用时再读」）。
3. **重分叉文件面大**：67 文件里 38 个本仓已重度分叉（`ChatService` 比上游多 +1286/−541、`Assistant.kt` +572、`ChatPage`/`ChatVM`/`RikkaHubApp`/`RouteActivity`/`AndroidManifest` + 6 个 `strings.xml`）。它引用的 `GenerationLoop` 本仓叫 `GenerationHandler`；它用的 `dialogueMessages()` / `isContextCheckpoint` 本仓**全仓零命中**（本仓压缩是 `CompressionCheckpoint` 表 + 请求期合成消息）⇒ 手工合的量正落在「本仓改动最重 + 刚出过输入链丢弃事故」的那条路上。
4. **本仓的两件事被该设计排除在外**：①本仓把「写入管控」做成一等特性（`memoryModifyApproval` / `memoryCreateApproval` + 通用审批 UI + 7 项判定测试），而该设计**把大部分写入搬到后台 agent 且无任何审批**、对话内默认不写 ⇒ 开关只剩「用户点名写」这一小口场景；②本仓 `Assistant : Enableable`（停用/墓碑）它不认识，做梦按 `filter { it.enableMemory }` 选助手 ⇒ 停用助手照样被整理。另：新 UI 文案**硬编码英文**（PR 自曝），本仓 6 语言；FGS（dataSync）+ 通知要并入本仓既有 FGS 版图。

**上游自曝未验证 / 已知缺陷**：真实模型跑完整一次整理**未验证**（提示词效果、对话查询工具均未跑）；整理进度是时间戳且与消息本地时间比较 ⇒ 跨时区可能重复整理、DST 回拨那一小时可能漏；整理后把记忆删掉**不会补回来**、无「重建」入口；迁移绕过 48KB 上限；`MediaCreationForegroundService` 同款 stop 竞态未修。

**决策（2026-10-08，用户拍板：先只记账、不动代码）**：

- **不整体照搬**：V4（文件库）与本仓数据（真实 54 条库）+ 控制面（打分 / 预算 / 审批 / opaque id）正面冲突，且 PR 未合并、0 review、作者自曝提示词未验证 ⇒ 现在照搬要付两次成本。
- **跟，按四块分步**：V1 + V2 可落到本仓现有记录模型（零表结构风险，「打分」保留为「钉住 top-N 全文」的规则）；V3（做梦框架）存储无关可近乎照搬——整理器改为对本仓记录做去重 / 合并 / 纠类 / 退场，顺带维护 `importance`（比文件模型多一个可校准维度）；**V4 等 #2130 合并 / 稳定后再评**：届时做梦框架已在手，存储替换只是「记录↔文件」转换器 + UI，迁移语义由本仓掌控。
- **差异化机会**：把后台写入接进本仓已有的审批 / 批阅面（「整理提案批阅」）——ChatGPT 黑盒、Claude 静默夜间整理，两家都没做后台写入的可审阅。
- **顺带必须补的缺口**（该 PR 也没有，而两家产品都有）：**per-conversation「无记忆 / 不整理」**（隐身对话）。本仓 `Conversation` 目前完全没有这个位，而做梦会覆盖该记忆库下**全部**对话。
- **重评触发点**：①#2130 合并进 master（或 review 后进入稳定态）；②V1/V2 落地后实测显示清单式披露已足够（可直接跳过 V4）；③想给用户「手写 Markdown 记忆文件 / 按主题组织」这种白盒能力。
- 本轮**只做记账**（本仓无代码改动）。

### 2026-10-06 二次同步：`645a5d88` → `b64beeef6`（16 提交）+ 新 issue（#2122–#2125、#1997–#1998）

**按域分组评估**：

| 域 | 提交 | 结论 |
|---|---|---|
| **画板（新功能域）** | `9be5e5aa6` 新增画板（聊天+媒体创作手绘/圈画）+ `d7f240d7e` androidx.ink 压感/低延迟/多笔刷 + `19a5e2310` 文字/选择工具 | **大，方向级**：新依赖 androidx.ink + 新功能域。等用户需求 |
| **MD3 Expressive 大批** | `77d37c7d6` 聊天消息 + `baa4f8364` 加号面板（MCP 与扩展面板内切换）+ `8c1b7d949` 扩展选择面板 + `2b0d882d5` 紧凑布局 | **维持不跟**（需 BOM 2026.09.00 + material3 alpha29，同 db1ce811 结论） |
| **压缩语义** | `bf614d89a` 压缩改为插入摘要检查点、不再删除历史消息 | **fork 领先**：fork 09-13 的 harness 式压缩本就是「轨迹只追加 + 检查点合成消息 + 可展开回看原文」——上游现在才收敛到同形态。零动作 |
| **配置固定会话** | `b64beeef6` 会话开始后把模型/思考级别/搜索固定在会话上 | 产品语义决策（防 #1995 列表跳动同族的「配置漂移」）；与 fork「每次装配取当前设置」不同。**维持观察，语义分析已记录（2026-10-07，见下）** |

**`b64beeef6` 语义分析（2026-10-07，维持观察）**：批次内语义最重的一条（53 文件 +1824/-655，DB 26→27 + 设置迁移 V4 + web 配套）。改动前模型/思考级别/搜索/MCP/工作区/技能全存**助手**上——会话 A 里换模型=改助手本身=所有同助手会话（含后台生成中/历史会话）跟着变（「配置漂移」）。改动后：新会话无快照、聊天页切换仍直改助手（保留「新会话当助手编辑器」习惯）；**会话首次落库时**从助手拍 `ConversationConfig` 快照存会话表新列（`chatModelId`/`reasoningLevel`/`enableWebSearch`/`builtInSearch`/`mcpServers`/`workspaceId`/`enabledSkills`），此后切换只写会话自己；温度/TopP/最大token/上下文条数/记忆/正则等不影响请求形状的仍跟随助手；模式注入/Lorebook 本就在 Conversation 上，顺势归入固定范围；**拆掉助手「独立对话提示词注入」开关**（注入随会话固定后冗余，V4 迁移清空开着开关的助手绑定）。边界全处理：固定模型被删→退回助手当前模型并固定；MCP/注入/Lorebook 引用被删→读取过滤；换模型→内置搜索跟新模型开关；换工作区→清 workspaceCwd。**核心收益=前缀缓存稳定性**：固定范围每项都改变请求形状（换模型=缓存全废；MCP/技能/注入=tools/system 块变=前缀断点失效），fork 的前缀分叉诊断里「配置漂移」正是一大类分叉来源，上游此举=从源头消灭一整类分叉、与 fork 缓存线同向。**吸收成本=中型项目非小件**：fork DB 版本号已与上游完全分叉、ChatService 是 fork 改动最重的文件、web 路由要配套 POST /config、设置迁移 V4、「拆独立注入开关」与 fork 刚接线的 promptPresetIds 注入体系有取舍。**观察期触发点**：①用户确认接受语义反转（旧会话不再跟随助手改动）+ 单独排期立项；②fork 实测出现配置漂移导致的缓存分叉（诊断工具归因到 config 变化）时优先级上调。

**imggen → mediagen 迁移专项评估（2026-10-07，用户问「能带来什么」，结论=触发点立项不预设）**：
- **fork 现状**：imggen 复用 **chat provider 体系**（`ProviderManager` + `ImageGenerationParams`/`ImageEditParams`，OpenAI 兼容 images 接口），一个中转站 key 即用、同步等待返回、产物存 `GenMediaEntity`；已吸收 `85af5b91` 的 OpenRouter 修复（文件名清洗/旧路径回退）。上游 imggen 页仍在但已挂废弃警告（`1c8c3fd37`）。
- **mediagen 增量**（五家适配器：OpenAI/阿里万相/火山 Seedream/MiniMax/OpenRouter）：①**视频生成**（fork 完全没有）：时长/分辨率档位/配音频/首尾帧/图生视频，分钟级异步任务轮询——fork 同步 imggen 架构装不下；②**能力声明矩阵** `MediaGenerationCapabilities`：UI 按接口实际支持动态展示参数（数量/像素或档位分辨率/宽高比含 adaptive/种子/水印/厂商提示词改写），fork 现有 size/quality 硬编码粗得多；③**产品面**：媒体创作页+会话记录+封面+S3 素材库+前台服务（`0450c4c1`）；④上游 imggen 已废弃，留在旧轨道=后续相关修复无法吸收（#2123「Agent 工具唤起图片生成」也是与 mediagen 配套的）。
- **关键取舍**：mediagen 是**独立厂商级 provider setting**（单独 key/模型列表），不复用 chat provider ⇒ **中转站用户要多维护一套厂商凭据**；视频接口各家差异大、New API 类中转基本不代理 ⇒ 想要视频只能厂商直连。若只做图像，现有 imggen+中转站已覆盖主路径，mediagen 图像增量（种子/水印/宽高比）价值有限。
- **成本**：中型项目（新模块+UI 迁移+DB 落点+fork imggen 修补带走），2–4 天量级。
- **决策**：**触发点立项**——①用户需要视频生成（Seedance/万相/海螺任一）或用上厂商直连 key ⇒ 迁移一步到位（顺带解决 imggen 废弃）；②继续以中转站图像为主 ⇒ 维持现状用到上游真删。上游 `feat/media-gen` 与 master 同内容，短期无再大动迹象，不必怕「等一等过时」。
| **imggen 废弃** | `1c8c3fd37` 图片生成页显示废弃警告，推荐媒体创作 | 官方路线确认：imggen → 媒体创作（mediagen）。**专项迁移评估见下方 2026-10-07 块** |
| **主题** | `db81bb6c0` 自定义主题用 2025 色彩规范 + 更新 material-color-utilities | 我们 submodule 同仓（fetch 已见 main 5b3618b 更新）；主题域按需 |
| **重构/性能** | `7c0113173` 通用组件下沉 ui 模块 + `d1c81bf99` LocalSettings 改 compositionLocalOf | **`d1c81bf99` fork 同款实锤**（我们也是 `staticCompositionLocalOf` ⇒ 设置一变整树重组）——性能修复小而实，**已吸收 `f5b8839c2`**；组件下沉是结构重构不跟 |
| **修复** | `c211c0d44` **搜索结果不再被工具输出截断（#2000）** + `97060dd51` 输入栏渐变遮罩 | **`c211c0d44` fork 同款实锤**：fork `maybeTruncateToolOutput` 对所有工具一刀切，`search_web` 结果超 32K 同样截断成非法 JSON（结果列表 {}、引用失效、模型只见前几条）。**已吸收 `8e5c367a9`**：豁免集合 `TOOLS_WITHOUT_OUTPUT_TRUNCATION` + 详情渲染回退；渐变遮罩小 UI 按需 |

**新 issue**：#2125 手动编辑聊天标题——**双方都有**（fork TopBar onUpdateTitle；上游 master 同样有完整编辑流含「先聊天再编辑」守卫，报告人是没发现入口）——平级，非 fork 领先（2026-10-06 更正：初评误判为 fork 领先，未对照上游代码）；#2124 透字（导航栏/输入法间隙，UI 细节，fork 待复现）；#2123 Agent toolcall 唤起图片生成——**已升格为专项评估（2026-10-16，见下方同名小节）：结论更正为「与 mediagen 可解耦、值得立项做最小可用」**，不再是"灵感级/配套"；#1997 向量化归档+按需召回（closed；与压缩新语义相关，观察）；#1998 思考强度 UI（被 `80c6b07d` 落地）。

**吸收优先级**：`c211c0d44` 搜索截断 ✅ `8e5c367a9` → `d1c81bf99` LocalSettings 性能 ✅ `f5b8839c2` → 其余按需。

### 2026-10-06 同步：`85af5b91` → `645a5d88`（3 提交）+ issue 灌水事件

**⚠️ #2001–#2116（35 条，同日）为机器人批量灌水**：用户名全随机（`star-bot-*`/`KernelSU-User*`）、
同一 bug 标题变体（「定时任务 Busy 重试时间漂移」）、内容引用 `backend/src/schedules.rs`（**Rust 后端**
——RikkaHub 是纯 Kotlin 应用，内容是从别的项目复制的），全部被 github-actions bot 按无模板自动关闭。
零信号，无评估对象。

| 提交 | 内容 | 结论 |
|---|---|---|
| `0450c4c1` **媒体生成功能接线（#1996，大）** | **mediagen 正式接入 app**：DB 迁移（MediaCreationDAO/Entity）+ `MediaCreationService`（566 行）+ 前台服务 + **S3 素材上传**（RemoteFileStore 232 行 + S3Config 扩展）+ 完整 UI（Composer 1049 / RecordItem 658 / Sessions 265 / SettingMediaPage 505 / ChatDrawer 入口 / VideoPlayerDialog）+ 备份集成（BackupManager）+ ChatDrawer 改动 | **mediagen「app 零消费」的前提已失效——结论从「暂缓（死代码）」更新为「已接线、按需立项」**：完整功能面 = 视频/图片生成会话 + S3 素材库 + 前台服务 + 记录管理。fork 吸收工程量大（DB 迁移适配 fork 版本线、S3/FilesManager/ChatDrawer 均重改区），且 fork 已有 imggen（图片生成）——mediagen 增量=视频 + 会话管理 + S3 素材库。触发条件=用户需要视频生成或素材会话管理。**注意其 BackupManager 改动**：上游备份格式又将变化，互通测试时留意 |
| `80c6b07d` + `645a5d88` **MD3 Expressive ×2**（思考深度选择器 / 搜索选择器） | 依赖 composeBom 2026.09.00 + material3 1.5.0-alpha29（评估时 fork: 2026.06.01 + alpha25）；MaterialShapes 等 Expressive API | **思考强度部分已吸收（2026-12-06）**：fork 依赖已升到 composeBom `2026.09.00` / material3 `1.5.0-rc01`，原阻塞（全 app 回归面）自动解除；面板改「变形形状 hero + 拖动实时预览 + 分段触感 + 粗轨滑块」，fork 的自定义预设与自定义请求体冲突提示全部保留（见文末落地小节）。**搜索选择器部分仍不跟**：fork `SearchPicker` 是 0.7 屏独立网格 + 启停/内置搜索开关，结构本就不同，硬套 Expressive 头部会破坏现有信息层次 |

本批干净：未触及 ChatService/GenerationHandler。

### 2026-10-04 同步：`a6dbb8cd` → `85af5b91`（2 提交，先不吸收）

| 提交 | 内容 | 结论 |
|---|---|---|
| `85af5b91` **imggen：OpenRouter 图片编辑 404 + 模型名含斜杠图片丢失（#1993）** | ①OpenRouter 无 `/images/edits`，编辑改走 `/images/generations` + `input_references`（base64 data URL）；②模型名含 `/`（OpenRouter `vendor/model`）拼进文件名变子目录而记录只存最后一段 → 新增 `toFileNamePart()` 清洗 + 旧记录兼容读取（+100 行测试） | **建议吸收（小，fork 两处同款核实）**：fork `OpenAIProvider:373` 同样打 `/images/edits`（OpenRouter 用户编辑必 404）；fork `ImgGenVM:293/:308` 文件名构造同款（`${modelName}` 裸拼）——OpenRouter 模型名的 imggen 产物已裂（落 images/ 子目录、记录找不到）。吸收=三处：编辑分支 + `toFileNamePart` 清洗 + 旧记录兼容 |
| `298e2771` **Alpine rootfs 支持** | tar 根目录 `./` 规范化空串跳过；`/bin/sh` 软链 busybox 也算 rootfs 可用；无 bash 回退 `/bin/sh`（工具执行与终端共用）；系统提示告知实际 shell 与发行版（os-release） | **暂缓/按需**。fork rootfs 路线=ubuntu 预装（RootfsPatcher 补字体/数学）；Alpine 是新发行版能力，与 rootfs 改进待办①「自托管预装 rootfs」方向重叠。**其中「系统提示告知实际 shell/发行版」对 fork 独立成立**（fork 的提示同样基于 bash/apt 假设），可单独摘 |
| 分支 `feat/mediagen` | 新增 `4f25be81`（适配器能力声明 + 视频接口 count 只收 1） | mediagen 仍在演进（app 仍零消费），维持暂缓观察 |

**吸收优先级**：`85af5b91`（小，OpenRouter 图片用户真故障）→ `298e2771` 的提示告知小件 → Alpine 本体按需。

**✅ 2026-10-04 落地（按上述审计顺序，四批）**：

| 批 | 提交 | 内容 |
|---|---|---|
| ③ | `18dd5b90` | tar 根条目 `./` 不再让整次 rootfs 安装失败（**与发行版无关**：`tar -C dir -czf x.tar.gz .` 默认带它，而安装对话框允许用户粘任意 URL）|
| ① | `46c74eea` | OpenRouter 编辑走 `/images/generations` + `input_references`（host 精确相等判定）；模型名含 `/` 的产物文件名清洗 + 旧记录读取兼容（`toFileNamePart`，覆盖临时预览与相册落盘两处）|
| ② | `34234c23` | `images/` 改**递归**打包（`RECURSIVE_FILE_FOLDERS`），让遗留子目录里的老图换设备恢复后也能找回 |
| ④ | `d50711fa` | 系统提示告知实际 shell（新增 `rootfsShellFor`，无 bash 回退 `/bin/sh`，工具执行与终端页共用）+ 发行版（`os-release`，`parseOsReleaseName` 净化控制字符/截断/容错键空格）|

**仍未吸收（按需）**：Alpine 本体（`hasRootfs` 对绝对软链 `bin/sh` 的判定、Alpine 专属解包细节）——与「自托管预装 rootfs」同批；届时 `hasRootfs`/`hasUsableRootfs` 的两处同名判定可与 `rootfsShellFor` 一并收敛。

#### 2026-10-04 独立复核（覆盖审计，两条更正 + 两条新增）

逐条代码级复核上述两提交在 fork 的覆盖情况，结论有三处需要修正/补充：

1. **①两处确认存在**（与上述一致）：`OpenAIProvider.kt:373` 无条件打 `/images/edits`；`ImgGenVM.kt:293`（临时预览）与 `:308`（相册落盘）都裸拼 `modelName`，而记录写的是 `"images/${imageFile.name}"`（只剩最后一段）⇒ 含 `/` 的模型名（OpenRouter `vendor/model`）产物落在 `images/<ts>_<vendor>/` 子目录、记录指向不存在的 `images/<model>_<i>.png`。吸收可行性：fork 已有 `mergeCustomBody`（`ai/util/Request.kt:79`）、`imageMediaType()`（`OpenAIProvider:434`）、`parseImageResponse`（`:391`）、`ImageEditParams.images` ⇒ 机械移植，含上游的旧记录读取兼容。
2. **新增（备份交互，上游没这层）**：我们的 `images/` **是平铺打包**（`addAppFilesToZip` 只对 `skills` 递归）⇒ 那些 legacy 子目录文件**根本不进备份**。故「补上旧记录读取兼容」之后还要决定：**递归打包 `images/`**（跨设备恢复能救回老图）还是**明确丢弃**（记录已裂、救回也无入口）。不递归就必须在 `BackupCoverageTest` 旁记一笔「已知不备份形态」，避免下次又当成漏打包。
3. **更正（把 ② 里一项从「Alpine」降级为「与发行版无关」）**：tar 根条目 `./` 的处理**不是** Alpine 专属。fork 的 `RootfsInstaller.normalizeTarPath` 对 `./` 会走到 `require(isNotBlank)` **抛异常**，且它是在 **`readTarHeader` 内部**被调用的——调用点那句 `if (header.name.isBlank()) { continue }` 位于其后，属**死代码**（异常先抛出）⇒ 任何含 `./` 条目的 tarball 安装直接失败（`Rootfs entry path is blank` → 状态 BROKEN）。而 fork 的 rootfs 安装对话框**允许用户粘贴任意 URL**（`WorkspaceDetailPage:1077` 可编辑，默认值只是预置 ubuntu），用 `tar -C dir -czf out.tar.gz .` 自制的 tarball **默认带 `./`** ⇒ 与待办「自托管预装 rootfs」正是同一条路。上游修法（返回空串、调用方跳过）与发行版无关，**建议独立吸收（极小，改 1 个函数 + 调用点断言）**；注意它有测试影响面：`RootfsInstallerTest` 目前无该行为断言，吸收时补一条「根条目被跳过而非报错」。
4. **更正（并行评估的一处措辞）**：「fork 的 workspace 提示同样基于 bash/apt 假设」**不准确**——fork 的 `buildWorkspacePrompt` 与 `workspace_shell` 工具描述**都没有** bash/apt 字样（grep 为空），只是**不告知**环境细节；真正硬编码 bash 的是**代码两处**：`ProotShellRunner.kt:141` 与 `WorkspaceTerminalSession.kt:77-78`。故上游提示件对 fork 的价值是「**补充信息**（模型少猜）」，而非「修正错误假设」；而只要将来支持非 ubuntu rootfs（用户自制/Alpine），那两处硬编码 + `hasRootfs` 的 `bin/sh` **isFile** 判定（绝对软链在宿主机视角解析不到 ⇒ 误判未安装，上游 `hasRootfsEntry` 已修）就会一起显形，宜与 rootfs 支持同批处理。

### 2026-10-03 同步：`2267943a` → `a6dbb8cd`（1 提交，#1990 图表工具）

| 提交 | 内容 | 结论 |
|---|---|---|
| `a6dbb8cd` **Response API 函数工具显式 `strict: false`** | 不传 strict 时 Response API 默认按严格模式处理，schema 可选字段全变必填 ⇒ 模型硬填默认值（0/""/[]）⇒ 工具参数校验失败（#1990 报的正是 `chart_display`：GPT 调折线图时 `x_axis.format=""`、`min/max=0` 被校验拒绝；DeepSeek 不走该路径故正常） | ✅ **已吸收（`ResponseAPI.kt` + ResponseAPIMessageTest 单测）**。fork 的 `chart_display` 走 Response API 提供商（GPT 系列 + useResponseApi）时同样受影响，吸收即修 |

### 2026-09-28 同步：2.5.2 → 2.5.5（`458c16df` → `00c8d53a`，36 提交）

master 已 ff-only 快进至 `00c8d53a`。按价值分类（吸收进度见各节，A 类前两批 `b22ad061`+`3f54240f`、C 类 chart_display 已吸收）：

#### A. 真缺口，建议吸收（按价值）

| 提交 | 内容 | fork 现状 / 吸收要点 |
|---|---|---|
| ~~`70b382f5`~~ | **fix(settings): 读取失败时设置被意外重置为默认值** | ✅ **2026-09-28 已吸收（`b22ad061`）**。fork `PreferencesStore.kt:234` 正是 `catch { if (IOException) emit(emptyPreferences()) }` ⇒ **读失败即拿空 Preferences 当用户数据**，随后任何 update 会把默认值写回、抹掉全部设置。上游改三件：①`retryWhen`（IO 错指数退避重试 N 次，仍失败**向上抛**，绝不回退空值）②`ReplaceFileCorruptionHandler`（真损坏才重建，且**先把原文件备份为 `.corrupt-<ts>`**）③`incrementLaunchCount` 改**单 key 原子 edit**（原为读整份快照再写回）。注意 fork 的 `settingsFlowRaw` 有既有注释「勿动」（MCP 并发丢工具根因相关），改前需看那段上下文 |
| ~~`5ac149b9`~~ | **fix(openai): Responses API 工具参数事件缺 `item_id` 时回退到 `call_id`/`output_index`**（#1948） | ✅ **2026-09-28 已吸收（`3f54240f`，按 fork 内联结构重写为 `ResponseToolCallIdResolver`）**。**并发现本仓原先就是错的**：`buildMessages` 回传用 `put("call_id", tool.toolCallId)`，而流式路径用 `item.id`（`fc_xxx`）⇒ 回传的 call_id 不符协议。原评估：**中转站场景真缺口**。fork `ResponseAPI.kt` 内联解码处仍是 `error("item_id not found")` **硬失败**（`:697`、`:766` 等）。上游抽出独立 `ResponseApiStreamDecoder` 并加：`itemIdOrCallId()` 回退 + `outputIndex` 映射表 + `resolveToolCallId`。**fork 是内联实现、结构不同 ⇒ 须手工适配**（不能 cherry-pick） |
| ~~`ed3569c7`~~ | **fix(workspace): 文件编辑器不再把全文存进 saved state，修大文件切后台崩溃**（#1953） | ✅ **2026-09-28 已吸收（`b22ad061`）**。 fork `WorkspaceFileEditorPage` 用 `rememberTextFieldState()`（全文进 Bundle）⇒ 大文件切后台 `TransactionTooLargeException`。改 `remember(id, area, path) { TextFieldState() }`（内容本就由 LaunchedEffect 从磁盘加载）。**同提交也修了 `SkillDetailPage` 的 `rememberSaveable`→`remember`** |
| ~~`9f02586d`~~ | **fix(skills): 保存失败不再崩溃 + GitHub 导入按字节保存（防二进制损坏）** | ✅ **2026-09-28 已吸收（`3f54240f`）**：`saveSkillFile` 改临时文件+rename（失败返 false 不抛）。**上游另一半本仓已具备**——`SkillsVM` 导入路径早就是字节下载（`1fa0a76d` 自研）。要点：保存失败返回 Result 而非抛；导入走字节流而非 String（避免二进制被当文本解码损坏） |
| ~~`8b696c0c`~~ | **fix(mcp): 忽略名称为空的自定义请求头**（#1949，报 "name is empty"） | ✅ **2026-09-28 已吸收（`b22ad061`）**。 fork `McpSessionRegistry.resolvedHeaders()` 无过滤 ⇒ 设置页留空 header 会让 MCP 连接报错。一行：`filter { it.first.isNotBlank() }` |
| ~~`54aa8114`~~ | **fix(favorite): 收藏页侧滑删除失效** | ❌ **2026-09-28 决定不做**（用户）：已有可点击的删除按钮（`FavoritePage:355` `IconButton(onClick = onDelete)`），侧滑只是冗余手势，失效不影响功能。 fork `FavoritePage:281` 用 `dismissState.currentValue`；上游指出**该值动画中途会翻到最近锚点 → LaunchedEffect 重启并在 onDelete 前被取消**，改 `settledValue`。fork 有 `key(item.id)`+`reset()`（`bb48b375`）但未改此值 ⇒ **很可能仍失效，建议真机先复现** |
| ~~`324b337b`~~ | **fix: 避免代码块行号被复制** | ✅ **2026-09-28 已吸收（`b22ad061`，两处行号渲染都包 `DisableSelection`）**。 fork `HighlightCodeBlock` 行号未包 `DisableSelection` ⇒ 选中代码会带上行号。小改 |
| ~~`4391d5a5`~~ | **fix(google): 过滤工具参数中不兼容的 `propertyNames`** | ✅ **2026-09-28 已吸收（`b22ad061`，两处同源清单一起加）**。 fork `GoogleProvider` 的剥离清单缺 `propertyNames`（Gemini 会拒）。**连带**：`ai/util/ToolSchemaSize.GOOGLE_STRIPPED_SCHEMA_KEYS` 是同一清单的副本，两处都要加 |

#### B. 已重叠 / 无此问题（不吸收）

- `21448350` 工作区长按多选导出——**fork 已自研**（`73ba6c21`/`ed31779b`，两种产物+批量删除，比上游更完整）
- `f099cd40` 技能页按名称/描述搜索——**fork 已做**（`1fa0a76d`，#1901）
- `2cf09d2a` 思考步骤图标黑底（#1946）——fork `ChainOfThought` **未用** `CompositingStrategy.Offscreen`+`BlendMode.Clear`（上游根因），结构上无此 bug
- `42517943` docs「不再接受 PR」——仓库策略变化，与本仓无关（**但对 fork 有影响：今后同步只剩维护者直推**）

#### C. 新功能（按需，非缺陷）

| 提交 | 规模 | 备注 |
|---|---|---|
| `00c8d53a` chart_display 本地工具 | 大（工具 252 + ChartCard/Plot/Scale ~760 + 渲染） | 在聊天中画折线/柱/散点图；纯新增。**与 fork 的 TikZ/Mermaid 渲染链是并列能力**，需评估是否重复投入 → **已于 2026-09-29 吸收**（工具+ChartSpec/Scale/Plot/Card/Table 五组件+ChatMessageCot `ChartBlock` 分组+Export 渲染+设置页开关，单测 11 项；**适配点=hugeicons 1.3 无 `Table` 图标，用 `GridTable` 代替**） |
| `3b346748`+`7f17dcc8` 内置技能 + skill-creator | 中（BuiltinSkills 87 + SkillManager 改造 + 内置 skill-creator 技能） | 内置技能与 fork 的 `enabledSkills` 体系需对齐；元数据转义/限长是防御性修补 → **已于 2026-09-30 吸收（`cda504b0`），真机验证通过**（启动解压/列表徽标/详情只读；单测转义+合并+assets 合法性；上游 SkillFile 重构同步吸收；fork 保留 category/save_skill 原子写等自研增强） |
| `233e095a`+`7508eee9`+`598b4efa` 阿拉伯语 + RTL | 大（6→7 语言 + 全仓方向图标 + locale-tui 术语表） | fork 目前 6 语言；RTL 涉及全仓 UI 方向性。**若非阿语用户则不值** |
| `b9c0d3b7` 数据恢复页（从聊天记录恢复助手） | 中 | fork 已有助手墓碑（`6222ca87`），此页是另一种恢复路径 |
| `eaa003ad` 图片生成快捷方式 / `53f224b1` ExpressivePopup / `db1ce811` 搜索选择器 MD3 分段 | 小–中 | 体验增强 |
| `068103dd` mimo v2.6 注册 / `c3d6867c` step-5 | 小 | fork 有 mimo v2/v2.5，缺 v2.6 与 step-5；按需补注册 |

#### D. chore / 环境（不跟）

版本 bump（2.5.3/2.5.4/2.5.5，版本号体系与本仓无关）、依赖升级（`426ede84`/`44236d7b`）、`280a039c` 统一 LF 换行、混元配置、DashScope reasoning 参数、chat completions 关闭思考传 none。

#### 吸收进度（2026-09-28）

- **第一批 5 项已吸收**（`b22ad061`）：`70b382f5` 设置重置（配 `SettingsStoreResilienceTest` 5 项：
  重试策略纯函数 + 真损坏⇒备份原文件且库可用 + 正常写入不产备份）、`ed3569c7` 编辑器 saved state、
  `8b696c0c` MCP 空 header、`324b337b` 行号不可选、`4391d5a5` propertyNames（两处清单）。
  真机：连续启动 `incrementLaunchCount: 1250 → 1251`，设置文件未重建、界面配置完好。
- **第二批 2 项已吸收**（`3f54240f`）：`5ac149b9` Responses toolCallId 归一（新
  `ResponseToolCallIdResolver` 按流创建；测试 6 项，且验证过去掉修复即失败）、
  `9f02586d` 技能保存（`writeFileAtomically` 顶层函数；测试 5 项）。
- **不做 1 项**：`54aa8114` 收藏侧滑（用户决定，已有可点击删除按钮）。
- **剩余**：C 类新增功能（~~chart_display~~ 已于 2026-09-29 吸收 / 内置技能 skill-creator / 阿语 RTL / 数据恢复页 /
  图片生成快捷方式 / mimo v2.6+step-5 注册），按需另排。

### 2026-09-19 新发现：2.5.2 后再 8 提交（`c8853531`..`458c16df`，已 ff-only 同步 master；**其中 2 项已于 09-20 吸收**）

> 剩余 3 项结论仍为「暂不吸收、按需取用」（`64319122` 小马算力=产品决策、`51a33198` haze、`8e304bb1` Volcano TTS 可选）；~~`458c16df` 待决定~~ → **已于 2026-09-24 吸收（`4cd1fb0b`）**，本批**全部收口**。

| 提交 | 内容 | 评估 |
|---|---|---|
| `a7850967` | **fix: 修复内联代码连字**（close #1920；`Markdown.kt`/`MarkdownNew.kt`/`SimpleHtmlBlock.kt` 三处加 `fontFeatureSettings = "'calt' 0, 'liga' 0, 'clig' 0"`） | ✅ **已于 2026-09-20 吸收（`d80ce5a6`），真机验证通过**。当时判定：fork 此前只吸收了 highlight 模块的代码块连字修复（`a3c26f5f`，对齐上游 7b92f89e），富文本**内联 code span** 三处均无 fontFeatureSettings。**吸收时略作扩展**：①多覆盖 fork 特有的 `MarkdownStreaming.kt` 流式行内代码（该文件明确要求与最终渲染对齐，不加会「流式有连字、定格后消失」）；②常量收成 `RichTextStyle.CODE_FONT_FEATURES` 单一定义（原 6 处内联字面量正是 #1920 漏一处的成因）；③`highlight` 模块的 `Highlighter` 因独立 Gradle 模块、共享需加依赖边，保留自身副本 |
| `6e98691c` | **fix: 移除 ChatCompletionsAPI tool 消息多出来的 name 属性**（1 行 + 测试） | ✅ **已于 2026-09-20 吸收（`321ea78e`）**。当时判定：fork `ChatCompletionsAPI.kt:538` tool 角色消息仍带 `put("name", tool.toolName)`（`:629` 那处是 tool_calls 内的 `function.name`，合法，不动），部分 OpenAI 兼容端点会拒收顶层 name。**吸收时核对**：其余 provider（Google/Claude/ResponseAPI）的 `name` 站点均为合法位置，不动；fork 测试文件已更名 `ChatCompletionsAPIMessageTest.kt:277`，断言反转为 `containsKey("name")` 为假。ai 模块 30 项全过 |
| `7c1629d0` | **fix: speed up image crop confirmation**（#1892，`CropLauncher.kt` PNG→JPEG(90)） | ✅ **已于 2026-09-20 吸收（`0605eab3`）**。当时判定：`CropLauncher.kt:71` 仍是 `CompressFormat.PNG`——`withMaxResultSize(4096,4096)` 允许到 4096²，PNG 编码既慢又占内存即卡顿成因；**反编译 ucrop 2.2.11 确认 JPEG/q90 本就是库默认值**（`UCropActivity.DEFAULT_COMPRESS_FORMAT`/`DEFAULT_COMPRESS_QUALITY`），此前的 PNG 才是在覆盖默认。**吸收时另修一个附带缺陷**：文件名写死 `.jpg` 而编码用 PNG ⇒ 产物错标，**真机实证 `files/upload/` 下 5 个 `.jpg` 全部以 PNG magic 开头**（请求侧不受影响——ai 模块 `encodeBase64` 嗅探文件头、再统一压 JPEG q85）；引入 `CropOutput` 单一真相源使扩展名由格式**派生**，两者不可能再分叉。**已知取舍**：JPEG 无 alpha，透明像素合成成黑色，仅影响本地显示。测试 `CropOutputTest` 6 项 |
| `458c16df` | **feat: fork 对话标题自动使用原会话标题加序号**（「fork」指分叉会话功能，非仓库 fork；`createForkConversation` +10 行） | ✅ **已于 2026-09-24 吸收（`4cd1fb0b`，真机验证）**。当时判定为真缺口：fork 的 `createForkConversation` 不带 title ⇒ 分叉会话标题为空，侧栏里分不清谁是谁；**更隐蔽的一层**——空标题会让既有自动起名（`generateTitle` 仅在 `title.isBlank()` 时触发）在首条消息后把它改成与源会话**无关**的名字，「从哪分出来的」线索就断了。**按语义手工落地未 cherry-pick**（fork `ChatService.kt` 重度定制，`forkConversationAtMessage` 位置结构均不同），并抽成纯函数 `forkConversationTitle(...)` 上单测。**两处有意与上游不同**：①**源标题为空时保持为空、不生成 `(1)`**——上游写法在空标题源上产出 `"(1)"`，既无信息量又因「非空」让自动起名**永不修正它**；②**序号取第一个未占用值**（而非「已有数量+1」），删除某次分叉后再分叉会复用空出的序号，避免无界增长。避让作用域=同助手（同上游口径）。测试 5 项新增（取空位/复用序号/忽略无关标题/空标题保持/工厂一致） |
| `445341e9` | **fix: restore favorites correctly after undoing deletion**（Fixes #1915） | **不吸收（2026-09-19 核对）：fork 已修（`bb48b375`），等价**。fork 侧 `FavoriteVM.removeFavorite/restoreFavorite` 均已改 suspend 保证落库时序、`FavoritePage.kt:284` 已有 `dismissState.reset()`（上游注释「Reset before removal」与 fork 同思路）。此提交反向印证 fork 对 #1915 的诊断正确 |
| `4a3eefc1` | **fix: preserve conversation state across session switches**（抽取 `ConversationSessionManager` + 失败/取消时持久化部分生成 + 元数据同步，10 文件 +722/-200 + 428 行测试） | **不整包吸收，但已按面拆取两处真 bug（2026-09-20，`b1273a72`）**。整包移植仍不值得——与 fork 自研三件套（后台保活前台 Service、生成失败自动重试、半截回复 `bf562d9e`）正面重叠，且 `ChatService.kt` 已重度定制。**但它是三件事捆在一起，其中两件是 fork 真缺、用户可见**：<br>**①「停止生成后内容静默消失」——真机复现并修复**：流式内容只走 `updateConversation`（纯内存），落库点仅 `onSuccess` 与 #1812 的 `GenerationPartialFailureException`（重试耗尽且配置门控）；取消走 `onFailure`，`CancellationException` 被 `addError` 直接 return（`:232`）⇒ **全程零写库**，而 session 离开页面 5s 即回收、`initializeConversation` 会无条件用 DB 覆盖内存。**真机证据**：屏幕显示新半截内容、DB 仍是旧完整内容（logcat 见 `stream reset: CANCEL` + `JobCancellationException`）；退到桌面重进即回到旧内容。修法=`stopGeneration` 末尾用 `NonCancellable` 收尾落库（须在 `finishInterruptedPendingTools` **之后**，否则未执行工具被原样持久化）；修复后 node 候选数 1→2、`select_index` 指向新候选。<br>**②「置顶星标静默丢失」——同族于 fork 已修过的 folderId**：`togglePinStatus` 只改 DB 单列，内存仍旧值，后续整对象保存（`conversationToConversationEntity:403`）把它覆盖回去；`moveConversationToFolder` 的注释（`:1400`）早已写明同一机制，本次推广到漏掉的 `isPinned`。<br>**③④「生成中切助手覆盖在途内容」+「web pin/move 同病」——2026-09-23 已修（`d34770c4`）**：`ChatVM.moveConversationToAssistant` 传 `saveConversation` 的是**从 DB 读的整对象**，而其内部首件事即无条件覆盖内存态 ⇒ 给正在生成的会话切助手，在途 messageNodes 被旧快照换掉（与 ① **同族**：都是「用旧整对象覆盖活跃 session 的内存态」）。**web 路由 `POST /{id}/pin`、`POST /{id}/move` 走同一问题路径**——`b1273a72` 修 pin 时只改了 UI 两处、**漏了 web**（本项目自查发现）。做法=引入统一原语 `ConversationSession.updateMetadata(update, persist)`（mutex 串行化；`update` 作用在**当前内存值**、`persist` 只写对应列）+ `ChatService.updateConversationMetadata`（无 session 时从 DB 读一次作基线）；四个入口（ChatVM×2、web×2）改走它；DAO 加 `updateAssistantId`（`assistant_id`+`folder_id` 一次更新避免中间态）。**仍未移植上游 114 行 `ConversationSessionManager`**（纯重构、与 fork 手写版等价，`ChatService.kt` 是 fork 改动最重的文件）。测试 `ConversationSessionMetadataTest` 5 项（核心=元数据编辑后内存 messageNodes 一个都不变）。<br>**⑤仍未做**：`initializeConversation` 无条件覆盖内存态，上游的 load-once 守卫**照搬会破坏 web API**（`ConversationRoutes` 7 处依赖它「改 DB→读回」，如 `POST /{id}/injections`）——上游能安全加是因为**同时**把那些路由改成 `updateMetadata` 直改内存，两者配套、不能只取一半。本次已把 pin/move 两处改掉，剩余 5 处属独立议题 |
| `64319122` | chore: 移除小马算力默认提供商（`DefaultProviders.kt` -16 行） | **产品决策项（2026-09-19 核对）**：fork `DefaultProviders.kt:164` 仍有小马算力。fork 已有「内置提供商删除墓碑」（`removedBuiltInProviderIds`），删默认项技术上安全（老用户存量不受影响，仅回填跳过）。是否跟进看用户是否想精简默认列表 |
| `51a33198` | chore: bump haze version | **暂不吸收**：配套 `7ee13f2a` blur/glass 效果；fork 不吸收该特性则无需动 haze |

### 2026-09-19 同步动作记录

- `git fetch upstream` → `c8853531..458c16df`；本地 master 自 `d47d13a6` **ff-only 快进至 `458c16df`**（补上了 09-16 已评估未同步的 5 提交）。
- 上述 8 提交中**四个已吸收**：`a7850967` 连字（`d80ce5a6`）、`6e98691c` tool name（`321ea78e`）、`7c1629d0` 裁剪 JPEG（`0605eab3`，09-20）、`4a3eefc1` 按面拆取两处真 bug（`b1273a72`，09-20）。**仅剩 `458c16df` 分叉标题**（须手工适配 `ChatService.kt`）等用户决定。


### 2026-09-16 上游 issue 巡检（值得注意的）

| issue | 内容 | 与 fork 的关系 |
|---|---|---|
| **#1915** | bug: 收藏页删除时撤销失效（OPEN，0 评论，报于 2.5.2） | **fork 已修**（`bb48b375`）：这正是 fork 设计稿 §1.4 缺陷 A —— `removeFavorite`/`restoreFavorite` 是 fire-and-forget ⇒ `upsert` 可能先于 `delete` 落库、撤销被覆盖。**该 issue 的「补充」段引用的就是 fork 的分析**。**可考虑回馈上游**（需先比对两侧 `FavoriteVM` 结构） |
| **#1918** | bug: 助手消息预填充不生效（OPEN；用户带完整抓包） | **已评估（2026-09-16）：不是 bug，是「注入模型不含末尾位置」的结构限制**。详见下节 |
| #1903/#1904 | eval_javascript 缺资源防护 | **已修**（`54a635b1`） |
| #1912 | 工具审批无法关闭（OPEN） | **fork 不受影响**：前置修复（`55506496` 连续审批丢失、`1f04d2db` /tmp 免审批）**代码等价核对均在 fork**；且上游 2.5.2 也未修此 issue |
| #1889 | 切换对话时思考过程/消息丢失 | **fork 结构上不受影响**：`ConversationSession` 是引用计数 + idle check，切页只 `release()` 不中断生成 |
| **#1906** | feat: 聊天消息支持「引用」（QQ 式） | **✅ 已落地（`d44e90f3`）**——本节评估（2026-09-16 初评、2026-09-17 复核修订）给出的方案按 A+B 实现：落在 `UIMessageAnnotation`（不新增 `UIMessagePart` 子类）、messageId + 内容快照双存、输入框预览卡 `MessageQuoteCard`、点击跳转、队列携带。**下节评估文本保留作设计与决策依据** |
| **#1901** | feat: Skills 分类 / 标签 / 搜索 | **✅ 已落地 A+B（`1fa0a76d`）**——按本节建议只做「搜索最便宜、分类次之」：`filterSkills(query, category)` + `SkillCategoryFilter` + 助手页二级化；**标签（tags）仍暂缓**（本仓读不出 issue 正文的 `tags: [...]` 写法，实测结论见下节）。**下节评估文本保留作设计依据** |
| #1910/#1899/#1905 | OAuth 账号登录 / 远程服务器模式 / 屏幕常亮 | 功能请求，未评估（体量见 issue 本身） |

### #1918 助手预填充评估（2026-09-16，仅评估未实现）

**结论：用户观察属实、诊断精确，但这不是 bug 而是「不想实现」——fork 与上游一致，属注入模型的
结构限制。**

**用户的诊断已被代码逐条印证**：

1. 「注入的 assistant 消息**不在数组末尾**」——✅ 属实且**结构上不可能**在末尾：
   `PromptInjectionTransformer` 只有四个插入位置，**没有一个能插到最后一条消息之后**：
   `TOP_OF_CHAT`（第一条 USER 前）、`BOTTOM_OF_CHAT`（`insertIndex = result.size - 1` → **最后一条之前**）、
   `AT_DEPTH`（`depth=0` 被 `coerceAtLeast(1)` → 同样 `size-1`）、system 前后两处。
   fork 自己的单测 `mode injection with BOTTOM_OF_CHAT should insert before last message`
   **把这个行为钉住了**（注释即「在最后一条消息之前插入」）。
2. 「需要 `prefix: true`」——✅ 属实：全仓**无 `prefix` 字段**（唯一命中是 S3 的 prefix）。
3. 「界面应显示预填充+续写」——需生成回路改动（预填充文本要进落库消息）。

**历史脉络**（查 issue 得到的，很关键）：**#723**（请求预填充）→ **PR #733 已合并**，
但实现的是「**给注入加 USER/ASSISTANT 角色**」（`InjectionRole`）+ UI 选择器
（`prompt_page_role_assistant` = "助手（预填充）"）——**它只是让注入消息的 role 可以是
assistant，并没有加「末尾位置」，也没加 `prefix`**。**#763** 用户再次要求，maintainer 回
「`助手设置>提示词>预设聊天消息` 不就是吗？」并指其 issue 是 AI 生成的；用户解释了
「开头注入=伪造已完成回复 vs 末尾注入=正在进行的回复」的区别，随后 PR #733 合并。

⇒ **所以 upsteam 在 2026-01 就以「加 role 选项」的形式关掉了这个需求，但那个实现解决不了
用户真正要的「末尾预填充」**。#1918 是同一需求的第二次出现（用户这次带了抓包证据）。

**要真做，需要三件事**（都不是小改）：

| # | 改动 | 说明 |
|---|---|---|
| 1 | **新增「末尾」注入位置** | 现有四个位置都在末尾之前；且 `findSafeInsertIndex` 会**主动前移**（避免插进 `USER → ASSISTANT(含Tool)` 之间）——末尾注入必须绕开它，否则又会被推回去 |
| 2 | **provider 侧支持 prefill** | Chat Completions 需在末尾 assistant 消息带 `prefix: true`（DeepSeek 且可能要 `/beta` 路径）；Claude 原生 API 的 assistant 末尾消息**本身就是预填充**（无需 prefix）；Gemini 用 `model` role。**三家语义与字段各不相同**（与本仓记录的「跨 provider 缓存语义不同」同类问题） |
| 3 | **生成回路与落库** | 预填充文本要不要进 `messageNodes`？要则需处理「模型续写接在其后」的合并；不要则 UI 上会出现一条看不见的上下文（用户第 3 点期望是**要显示**） |

**阻塞点**：与 fork 的**压缩线**交互——注入在 `windowMessages` 组装**之后**由 transformer 施加，
新增"末尾"位置须与检查点合成消息/区域指纹/`isSynthetic` 共存；且预填充若落库还会触发
区域指纹与 FTS 索引。**评估：可行但属独立课题，不建议顺手做**。

### #1906 消息引用评估（2026-09-16 初评，2026-09-17 复核 → **✅ 已落地 `d44e90f3`**）

**结论：值得做，且应落在 `UIMessageAnnotation` 上——不要新加 `UIMessagePart` 子类。**

#### 决定性事实：新 part 会被三家 provider 静默丢弃

issue 建议「消息体扩展一个 quote 字段，对已有消息结构兼容性好」——**方向对，但选点若落在
part 上会得到一个「本地看得见、模型看不见」的假功能**。核实：三家 provider 的 part→API
转换**都是「白名单遍历 + `else -> null`」**：

| provider | 位置 | 形状 |
|---|---|---|
| Claude | `ClaudeProvider.kt:484` | `UIMessagePart.toContentBlock(): JsonObject?` … `else -> null` |
| Google | `GoogleProvider.kt:705` | 同上，`else -> null`（`:746`） |
| OpenAI 系 | `ChatCompletionsAPI.kt:565` 等 5 处、`ResponseAPI.kt:325/493` | 同样 `else -> {}` / `else -> null` |

调用方一律是 `message.parts.mapNotNull { it.toContentBlock() }`（Claude `:479`/`:441`）。**后果**：
新增 part 类型**能编译过、也会被静默过滤掉**——UI 上引用卡片正常渲染，但发给模型的消息里
什么都不剩。这正是本仓已知的「静默丢弃」类陷阱（同类：`ChatMessage.kt:333` 的
`else -> { /* Skip unknown part types */ }`）。

⇒ **正确选点 = `UIMessageAnnotation`**（`ai/src/main/java/app/androidrik/ai/ui/UIMessageAnnotation.kt`），
加 `@SerialName("quoted_message") data class QuotedMessage(...)`。理由：

1. **注解不在 provider 白名单路径上** ⇒ 不会被 `mapNotNull` 意外吞掉，语义明确。
2. **已有先例**：`UrlCitation`、`PartialFailure`（#1812）都是注解，且
   `ChatMessage.kt:145`/`:631` 已按注解渲染 UI（`PartialFailureBanner` 就是现成模板）。
3. **无需数据库表迁移**：`MessageNodeEntity.messages` 是 JSON 字符串，新版序列化器可读取旧消息。
   但新增 sealed 注解类型不等于旧版兼容：`ignoreUnknownKeys` 不能保证旧版识别未知类型判别值，
   因此含引用的新数据不承诺能被旧版应用读取。

**但要「让模型看到引用」仍需一步显式转换**：注解本身也不进请求。最小做法是在
`preprocessUserInputParts`（`ChatService.kt:535`）或一个 `InputMessageTransformer` 里，把引用
**展开成文本前缀**（`<quoted author="user">…</quoted>\n\n新内容`）。这与
`DocumentAsPromptTransformer` 把文档转 `<UploadFile>` 提示词是同一手法，**有现成范式可抄**。

#### 数据形态：messageId + 内容快照**双存**（2026-09-17 修正：推翻初评「只存 id 不存快照」）

初评建议「存 nodeId+messageId、渲染时实时解析、不存快照」，理由是防幽灵。复核发现两个硬缺口：

1. **发送侧展开发生在压缩窗口组装之后**（`GenerationHandler.kt:540-609`
   `buildInternalMessages().transforms()`）——不能假设引用源还在请求窗口里；
2. 原消息被删/被截断后纯 ID 解析不到 ⇒ 模型什么都看不到。

⇒ **快照必须存**（悬空降级与发送展开的依据）。数据形态：
`QuotedMessage(messageId, role, content, createdAt)`。ID 仅在所属会话内解释，留给后续定位；
**固定快照**用于显示与发送，不随原消息编辑而漂移。只采集 Text，不递归引用、不采集思考或工具输出；
快照上限 8000 个 UTF-16 单元，截断避开代理对，UI 三行摘要与请求展开使用同一份快照。
快照随消息 JSON 落库但**不进 FTS**（`MessageFtsManager.kt:100` 只索引 parts 里的 Text）。
A 不提供跨会话选择原文的入口；但**整会话导出再导入仍须保留内部引用**，通过 ID 重映射实现，
不能把「跨设备」笼统说成必然悬空。源已缺失时保留快照，不伪造引用目标。

#### 真难点（都是本仓特有的，不是 UI 活；2026-09-17 修订）

| # | 难点 | 说明 |
|---|---|---|
| 1 | **消息队列不携带注解** | `QueuedMessage(parts, answer, isEditing, reply)`（`MessageQueue.kt:12`）**只有 parts、无注解位**。生成期间点发送走的是入队路径（`sendMessage` → `enqueue`），引用信息会在入队这步**丢掉**。**必须 A 批修，不能放 B**——排队场景全程丢引用（初评排 B 是漏了排队场景） |
| 2 | **送达模型要显式展开** | 注解不进请求，须 InputMessageTransformer 展开成文本前缀（`DocumentAsPromptTransformer` 同手法）。展开只发生在请求副本上 ⇒ **不进 FTS**（初评「会进 FTS」有误）；token 统计仍计入（usage 由 provider 报告）。快照自足，不依赖源消息在窗口内 |
| 3 | **跨分支/截断引用会悬空** | 引用的是「另一分支」或被 `limitContext`/压缩检查点截断掉的消息时，解析不到。降级语义：照常展开快照文本，仅跳转失效 |
| 4 | **跳转不能直接复用 onJumpToMessage（2026-09-17 新发现）** | 它按**完整节点列表 index** 滚动（`ChatPage.kt:200-211`），压缩折叠时列表顶部多一行、索引空间不一致（`ChatList.kt:291/357`），且非选中候选定位不到。B 批需先展开被折叠目标再按可见列表算位置 |

#### 建议范围（2026-09-17 修订）

- **A（推荐先做）**：注解模型（`QuotedMessage(messageId, role, content)`）+ 长按菜单「引用」入口 +
  输入框上方引用预览卡（可取消）+ **QueuedMessage 携带** + 发送展开 transformer +
  消息上方引用块渲染（不跳转）+ **导入 remap 覆盖**。fork 复制**无需改**
  （`ChatService.kt:1556` 保留 message id，前缀内引用自动存活）；悬空靠快照降级。
- **B（中）**：引用块点击跳转原消息——需处理压缩偏移与候选定位，不能直接复用 `onJumpToMessage`。
- **C（不做）**：跨会话选择原文、附件内容引用。整会话导出导入不在此排除范围，内部引用须重映射。

**导入 remap 细节**：`ConversationImportRemap.kt:38` 目前只有 `nodeIdMap`，message id 就地随机生成、
**无映射表**——须预建 messageId 映射并重写全部候选里的引用；与 `c6b9c627`（remap 漏 folderId）
同一教训：换 id 的操作要成体系过一遍所有指向外部对象的引用字段。

**估**：A 约 2 个提交（模型+队列+展开 1 个，UI+导入 remap 1 个）；B 再加 1 个。
**比 #1901 便宜，比 #1918 便宜得多。**

#### A 实现记录（2026-09-17）

已落地 A 的范围（19 项新单测 + 两模块编译通过）：

| 面 | 落点 |
|---|---|
| 模型 | `UIMessageAnnotation.QuotedMessage`（ai/ui/UIMessageAnnotation.kt）+ 采集/截断/展开（新 ai/ui/MessageQuote.kt） |
| 队列 | `QueuedMessage.annotations`（默认空）、`enqueue`/`finishEdit` 均可携带；`ChatService.sendMessage`/`finishEditQueuedMessage` 透传；派发时落到 user message |
| 请求展开 | 新 `QuoteTransformer`（app data/ai/transformers），已注册进 `ChatService.inputTransformers`——与拼装预览**同一条链**（PromptInspector 也用 `inputTransformers`） |
| UI | 长按菜单「引用」入口（仅对含文本的消息显示）、输入框上方预览卡（可取消）、消息上方引用块；共享组件 `MessageQuoteCard` 防两处样式漂移 |
| 导入 | `remapForImport` 预建 messageId 映射并重写引用（覆盖未选中候选与前向引用；悬空保留原 id 与快照） |

**实现中确认的三个判断**：
1. **编辑保留引用**（`ChatService.editMessage` 取被编辑消息自身的注解）——改文本不等于撤回引用；
   取 `node.messages.find { it.id == messageId }` 而非 `node.currentMessage`，避免编辑候选时串分支。
2. **引用入口进入即退出编辑态**（ChatPage `onQuoteMessage`）——否则发送走编辑分支、引用被丢弃。
3. **待发引用挂 `ChatInputState`，VM 按会话 id 作用域** ⇒ 切会话不串引用。

**未做（留 B）**：引用块点击跳转（需处理压缩偏移与候选定位）；ST 导入不映射 `jailbreak`。

#### B 实现记录（2026-09-17）

引用块点击跳转已落地（`QuoteJumpTargetIndexTest` 5 项单测）：

- **按 messageId 而非下标定位**：压缩折叠时渲染的是 `windowNodes()`（边界之后的尾巴），
  与「完整节点列表下标」不是一个空间。
- **两段式跳转**：折叠态找不到目标 ⇒ 先 `showCompressedHistory = true` 展开完整轨迹，
  由 `visibleNodes` 变化触发 effect 重跑再滚动。
- **检查点行偏移**：折叠/展开态下检查点行都恒为列表首项，命中下标 +1
  （抽成纯函数 `List<MessageNode>.quoteJumpTargetIndex(messageId, hasCheckpointRow)` 便于单测）。
- **未选中候选**：只滚到所在节点，**不自动切 selectIndex**——那会静默改变会话展示分支并
  影响后续发送，代价远大于收益。
- 目标已被删除时放弃，不报错。

#### 顺带：助手页扩展管理改为二级（2026-09-17）

用户指出「助手页的扩展管理里预设和世界书仍是平铺」。核实：助手详情页走的是
`ModeInjectionsContent` / `LorebooksContent`（拍平后的 `Settings.modeInjections`），
**与对话内扩展面板的两级结构不一致**。

改法：把选择器抽成共享文件 `ui/components/ai/ExtensionPicker.kt`（`ExtensionPickerNavigation`
+ `PresetPickerContent` + `WorldbookPickerContent`），对话面板与助手页**共用同一实现**——
早前 `ExtensionPickerNavigation` 就放在 `components/ui/ExtensionSelector.kt` 里，是两个调用方
各写一份的开始，抽出来防漂移（同 [[backup-workspace-files]] 抽共享引擎的理由）。

同时清掉两处技术债：
1. **硬编码中文改字符串资源**（8 个键 × 6 语言）：原选择器里「已选 / 预设已全局禁用 /
   世界书按整本选用 / 全局已启用…」都是内联中文字面量。
2. **删除死代码 `LorebooksContent`**：世界书列表改两级后它不再被任何地方引用。

### #1901 Skills 分类 / 标签 / 搜索评估（2026-09-16 初评，2026-09-17 复核 → **✅ 搜索+单分类已落地 `1fa0a76d`，标签仍暂缓**）

**结论：搜索最便宜（几乎零风险），分类中等，标签最贵且会引入一个跨模块的数据一致性问题。
建议只做「搜索 + 分类」，先把标签放掉。**

#### ⚠️ 首要发现：issue 建议的 YAML 写法本仓读不出来（实测）

issue 正文给的 frontmatter 是：

```yaml
tags:
  - word
  - document
```

**实测结论：这个 `tags` 在当前代码里解析为 `null`。** 我写了临时探针单测跑出：

```
name       = word-documents
category   = office          ← 标量正常
tags(block)= null            ← 块式列表 → null
tagsInline = null            ← [aa, bb] → null
tagsComma  = x, y            ← 字符串正常
```

**根因**：`SkillFrontmatter.get`（`SkillFrontmatterParser.kt:52`）是
`values[key] as? String`——snakeyaml 把列表解析成 `ArrayList`，`as? String` 直接给 `null`。
**所以无论块式还是内联，任何 `List` 都被静默吞掉。**

⇒ **要做标签，第一步必须扩 `SkillFrontmatter`**（加 `fun getList(key): List<String>?`，兼容
`List` 与逗号分隔字符串两种写法）。**这是 issue 作者没意识到的前置工作**，也是「必须
`.getList` 而非 `.get`」这种「接口存在但取不到值」的典型静默失败。（上游同一解析器，
**必然同样读不出**。）

#### 各处改动成本（按面）

| 面 | 位置 | 成本 |
|---|---|---|
| 解析 | `SkillFrontmatterParser`（`getList`）+ `SkillMetadata` 加 `category`/`tags` | 小，但**是标签的前提** |
| 列表页 | `SkillsPage.kt`（460 行，`items(skills)` 平铺）| 中：搜索框 + 分类筛选 chips + 分组 |
| 填充 | `SkillManager.parseSkillFile`（`:189`，唯一构造 `SkillMetadata` 处）| 小 |
| **AI 侧** | `SkillsTools.createSkillTools`（`systemPrompt` 把**所有已启用技能**的名字+描述**全量注入**）| ⚠️ 见下 |
| **AI 写入** | `SkillInstallTools` → `SkillInstaller.saveFromContent` → `buildSkillMarkdown`（`:66`）**硬编码只写 name+description 两行** | ⚠️ 见下 |
| 另两处 UI | `ExtensionSelector.kt:203`（扩展面板技能 tab）、`AssistantExtensionsPage.kt:195` | 共享 `SkillsContent` 组件，**加参数即可** |
| 详情页 | `SkillDetailPage.kt`（含 `EditFileDialog` 直接编辑 SKILL.md 原文）| 小 |

#### 两个真陷阱

**陷阱 1（数据丢失）：AI 装技能会抹掉 category/tags。**
`buildSkillMarkdown`（`SkillInstaller.kt:66`）是**字符串模板硬编码**：

```kotlin
append("---\n"); append("name: $name\n"); append("description: $description\n"); append("---\n\n")
```

`validateSkillContent` 也只收 name/description/content。⇒ **AI 用 `install_skill` 覆盖已有技能
时，用户手写的 `category`/`tags` 会被整段丢掉**（`saveSkillFileBytesAtomically` 是**整体替换**
目录，不是合并）。这不是新 bug（`compatibility` 今天就有同样问题），但**加了标签后会立刻变得
显眼**。修法：`saveFromContent` 走「读原文件 → 保留未知 frontmatter 键 → 重写」而不是模板拼串。

**陷阱 2（injection 成本）：分类注入 AI 会让「分类」变成 token 负担。**
`SkillsTools` 的 `systemPrompt` 把已启用技能全量列出（本仓已实测：MCP 工具 schema 就能占 ~33K
token，见 [[prompt-size-composition]]）。若把 `category`/`tags` 也塞进这段注入，**每个已启用
技能都多几个 token，且这些字段对模型决策无用**。⇒ **建议：分类/标签只做「管理页的组织维度」，
不进 systemPrompt**（`use_skill` 的检索靠 name+description 已足够）。这与 issue 的诉求
（「数量变多后列表难以管理」）完全一致——**要解决的是人的浏览问题，不是模型的检索问题**。

#### 建议范围

- **A（小，推荐）**：**搜索框**（按 name + description 过滤，纯前端，`remember(query)` 即可，
  参考 `ChatList.kt:664` 的现成写法）。**零数据模型改动、零迁移、零 AI 侧影响。**
- **B（中，推荐）**：**单 `category` 标量 + 分类筛选 chips + 可选分组**。需扩
  `SkillFrontmatter.get`→标量已有、只加 `SkillMetadata` 字段 + `parseSkillFile` 填充 + UI。
  **顺带修陷阱 1**（否则 AI 装技能会抹掉分类）。
- **C（暂不做）**：**多标签**。要新增 `getList` 解析、多标签筛选 UI、标签池管理
  （可参考 fork 已落地的 [[favorite-management]] 标签设计：**存 id 不存名**）。
  收益相对 B 小很多，且撞上陷阱 1/2。

**估**：A 约半天（1 提交）；B 约 1–1.5 天（含陷阱 1 修复与 6 语言字符串）。
**注意：分类是 SKILL.md 里的**手写**字段**——与 fork 的<b>收藏标签</b>（存在 `meta_json`、有独立标签池）
**不是同一形态**：技能没有可放标签池的 DB 表，标签只能进 frontmatter 文本，
**所以「重命名标签」在技能上就是要批量改文件**（收藏那边存 id 才免掉这一步）。
这也是建议把 C 放掉的一个理由。

#### 2026-09-17 复核修正（三处）

1. **标签成本高估**：初评拿收藏标签（存 `meta_json`、有独立标签池）做对照，得出「标签需要
   标签池所以贵」。**不成立**——技能标签就是 frontmatter 手写字段 + 文本匹配，不需要标签池。
   放掉 C 的真实理由修正为：**重命名标签 = 批量改文件**（技能没有可放标签池的 DB 表，标签只能
   进 frontmatter 文本）+ 收益相对 B 小。
2. **陷阱 1 加重一层**：`saveSkill` 走 `saveSkillFilesAtomically`（staging → **整目录替换**，
   `SkillManager.kt:48-55/119-146`）——AI 覆盖同名技能不只抹 frontmatter 元数据，
   **同名技能的附属文件也会一起丢**；`saveFromContent` 正是复用它。GitHub 导入反而安全
   （下载原始文件、不重建 frontmatter）。修法同前：`saveFromContent` 改「读原文件 → 保留未知
   frontmatter 键 → 重写」，或单文件编辑走已有 `saveSkillFile`（只写指定文件）。
3. **覆盖面精确化**：搜索/筛选的共享组件是 `SkillsContent`（`ExtensionContent.kt:135-166`），
   聊天扩展面板（`ExtensionSelector.kt:387-401`）和助手扩展页（`AssistantExtensionsPage.kt:175-195`）
   共用该组件，管理页 `SkillsPage.kt` 是独立列表。应抽共享筛选逻辑并分别接入管理列表和选择组件；
   只改 `SkillsPage.kt` 会漏掉两个选择入口，只改 `SkillsContent` 也不能覆盖管理页。

#### A+B 实现记录（2026-09-17）

按「只做搜索 + 单分类」落地（新增 16 项单测）：

| 面 | 落点 |
|---|---|
| 数据 | `SkillMetadata.category`（`SkillManager.parseSkillFile` 填充；标量字段，`.get` 即可读） |
| 纯函数 | 新 `data/files/SkillQuery.kt`：`filterSkills(query, category)` + `distinctCategories()` + `SkillCategoryFilter` 密封接口 |
| frontmatter 保留 | 新 `splitFrontmatterEntries` / `otherFrontmatterEntryLines`（**行级**，保注释与块式列表） |
| UI | 共享 `SkillsContent.header` 参数 + 新 `SkillFilterBar`（搜索框 + 分类 chips）；管理页、聊天面板、助手页三处接入 |
| 陷阱 1 修复 | `SkillInstaller.saveFromContent` 覆盖同名技能时保留其它 frontmatter 键**与目录内既有附属文件** |

**实现中三个非显然决定**：
1. **注释归属下一个键**（YAML 惯例）。这不是细节：若归属上一个键，位于 `category:` 上方的
   `# 说明` 会被算进上一个键（常是被排除的 `description`）⇒ 覆盖保存时注释连同分类一起消失。
2. **frontmatter 保留走行级而非 snakeyaml 重序列化**：后者会丢注释、重排键序、改写块式列表——
   用户手写内容被「顺手格式化」是静默失真。只做行分组、原样搬运。
3. **分类不进 systemPrompt**（`SkillsTools` 仍只注入 name+description）：要解决的是人的浏览问题，
   不是模型的检索问题；塞进去是纯 token 负担（见陷阱 2）。

**未做（C，维持暂缓）**：多标签——需要 `getList`、多标签筛选与标签池，「重命名标签 = 批量改文件」，
收益相对小。**分类筛选是自动从现有技能派生的**（`distinctCategories()`），没有分类管理 UI，
也不需要——分类就是 SKILL.md 里的手写字段。

### #2123 助手生图工具评估（2026-10-16，源码级对照 fork）

**issue（open，2026-10-06，`enhancement`，4 评论）**：[#2123](https://github.com/rikkahub/rikkahub/issues/2123)
「允许 Agent 使用 toolcall 唤起图片生成模型生图」。诉求：**不做新页面**，只加一个**本地工具**；
参数按 `MediaGenerationRequest`（可填字段从 `capabilities(IMAGE)` 取）；参考图由 Agent 从对话里的图
自选；**生成结果进消息流、tool result 不回灌图片**。

**评论串暴露的真问题（比正文更重要）**：

| 人 | 话 | 读法 |
|---|---|---|
| jingkarqi（contributor） | 「自己写一个 skills 让 agent 运行不更好」 | 第一反应是"别做原生" |
| YiJieqwq（作者） | 「我也有 py 写的 cli harness，但问题统一为**'没办法在聊天界面直接显示图片'**」 | **卡点是交付，不是生成** |
| Huangjiang-a11y | 「其实是可以的，不过就是有点难」 | 能绕，但绕法不划算 |
| YiJieqwq | 「干脆创个 repo 放图片得了(」 | 绕到最后＝外链托管——正是本仓该避免的 |

⇒ 这是一条「**生成早就能做、缺的是宿主把它显示出来**」的需求。对 fork 是好消息：它要的那一半
（消息流显示）我们已经具备。

**fork 现状逐项对照**：

| 环节 | 有/无 | 证据 |
|---|---|---|
| 生图调用链 | ✅ | `ImageGenerationParams`/`ImageEditParams` + `ProviderManager.getProviderByType(...).generateImage(...)`（`ui/pages/imggen/ImgGenVM.kt:154-180`），**复用 chat provider 体系**（一个中转站 key 即可用） |
| 产物落库/落盘 | ✅ | `GenMediaRepository`/`GenMediaEntity` + `FilesManager` |
| 消息流能装图片 | ✅ | `UIMessagePart.Image`（`ai/src/main/java/app/androidrik/ai/ui/UIMessagePart.kt:58`） |
| 工具注册点 | ✅ | `data/ai/tools/ChatToolFactory.kt`（`memory_tool`/`search_web`/`dispatch_subagent` 同处，且已有 `TOOLS_WITHOUT_OUTPUT_TRUNCATION` 这类**按工具策略**的先例） |
| **模型可调生图** | ❌ | `data/ai/` 对生图类型**零引用** |
| `capabilities(IMAGE)` 等价物 | ❌（且非必需） | `ModelAbility` 只有 `{TOOL, REASONING}`（`ai/src/main/java/app/androidrik/ai/provider/Model.kt:51`）；图片相关的是输入模态 `Modality.IMAGE` 与提供商内置工具 `BuiltInTools.ImageGeneration`。issue 要的"按能力探测字段"我们没有对应物 |

**关键判断：本条与 mediagen 迁移「可以解耦」——更正 10-06 的"配套/灵感级"定位。**
10-06 把它记成「与上游 mediagen 接线配套的本地工具」，隐含"要等 mediagen 才能做"。源码级核对后：
**图像路径不依赖迁移** —— fork 的 imggen 已经用 chat provider 打通（`OpenAIProvider.generateImages`），
工具只是把这套**已经能用**的能力暴露给模型。mediagen 真正的增量是①视频 ②**能力声明矩阵**
（`MediaGenerationCapabilities`，UI 按接口实际支持动态展示参数）。② 的缺失正是 issue 里
`capabilities(IMAGE)` 那句的来源，但**它不是前置**：`ImageGenerationParams` 已经把
prompt/size/数量/参考图定下了，先按它硬编码即可；真要走 mediagen 时再让工具跟随能力矩阵。

**成本分两档**：

- **最小可用（建议先做）**：一个本地工具（参数 ≈ prompt + size + 数量 + 参考图）+ 产物作为
  `UIMessagePart.Image` 落进助手消息 + **tool result 只回"已生成 n 张，见消息流"**（与 issue 一致）。
- **完整**：能力矩阵驱动字段、图生图/编辑、会话内挑参考图、视频（＝那时才需要 mediagen）。

**风险 / 实施设计必须先定的三件事**：

1. **产物图下一轮算不算上下文**（最重要）。`UIMessagePart.Image` 进消息流后，下一轮请求会把它当
   输入模态**再发一遍**（OpenAI 兼容的 image_url/data URI），一张图动辄上千 token。
   issue 只说了"tool result 不回灌"，**没说消息流里那张图后算不算上下文** —— 需在装配侧决定
   （要么只落库展示、装配时过滤，手法同 fork 的 `withoutUiNotices()`；要么按普通输入图参与，更"原生"但贵）。
2. **配额与自主性**：生图按张计费，模型可能自主连生 ⇒ 要张数/频次上限（可循 fork 工具审批与信封的先例）。
3. **provider 能力不齐**：中转站未必代理 images 接口 ⇒ 工具要对"当前提供商不支持"给出干净失败，
   不能让模型反复试。

**决策建议：立项做"最小可用"。** ①它填的正是 issue 里所有人共同卡住的那一半，而这一半我们已有；
②不依赖 mediagen，不受 10-07「触发点立项」约束；③成本小（一个工具 + 一条渲染/过滤路径）。
**只有想要视频/厂商直连/能力矩阵时，才需要动 mediagen 路线**（10-07 的触发点结论不变）。

> **实施设计已出（2026-10-16）**：`docs/design/completed/design-agent-image-tool.md`。
> 两条产品决策已由用户拍板：**产物形态 = 渲染在工具卡里**（不碰消息落库/分支/装配，改动面最小）；
> **默认不审批 + 硬上限（单次 ≤4 张、每轮 ≤2 次），同时保留 `Assistant.imageGenApproval`
> 助手级审批开关**（与 `memoryCreateApproval` 同型）。另外三条设计要点：tool result **只回一行含
> 本地路径的 JSON**（"不回灌"的最强形式，顺带解掉"产物图进历史后下一轮被当输入模态再发一遍"
> 这个 issue 没写但更贵的问题）；**用设置里的生图模型而不是 chat 模型**（所以 `capabilities(IMAGE)`
> 不是前置）；**没配生图模型就不装配该工具**（沿用 `ChatToolFactory` 既有定式，顺带让用不上的
> 用户一个 token 都不付）。

## 2026-10-19 同步评估（`aae986e55`..`42896e5ad`，29 提交）

> 触发：UI 深化批次（抽屉顶部归一 / 设置页整合 / 创作入口归一）之后顺带核上游。
> 本批只对**与近期改动相关**的条目逐条核对，其余仅记录结论。上游同日已 `bump version to 3.0.0`。

| 上游提交 | 内容 | 结论 |
|---|---|---|
| `9ce1ae1` | 矮屏（手表/横屏手机）抽屉顶部随会话列表滚动（#2164） | **已吸收**（fork `5e8e6f667`）：`ConversationList` 新增 `header` 槽位 + 自动定位当前会话的索引偏移；排序与文件夹条一并进入该 header |
| `660571449` | 侧边栏搜索入口并入聊天历史行尾 | **已吸收**（同批）：三条同级 `DrawerEntry`，行尾 32dp 搜索热区（不用 `IconButton`，避免把行撑高） |
| `42896e5ad` | MCP 列表 Compose 1.12 测量期崩溃（#2179） | **不适用（仅因结构不同，不是因为版本低）**：fork `McpPicker` 是 `Card`+`Row`+`Column`，没有 `ListItem.supportingContent` 多子节点结构。**更正**：fork 实际解析到的 `androidx.compose.ui:ui` 是 **1.12.0-beta01**（与上游同属 1.12 线），此前记的「1.11.x 低于出问题版本」**有误**。因此下列 **7 处同款形状属现状风险**，不是「升级后再说」：`ExtensionPicker`（3 处，直接 `ListItem`）、`AssistantMemoryPage`（2 处，`CardGroup.item` 内部即 `ListItem`，`CardGroup.kt:117`）、`PropertyEditor`（2 处，`OutlinedTextField` 塞在 supporting 里）。**待办：真机滚动实测这 7 处**，命中则按上游写法收敛（supporting 只留单文本，控件移到标题行或独立行） |
| `222bc4ad1` | MiniMax 取回结果同源带鉴权（#2177） | **当前不适用，但接入 MiniMax 适配器时必须一并做**：fork 有 `MediaGenerationProviderSetting.MiniMax`（含 `MINIMAX_VIDEO` 能力声明），但 `MediaGenerationManager.provider()` 只路由 `OpenAI`/`SiliconFlow`，其余返回 `Provider not ported yet` ⇒ 现在根本走不到下载路径。上游修法是在 `downloadHeaders()` 里抽 `sameOriginBearer()` 并让 MiniMax override（同源才带 `Authorization`，官方 CDN 直链不带）；fork 的 `downloadHeaders` 目前只有 OpenRouter 一处同源逻辑（`MediaGenerationProviderSetting.kt:191-196`）。**移植 MiniMax 适配器时照抄该 override + 上游测试（中转站带 key、CDN 直链不带、http 降级不带）** |
| `675e59f0d` | Responses API 解析服务端返回的 `function_call_output`（#2181） | **已吸收**（fork `8b85aa3a4`，专项见下节） |
| `4061537da`（及其后续 `96a9bed4d`） | ui 模块自研 Toaster 替换 sonner / `showProgress` | **不跟**：fork 用 sonner `0.4.0`。真机核查（2026-10-19）：窗口 dump 证实 sonner 确实是 `APPLICATION_SUB_PANEL` 全屏（1264×2584、`NOT_FOCUSABLE\|WATCH_OUTSIDE_TOUCH`）子窗口，但**toast 显示期间输入（点输入框→打字）与手势（滚动）均正常**，未复现上游所述「阻断输入/手势异常」；且 sonner 是独立窗口，天然浮在 BottomSheet/Dialog 之上。**已核的受影响面**：`ChatExportSheet`（`Export.kt:140` 的 `ModalBottomSheet`，导出/分享提示在其中）、`MemoryRecoveryDialog`、备份页 S3/WebDAV 的测试与恢复弹窗——这些提示在自研 Toaster 下会被 sheet/dialog 挡住。**结论：不为“修 bug”迁移；若将来只为统一风格，须先解决 z-order（sheet 宿主内再放一个 `Toaster(state)`）** |
| 其余 25 提交（统计 `usage_record` 流水、语音“回复时继续聆听”、记忆空态/自动做梦、媒体创作卡片化、Markdown 引用工作区图片、应用图标、Spotless+ktlint、baseline profile 等） | — | 与本批无关或属独立大特性：`usage_record`（约 2500 行 + DB 迁移）应单独立项；`MediaCreationSessionsPage` 卡片化与我们刚加的“旧版图像生成”入口同文件，合流时需人工；Spotless 会对我们改过的文件做全量重排，不跟 |

### 专项：Responses API `function_call_output`（#2181）对照

**上游根因**：部分兼容网关在**服务端执行函数工具**，并把结果以 `function_call_output` 作为输出项下发；客户端没解析 ⇒ 该工具在本地仍是“未执行”，于是**再执行一次**（重复副作用），且 UI 缺结果。

**上游修法（3 处）**：
1. `StreamChunk` 新增 `ToolCallOutput(id, output)` 变体；
2. `ResponseApiStreamDecoder` 在 `response.output_item.added` / `.done` 里识别 `function_call_output`，用 `call_id` 结束工具并追加输出；
3. `ResponseAPI.parseResponseOutput`（非流式）加同名分支，按 `call_id` 找到已有 `Tool` part 回填 `output`；
4. 新增 `JsonObject.functionCallOutputText()`：`output` 可能是字符串 / `input_text` 数组 / null，统一转文本。

**fork 对照**（架构不同：fork 是 `ResponseAPI.kt` 内联解析，没有 `StreamChunkHandler`；下表行号为修复后 `8b85aa3a4` 的当前代码）：

| 位置 | fork 现状（修复前） | 后果 |
|---|---|---|
| `ResponseAPI.kt:639` `response.output_item.added` | 只认 `function_call` / `image_generation_call` / `reasoning`，其它 type 落空返回 `null` | 事件被**静默丢弃** |
| `ResponseAPI.kt:728` `response.output_item.done` | 紧跟其后 `val id = item["id"] ?: error("chunk id not found")`（**先取 id 再分 type**），只认 `reasoning` / `image_generation_call` | 除丢弃外，**若网关的 `function_call_output` 项不带 `id`，会直接 `error()` 抛异常，整轮请求失败**（比重复执行更严重） |
| `ResponseAPI.kt:859` `parseResponseOutput`（非流式，仅 `generateText` 用） | `when(type)` 只有 `reasoning` / `function_call` / `message`，**无 else** | 静默忽略 |
| `UIMessagePart.Tool`（`UIMessagePart.kt:156`） | `isExecuted = output.isNotEmpty()` | 输出为空 ⇒ 客户端判定“未执行” ⇒ `GenerationHandler` 再执行一次 |

**可达性**：需要“服务端执行函数工具”的网关（上游收到 #2181 即证明存在）；fork 支持自定义 OpenAI 兼容端点 + `useResponseApi`，且已为网关兼容写过 `ResponseToolCallIdResolver`（#1948 的 id 混用），属**低频但真实**。

**移植方案（fork 版，约 80 行 + 单测）**：
1. 在 `response.output_item.added` **和** `.done` 里，**先把 `function_call_output` 分支提到取 `id` 之前**：`call_id = item["call_id"] ?: return null`，产出带 `UIMessagePart.Tool(toolCallId = call_id, toolName = "", input = "", output = listOf(Text(text)))` 的 `MessageChunk`；
2. 依赖既有合并逻辑 `Tool.merge`（`UIMessagePart.kt:172-181` 的 `output = output + other.output`）把输出并进已存在的工具 part —— **无需改合并层**；
3. `parseResponseOutput` 加 `"function_call_output"` 分支：按 `call_id` 找已有 `Tool` part，`copy(output = listOf(Text(...)))`；
4. 新增 `functionCallOutputText()`（字符串 / `input_text` 数组 / `JsonNull` 三态），与上游同形。
5. 顺手把 `.done` 的 `id` 取法改为 `id ?: call_id`（同 `added` 分支），消掉“缺 id 直接抛错”的隐患。

**验证**：单测直接喂构造的 SSE JSON（`response.output_item.added`/`.done` 带 `function_call_output` + `response.completed`），断言最终消息里该 `Tool` 的 `output` 非空、`isExecuted == true`；再做一次非流式 `parseResponseOutput` 断言。无需真实网关。

**结论**：**已吸收（P1，fork `8b85aa3a4`）**。低频，但命中时是“工具重复执行 + 可能整轮报错”，属正确性缺陷；实现小、无架构改动、纯单测覆盖。

**落地记录**：按上述方案在 `ResponseAPI.kt` 单文件实现（+79/−2），新增 `ResponseAPIFunctionCallOutputTest`（8 例，`ai` 模块 JVM 单测全绿）。与上游的差异：
1. 我方没有 `StreamChunk` 体系，直接在 `parseResponseDelta` 里产出 `MessageChunk`，靠既有 `Tool.merge` 的 `output + other.output` 合并，**合并层零改动**；
2. 顺手把 `output_item.done` 的 `id` 取法改为 `id ?: call_id`（上游无此分支，属我方额外加固）；
3. `parseResponseOutput` 由 `private` 放宽到 `internal` 以便单测驱动事件序列（与既有 `parseResponseDelta` 的处理一致）。

## 2026-10-20 同步评估（`42896e5ad`..`e5bb70730`，6 提交）

> 触发：上一批（10-19）评估到 `42896e5ad`；本次 `git fetch upstream` 补到 `e5bb70730`，区间内 6 个提交，提交人 `re-ovo`（`318cffef6` 为外部 PR #2186）。上游同期 `bump version to 3.1.0`。

| 上游提交 | 内容 | 结论 |
|---|---|---|
| `bdb2ddc73` | OpenAI 图像响应里空字符串 `b64_json` 视为没有、改用 `url` | **已吸收**（fork `aaa8d2883`）：`parseTask` 对 `b64_json`/`url` 都加 `takeIf { isNotBlank() }`；`MediaCreationService` 走 url 下载时补地址与字节数日志。带单测 `blankBase64FallsBackToUrl`（`mediagen` 该文件 11 例全过） |
| `183a7da70` | 画笔落笔主动让窗口重画一帧（Android 13 OPPO 上画不出内容、撤销不可用，#2193） | **已吸收**（fork `e53536283`）：落笔且工具为画笔时 `view.invalidate()`。**注**：本机非该机型，只验证不破坏现有绘制，未复现原始故障 |
| `43d9e30e1` | 思考内容字号跟随聊天字号设置 | **已吸收**（fork `d856ddf17`）：`ReasoningContent` 的 `bodySmall` 乘 `fontSizeRatio`（字号+行高），与正文口径一致 |
| `318cffef6` | OAuth 订阅登录（ChatGPT / Grok 账号态，#2186） | **暂不吸收（用户决定）**：见下方专项，依赖本仓完全不存在的子系统，属新功能不是修复。**2026-11-01 复审**：同功能改走「设备码登录 + 复用 OpenAI Provider」轻量路线，见 `docs/design/completed/design-codex-subscription-login.md` |
| `eeef60b22` | `bump version to 3.1.0` | **跳过**：本仓独立版本线（`1.0.28-beta.3` / 305） |
| `e5bb70730` | 更新日志 skill 约定（`.agents/skills/publish-release`） | **跳过**：本仓无该 skill，属上游发版流程文档 |

### 专项：OAuth 订阅登录（#2186）为何暂不吸收

规模 **70 文件 / +4587−586**，且不是「改几个文件」能落地的特性，缺的底座按依赖顺序：

| 依赖 | 本仓现状 | 影响 |
|---|---|---|
| `oauth` 模块（`OAuthHttpClient`、`OAuthLoopbackCallbackServer`） | **不存在** | 需新增模块并接依赖图 |
| `common/http/sse/` 读取器重写（`ServerSentEventReader`、`RealEventSource`） | 只有旧 `common/http/SSE.kt`，无 `sse/` 包 | 账号态的流式接口依赖新读取器 |
| `ChatGPTProvider` / `GrokProvider` | **均不存在** | 新增两个 provider 实现 + 各自测试 |
| 配额子系统（`ProviderQuotaText`、`QuotaQueryOption`） | 仍是 `ProviderBalanceText` / `BalanceOption`（上游此次**删除**这两个文件） | 需先做「余额 → 配额」重构，否则冲突面极大 |
| DataStore 迁移 | 本仓停在 **V3**，上游已到 **V5** | V4/V5 需重编号接入，编号或键名错会洗掉用户设置 |

**若将来要做**：单独立项、只做这一个特性，按「SSE 读取器 → 账号 + 配额数据层与迁移 → provider 与设置 UI」三段落地，每段跑 provider 层单测并做一次真实订阅账号的端到端验证。不要与日常上游同步混在一个提交里。

> **2026-11-01 复审（结论变更）**：上述「缺的底座」评估成立，但**不必走 #2186 这条重路线**——上游 Draft PR [#1752](https://github.com/rikkahub/rikkahub/pull/1752)（+1389/−94）、二次修改版 `Lin-chpin/rikkahub-Jude`、`Inonvation/rikkahub` 已给出「设备授权登录塞进 OpenAI Provider」的实现：不需要 `oauth` 模块、loopback 回调服务器、前台服务，也不需要新 provider 子类型与 Streaming 重构；设备码端点已于 2026-11-01 用 curl 实测可用（`usercode` 200 / 轮询 403 pending）。落地设计与逐文件拆解见 **`docs/design/completed/design-codex-subscription-login.md`**（估 5–7 人日、~1.5k 行；#2186 的 `CODEX_CAPABILITIES`、`parseCodexModels`、`parseCodexUsage` 仍作为请求体与额度语义的正确性参考）。
>
> **2026-11-01 追加（用户决定走全量路线）**：设备码方案已落地并通过 debug/release 真机验证；随后用户选择**路线 A：全量对齐上游 #2186 架构**。可行性、依赖拓扑（前置 `#1648` 流式重构）、迁移风险与 P0–P5 分期见 **`docs/design/completed/design-upstream-oauth-port.md`**（估 18–25 人日）。

## 2026-10-20 专项吸收：用量统计流水（上游 `5a90c0548`）

> 触发：用户「借鉴上游，改进用量统计」。该提交**不在**上面任何一个 fetch 区间里——它比 `42896e5ad`(10-19) 更早（10-19 13:12），
> 但此前从未移植：`upstream/master` 与本仓共有 **346** 个「上游有、本仓无」的提交，本轮只挑这一条（用户点名的方向）。
> 设计/取舍/边界见 [design-usage-stats.md](../design/completed/design-usage-stats.md)。

| 项 | 上游 `5a90c0548` | 本仓落地 |
|---|---|---|
| 表 | `usage_record`（DB v30→31） | `usage_record`（DB **v43→44**，手写迁移 `Migration_43_44`，带从消息 JSON 的回填） |
| 记录器 | `data/ai/UsageRecorder.kt` 包 provider | 同构；`wrap()` 挂在 `GenerationHandler` 的 `providerImpl`/`fallbackProviderImpl`、`ChatService` 三处后台请求、`OcrTransformer` |
| 来源 | 7 个（CHAT/COMPRESSION/TITLE/SUGGESTION/TRANSLATION/MEMORY/OCR） | **8 个**（多 `SUBAGENT`：本仓有无头子代理 run） |
| 列 | 无 `provider_name` | 加 `provider_name`（本仓排行一直显示提供商名，且要能在提供商类型被删后仍可读） |
| 页面 | 范围 7/30/90/全部 + 趋势柱图 + 模型/来源排行；热力图只数请求 | 同结构，**热力图保留双指标**（请求 / Token）；**删掉**本仓原有的「实际消耗 / 当前对话」二口径（流水无法表达「选中分支」） |
| 旧代码 | 删除 `MessageNodeDAO` 上的 `json_each` 统计 + `MessageNodeStatsTest` | 同样删除（`getTokenStats`/`getModelTokenStats`/`getDayTokenStats`/`getMessageCountPerDay`/`TokenStatsScope` + `TokenStatsQueryTest`），改为 `MessageNodeDAO.countAll()` 数节点 |

**没有照抄的两点及理由**（细节见设计稿 §6）：
1. 上游把「消息」这一维度整个替换成「请求」，本仓保留 `countAll()` 的总消息数卡片——它是**唯一**还能回答「可见对话有多少」的数；
2. 上游不记 `SUBAGENT`，本仓单列——子代理 run 可跑几分钟，混进 `CHAT` 会让「聊天花了多少」失真。

## 同步方式（ff-only，仅本地）

```
git fetch upstream
git checkout master
git merge --ff-only upstream/master
git checkout master
```

## 注意点（合并历史教训）

1. **判定方法**：已吸收用**代码等价核对**（勿用 merge-base `--is-ancestor`——fork 手工直套，上游 commit 非 fork 祖先会恒误报；2026-09-12 已纠正）。
2. **包名迁移**：上游 `me.rerere.*` → fork `app.androidrik.*`；所有 cherry-pick/移植后改 import。
3. **重改文件**：`GenerationHandler.kt` / `ChatService.kt` / `ChatInput.kt`——上游改动集中在这三文件时手工适配成本最高。
4. **R8 混淆**：上游 `b1effc` 修过 `@Serializable` 反射崩溃；fork release 潜在同款风险（设置/备份/搜索反序列化），异常时优先加同款 keep 规则。
5. **两个 B 编号体系**：2.4.14 批与 2.4.16 批各有 B1/B3（含义不同），引用注明批次。
6. **TikZ 路线**：mupdf SVG 桥（TEXT_AS_PATH），dvisvgm 链已废弃。
7. **fork 自研优先**：队列/语音/ASR/保活/审批串行化/多 key/fallback 均为 fork 自有实现——上游同类只是语义参考，不整体吸收。
8. **提示词注入的「先合并、又想推翻」脉络**（2026-09-14 核实，回答「上游为何讨论将模式注入与提示词合并」）：
   - **已落地的合并 = 上游 `1cece24e feat: 提示书`（2025-12-17）**，把三样各自独立的东西并成一套：①`ModeInjection` 原只有 `{name, priority, prompt}` 窄字段、②世界书 `RegexInjection` 只有 `{name, regex}`、③学习模式是硬编码布尔 `Assistant.learningMode`。该提交引入 `PromptInjection` 密封基类（公共字段 `id/name/enabled/priority/position/content`）+ `InjectionPosition` 枚举（模式注入**因此才获得插入位置控制**）+ `WorldBook`（后改名 `Lorebook`，`e94709ca`）+ 助手级绑定 `modeInjectionIds`/`lorebookIds` + 统一双 tab 页面 `ui/pages/prompts/PromptPage.kt`（1005 行）。**最强信号**：写死的 `learningMode` 布尔先删（`51cbe7ff`），随后 `1937223b` 把「学习模式」降格为 `DEFAULT_MODE_INJECTIONS` 里的一条普通 `ModeInjection`（内容 `LEARNING_MODE_PROMPT`）——特例被吸收成统一模型里的一行数据。命名演进：提示书 → 世界书更名 Lorebook → 现名「提示词注入」。**fork 已完整具备这套统一模型**（含后续修补 `a1c38afe` 同 role 注入合并、`885517b4`/`0c47d72b`/`390f4c5f` 注入破坏思维链/工具连续性的修复）。合并副作用遗留 open bug = 上游 #1845（两层结构「全局定义 + 助手引用」导致删除被引用的注入后，助手显示「已开启注入数量」不减；本仓 PromptPage 同款结构，未修）。
   - **#1542 的难度评估（2026-09-14，「#1542 本身的难度?」）——分窄义与全量两档，差一个数量级**：
     - **窄义（缓存止血）＝小（天级）**：缓存被谁破坏由**位置**决定，非注入本身——`BEFORE/AFTER_SYSTEM_PROMPT` 走**改写 system 消息（下标 0）**（`applyInjections` 把 before+原文+after 拼成一条新 system）→ system 一变**整个请求从第 0 token 起缓存全废**；`TOP_OF_CHAT` 废大部分前缀；`BOTTOM_OF_CHAT`/`AT_DEPTH` 在尾部**只影响后缀、前缀仍命中**（故「轮次尾部注入 / turn-tail」是缓存友好方向，上游 PR #1630 即此）。上游已有的擦边动作均为止血而非 #1542：`3a18dae8` 删 `cur_time`/`cur_datetime`、`2d61ba95` 阶梯式截断保缓存。**fork 同款隐患**：默认助手 systemPrompt 仍含 `{{cur_date}}`（`PreferencesStore.kt:823`）+ `PlaceholderTransformer` 每请求遍历全部消息重算 → **每天从 system（位置 0）作废整段缓存**；`cur_time`/`cur_datetime` 本仓无（上游删时未引入）。**建议仅做窄义版即可拿到大部分收益，且落在本仓既有架构内。**
     - **全量 #1542（统一重写）＝大（架构级，周级起）**：issue 本身只是**草图**（正文带问号「统一…为上下文插件?」、无设计、无 PR、0 评论，仅被 **pinned**）。涉及面：数据模型（`PromptInjection`/`Lorebook`/助手与会话的 `modeInjectionIds`/`lorebookIds`/角色卡字段）、持久化（Settings 顶层三件套 + `ConversationEntity` 列 + `SettingsJsonMigrator` 备份兼容）、注入逻辑（`PromptInjectionTransformer` 整体重想，含 `findSafeInsertIndex` 避让 USER→ASSISTANT(tool)）、UI（`PromptPage.kt`、`AssistantPromptPage`、角色卡导入页）、导入导出（两个 Serializer + ST 格式 + 角色卡 V1/V2/V3）、存量迁移、测试（`PromptInjectionTransformerTest.kt` **1303 行**重写）。**真难点不在行数**：①**设计未定**（须先出设计文档）；②**跨 provider 缓存语义不同**（Claude 显式 `cache_control` 断点 vs OpenAI/DeepSeek 自动前缀匹配），一个设计未必通吃，须逐家实测；③**与本仓压缩线交互**——注入在 `windowMessages` 组装**之后**由 transformer 施加，新设计须与检查点合成消息/区域指纹/`isSynthetic` 共存，照搬上游几乎不可能；④**角色卡统一自带一个子项目**（V2/V3 字段 + `character_book` 独立规范，本仓**目前不读 `character_book`**，是已知缺口）。估：设计落定后 1–2 周专注实现，边设计边做（现实）3–6 周 + 多 provider 真机验证；与自动压缩 Phase 0.5/1/2 总量**同级或更大**。
     - **相对位置判断：本仓在此议题上不落后、局部更靠前**——上游 #1542 想要的「缓存友好设计」，我们已在压缩线做了一版（轨迹只追加 / 检查点固定窗口最前 / 区域指纹失效 / `isSynthetic` 不进模板不落库）；且 **Yuihub 已把该方向落地**（`fbd15331` DSH 分段轨迹：记忆快照 append-only、模式注入**在 system 之后新开独立段**而非重写 system、世界书触发作为**当前轮次尾部补充段**、压缩只记边界不改写节点 + SHA-256 前缀指纹埋点）。**结论：全量 #1542 不排期**（大改 + 破坏存量 + 与压缩线冲突，边际收益低）；仅在其判据下（前缀稳定性）做窄义止血，需要时对照 Yuihub 分段轨迹实现。
   - **2026-09-19 复核修订（注入生态大改后重估：预设容器/目录/尾部注入/预算/拼装预览均已落地）——三层定案**：
     - **A. 缓存止血（本日落地，见下）**：种子条目 Learning Mode 默认位置 `AFTER_SYSTEM_PROMPT`（**实测确认该位置会改写 system 消息本体**，`applyInjections` 的 `result[systemIndex] = copy(...)`）→ 新装用户开箱即破缓存；改 `BOTTOM_OF_CHAT`。默认助手种子含 `{{cur_date}}` → 移除。新增**一键迁移**：管理页检测到 `BEFORE/AFTER_SYSTEM_PROMPT` 条目时显示提示卡，一键迁到 `BOTTOM_OF_CHAT`（保留 role；覆盖存量 Learning Mode 与 ST 导入的 after 条目）。
     - **B. 角色卡并入插件（缓行，未排期）**：CardSlot 6 槽转为注入条目进统一排序/归因，是 Tier 4（预览条目归因）的前提之一；约 1 周，需重写 `buildCardSystemPrompt` 逐字节特征测试并迁移 `cardSlotOrder`/`disabledCardSlots`。
     - **C. 「删除注入、重写插件架构」＝正式放弃**：fork 的 `PromptInjection` **已经就是** #1542 想要的「上下文插件」接口（content+enabled+priority+position，容器化后预设/世界书条目同构）；「删除」= 丢弃近一个月建成的 PromptPage(1944行)/两级选择器/ST双格式导入/预算/排序/预览生态，换来的模型与现状几乎同构。缓存诉求与「删除注入」无关——改写 system 的是 `AFTER_SYSTEM_PROMPT` 默认位置而非注入模型本身，A 已解。上游该 issue 仍 OPEN、零评论、无关联 PR（查至 2.5.2 后）。**#1542 在 fork 语境下视为已被 A+模型统一实质性回应，议题关闭（C 部分不再评估）。**
     - A 的落地提交：见 git log「缓存止血」相关（种子位置/cur_date/一键迁移三件）。

9. **工具装配方盘点**（2026-09-14；**同日已重构落地 `4f7feea6`**，见「已放弃」表 `097cdb90`）：**重构后 = 单一装配点 `ChatToolFactory.createTools`**（原先的两处——`ChatService` 内联 buildList + `GenerationHandler` 内层叠记忆工具——已合并）。以下盘点保留为**新增装配方的接入指南**：
   - **重构后的装配方**：①**`ChatToolFactory.createTools`（唯一装配点）**＝主工具集——搜索（`enableWebSearch` 条件）/ 本地工具 8 类 / 最近对话（条件）/ 工作区（`createWorkspaceToolsIfReady`，需 shellStatus READY）/ 技能安装（恒注册）/ 已启用技能（条件）/ **MCP 动态循环**（含 `McpNameSanitizer.buildUniqueFunctionName` 去重净化）；②**`GenerationHandler.generateInternal`（`GenerationHandler.kt:138`）＝第二个装配点**——在传入 `tools` 之上再叠 `buildMemoryTools`（含 `needsApproval` 按 action 分档回调），这是 fork 特有、上游 factory 设计时未考虑的形态；③`ProviderConnectionTester`（`:179`）独立假工具 `get_current_time`（连通性测试）；④`LocalTools.getTools`＝按 `LocalToolOption` 的**子装配**（js/time/clipboard/tts/askUser/screenTime/calendar×2）；⑤`Model.tools`/`BuiltInTools`（`ai/.../Model.kt:47`）＝**provider 侧**能力标志（Search/UrlContext/ImageGeneration），非 Kotlin `Tool` 但与装配逻辑耦合（见上条 web search 条件）。
   - **潜在的装配方（未来立项会变成第 4/5 个入口）**：**MCP host 模式**（远程调用者需设备工具**子集**、复用审批/loop guard，见 `peer-apps-benchmark.md` SoLab ⑥）；**Agent/工作流/定时任务入口**（借鉴清单 Cron/workflow/subagent/Telegram，每入口都是独立生成发起方 + 需"无头会话"审批策略）；**Web API 聊天**（`ConversationRoutes` 现委托 ChatService、**尚不是装配方**，但 web 端一旦需要与手机不同的工具集即成为装配方——这是最可能打破"集中式"设计的压力点）。
   - **必须明确排除在 factory 之外的后台旁路**：标题 / 建议 / 压缩 / OCR / 翻译全部走 `backgroundTextGenerationParams`（`ChatService.kt:139`，**刻意不含 tools**）↔ 重构须保住这个"无工具"契约。
   - **展示侧另有一方**：`ToolUIRegistry`（`ToolUI.kt:93`）+ `ChatMessageTools.kt:79` 按 `toolName` 解析渲染器——非装配方，但是 **toolName 的第二个消费方**，改命名（MCP 前缀/技能名）须同步。
   - **签名含义**：上游 `createTools(settings, assistant, model, workspaceCwd)` 只覆盖主链路；若要容纳潜在方，需再开维度——**调用者类型**（device-local vs remote/headless，决定是否含设备工具）、**记忆工具的归属**（现由 `GenerationHandler` 装因它持 `memoryRepo`；收进 factory 则 factory 需依赖 `MemoryRepository` 或回调注入）、**统一审批解析层**（`needsApproval` 现每处自定义：记忆按 action 分档 / MCP 透传 / 工作区有 override；不抽层只是把散乱搬家）。

10. **批次「已吸收核心件」不等于零缺口**（2026-09-14 教训）：`aac6e963`（#1666 统一内置/外挂搜索，2026-08-13）落在 fork 分叉点 `2c980642`（2026-08-02）之后的 master 同步范围内，但**特性分支从未移植、批次分析也未记录**——它被 2.4.14 批次的「已吸收核心件」概括吞掉了。**修正做法**：`已吸收核心件` 只表示"该批主线已处理"，不代表逐提交已核；对**`ChatService.kt`/`GenerationHandler.kt` 这类重改文件上的上游修复**（尤其带 `fix(...)` 且关 issue 的）应逐条 grep fork 是否等价，而非按批次概括。本次即由「工具装配方盘点」顺藤摸到。

12. **吸收前先查「这条 fix 是否已被上游自己推翻」**（2026-09-21 教训，`d3a53e0a`/`4b36640a`）：fork 于 2026-09-12 吸收了 `d3a53e0a`（图片选择改 `PickVisualMedia`），而**上游已于 2026-09-02 用 `4b36640a` 自行 revert**（commit 名即「恢复图片选择器的文件浏览入口」，close 同一个 #1821）——且该 revert 在 09-09 的同步点 `a9b35ba2` 里就已是 fork master 的祖先，即**信息一直在手边，只是没查**。判定手法：对候选吸收的提交 `S`，先跑 `git log --oneline <S>..master -- <S改过的文件>` 看其后是否被改动/撤销，或直接 `git log --oneline -S "<特征串>" -- <file>` 看该改动是否被反向提交（`revert:` 前缀或同名 `-` 号）。**注意本仓禁止用 merge-base 判「已吸收」**（手工直套非祖先，恒误报，见注意点 1），但**判「已被上游推翻」正是 merge-base 的合法用法**——`merge-base --is-ancestor <revert提交> <同步点>` 为真即说明推翻早于吸收。同类：`6ba71f89`(03-06 加)→`c03f9d5e`(03-14 撤) 也是一对。

11. **可拖拽列表一律按 key 定位，不要用 lazy 列表下标**（2026-09-19 用户报「拖拽排序异常」）：`rememberReorderableLazyListState` 回调里的 `from.index/to.index` 是 **LazyColumn 的绝对下标，含头部等非数据行**（如预设列表的「迁移卡」、注入列表的「顺序提示 orderHint」）⇒ 用下标映射到数据列表会**整体错位**（拖 A 实际移动了 B）。本仓已有正确工具 `reorderForDragByKey(from.key, to.key) { it.id }`（`CollectionUtils.kt`，其注释与 `ReorderForDragTest` 的「世界书条目拖拽」区都写明了此陷阱）。**规则：新写/改动可拖拽列表一律用 key 版**；另注意 `ModelList`/`SettingProviderDetailPage`/`SettingSearchPage` 三处仍在**手工补偿偏移**（历史写法），改动这些列表时优先一并转为 key 版。

13. **护栏/熔断类动作必须 fail-open**（2026-10-08，来源：社区 Cordis 插件 `@argszero/cordis-plugin-thinking-loop-guard` 的 v0.1.10 事故）：该插件（DSH 上的「思考退化熔断」）在 v0.1.10 之前注入的提示用了 session format v4 已废弃的 `source.kind = 'plugin'`，写入被**逐行**拒绝 ⇒ **整个回合失败**——README 原话是「本该结束循环的那个守卫，把回合结束了」。**规则**：移植/新增护栏时，护栏自身的失败路径不得改变主流程的产出（本仓三个护栏均为「优雅停止 + 结果照常回填 + 诊断日志」形态，保持；新增护栏照此口径）。
14. **不要改写「带签名」的模型产出块**（2026-10-08，来源：DSH discussion #5976 讨论串 + Anthropic 官方 replay 规则；**当日已实测核实**）：Claude 的 `thinking` / Gemini 的 `thoughtSignature` **必须原样回传**，官方规则明写「修改过的块会被拒（rejects *modified* blocks）」。**本仓落点**：`ClaudeProvider.kt:515` 把**带签名**的 thinking 块回传（文本取 `reasoning` 当前值 + 存储的 `signature`，无签名的才丢弃），而 `#1929 编辑思考过程`（`3a1a98712`）允许原地改推理文本 ⇒ 编辑一条带签名的推理后，请求里发出的就是**「改过的文本 + 原签名」**。**核实结论**：临时单测经既有反射缝取 `buildMessages` 产物实测，Claude 发出 `{"type":"thinking","thinking":"EDITED_REASONING","signature":"sig-ORIGINAL"}`（元数据为可序列化字段，跨 DB 往返存活）；**OpenAI 兼容路径同样中招**（`includeHistoryReasoning` 默认 true ⇒ 发出 `reasoning_content:"EDITED_REASONING"`）；**Gemini 无此问题**（`toGooglePart()` 对 Reasoning 返回 null，签名挂在草稿图/functionCall 块上）。**规则**：凡实现「原地编辑模型产出」类功能，必须同时处置签名元数据（清签名使其不再回传）；若该块属于**未完成工具循环**，则不能清（丢 thinking 块会撞 Anthropic 另一条 400），只能**不给编辑入口**。同时修正「编辑过 ⇒ 没有可回传的思维链」这一**已失效前提**——`ChatCompletionsAPI.kt:592`、`ResponseAPI.kt:410` 两处注释把「消息被编辑过」列为回填占位的情形，而编辑后推理文本非空 ⇒ 该情形实际会**回传被编辑的文本**。同讨论串另有独立实测：「往 `reasoning_content` 里塞垃圾文本会稳定诱发随机输出/循环行为」——所以「会回传的产出被改写」这件事本身要评估退化风险。**修法候选与触发条件见 `roadmap.md` 2026-10-08 节。** **2026-10-09 真机核实（风险未激活）**：整拷真机库解析，**4638 个推理 part 里 `signature`/`redactedData`/`thoughtSignature` 全为 0**；`LIKE '%signature%'` 的 47 条命中**全是误报**（搜索 URL 的 `x-signature=` 查询串、APK 文本里的签名工具串）⇒ **该判据不可用，必须解析 part 再看 `metadata` 键**。另核到：Anthropic **已不再返回原始思维链**（4.7+/Fable 5 上 `display` 默认 `omitted`，要内容须显式 `display:"summarized"` 且拿到的是**摘要**）；本仓 `ClaudeProvider` 已发 `adaptive`+`display:"summarized"` ⇒ Claude 侧可被编辑的是**带签名的摘要块**，危险面同族、只是存量里尚未出现。
15. **重复度类判据用「逐字周期」，不用低熵比值**（2026-10-08，来源：同上插件的标定数据）：对同一批文本，覆盖率/低熵类指标对退化样本读数 **0.92–0.99**，而对合法内容——40 行 markdown 表格 **0.72**、60 行日志 **0.76**、生成 CSS **0.82**、JSON dump **0.84**——**只差 0.06**，不足以作为截断用户输出的边界；而**逐字周期在所有这些合法样本上恒为 0**。**规则**：本仓将来做输出熔断/去重（或移植护栏）时，判据取「尾部是否为周期 ≤N 字符的**精确**重复、跨度 ≥M 字符」，且周期须含 ≥2 个不同字符（否则长 `====` 分隔线被误杀）。附带共识（讨论串两人独立提出）：**时长不是有效特征**——正常长推理同样长时间没有文本输出，纯时间阈值必然误伤。

## 2026-10-20 晚（beta.5 发版前）补吸收 2 条

> 触发：把 `bc4a6f4` / `17d06d2` 两条上游提交（用户点名「图片还是只能缩放、无法切换展示」）作为 beta.5 内容吸收。
> 上游已发 tag `3.1.0`（`eeef60b22`），HEAD `5203601f7`；本批核对：`git rev-list --count upstream/master..HEAD` = **1213**、
> `HEAD..upstream/master` = **350**。

| 上游提交 | 内容 | 结论 |
|---|---|---|
| `bc4a6f47e` | 输入区已添加的图片点开可预览、多图左右滑动切换、预览里可进画板在当前图上绘制；`ImagePreviewDialog` 增 `initialPage` 与底部操作按钮槽 | **已吸收**（fork `15e3d8c9e`，beta.5）：本仓沿用既有 `initialIndex` 命名，新增 `actions: @Composable RowScope.(page: Int) -> Unit = {}` 放在末尾 ⇒ 5 处旧调用点零改动；`AttachmentChips` 点图改为开预览，预览底部加「在图片上绘制」（`sketch_draw_on_image` 文案已有）。真机验证：`1 / 2` → 左滑 → `2 / 2`，画板在**当前页**打开 |
| `17d06d26f` | 新建 / 导入 / 添加推荐提供商后清空搜索词，等新项写入列表再自动滚到它 | **已吸收**（fork `1ddb87d8e`，beta.5）：`SettingVM` 补 `updateSettings(transform: (Settings) -> Settings)` 读-改-写重载（`SettingsStore.update(fn)` 已有）；`pendingScrollId` 用 `rememberSaveable` 跨详情页；`LaunchedEffect` 等新项真正进列表再 `animateScrollToItem` |

**本批未吸收（3 条；已于 2026-10-21 评估，见下节）**：

| 上游提交 | 内容 | 初步判断 |
|---|---|---|
| `5203601f7` | 全局禁用滚动容器的 overscroll 拉伸回弹 | 影响面广（抽屉、长列表等），需逐页确认手感与嵌套滚动行为，单独评估 |
| `8bb488e3a` | 工具调用记录 `startedAt/finishedAt`，工具步骤右侧显示执行耗时（执行中实时计时） | 需在 `UIMessagePart.Tool` 加时间戳并落库（序列化 + 历史消息兼容），属小特性，可随下批做 |
| `fe55bff7f` | 提供商类型列表改用单独类型名；ChatGPT / Grok 显示「订阅」类型并本地化 | 与 `aaa07fd52`（创建后不可改类型）配套；本仓 provider 类型体系与上游不同，需先对齐语义 |

## 2026-10-21 同步评估（`5203601f7`..`815e9c20b`，10 提交 + 3 条旧待评估）

> 触发：`git fetch upstream` 恢复可用。本机 git 全局 `http.proxy=127.0.0.1:7890` 已失效，fetch 需
> `git -c http.proxy= fetch upstream`；`gh api` 直连正常（`curl` 打 `api.github.com` 会超时）。
> 上游 HEAD `815e9c20b`（`3.1.0-15-g815e9c20b`，2026-10-21 16:26；tag `3.1.0` = `eeef60b22`），本批 10 提交；
> 本仓 `upstream/master..HEAD` = **1232**、`HEAD..upstream/master` = **360**（10-20 晚为 1213 / 350）。

### 提交逐条

| 上游提交 | 内容 | 结论 |
|---|---|---|
| `815e9c20b` | 纯 Kotlin PDF 文本提取替换 mupdf，删 JNI 绑定与 `libmupdf_java.so`，arm64 APK 35.4→30.9MB（105 文件 +9159/−6566） | **不吸收（硬冲突）**：本仓 `document/PdfParser.kt` 直接用 `com.artifex.mupdf.fitz.*`；TikZ 渲染链 `MupdfSvgBridge` 还 `System.loadLibrary("mupdf_java")`（依赖 document 模块内置 SO）——删 SO 直接断 TikZ SVG 路径。若将来为体积做，须先替换 TikZ 的 PDF→SVG 桥或保留 SO（收益归零），单独立项 |
| `97cbb5999` | 删未用 banner 图、placeholder 改 WebP、打包排除 BouncyCastle Picnic（约 1.2MB） | **部分可吸收（低优先）**：本仓无 `assets/banner`（已无收益）；`placeholder.png` 1.20MB + `placeholder_dark.png` 1.07MB 仍是 PNG，转 WebP 可省约 2.3MB；BouncyCastle 排除只在引入 JSch（本仓无远程 SSH）后才相关 |
| `481833116` | distribution 渠道 flavor（github / play）、`BuildConfig.IS_PLAY_STORE` 替代安装来源检测、baseline profile 合并 | **不适用**：本仓不发 Google Play（无 AAB 渠道），更新检查走自有 GitHub release；渠道 flavor 会牵动本仓 release 脚本与 CI，不跟 |
| `26ca06cb5` | 赞助商钠API（三语 README / 推荐提供商 / 图标） | **不跟**：赞助商与推荐列表属上游运营内容，本仓 `RecommendedProviders` 已裁剪自有集合 |
| `db93fa11a` / `0ff609f93` / `298bd65e4` / `17f10ca1f` | trace-cli 移动、i18n 工具 oxfmt / XML 校验 / Bun+TS 重写 | **不适用**：工具链（`tools/trace`、`tools/i18n`）不在本仓；本仓本地化走 `locale-tui` 技能 |
| `2aafd708f` | 技能：按实际目录删除（目录名≠frontmatter name 时能删）、安装校验 SKILL.md、列出无效目录、页面本地化（14 文件 +591/−122） | **可吸收（P2，需重写）**：本仓 `data/files/SkillManager.deleteSkill(name)` 与上游修复前同构（`SkillPaths.resolveSkillDir(root,name)`），目录名≠name 时确实删不掉；`saveSkillFileBytesAtomically` 也无目录名/name 校验。但本仓无 `SkillValidator`、技能页结构不同，不能 cherry-pick；核心修管理器的删除定位 + 写入校验（约 150 行 + 单测），UI「列无效目录」可缓 |
| `2b633370f` | 远程 SSH 工作区（#2211，99 文件 +13915/−540：`WorkspaceBackend` 抽象 + SSH + `:terminal` 模块 + 凭据加密 + DB 变更） | **不跟（新功能，单独立项）**：本仓 workspace 只有本地 PRoot / Shell Runner，无 SSH / SFTP backend；引入需终端模块、凭据加密、远程工具执行与安全模型，且与 fork 工作区沙箱语义冲突。短期可文档化「用本地 ssh 命令替代」；用户明确要做再立项 |
| `5203601f7` | 全局禁用滚动容器 overscroll（`LocalOverscrollFactory provides null`） | **已等价（无缺口）**：本仓 `Theme.kt:111` 早已 `LocalOverscrollFactory provides null`（上游本批只是取消注释） |
| `8bb488e3a` | 工具调用记录 `startedAt` / `finishedAt`，工具步骤右侧显示执行耗时（5 文件 +78/−16） | **可吸收（P2，需重写）**：本仓无 `ai/AgentLoop`，工具执行在 `data/ai/GenerationHandler.kt:908 executeToolWithTimeout` 自研循环。移植需给 `UIMessagePart.Tool` 加 `startedAt/finishedAt`（`kotlin.time.Instant` 可序列化）+ 在 fork 循环写时间 + `ChatMessageTools` 显示；约 1–2h，纯 UI 价值 |
| `fe55bff7f` | provider 类型名与可改默认名分开；ChatGPT / Grok 显示「订阅」类型 | **不适用**：本仓 Provider 新建对话框无「类型模板列表」（`SettingProviderPage` 直接开 `ProviderSetting.OpenAI()` 编辑），且无 ChatGPT / Grok 订阅 provider；概念可留作以后 |

### issue / PR 评估（窗口 2026-10-18T16:00Z 起，60 条：22 open / 38 新近 closed）

> 逐条明细见本轮临时报告 `build/upstream-issues-2026-10-21.md`（不入库）；这里只留可执行结论。
> 判定方式：本仓代码 grep + 既有台账，未做真机 / 真实 key 复现的条目显式标注「需验证」。

**P0 立即可修（本仓 bug，不依赖上游）**

| 条目 | 依据 | 修法 |
|---|---|---|
| **#2222 TTS 朗读 HTML 标签** | `ui/hooks/TTS.kt` / `ui/pages/chat/TTSAutoPlay.kt` 把消息文本交给 `TTS.speak()`，内部只 `stripMarkdown()`（`utils/MarkdownUtils.kt`）——该函数只去 Markdown 标记，**没有任何 HTML 规则**，`<details>` / `<summary>` 被逐字读成「小于 details 大于」；「不朗读括号内容」开关只管括号 | **已修（fork `e5aac14e2`）**：在 `stripMarkdown()` 前置一步去标签（注释/换行标签/行内标签/实体；只匹配已知标签名，避免误删 `1 < 2` 这类比较式），TTS 与语音模式共用入口；补 6 例单测 |
| **#2224 / #2221 LaTeX 里 `<` 被当 HTML 吞公式** | 本仓渲染链 `Markdown.kt` + `LatexText.kt`（jlatexmath 1.5）+ `SimpleHtmlBlock.kt`（专门支持 HTML 块）——公式与 HTML 的边界判定与上游同形，`\prod_{1\le i<j\le n}` 这类会在 `<` 处截断；`\\[4pt]` 行距不支持属 jlatexmath 能力限制 | **已修（fork `3e2cfde3d`）**：根因不在 markdown 解析器，而是 math span 内容原样进 HTML 后被 `Jsoup.parse` 当成标签起点——在 `generateMarkdownHtml()` 出口只转义 span 内 `<`/`&`，span 外零改动；`\\[4pt]` 行距属 jlatexmath 限制，文档化不修 |

**落地**：两条 P0 已修——TTS 去 HTML（fork `e5aac14e2`，`MarkdownUtilsTest` 6 例）、LaTeX `<` 截断（fork `3e2cfde3d`，`MarkdownMathParseTest` +3 例）；`97cbb5999` 的 placeholder WebP 也已落地（fork `c0ee758e9`，APK −2.3MB）。

**P1 需决策（与本仓自研能力相关，上游方案不能直抄）**

| 条目 | 上游状态 | 本仓现状与建议 |
|---|---|---|
| #2171 / #2180 压缩「保留最近 N 条」 | 已加（`bbe3001d9`，6 文件 +58/−14） | **已落地（fork `60e6c5c03`，按本仓 token 比例架构改成可选下限）**：手动压缩对话框新增「保留最近消息数」（0–999，默认 0），`effectiveMinKeep()` = `max(2, N)` 作为 planner 下限，token 预算够时仍会多留；0 = 原行为与提示词缓存命中不变；自动压缩路径不变 |
| #2212 / #2206 Claude 通道历史 thinking | #2212 not_planned；#2206 open | `includeHistoryReasoning` 只接在 `ChatCompletionsAPI`；本仓 `ClaudeProvider` 正确保留/回传 `redacted_thinking`（强于上游），但无「剥离历史 thinking」开关。建议加两档开关（强制回传 / 剥离），需实网对照 DeepSeek 的 Anthropic 兼容端（它要求工具续接回传 thinking） |
| #2178 长消息（>8192px）横向滚动 / 折叠失效 | 已修（`9b458a67c`，消息气泡改为只裁剪绘制） | 本仓 `ChatMessage.kt` 有 `drawWithContent`，是否已是修复后写法**未核对**；需真机展开长代码块误测，按上游思路改 |
| #2214 / #2198 生成中退出丢消息 | #2198 被 Bot 自动关、#2214 open | 需验证 `GenerationHandler` 是否只在完成时落库（`design-partial-failure-draft.md` 的草稿只覆盖「生成失败/中止」，不是「进程被杀」）；若同款，修法为流式增量周期 upsert（注意分支树/节点合并竞态） |
| #2179 的 7 处 `ListItem.supportingContent` 同款形状 | 上游绕开（`42896e5ad`） | 台账既有待办：真机滚动实测 `ExtensionPicker`×3、`AssistantMemoryPage`×2、`PropertyEditor`×2（Compose UI 同为 1.12 线）；命中再按上游写法收敛 |

**P2 候选（吸收本批上游提交）**

- `8bb488e3a` 工具耗时（见上表）。
- `2aafd708f` 技能删除/校验（见上表）。
- `97cbb5999` 只做 placeholder WebP（fork 无 banner；BouncyCastle 排除依赖 JSch，暂不适用）——**已落地（fork `c0ee758e9`）**，两张 1024×1024 PNG 换成 WebP，APK −2.3MB。

**不跟 / 不适用（本批提交）**

- `815e9c20b` PDF 替换 mupdf：**硬冲突**（mupdf SO 同时被 TikZ 依赖）。*（2026-12-26 包 5 / T1 后续注记：TikZ 原生编译链与 SVG 桥已移除，`libmupdf_java.so` 现仅服务 `:document` 的 PDF 解析，但本批仍维持既有「不跟」结论，不重新打开该评估。）*
- `2b633370f` 远程 SSH 工作区：新功能，单独立项。
- `481833116` 渠道 flavor、`26ca06cb5` 赞助商、`db93fa11a` / `0ff609f93` / `298bd65e4` / `17f10ca1f` 工具链：与 fork 发布 / 工具链 / 运营面不同。
- `5203601f7`、`fe55bff7f`：已等价 / 不适用（见上表）。

**本仓不吃亏 / 已覆盖（issue 结论）**

- **#2196 记忆读取策略（关键记忆直接注入）**：本仓 L0–L3 `MemoryInjectionPlan` 已是超集（L1 锚点进 system + L2 全文 / L3 索引在尾部 + 预算 / 冻结 / 确定性回退），issue 要的三种策略都已具备且更细；无需动作（若要回帖给设计参考，属对外发文，需先授权）。
- #2191 记忆自动整理开关：已有；#1055 代理：本仓自研 `SettingsProxy`；#2181 / #2189 / #2193 / #2188 / #2152：已吸收；#2200 overscroll：已等价；#2186 OAuth：已决定暂不做；#2177 MiniMax：未移植（移植时必须做同源鉴权）。
- #2223 / #2217 `tool_use_id` 变 UUID：静态链路正常（`ClaudeProvider` 直接用服务端 `id` 作 `toolCallId`，`toToolUseBlock` / `toToolResultBlock` 原样回填），**正常路径不产生 UUID**；可疑路径是 MCP 审批续跑 / 中断恢复重建、或中转改写，需真实 Anthropic 兼容端点抓请求体定性。

**本批动作建议（按序）**

1. ~~先修 P0 两条~~ **已落地**：TTS 去 HTML（`e5aac14e2`）、LaTeX `<` 保护（`3e2cfde3d`）。
2. 再做 P1 决策：压缩「保留最近 N 条」、Claude 侧历史 thinking 开关；真机误测 #2178 / #2179 七处 / #2214。
3. P2 排队：工具耗时 `8bb488e3a`、技能删除 `2aafd708f`（placeholder WebP 已落地 `c0ee758e9`）；均按 fork 结构重写，无 cherry-pick。

## 2026-10-23 同步评估（`815e9c20b`..`43f1a5df2`，12 提交）

> 触发：用户「上游有新的提交」。上游 HEAD = **`43f1a5df2`**（`3.1.0-27-g43f1a5df2`，2026-10-22「创作页点顶栏标题重命名会话」）；
> 文档记录的评估点是 10-21 的 `815e9c20b`，故本批 12 提交。
> 取数：`git fetch upstream master`（本机 SSH 推不通、`github.com` 被解析成 fake-ip，fetch 走 HTTPS + 本地代理，见 handoff §2.2）。

### 逐条结论

| 提交 | 内容 | 结论 |
|---|---|---|
| `26454cc4d` | 窗口主题改系统 `Theme.Material`，R8 可裁 MDC 资源 | ✅ **已在 beta.6 吸收**（`themes.xml` 现为 `android:Theme.Material.*`） |
| `80845dd9b` | 全文搜索去 jieba、中文单字 `NEAR` | ✅ **已在 beta.6 吸收**（`buildFtsMatchQuery` + `CJK_NEAR_SLACK`） |
| `d8ba9cf67` | 扫码导入换 CameraX + zxing | ❌ **不适用**：本仓 beta.6 已整体移除扫码/二维码导入，无目标代码 |
| `90e48420f` | 消息索引按会话增删不再扫全表（+ `message_fts_rowid` 映射表、增量索引、搜索 join 会话表、144 行仪器测试；附带走 fork 标题的 `getTitlesOfAssistant`） | ✅ **已吸收**：`67ef193eb`（索引增量 + 建表 + 搜索 join，仪器测试 3 项真机通过）、`1fd089a04`（分叉标题只查标题列）。本仓 `indexConversation` 原来是「DELETE by conversation_id + 整份重分词」，FTS5 UNINDEXED 列不可索引 ⇒ 每次保存扫全表，属真实性能问题 |
| `2b522f990` | `libsimple.so` 换不带 jieba 的版本 | ✅ **已吸收**（`446836328`）：纯二进制替换，`sqlite3_simple_init` 保留、dynsym 0 个 jieba 符号、分词行为不变 ⇒ 已有索引不用重建 |
| `71dd98f88` | 压缩对话框「保留最近 N 条」数字框改步进器 | ✅ **已吸收**（`beccde0ce`）：修「负数显示/清空沿用旧值/小数被忽略」三个输入框坑；图标按项目约定用 Lucide 而非上游 HugeIcons |
| `e3d11e15f` | 构建上传 mapping.txt + keepnames | 🟡 **部分吸收**（`ae6d23f83`）：取 `-keepnames class * extends java.lang.Throwable`（release 日志里异常类名可读）；CI 上传 mapping 不适用（本仓 CI 自动发版仍禁用） |
| `2a0a831e6` | 图片裁剪 uCrop → Compose `ImageCropDialog`（26 文件，约 500 行） | ✅ **已吸收**（`075067850`）：上游实现在其 `ui` 模块、本仓无该模块，故 4 个文件（约 880 行）落在 app 模块 `ui/components/crop/`；`useCropLauncher` 改返回「打开对话框的函数」，保留本仓 `CropOutput`（格式派生扩展名 + 单测）；调用点去掉 HEIF→JPEG 预转换与临时拷贝；删 `ImageUtils` HEIF 两个函数、`libs.ucrop`、manifest `UCropActivity`。图标按项目约定改 Lucide |
| `43f1a5df2` | 创作页点顶栏标题重命名会话 | ✅ **已吸收**（`6a9d5bdec`）：核对后本仓创作页与上游**同代**（`MediaCreationSessionsPage` 仍在，上游在该提交之后才删），按原结构适配：标题胶囊可点、多选/未加载时不可点、空标题显示「新会话」；`RenameSessionDialog` 提到 `MediaCreationCommon` 两页共用 |
| `dbccc68c7` | 大幅缩 APK（30.9→25.8MB）：web-ui 高亮 shiki→highlight.js、Web JWT 自实现、`resources.arsc` locale 过滤、去 kotlin-reflect 工厂表、删 `sqlite-vector` 声明 | ⏸ **P3 暂缓**：横跨 app/web/web-ui，本仓 web-ui 已改造且 `sqlite-vector` 仍被声明；收益大但风险高，须独立立项评估 |
| `070ff683c` | 新增德语 + i18n 工具链 | ❌ **范围外**：本仓三语（en/zh/zh-rTW）策略，加语言是独立决定 |
| `4e99510be` | docs: jetpack compose perf skill | ❌ **价值低**：`.agents/skills` 文档，与功能无关 |

### 台账

- P2 队列：~~`2a0a831e6`、`43f1a5df2`~~ **已清空**（2026-10-23 吸收）
- **P2 已落地**：`f048bed65` 后台生成悬浮窗（`f066e3f64` 迁移 + `19826434a` 功能）；`fcb4bfe4e` Tavily answer 开关亦已落地（`10689d1a5`，2026-10-24 用户指定跟进）
- 低风险小件 **已吸收**：`487e229f7` → `86c158777`；`9dcb4fa44` → `eb52fa82c`
- P3 队列：`dbccc68c7`（体积），需先评估 web-ui 现状与本仓差异
- 遗留小项：上游「各模块去掉 appcompat/material 声明」未取——本仓 `:app:dependencies` 显示
  appcompat 1.7.1 / material 1.14.0 仍由**传递依赖**引入（app 模块 `RabbitLoading` 还直接用
  `AppCompatResources`），单独删声明不改变产物，留待依赖树专项
- 本批吸收后计数：`upstream/master..HEAD` = **1275**、`HEAD..upstream/master` = **372**

### 本轮验证

- `:app:compileDebugKotlin` / `:app:compileDebugAndroidTestKotlin` 通过
- 仪器测试 `MessageFtsManagerTest`（真机 PJX110）：**3/3 通过**（只重写变化消息 / 删会话不影响其他 / 旧库自动补建映射表）
- JVM 单测：app **2275 项 0 失败**、common **96 项 0 失败**
- `:app:assembleRelease`（R8 + lintVital）通过；P1 后 arm64 APK 62,519,976 B，**P2 后 61,331,196 B**
  （相对 beta.7 的 62,547,072 **−1,215,876 B ≈ −1.19MB**，其中 `libucrop.so` 与 uCrop 资源占大头）
- P2 单测：app **2277 项**（+2，含移植的 `ImageCropStateTest`）0 失败
- 真机 UI 冒烟（debug 包，PJX110）：**裁剪对话框**（选图 → 弹窗渲染 → 旋转 → 确认 ⇒ 附件为 `crop_output_*.jpg`）、
  **创作页标题重命名**（点标题 → 弹窗 → 改名为 `smoketest` → 顶栏更新）、
  **压缩对话框步进器**（`− 0 +` 渲染、减号 0 时禁用、连点 + 到 5、再点 − 到 4 且减号恢复可用）均通过，无崩溃日志。
  冒烟时临时把 debug 包「跳过图片编辑」关掉以走到裁剪分支（debug 数据与 release 隔离，不影响发布包）

## 2026-10-23 晚追加评估（`43f1a5df2`..`e48db7bc7`，8 提交）

> 触发：用户「上游有新的提交，评估一下」。取数：`git -c http.proxy=http://127.0.0.1:7890` +
> `GIT_SSL_BACKEND=openssl` 重试后 fetch 成功（schannel 直连间歇 handshake 失败；全局 `http.proxy` 仍在但默认后端会失败）。
> 上游 HEAD `e48db7bc7`（2026-10-23 18:52）。本仓 `upstream/master..HEAD` = **1292**、`HEAD..upstream/master` = **380**。
> **真新 2 条**（`f048bed65`/`e48db7bc7`）；`43f1a5df2` 之后另有 6 条此前已 fetch 但未入库，一并补记录。

| 上游提交 | 内容 | 结论 |
|---|---|---|
| `9dcb4fa44` | 模型匹配：不再把参数量当版本号；token 序列跳过紧跟 b/k 的数字（`8b`/`a32b`/`32k` 不再误判模型能力），补 `QWEN_3_VL`，补单测（3 文件 +35/−8） | ✅ **已吸收（`eb52fa82c`）**：保留本仓注册表条目，跳过参数量/上下文长度数字，新增 `QWEN_3_VL` 并单次分词；移植上游回归测试 |
| `41ce12f66` | 模型能力识别改用 [models.dev](https://models.dev) 数据：新增 `ModelsDevCatalog`、1.5MB `assets/models_dev.json`、后台更新器 + DI + 测试（9 文件 +576/−25） | ✅ **已吸收（2026-11-01，fork `b9a95f0d4`）**：按上游语义做 catalog 优先 + 注册表兜底（覆盖差异已逐条核对，见文末 2026-11-01 一节）；另补上上游没接的 `contextLength` 消费；内置快照按当日 api.json 重生成（1,573,408 B，gzip≈95 KB），工具脚本改 Node 可跑 |
| `fcb4bfe4e` | Tavily 可关闭「生成答案」；各搜索服务 query 参数描述补全（21 文件 +48/−20，多为注释/文案） | ✅ **已吸收（`10689d1a5`，2026-10-24 用户指定）**：服务层直套 + 设置页手改，细节见「2026-10-24 Tavily answer 开关落地」一节 |
| `2b4694ba7` | 悬浮窗不再操作已 `cancel` 的 `FxControl`（1 文件 +9/−6） | ✅ **已随 `f066e3f64` 吸收**：FloatingX 2.3.7 迁移到 3.0 后 `FxState.CANCELLED` 守卫成为本仓 API 语义的一部分，迁移提交已带该修复（下节评估时为 2.3.7，结论「不适用」已被迁移取代） |
| `487e229f7` | `ask_user` 工具名抽成公共常量（2 文件 +4/−3） | ✅ **已吸收（`86c158777`）**：工具定义与消息 UI 共用 `ASK_USER_TOOL_NAME`，不改变工具名、schema 或行为；仅完成该前置，不引入 `f048bed65` |
| `5dd7b764c` | 抽出应用 logo 绘制/变形轮廓 `AppLogo.kt`（2 文件 +108/−79） | ❌ **不跟**：纯 UI 重构，本仓 About 页 logo 绘制与上游不同，无行为/体积收益 |
| `f048bed65` | **后台生成悬浮窗**：切后台后气泡/面板显示本轮回复进度，可审批工具、快速回复；默认关，通知设置里开启 + 悬浮窗权限（28 文件 +1457/−84） | ✅ **已吸收**：前置迁移 `f066e3f64` + 功能 `19826434a`，含本仓子代理独立审批与生命周期修复，验证/差异见本节末尾；下节保留原始评估 |
| `e48db7bc7` | 记忆编辑页允许「删小后仍超限」的文件保存（1 文件 +4/−1） | ❌ **不适用**：修的是上游文件式记忆 `MemoryFilePage`（`c9a159a5c` 方向，本仓明确不跟）；本仓记忆是 DB 实体（`MemoryRepository` 有 200 条上限、无 48KB 文件上限），无对应页面/限制 |

### `f048bed65` 后台生成悬浮窗：落地条件与风险

**上游实现**：`GenerationPhase`（34）+ `ChatFloatingTracker`（128）+ `ChatFloatingWindows`（260，FloatingX 双窗口）
+ `ChatFloatingContent`（494，气泡/面板 UI）+ 测试 191 行；改 `ChatService`/`ConversationSession`（本轮回复 id 与开始时间）
/`ChatNotificationManager`（复用 `GenerationPhase`）/`RouteActivity`（`conversationIntent`）/`AppModule`/通知设置页/18 条文案。

**前置（本仓缺）**：
1. **floatingx 2.3.7 → 3.0.0**：上游 `d6ba728ed`（2026-09-13「更新依赖项」）已迁移，本仓未跟。需改
   `libs.versions.toml`、`common/build.gradle.kts`（`floatingx` → `floatingx-app` + `floatingx-system`）并重写
   `ui/components/ui/FloatingWindow.kt`（`appHost`/`anchor`/`compose`/`FxControl`；带 `FxState.CANCELLED` 守卫）。
   该组件目前只服务 **TTS 朗读悬浮窗**（含本仓自加的 `Settings.canDrawOverlays` 静默降级），升级后必须真机回归 TTS。
2. ~~`487e229f7`（`ASK_USER_TOOL_NAME` 公共常量）~~：已由 `86c158777` 完成。
3. 本仓没有 `ConversationSessionManager` / `ChatGenerationForegroundService` / `ui/floating`；`ChatService` 把会话管理内聚在
   自身（`sessions`、`handleMessageComplete`、`sendQueuedMessage`），需把上游的 reply-id/开始时间追踪手工接进
   `ConversationSession`（加两个 `MutableStateFlow`）与 `ChatService`（发送/重生成/流式回填三处清空/赋值）。
4. 设置字段落在 `PreferencesStore.DisplaySetting`（`Settings.kt` 在上游、本仓无该文件）；通知设置页结构不同（本仓更简单，
   加开关 + 权限入口即可），文案只补 **3 个 locale**（en/zh/zh-rTW，上游 9 个）；`Conversation.pendingToolCalls` 需补。

**可直接复用**：`ChatService` 已具备 `getConversationJobs` / `addConversationReference` / `removeConversationReference` /
`getGenerationJobStateFlow` / `errors` / `handleToolApproval` / `resumeMessageQueue` / `getMessageQueueFlow` / `getProcessingStatusFlow`；
`ChatError(conversationId, timestamp)`、`MessageQueueState(messages, paused)`、`ContainedLoadingIndicator`、HugeIcons 均在；
`SYSTEM_ALERT_WINDOW` 已在 manifest，TTS 悬浮窗已有权限降级先例。

**风险**：① floatingx 3.0 升级牵动 TTS 悬浮窗与窗口权限处理（3.0 用 `FxPermission`，本仓现在是手写判断）；
② `ChatFloatingContent` 用 `Modifier.dropShadow`，本仓 Compose BOM **2026.06.01**（上游 2026.09.00）需确认 API 可用，
否则要退 `shadow`/自绘；③ 系统级窗口的 IME（面板输入框要能获焦）、`onBackPressed`、安全区与后台启动 Activity 需真机验证；
④ `ChatFloatingWindows` 在 `createdAtStart` 注册、进程启动即监听前后台，需确认不拖慢冷启动（默认开关关闭时不建窗口）。

**建议**：若要做，拆两步——先单独提交 floatingx 3.0 迁移（只改 `FloatingWindow.kt` + 依赖，回归 TTS 悬浮窗），
再落 `f048bed65` 的悬浮窗功能（含 3 个 locale 文案与单测）；不建议与逐条小修混在同一批。

### 低风险小件落地（2026-10-23）

用户限定仅吸收 `487e229f7` + `9dcb4fa44`，分别提交为 `86c158777` / `eb52fa82c`。
未引入 floatingx 升级、后台悬浮窗、models.dev 或 Tavily 变更。

- 共享常量仅改工具定义和消息 UI，不改工具名、参数或返回格式；保留既有序列化标识与其他模块逻辑。
- 模型匹配保留本仓自有注册条目与上下文长度元数据，新增回归断言覆盖 `qwen3-8b`、`qwen3-30b-a3b`、
  `qwen2.5-3b-instruct` 不误判，并保证 `qwen3-vl-8b-instruct` 与 `qwen3.8-plus` 仍有图片输入能力。
- 验证：`:ai:testDebugUnitTest` **312 项，0 失败/错误/跳过**；`:app:testDebugUnitTest` **2275 项，0 失败/错误/跳过**；
  `:app:compileDebugKotlin` 通过；`git diff --check` 通过。未另行打包或安装真机。

### 后台生成悬浮窗两步落地（2026-10-23）

用户继续授权完整功能，已分两步本地提交：

1. `f066e3f64`：FloatingX **2.3.7 → 3.0.0**，取 `d6ba728ed` 相关依赖/API 迁移及 `2b4694ba7` cancelled-control 守卫，
   保留 TTS 无权限静默降级、rememberUpdatedState 内容刷新；新增宿主真机回归测试。
2. `19826434a`：适配 `f048bed65`，新增后台气泡/面板、正文/思考安全预览、普通工具审批、子代理独立审批、
   快速回复排队、暂停队列恢复、停止整轮及打开会话。设置默认关闭，英/简/繁各补 18 条文案。
   从 `5dd7b764c` 仅取新 AppLogo 绘制组件作为功能依赖，不改 About 页；不引入 models.dev/Tavily 等其它功能。

**本仓特有适配与修复**：
- 子代理队列 Request 透传 parentConversationId，浮窗严格按父会话隔离，独立回调绝不进入普通 handleToolApproval。
  snapshot 身份在 Queue 同步 resolve 中原子校验；每次登记有独立 registrationId，避免 StateFlow 等值合并导致旧卡片仍有效。
- 普通 pending 即使没有 Job 也可作为浮窗候选、可停止整轮；发送仍走 sendMessage 队列，保留原有取消/后台任务归属/落库契约。
- Tracker 跟踪 turnRevision，关闭后同轮不重弹、队列紧接下一轮仍能重现；权限 AppOps 变化进入可见性门控，撤销权限释放窗口及会话引用。
- session 在插入 map 后再发布版本，避免后台新会话 watcher 漏订阅；回复按 id 跨历史节点/分支定位，准备失败不显示旧回复。
- 本仓无上游通用 Markdown 模块，使用 MarkdownBlock 的 streaming 安全预览路径（完成后仍保持该路径），
  避免系统窗口缺 ActivityResultRegistry、表格/链接启动 Activity 的风险。表格/链接完整交互请打开主会话。

**验证**：
- app JVM 单测 **2314 项，0 失败/错误/跳过**（原 2275，新增 39）。
- 真机 PJX110 / Android 15：**4 项仪器测试，0 失败**：TTS 共用宿主授权显示/更新/隐藏重显/销毁；拒绝权限不建窗；
  FloatingX systemHost 显示/隐藏重显/取消；面板含表格/链接/代码安全预览且子审批不触发普通审批回调。
- Debug 编译/打包与 Release assemble（含 R8、lintVital）通过；git diff --check 通过。
- 仪器测试已安装 debug 包；未改用户默认设置。未使用真实模型完成端到端生成/多工具审批续跑、软键盘与厂商后台策略的完整人工验收，
  不将组件仪器测试等同于这些链路全部实测。未推送。

## 2026-10-24 master 跟进：移植 `chore/remove-tikz` 吸收成果 + 两条构建小件

> 背景：分叉分支 `chore/remove-tikz`（基于 master `9d749241e`）已吸收上游 10-23 批共 10 提交，但为吸收
> `815e9c20b`（纯 Kotlin PDF 提取）**移除了 TikZ 渲染**（TikZ 的 mupdf SVG 桥依赖 libmupdf）。
> 用户要求 **master 保留 TikZ**，故只移植「除 TikZ 相关外的对应部分」到 master，分支自身保留不动。

### 移植清单（`git cherry-pick`，分支 → master 哈希重映射）

| 分支提交 | master 提交 | 内容 |
|---|---|---|
| `bcf4f57a9` | `86c158777` | ask_user 工具名公共常量（上游 `487e229f7`） |
| `11af7bfbc` | `eb52fa82c` | 模型匹配跳过参数量数字 + `QWEN_3_VL`（上游 `9dcb4fa44`） |
| `31d055ddd` | `f066e3f64` | FloatingX 2.3.7 → 3.0.0 迁移（含上游 `2b4694ba7` cancelled-control 守卫） |
| `1700bad2a` | `19826434a` | 后台生成悬浮窗（上游 `f048bed65`，含子代理独立审批路由） |
| `a23842370` | `31241ece1` | FGS 通知显式启动 Intent 防崩溃（分支后续修复） |
| `f2f60ba3d` | `69a89b09a` | 悬浮面板缩放并持久化尺寸（分支后续） |
| `9fd0aedc8` | `fdd7f5a07` | 标题栏拖动悬浮面板（分支后续） |
| `c8a2e65b1` | `8d478a5da` | 旧版悬浮几何 + 八向缩放（分支后续） |
| `8e3ac9607` | `98e287e26` | 拖拽改用事件时刻原始坐标（分支后续） |
| `419b16f3e` | `f88ac3cbe` | **SubagentRunner 裸 runJob 补 complete，修「正在生成」卡死**（分支后续） |
| `7616b5afa` / `3fe9b00a3` / `a59a84deb` | `965e260f7` / `a5dac9384` / `aca895d8a` | 三份 docs（评估 + 落地记录），哈希已按上表重映射 |

全部 cherry-pick **零冲突**（分支基于 master HEAD，且排除项与移植项文件不相交）。

### 排除项（master 有意不带）

| 分支提交 | 内容 | 不带原因 |
|---|---|---|
| `5ff862a91` | 移除 TikZ 渲染 | **用户要求 master 保留 TikZ**（*2026-12-26 包 5 / T1 起改由交互式 HTML/SVG 卡片承接 TikZ 场景，仅保留历史缓存 SVG 与源码卡只读兜底，见 #2475*） |
| `21e98e2ee` / `8242de7bc` | 纯 Kotlin PDF 提取（上游 `815e9c20b`） | 上游用它替换 mupdf 是为了整体删掉 libmupdf；master 的 TikZ SVG 桥需要 mupdf 存活，二者绑定，**维持 10-21 评估「不跟」**（*2026-12-26 T1 后 TikZ 桥已删，`libmupdf_java.so` 仍供 `:document` PDF 解析使用，本项判决不因此重开*） |
| `72cd7d210` | applicationId 改 `app.androidrik.neomix` | 仅为分支构建与 master **共存**（避免覆盖安装），master 本身就是目标包名 |
| `7fb7f52a1` | 临时诊断代码 | 前一提交（runJob 修复）的过程性文件存档，非发布内容 |

### 直接吸收（分支未含的本批上游提交）

- **`f267e8478` JLatexMath keep 收窄**：整库 `-keep org.scilab.forge.jlatexmath.**` 改为只 keep 按类名反射查找的
  `NewCommandMacro` 与希腊/西里尔字母表注册类。本仓 jlatexmath 同为 **1.5**（`com.github.rikkahub.jlatexmath-android`），
  TikZ 走 mupdf 不经 jlatexmath，与上游使用面一致，可直套。R8 裁剪后 dex 预计减约 50KB（上游数据 160KB→110KB），本仓未单独复测。
- **`537f3b0ed` Gradle daemon 8g + `org.gradle.parallel=true`**：本仓原值与上游改前一致（4096m / 注释未开）；
  CI `daily-build.yml` 跑 `ubuntu-latest` 与上游相同，无内存风险。

### 验证

- `:app:compileDebugKotlin` 通过；`:ai:testDebugUnitTest` **312 项、`:app:testDebugUnitTest` 2371 项，0 失败/错误/跳过**；
  `git diff --check` 通过。悬浮窗/TTS 真机回归（PJX110 4 项仪器测试）已在分支完成且本轮代码未再改动，master 不重复。
- 环境注意：本地未跟踪的 `app/google-services.json` 是在 remove-tikz 分支按 `app.androidrik.neomix` 生成的，
  切回 master 后 `processDebugGoogleServices` 找不到 `app.androidrik.rikkahub(.debug)` client；已把其中两个
  `package_name` 改回 master 包名（其余字段未动）。下次在分支构建需再改回，或两包名都在 Firebase 项目注册。
- 未推送。本批落定后 `upstream/master..HEAD` = **1302**、`HEAD..upstream/master` = **382**（其中 10-23 批仅剩
  本批仅剩 `41ce12f66` 一条候选与 `e48db7bc7`/`5dd7b764c` 等结论性不做；`fcb4bfe4e` 已于同日吸收）。


## 2026-10-24 Tavily answer 开关落地（`fcb4bfe4e`）

> 用户在 beta.9 发布后指定「跟进这个」。上游改动两部分：Tavily `include_answer` 写死 `advanced` 改为可配；
> 各服务 query 参数描述从 `"search keyword"` 换成共享 `SEARCH_QUERY_DESCRIPTION`（关键词而非整句、
> 按最佳资料语言检索、专有名词与报错保留原文）。

**服务层（`search` 模块，直套）**：
- `SearchService.kt`：新增 `internal const val SEARCH_QUERY_DESCRIPTION`（文案与上游逐字一致）；
  `TavilyOptions` 加 `includeAnswer: Boolean = true`（默认开 = 旧行为；旧配置 JSON 缺字段反序列化回默认，无须迁移）。
- `TavilySearchService.kt`：`include_answer` 按 `includeAnswer` 发 `"advanced"` 或 `false`；query 描述换共享常量。
- 15 个服务 `put("description", "search keyword")` 直替；**DeepSeek 手工合并**——本仓描述与上游文本不同
  （本仓 `site:`/`-site:`/`lang:` 等操作符说明 + "passed through as-is"），改为共享描述后接本仓操作符半句，语义不变。
- **Grok 不改**（上游同判：其 query 是自然语言问句）；本仓本就无 Firecrawl/RikkaHub 两个上游服务，不涉及。

**设置页（手改，页面分叉大）**：`TavilyOptions` 深度分段控件后加 `FormItem` 开关
（`search_detail_include_answer` + `_description`，en/zh/zh-rTW 三语）。注意点：本仓页面里 **LinkUp 也有
一样的 depth 分段控件**，替换时用函数级锚点定位，避免改错到 LinkUp。

**验证**：`:search:compileDebugKotlin` / `:app:compileDebugKotlin` 通过；`:search:testDebugUnitTest`
**31 项，0 失败/错误/跳过**（含 DeepSeekSearchServiceTest 14 / SearchOptionsEqualityTest 3）。
未发版：随下一个 beta 生效。未推送。

## 2026-10-24 批量评估（`395a0ee03`..`db4982283`，4 提交）

> 上游 16:06–16:52 连发四条。fetch 后 `upstream/master` = `db4982283`。

| 上游 | 内容 | 判定 |
|---|---|---|
| `c2a64ff4` | refactor: 抽出公共 SwipeToDelete 组件（收藏/历史/翻译历史三处复用；历史页改为 settledValue 后才删；a11y 描述统一 R.string.delete） | **不跟**（见下） |
| `4af510624` | fix(nav): 同一帧连按返回把导航栈弹空闪退（onBack 加 `size > 1`） | **已有等价防线，不跟** |
| `395a0ee03` | fix(model-list): 收藏模型拖动排序来回抽搐（#2229） | **已移植（适配版）**；2026-10-31 追记：同病灶全仓排查再修 10 处（助手列表/标签行、提示词预设×4、提供商列表/模型列表/API keys、搜索服务、媒体、TTS/ASR），通用化为 `DragOrderState`（fork `32b783c03`）；EditConversationOrderList（本地列表）与 AssistantPromptPage（onSettle 松手一次）无此问题 |
| `db4982283` | fix(tts): 朗读把 HTML 标签读出（#2222），stripMarkdown 改走渲染解析器 | **不可移植，本仓已有替代方案**（见下） |

**`4af510624` 不跟的理由**：本仓 `9cb72482f` 已修同一崩溃（真机 IllegalArgumentException + 崩溃循环），
且方案更强——`RouteActivity.kt` 的 onBack 是 `if (backStack.size > 1) removeLastOrNull() else finish()`，
另配 `rememberNavBackStack` 处的第一道防线。上游仅补了 `size > 1` 半句。

**`c2a64ff4` 不跟的理由**：纯重构，但其宿主页面（收藏/历史左滑删除）本仓已大改——显式删除按钮 +
VM 持有 pendingUndo 队列（防 snackbar 抢占），直套/手移都要重写整套交互，收益仅是去重代码。
历史页「滑动 settled 后才触发删除」这一点本仓交互已不同（显式按钮 + 撤销），无对应需求。

**`395a0ee03` 移植（手改适配）**：本仓 `ModelList.kt` 与上游改前逐字同构（下标偏移 + 每次移动直写设置），
同 bug 在。适配四处：`draggingFavoriteOrder` 本地顺序 state → `favoriteModels` 优先读它；
reorder 回调弃用下标偏移、按 `"favorite:$it"` key 找位置（本仓 key 构造与上游一致）；
`onDragStopped` 原本只做震动，现补写回设置 + 按 `===` 撤本地顺序。Uuid 为 `kotlin.uuid.Uuid`，类型直配。

**`db4982283` 不可移植**：上游 stripMarkdown 改为复用 `parseMarkdown`（自定义 `MarkdownBlock/MarkdownInline`
AST），该解析器来自 `c04365d6f`「渲染收敛到 ui 模块」大重构——本仓仍是 intellij-markdown 的 `ASTNode`
（`ui/components/richtext/Markdown.kt`），落后 391 提交中未吸收，cherry-pick 无宿主。
本仓 #2222 已有自己的方案（`MarkdownUtils.kt` 已知标签白名单剥 HTML + 7 种实体解码 + 单测 6 项），
主体覆盖相当；残余差异两条，均记录待议：
1. **双重清洗**：上游顺带修了 VoiceMode 在 `tts.speak()` 外先 strip 一次的问题（解码出的 `&lt;b&gt;`
   二次清洗时被当真标签删掉）。本仓 `VoiceMode.kt:95` 仍先 strip 再 speak（`TTS.kt:146` 内部再 strip），
   白名单方案下同样存在该二次清洗丢字风险（仅当正文含命名实体且解码后恰好是已知标签名）。
2. **`TTSProvider.promptGuidance`**：上游把「标记优先用方括号/尖括号」改为「优先用方括号」
   （尖括号会被 strip 删）。本仓 `speech/.../TTSProvider.kt:23` 仍是旧文案；白名单只删已知标签名，
   自定义尖括号标记大多存活，风险低于上游，故未急改。

**验证**：`:app:compileDebugKotlin` 通过。未推送。

## 2026-10-24 晚追加评估（`db4982283`..`ad2c4430d`，3 提交）

> fetch 后 `upstream/master` = `ad2c4430d`（上游已 bump 3.1.1）。

| 上游 | 内容 | 判定 |
|---|---|---|
| `ad2c4430d` | chore: bump 3.1.1 | 不适用（版本线独立） |
| `72d419171` | feat(memory): 新增记忆整理模型设置（#2243） | **模型选择部分本仓早已有；仅「整理单独配推理强度」是增量**，待用户定夺 |
| `b68760d92` | refactor(media): 媒体提供商配置改独立详情页 | **不跟**（纯重构） |

**`72d419171` 细看**：上游的「整理模型选择 + 快速模型/对话模型回落链」本仓记忆体系
（自建做梦模型）早已实现（`MemoryConsolidator.kt:105` memoryConsolidationModelId→fastModelId→
chatModelId,比上游还多了「要求支持工具调用」校验语义）。增量仅两点:①给整理模型单独配
推理强度（清除后跟随）——本仓整理用临时 Assistant profile,reasoningLevel 恒为默认 AUTO,
后台整理无法控制强度;②上游 ModelField 加 placeholder/清除按钮（UI 小件）。移植成本低
（Settings 一字段 + profile 一行 + 设置页一控件）,价值中低（后台整理烧 token 的强度控制）。

**`b68760d92` 不跟**：纯页面重构（编辑面板→详情页+双分页+草稿保存）。本仓媒体配置页已
分叉（9d749241e 接入聊天提供商导入）,移植=重写页面,无用户可感收益。

**验证**：本轮无代码改动。

## 2026-10-25 issue 扫描（#2244–#2253，自上次评估后新增）+ 两项修复

上次评估截至 2026-10-24 晚（台账最远 #2243），本轮新增 issue：#2244–#2253。

| Issue | 内容 | 判定 |
|---|---|---|
| #2244 | search_web 描述声明不存在的参数（closed） | **修复（本仓同款）** |
| #2245 | 余额在逗号小数 locale 下报错/为空（open） | **修复（本仓同款）** |
| #2246 | 工具确认拒绝后对话卡在输出状态（open） | 待议——落在本仓不完整失败/净化设计地界，与生成卡死同类状态机问题，建议复现后纳入净化测试清单 |
| #2252 | HTML/SVG 预览返回后卡死崩溃（open，v3.1.1 仍复现，系 #2227 未真修） | 观察——本仓亦有 HTML 预览，待上游动作 |
| #2253 | 切换模型后思考链渲染出错且疑似污染对话存档（open） | 待议——本仓渲染层已分叉，需单独判断是否同构 |
| #2247/#2248/#2249/#2250/#2251/#2242 | UX/功能诉求 | 不适用（宿主页面已分叉或自建） |

**#2245 修复**（3 处，同根因：`"%.2f".format` 用默认 locale）：
`common/http/JsonExpression.kt:367` 数字摄取行（波兰语下产出 `"5,00"`，`toDouble` 回读抛
NumberFormatException → `evaluateJsonExpr` 整体吞成空串，余额显示失败）；`OpenAIProvider.getBalance`
单/多接口两处显示格式化（`ai/provider/providers/OpenAIProvider.kt`）。统一改 `Locale.ROOT`。
单测：`JsonExpressionTest` 新增 pl-PL 默认 locale 回归用例。

**#2244 修复**（与上游修法不同）：上游 closed 但本仓情况不同——本仓 `scrape_web` 是真注册的
（`SearchTools.kt`），谎言只在于：①publication-date/domain 过滤仅 Exa 实现（schema 里有
`startPublishedDate/includeDomains` 等），其余服务声明了不存在的参数；②不支持抓取的服务上
scrape_web 提示落空。改法：`searchWebDescription()` 按当前服务真实能力动态拼装这两段
（schema keys 探测 PublishedDate/Domains + scrapingParameters 判空），其余文案不动。

**验证**：`:common:testDebugUnitTest`（JsonExpressionTest 5 用例）、`:ai:compileDebugKotlin`、
`:app:compileDebugKotlin` 通过。未推送。

## 2026-10-26 issue 扫描（#2254–#2259，自上次扫描后新增）

上次扫描截至 #2253（2026-10-25）。本轮新增 6 个，全部 open；此前待议/观察的 #2246（确认拒绝后卡输出状态）、#2252（HTML/SVG 预览返回卡死）、#2253（切模型思考链渲染出错）仍 open，上游无动作，继续观察。

| Issue | 内容 | 判定 |
|---|---|---|
| #2254 | feat: 备份加密（open） | **记账**——与本轮 §四.8 D 批次（manifest/预览/安全备份）同域：若立项，加密应加在 manifest 之上（对 db/settings 条目 AES-GCM、密钥进 Keystore、manifest 记密文条目哈希），排在 manifest+预览落地后另议，不并入本批 |
| #2255 | feat: 选中文字后直接引用并提问（open） | **已有**——fork 已接 `ACTION_PROCESS_TEXT → Screen.ShareHandler`（`RouteActivity.kt:284`，划词进分享处理页） |
| #2256 | 图片再次点开的预览选项中加图片编辑（open） | 不适用——上游产品面（画板/编辑器 fork 未跟） |
| #2257 | feat: Minimax 语音识别供应商（open） | 可选记账——fork speech 模块 ASR 供应商列表独立维护，有用户需求再加 |
| #2258 | bug: 压缩对话功能在矮屏中被挤没（open） | **不适用（入口布局已分叉）**——fork 压缩入口在容量面板 + 菜单（`ChatPage.kt:420`/`721`），非上游输入区布局，无同款挤压路径；上游修复后可看一眼其矮屏适配手法 |
| #2259 | feat: 图片分享聊天加自定义模型名/字体（open） | 不跟进——fork 图片导出为 PNG 分页形态（`ExportHooks`），模型名/字体定制属上游产品诉求 |

本轮无代码改动。

## 2026-10-26 追记：工具步骤耗时/用量统计三件吸收（本仓 `79b73101d`，上游 `8bb488e3a`+`e7f2c04f7`+`660b5d65f`）

> 10-21 评估时 `8bb488e3a` 列 P2 排队（见「2026-10-21」批次表），`e7f2c04f7`/`660b5d65f` 因宿主是上游
> `ai/AgentLoop` 判不跟；本批三件一并按 fork 自研循环（`data/ai/GenerationHandler.kt`）重写吸收，销 P2 账。

| 上游 | 内容 | 本仓落地（`79b73101d`） |
|---|---|---|
| `8bb488e3a` | Tool part `startedAt/finishedAt`，步骤行右侧执行耗时（执行中实时计时） | 同构落地：`UIMessagePart.Tool` 加可空时间戳（旧 JSON 兼容免迁移）；执行窗口不含审批等待；`ChatMessageTools` 步骤行显示、执行中 200ms 刷新 |
| `e7f2c04f7` | 修多轮工具调用 token 统计被最后一步覆盖、TPS 计入工具执行与审批等待 | 本仓病灶不同构（**每步新起一条 assistant 消息**，A1 审计结论），分母天然只含本步生成，无需 `generationMillis`；本仓吸收的是 `stepCount` 计数（runLoop 实际 LLM 请求数，置于各 break 之前防 off-by-one） |
| `660b5d65f` | 消息统计行显步数/速度/最后请求上下文占用（`lastUsage`+`stepCount` 替换 `contextTokens`） | 吸收步数徽标（>1 时显示）+ 生成中实时 tok/s（500ms 滚动，usage 空时估算、到达切真值）；未跟 `lastUsage` 替换 `contextTokens`（本仓统计行结构已分叉） |

**验证**：单测 5 项（序列化兼容/merge 保留/stepCount 缺省），全量 2461 项 0 失败；真机验收待做。

## 2026-10-31 同步评估（`ad2c4430d`..`a5db9c9b7`，10 提交）+ issue 扫描（#2260–#2275）

> fetch 后 `upstream/master` = `a5db9c9b7`（2026-10-29），上游已发 `3.1.1`；另现新分支 `feat/background-shell`
> （2 条未合入提交，见文末）。本批只评 10-24 晚评估点（`ad2c4430d`）之后的真增量。

| 上游 | 内容 | 判定 |
|---|---|---|
| `281c9525a` | fix(chat): 停止后立即发送的消息卡在暂停队列（onGenerationFinished 对 CancellationException 不再 pause） | **待核（P2）——本仓 `ChatService.kt:607` 同为 `if (cause != null) pause()` 无 CancellationException 豁免，疑同款在；但本仓 MessageQueue/停止链路已大改（GenerationHandler 自研循环），需先复现/确认停止路径确实走这条回调再移植** |
| `fa5d5f3f6` | build: `org.gradle.tooling.parallel=true`（IDE 同步并行） | **已吸收（第二批）**（一行 gradle.properties） |
| `20c24e7d3` | chore: update deps（11 项） | **已吸收 10 项（第二批）**：material3 **alpha25→beta02**（跨越大，随迁两处 API 破坏：Slider 改 `SliderState` 重载——`ReasoningPicker.kt` 按上游模式移植、`ExposedDropdownMenu` 变顶层函数需显式 import——`Select.kt`/`TranslatorPage.kt` 补 import）、datastore 1.3.0、serialization-json 1.12.0、bouncycastle 1.86、jsch 2.28.8、apache-sshd 2.20.0、diffutils 4.18、jmdns 3.6.4、metadataExtractor 2.22.0、ink alpha10；**firebase-bom 不适用（本仓已无此依赖）** |
| `eb530b0ff` | fix(markdown): 公式里 `<` 被当 HTML 标签（#2240/#2224）+ JLatexMath 不认 `\\[4pt]` 行距 | **LatexText 部分已吸收（第二批）**：`lineBreakSpacingRegex` 落进本仓 `LatexText.kt` processLatex；markdown `<` 部分不适用（宿主是上游新 MarkdownParser，本仓 GFMFlavourDescriptor 解析路径不同，同款低风险待真机验证 `x<y && y>0`） |
| `102be19d3` | refactor(chat): 联网搜索入口移到加号 sheet | **不跟**（输入区布局已分叉，方向自定） |
| `c2a64ff4b` | refactor(ui): 抽公共 SwipeToDelete（= 前批 `c2a64ff4` 的延续批注） | 不跟（前批已结） |
| `4af510624` | fix(nav): 同帧连按返回弹空栈 | 已等价（10-24 批已结） |
| `395a0ee03` | fix(model-list): 拖动排序抽搐 | 已移植（10-24 批已结） |
| `db4982283` | fix(tts): 朗读 HTML 标签 | 已有替代方案（10-24 批已结） |
| `b68760d92` | refactor(media): 媒体配置独立详情页 | 不跟（10-24 晚批已结） |
| `72d419171` | feat(memory): 记忆整理模型设置 | 待用户定夺（10-24 晚批已结：增量仅「整理单独配推理强度」+ placeholder 小件） |
| `ad2c4430d` | chore: bump 3.1.1 | 不适用 |
| `2c4d1979c` | fix(quota): 非英文系统余额报数字格式错误（#2245） | **已等价，不跟**——本仓 10-25 修 #2245 时已全链 `Locale.ROOT`（`JsonExpression.kt:368` 数字摄取 + `OpenAIProvider` 单/多接口两处显示格式化），与上游同根因同修法；上游另做的「读值阶段不舍入、显示时 Double 解析」属精度优化，本仓保留读值舍入但解析已安全，可忽略 |
| `a7d1e6efb` | docs: README 图标 512x512 | 不适用 |
| `24a742270` | refactor(markdown): 迁移 BetterText，保留选择/折叠 | ✅ **已迁移（fork，2026-11-03）**——用户拍板：接受 BetterText + 统一选择容器、保留 TikZ。落地面：BetterText v0.1.3（text/markdown/latex/highlight）替换旧 Compose `Text`+`InlineTextContent` 链；`MarkdownBlock` 重写（`LatexInline`/`LatexBlock`、citation `ComposableInline`、表格/details、TikZ 继续 `TikzJax`），消息/推理选择改 `SelectableContent`，代码块逐行 BetterText；删除 `Markdown.kt`/`MarkdownNew.kt`/`SimpleHtmlBlock.kt`/`MarkdownStreaming.kt`/`LatexText.kt`/`MathBlock.kt`、jlatexmath 与旧 `:highlight` 模块；导出 HTML 的 `generateMarkdownHtml` 抽到 `MarkdownHtml.kt` 保留。验证：编译 ✅ · `:app:testDebugUnitTest` ✅ · debug 装机渲染/选择已验（Debug Mode 样例保留） |
| `e0914b20f` | feat(markdown): 颜色代码前显示色块 | **不跟（P3 观望）**——宿主为上游新 Markdown.kt 渲染管线（+83 行 ANSI 解析+色块 InlineText）；有需求时可移植到本仓 MarkdownNew |
| `a1c61c3cb` | chore(baselineprofile): 移除 Markdown 性能对比基准 | **不适用**——本仓 `app/baselineprofile` 只有 BaselineProfileGenerator + StartupBenchmarks，从未引入 MarkdownBenchmarks/MockOpenAIServer，无可删项 |
| `79f4b6fb2` | fix(export): 部分 ROM SAF 导出闪退（#2263/#2264，openOutputStream 抛 FileNotFoundException 未捕获） | **已吸收（fork `beb6fb1fb`，2026-10-31）**——本仓同款两处：`ui/components/message/ChatMessageEditedFiles.kt`（开流移 IO 协程 + runCatching）+ `data/export/ExportHooks.kt` writeToUri（补 runCatching） |
| `1575d179d` | fix(openai): 中转返回空 role 解析崩溃（#2266） | **已吸收（fork `beb6fb1fb`，2026-10-31）**——`MessageRole.fromValueOrNull` 宽松匹配 + 回退 ASSISTANT；parseMessage 改 `jsonPrimitiveOrNull`；`ChatCompletionsAPIResponseParseTest` 补 3 条回归用例（空/未知/缺失 role） |
| `50bb57857` | fix(message): 折叠思考链保持待审批工具可见（#2246） | **已等价，不跟**——本仓自研折叠「决策 8」更强：`forceExpand = hasPendingStep` 且待审批时整链不折（`ChatMessageCot.kt:215-225`），上游只保证尾部 N 步可见 |
| `a046505a6` | fix(chat): 加号面板主页面支持滚动（#2258） | **已吸收（2026-10-31 第二批）**——本仓 `FilesPicker.kt` 主面板 Column 加 `verticalScroll`（本仓面板结构已分叉但同款挤压路径）；与 10-26 #2258「不适用」判定不冲突：那条指压缩入口布局不同，此条是面板本体滚动 |
| `a5db9c9b7` | feat(search): Tinyfish 可选 purpose 参数（#2261） | **吸收候选 P2**——本仓 `TinyfishSearchService.kt` 无 purpose，16 行直套（schema 字段 + URL 参数拼接） |
| （盘点） | haze **2.0.0-alpha05 → 2.0.1**（上游已在正式版） | **吸收候选 P2**（2026-10-31 液态玻璃对比时发现，详见 [`references/other-projects/bilipai.md`](../references/other-projects/bilipai.md)）——本仓 `HazeInput.Sources`/`HazeBlurStyle.Material3` 即 2.0.x 形态，预期平滑；**artifact 改名 `haze-blur-material3` → `haze-blur-materials`**；升完 `hazeGlass` 可用、上游玻璃相关提交才可能直套；可与门控层（bilipai.md 落地清单 #2）同批 |

**分支 `feat/background-shell`（未合入 master，记账观察）**：
- `8a472304b` feat(workspace): shell 支持后台运行命令（+887，新增 `WorkspaceBackgroundCommand`，ProotShellRunner/WorkspaceManager 改造）——与本仓 workspace 方向相关，等上游合入后评估；
- `d7627effd` feat(chat): 后台命令结束经会话收件箱主动通知模型（+1018/-467，`ConversationInbox` + service 层大重构）——同上；本仓 `281c9525a` 的移植判断也受此重构影响，建议一并等。

### issue 扫描（#2260–#2275，自上次扫描 #2259 后新增）

| Issue | 内容 | 判定 |
|---|---|---|
| #2261 | tinyfish purpose 参数（closed） | → `a5db9c9b7`，见上 |
| #2263/#2264 | SAF 导出闪退（closed） | → `79f4b6fb2`，见上（**本仓同款在**） |
| #2266 | 空 role 解析崩溃（closed） | → `1575d179d`，见上（**本仓同款在**） |
| #2271 | **Mistral 多轮 422 extra_forbidden：assistant 消息带 reasoning_content（open，0 评论）** | **观察——本仓同构风险**：本仓 assistant 消息会回传 `reasoning_content`（`ChatCompletionsAPI.kt:735-737`），无 per-host 开关；等上游修法出来再对症 |
| #2252 | HTML/SVG 预览返回卡死崩溃（open，v3.1.1 仍复现） | 维持观察（10-25 已记，#2227 未真修） |
| #2272 | Gemini 配置报 Illegal base64 character 2e（closed） | 关因未入本批区间（未定位到提交）；本仓 Gemini 分支独立维护，暂不动作 |
| #2265 | GitHub Copilot 提供商（closed） | 提供商标诉求，本仓提供商自维护，不跟 |
| #2275 | feat: 数字助理应用（closed） | 产品方向，不适用 |
| #2270 | feat: 腾讯云 tokenhub 搜索（open） | 记账——本仓 search 供应商独立维护，有需求再加 |
| #2269 | 技能分组收纳 / 内置终端 / 技能备选替代（open） | 需求记账 |
| #2273 | OpenAI Realtime 采样率可调（open） | 本仓语音模块自研，不适用 |
| #2260 | 生图分辨率自定义预设（open） | 产品诉求，不跟（本仓媒体管线已分叉） |
| #2267 | 网页版图标同步更新（open） | 不适用 |
| #2262 | 统一模型工具设置入口（closed） | UI 整理诉求，不跟 |

**验证**：`:ai:compileDebugKotlin` + `:ai:testDebugUnitTest`（ParseTest 13 用例含 3 条新增）+ `:app:compileDebugKotlin` 通过。已本地提交 `beb6fb1fb`，**未推送**。`upstream/master..HEAD` = **1419**、`HEAD..upstream/master` = **404**。

## 2026-10-31 构建链差异盘点（对照上游 `a5db9c9b7`）——四项已全部落地（本仓 `本地提交`，暂存未推送）

对照 `upstream/master` 的 `app/build.gradle.kts` / `libs.versions.toml` / `settings.gradle.kts` / wrapper 盘点，可行动四项当日全部落地：

| 项 | 改动 | 结果 |
|---|---|---|
| Gradle 9.5.0 → 9.6.0 | wrapper 一行 | ✅ |
| AGP 9.3.1 → 9.4.0 | `libs.versions.toml` 一行 | ✅ |
| compileSdk 37 → 37.2 | `app/build.gradle.kts` + `build-logic/.../AndroidLibraryConventionPlugin.kt`（库模块走约定插件，改一处管全部）改 `compileSdk { version = release(37) { minorApiLevel = 2 } }` | ✅ |
| `localeFilters` 瘦身 | `androidResources.localeFilters += listOf("en", "zh", "zh-rTW")`（**本仓自有翻译只有这三种**，与上游 9 语集合不同，按本仓实际集合裁） | ✅ arm64 release **61.62 MB → 60.45 MB**（-1.17 MB） |

**验证**：全模块 `compileDebugKotlin` + `assembleDebug` + `assembleRelease`（R8）通过；release 包装机冷启动 0 FATAL。本机 SDK 目录命名不规范会有 CXX5304 警告（`platforms;android-37` vs `android-37.0`），非致命、不影响 CI（CI 的 SDK 布局干净）；嫌烦可 `sdkmanager "platforms;android-37"` 重装规范目录名。

**确认不跟的构建差异**（盘点结论，勿重复评估）：flavor 双渠道（play 版无需求）、Firebase 全家桶（本仓已移除，回不去）、`ui` 模块与 `build-logic` 上游版（宿主重构不跟，见 `db4982283` 结论；`24a742270` 的 BetterText 渲染部分已另行迁移；本仓保留自有 build-logic）、iText/Objectbox 仓库（上游 PDF 替换方案依赖）。

## 2026-11-01 models.dev 模型元数据落地（上游 `41ce12f66`，fork `b9a95f0d4`）

> 背景：该提交在 2026-10-24 评估时被判「暂不跟（单独立项）」——收益明确，但引入约 1.5MB 资产、
> 更新网络/缓存/失败策略与 DI 生命周期，且本仓模型能力判定已自研，需先核对覆盖差异。
> 2026-11-01 用户指定「上游和 yuihub 都有」后立项落地（上游实现 9 文件 +576/−25）。
> 上游同一能力在 yuihub 也有等价实现（`ecaca331`，见 [`references/other-projects/yuihub.md`](../references/other-projects/yuihub.md) 功能灵感清单）。
> 本仓按包名与既有分叉人工适配，未整段合并。

### 上游实现 → 本仓落地

| 项 | 上游 | 本仓（`b9a95f0d4`） |
|---|---|---|
| `ModelsDevCatalog`（ai） | 按完整 id / 去前缀名 / canonical id 建索引；同一 key 下多提供商记录按多数投票合并（持平算支持），context 取票数最多者 | 逐行移植到 `app.androidrik.ai.registry`，行为一致；`ModelsDevCatalogTest` 钉住索引、`:free` 类后缀、canonical 合票、投票合并与序列化往返 |
| 注册表接入 | 输入/输出模态、能力、上下文长度**先查 catalog**，查不到回落原 token 规则；`GPT_5.match()` 这类请求行为判断仍走 token 规则 | 同语义：`ModelRegistry.installCatalog(catalog?)` + 四个访问器（`MODEL_CONTEXT_LENGTH` 本仓已有）；`match`/`TokenMatcher` 零改动 |
| 启动装载 | `ModelsDevUpdater`：filesDir 缓存 → assets 快照 → 每 ≥1 天带 ETag 刷新；304 只记时间；失败仅日志 | 同，绑定进 `dataSourceModule`，`postReadyInit()` 中 `extractBuiltinSkills()` 之后、`startWebServerIfEnabled()` 之前后台启动（不阻塞启动，失败不影响启动） |
| 内置快照 | `app/src/main/assets/models_dev.json`（上游为 1,553,397 B，gzip≈97KB） | 用当日 `https://models.dev/api.json` 重新生成：**1,573,408 B**、235 providers / 8,940 条模型记录、解码索引 **5,106**、gzip -9 **97,378 B**（APK 内 aapt 默认压缩 .json，实际增量约 95KB） |
| 生成工具 | `tools/models-dev/update.ts`，`Bun.write` | 同路径脚本改为 **Node 24 可直接跑**（本机无 bun）：`node tools/models-dev/update.ts`；输出格式字段与上游严格一致（只留 `modalities.input/output` 的 text/image、`tool_call`、`reasoning`、`limit.context`、`canonical_model_id`） |
| 上下文长度消费 | 上游只加了访问器，app 内没有消费点（本仓此前也一样：`contextLength(...)` 有声明无读取口） | **本仓补上**：`SettingProviderDetailPage` 三处「按 registry 补模型元数据」的 copy + `CherryStudioProviderImporter` 写入 `contextLength`；只在新增/选择/导入模型时生效，**存量模型不迁移**（避免静默改掉用户已用的上下文预算），用户仍可用模型级 `customContextLength` 覆盖 |

### 「catalog 优先」的覆盖与冲突核对（2026-11-01 的 models.dev 数据）

- 当日 api.json：**235 providers / 8,940 条模型记录**，合并索引后 **5,106 个 key**（同一模型多提供商投票合并）。
- 抽样本仓注册表覆盖的 **65 个代表性 id**：**45 个**在 catalog 命中、**20 个** MISS。MISS 基本是本仓自维护/较新的国模与厂商命名——`gemini-4-*`、`gpt-6`、`hy-3`/`hy-4`（hunyuan-4）、`doubao-1.6`/`2.0`、`mimo-v2`/`v2.6`、`step-3`/裸 `step-5`、`qwen3.8-plus`、`intern-s1`、`qwen-mt`、`qwen2.5-3b-instruct` 等——**注册表兜底仍然必需**，这也是不能只靠 catalog 的原因。
- 命中项里 catalog 与注册表 token 规则结论不同的几处（正是采用 catalog 优先的理由，均为 catalog 更准）：
  - `o3-mini`：注册表 `OPENAI_O_MODELS` 给了图片输入，catalog 只有文本（o3-mini 实际不收图）；
  - `claude-3.5-sonnet`、`kimi-k2`、`qwen3-vl-8b-instruct`：注册表 token 规则标了 REASONING，catalog 为 false（这些是 instruct / 非 thinking 变体）；
  - 上下文长度由 catalog 补齐的例子：`claude-4.5-sonnet` → 200K、`gpt-5` → 400K、`gemini-2.5-flash` → 1,048,576、`kimi-k3` → 1,048,576 等（注册表只给 5 代 Claude 与 DeepSeek V4.1 声明了 1M）。
  - 反向边界（注册表仍不可替代）：带日期后缀的 id 如 `claude-sonnet-5-20260305` catalog 索引不到，会回落到注册表声明（1M）；本仓自维护的新模型同理。

### 运维与风险

- **网络**：仅每天最多一次 `https://models.dev/api.json` 请求（ETag 命中 304 不下载），复用共享 `OkHttpClient`（走用户全局/提供商代理设置）；失败静默 `Log.w`，继续用内置快照。
- **缓存**：`filesDir/models_dev/api.json` 原子替换（tmp → rename）；缓存解码失败即删除并回退 assets；下载结果 `<100` 条目视为异常、不覆盖本地。
- **数据正确性**：models.dev 是多提供商众包数据，个别条目可能滞后/标错（例：`deepseek-reasoner` 的 context 数据为 1M），所以保留了模型级 `customContextLength` 与能力的手动编辑入口；catalog 只影响「新增模型时的默认值」，不改存量。
- **隐私/行为**：启动期会向 models.dev 发一次请求（与上游一致，本仓未加 UI 开关；该请求不带用户数据，仅 `api.json` 的 GET/ETag）。
- **首次启动**：`installCatalog` 前的极短窗口内查询仍回落 token 规则，与未安装 catalog 的行为完全一致。

### 验证

- `:ai:testDebugUnitTest`：**377 项，0 失败/错误/跳过**（新增 `ModelsDevCatalogTest` 7 项、`ModelRegistryCatalogTest` 4 项；`ModelRegistryTest` 只加 `@After` 复位 catalog，防同 JVM 下的执行顺序污染，断言一条未改）。
- `:app:testDebugUnitTest`：**2,658 项，0 失败/错误，2 skipped（均既有）**（新增 `ModelsDevAssetTest`：读内置快照解码后断言 `gpt-4o` 视觉输入 + 上下文 128K、`claude-sonnet-4-5` 支持 TOOL）。
- `:app:compileDebugKotlin` 通过；`git diff --check` 通过。未另行打包/真机验证（本次是纯元数据/启动期装载，不涉 UI 布局）。

## 2026-11-03 同步评估与四批吸收

本轮基准为 10-31 的完整评估点 `a5db9c9b7` / issue #2275；11-01 的 models.dev 落地不改变该基准。实时 fetch 和 GitHub API 核对：master HEAD `903e058b9`（11-02），新增 3 提交；新增 issue #2276–#2290 共 15 条（8 open / 7 closed）。正式版仍为 3.1.1。

### 提交评估

| 上游提交 | 内容 | 结论 |
|---|---|---|
| `5ad19405c` | 模型多关键词 AND 搜索，关闭 #2283 | 本批吸收：抽出 `filterByKeywords`，聊天选择器与提供商模型页共用；保留本仓 `selectableOf` 的类型/启停过滤 |
| `20e9ddcc5` | material-color-utilities 去 submodule，内置源码 | 暂缓：本仓子模块固定在 `6fd88eb3`，上游内置来源为 `5b3618b1`，不能直接视为配色行为不变；非功能修复 |
| `903e058b9` | 设置页本地网络权限提示，关联 #2289 | 第二批吸收，见下表 |

### 四批落地（用户指定顺序，本地 Git 提交）

| 批次 | 本仓提交 | 行为与验证范围 |
|---|---|---|
| 1 收藏防崩 | `800f9bbcf` | 设置读取、持久化和同步发布时去重并过滤失效模型 ID；UI 收藏列表另行去重，追加操作幂等。保留收藏顺序，不删除隐藏模型的收藏。新增 `FavoriteModelsTest` 3 项 |
| 2 局域网权限 | `1cca0d0e4` | Android 17+ 未授权时在设置页显示权限卡，复用现有申请/拒绝/跳转系统设置流程；权限管理器常驻页面，避免 Lazy item 离屏影响说明弹窗；英文、简中、繁中说明均更新为涵盖局域网提供商和 Web 服务（locale-tui） |
| 3 OCR 配置报错 | `c5e82dd66` | 使用本轮 `TransformerContext.settings`；缺失/已删除 OCR 模型直接抛出可见聊天错误，提示 Settings > Models，不再静默替换为 `[Image]`；保留 provider override 与隐藏模型语义，取消异常继续上抛。新增 `OcrTransformerTest` 3 项 |
| 4 模型搜索 | 随本节提交 | 忽略大小写及多余空格，关键词无顺序要求、AND 匹配 ID 或显示名称；两处入口共用逻辑。移植并适配上游 `ModelFilterTest` 6 项 |

### issue 跟进

- **#2288（open）**：重复 `favorite:<UUID>` key 崩溃，本仓存在同构路径，已由第一批防护；未声称完成上游设备问题的实机复现。
- **#2289（closed）**：Android 17 局域网网关无法连接，第二批补齐本仓入口。
- **#2276（模板自动关闭）/#2277（撤回）**：关闭不代表技术修复；本仓同款 `[Image]` 返回已在第三批处理。
- **#2283（closed）**：已落实为第四批多关键词搜索。
- **#2281/#2282（open）**：模型目录统一刷新与已选模型缺失提醒，记为后续功能；与 models.dev 能力元数据更新不同。
- **#2279（open，#2278 为已关闭同题）**：已于本日追加实现，见下节「系统图片/文件分享落地」。
- **#2287（open，#2286 为已关闭同题）**：已专项核验并在本仓实现，见文末「SSH 单跳跳板机落地」。
- **#2285（open，#2284 为已撤回旧报告）**：单波浪线删除线差异，记回归样例；本仓渲染架构已分叉，不直接套上游结论。
- **#2280（open）**：增量备份，记产品需求。
- **#2290（open）**：默认助手重复/后台闪退，缺日志和复现步骤，观察。
- **旧项 #2271**：仍 open、0 评论，无新修法，继续观察。

**PR #2268**：仍 open、非 draft、未合并，HEAD `068dea491`；分支重写后当前共 5 条独有提交，新增面板、user 节点通知、Rootfs 重装/重生成/压缩时序修复。本仓已有后台任务和通知系统，后续应专项审查投递时机、取消语义和 PRoot 进程清理，不整支移植。

### 验证

- `:app:testDebugUnitTest --tests '*FavoriteModelsTest' --tests '*OcrTransformerTest'` 与 `:ai:testDebugUnitTest --tests '*ModelFilterTest'` 联合执行成功：共 **12 项，0 失败/错误/跳过**，同时完成 app/ai debug 主代码与测试代码编译。
- `python scripts/audit_ime_trap.py`：**A=0、A'=0**；B=5、C=29 为其他既有位置的非阻断告警。
- `git diff --check` 通过；三语资源经 Android 资源编译验证。
- 本机构建使用 Android Studio 的 JetBrains JDK 21 与 `D:/A-projects-relaygradle` 缓存。Gradle 的 JitPack 下载曾超时，验证时通过临时 init script 读取从同一官方 JitPack URL 下载的 HugeIcons 1.3 AAR/POM/module；AAR SHA256 与官方 module 元数据一致，仓库依赖声明未改。临时仓库还补入 HugeIcons POM 引用的 Compose BOM 2026.02.01。
- 未运行设备端权限交互或 OCR 真机验收；上述结论为编译、JVM 回归测试与静态审计。四批仅本地提交，未推送。

## 2026-11-03 系统图片/文件分享落地（#2279）

用户指定继续实现，随本节作本地提交：

- 增加始终启用的 `ShareReceiverActivity`（继承公共路由），将分享 intent-filter 与桌面图标预置分离；支持 SEND/SEND_MULTIPLE 的图片、音视频、文本及 PDF/Office/EPUB 等现有附件类型。相机的显式 RouteActivity 分享和文本分享继续兼容。
- 统一读取单项 Parcelable URI、相机的 String URI、多项 EXTRA_STREAM 与全部 ClipData，按原顺序去重。外部接收入口只接受 content URI，不从任意 file/HTTP 路径读取。临时授权在接收 Activity 所在任务有效期间使用；不申请持久授权或额外存储权限。
- 分享页保留附带文本、图片预览和助手选择，并展示文件名。选择助手后进入新会话草稿，**不自动发送**。
- 聊天初始化在 IO 线程逐件读取元数据并通过 `saveManagedFromUri` 原子复制到 app 私有 upload 目录，登记托管文件，转换为 Image/Audio/Video/Document 输入。文档不再被静默遗漏，失败项不会错位影响后续文件类型；读取失败和不支持类型使用现有错误 toast。
- 导入有可取消提示，底层复制按块响应取消并清理未完成临时文件；文本提前填入，附件追加而不覆盖现有编辑。ViewModel 记录已应用的导航载荷，配置变化不重复导入。原有单 URI 导航字段保留以兼容旧保存状态。

验证：

- `:app:testDebugUnitTest --tests '*SharedAttachmentsTest'`：**4 项，0 失败/错误/跳过**；覆盖首项失败后 PDF/图片分类、重复去除、不支持文件、元数据权限失败与取消传播。
- Android 15 真机（PJX110）运行 `ShareIntentTest`：**4 项全部通过**；验证 Parcelable/旧 String URI、多项 extras 与 ClipData 去重、ClipData-only/非 content scheme 拒绝；通过设备系统解析器验证 SEND/SEND_MULTIPLE × 图片/PDF/文本/DOCX 共 8 种入口匹配。
- debug 应用与 androidTest APK 构建通过；IME 审计 A=0、A'=0（B=5/C=29 均既有告警），`git diff --check` 通过。
- 设备使用隔离测试 runner，不启动生产 Application/DI；从相册/文件管理器选择真实附件、选择助手、发送给实际模型的完整人工验收尚未执行。

## 2026-11-03 #2288 复查：收藏重复 key 的根因与持久化验证

用户指定再次排查。实时 GitHub API 核对：#2288 仍 open、无评论；原报告为 RikkaHub 3.1.1 / Android 12 / Huawei P50 Pro。异常明确为 `Key "favorite:a40c316e-6506-40bd-ae33-33e218697be9" was already used`，指向模型选择器的收藏区，不是消息收藏页。

- **触发机制**：旧版收藏点击回调捕获上一帧的 `favorite=false`；在列表重组前连续触发时，两次追加均走 `favorites + model.id`，可产生重复 UUID。Web 全量收藏替换或导入的脏配置也能带入重复项。旧读取链只删失效引用，渲染 `mapNotNull` 保留重复，最终生成相同的 `favorite:<UUID>` Lazy key。报告缺少操作步骤/原始配置，不能断言报告者具体走了其中哪条入口。
- **本仓覆盖**：`800f9bbcf` 已在读取和写入路径统一 `normalizeFavoriteModelIds`；写入磁盘与 `settingsFlow.value` 都使用 corrected 收藏列表；UI 对持久化/拖动局部顺序另作 distinct，追加操作幂等。Web、导入和备份/同步经同一读写层处理。拖动只改变顺序，不会绕过最终渲染去重。收藏区与普通模型区使用不同 key 空间（prefixed String / UUID），同一模型在两区出现不构成本次重复 key。
- **新增真实持久化回归**：`FavoriteModelsInstrumentedTest` 使用随机 cache 子目录和隔离 SettingsStore，直接 seed protobuf 偏好数据（重复 ID、失效 ID），验证旧列表算法会形成报告同款重复 key，而当前真实 settings 读取路径保持顺序并去重；另验证重复设置更新后的即时内存态、磁盘原始 favorites JSON 和新 SettingsStore 重载状态一致。
- **执行结果**：原 `FavoriteModelsTest` 3 项 JVM 测试通过；新集成测试在 Android 15 真机通过 **2/2**，app debug 主代码和 androidTest APK 编译通过；`git diff --check` 通过。使用隔离 runner/临时配置，不读写用户实际偏好。
- **结论**：当前本仓这条崩溃路径已由既有修复覆盖，本轮仅补测试和记录，无新增生产代码修改；未复现报告者 Android 12 机型上的完整操作过程。

## 2026-11-03 SSH 单跳跳板机落地（#2287）

用户指定核验参考实现并在本仓落地。参考来源：[xiaoyueRX/rikkahub 的 `99f62daab7f414374b3e277ab0041ba0076fcb42`](https://github.com/xiaoyueRX/rikkahub/commit/99f62daab7f414374b3e277ab0041ba0076fcb42)，共 10 文件 +977/-24；通过 GitHub API 逐文件核对，不沿用作者「35 项测试/Android 16」的结论作为本仓验证证据。

### 实现与适配

- 新增可空 `SshJumpConfig` / `SshJumpSettings` / `SshJumpDraft`；旧 JSON 缺失 jump 时仍直连，无数据库 schema 迁移。本次支持一层跳板，不含多级 ProxyJump 链。
- 先独立连接并认证跳板机，经 `direct-tcpip` 建立到目标地址的 TCP 通道，再独立握手并认证目标机。不开放额外本地监听端口，不依赖远端 shell 拼接代理命令。exec/SFTP/PTY 都复用该目标 session，连接池配置比较包含 jump。
- 两端 host key 独立保存/确认；跳板指纹异常标记 `isJumpHost`，编辑页分别展示跳板/目标确认弹窗和指纹。密码、私钥、口令均沿用 Android Keystore 加密，配置草稿/编辑状态 toString 不输出明文凭据；相同跳板端点留空沿用旧密文，host/port/user/auth 变化后不复用已保存凭据。
- 编辑页补充开关、地址/端口/用户名、密码/私钥/口令与导入入口；详情页展示跳板地址。新增 5 key（英文、简中、繁中，经 locale-tui）；整个编辑表单由 LazyColumn 改为常驻 Column+verticalScroll+imePadding，避免新增长表单重踩 IME 宿主问题。
- 保留参考实现的 IDN hostname 归一化，并核对 ASCII/IPv6 原有路径不变。

### 核验中修正的点

- 参考代理仅在 `direct.connect` 成功后登记 channel，连接中发生超时/取消时 `close` 可能看不到正在打开的通道。本仓在连接前通过 lifecycle lock 登记，并记录 closed 状态，关闭和建连完成交错时均拒绝继续使用。
- 隧道没有本地 Socket，JSch socket timeout 无法兜住目标不发 banner 的情况。保留总时限看门狗，明确使用 SocketTimeoutException，避免把真实超时误判为用户线程取消。
- 参考跳板测试依赖宿主 /bin/sh 和 POSIX 目录，无法直接在 Windows 验证。本仓使用嵌入式 SSHD + 虚拟 SFTP 根和固定命令响应器，不跳过新跳板测试；另补双端私钥、exec/PTY、连接池关闭后两端 session 释放的测试。

### 验证与边界

- SSH 专项 `:workspace:testDebugUnitTest --tests '*ssh.*'`：最后完整运行 **40 项，24 通过，0 失败，16 跳过**（含新可选 device fixture 的默认跳过）；此前不含该 fixture 时为 39 项，24 通过，0 失败，15 跳过（原有 POSIX/外部真实服务器条件）。其中跳板 **9/9**、IDN **5/5**；原有 backend 测试 10 通过/13 跳过，原有 live-server 测试 2 跳过。随后将私钥测试的服务端校验收紧为两端各自固定公钥，并加入互换私钥应失败的断言，单独重跑该项通过。
- 新增可选 `deviceFixtureWhenRequested` 用于本机双 SSHD 夹具；默认无环境变量时跳过。通过 adb reverse **只转发跳板端口**，目标地址由跳板端访问；Android 15 真机 `SshJumpSettingsInstrumentedTest` **2/2 通过**：独立两端指纹、SFTP 写入/读回、exec/PTY，以及临时 Room 库中的凭据加解密、留空沿用、换端点不复用、关闭 jump 和旧 JSON 兼容、编辑状态指纹失效。测试数据仅在隔离缓存目录和内存数据库，未使用用户 SSH 配置。
- 本地 fixture 和设备临时反向端口转发已清理。设备侧 exec/PTY 验证的是 SSH 通道与固定响应器，不声称完成外部 OpenSSH 服务器下的交互式 shell 人工验收。
- app debug / androidTest APK 构建通过。IME 审计 A=0/A'=0，B 告警由 5 降为 4（本编辑页不再是 Lazy 表单）；C=29。`git diff --check` 通过。
- 扩大运行 workspace 全量曾得 183 项、2 失败、20 跳过：一项为新 exec 测试的 Windows 命令夹具，修正后 SSH 专项全绿；另一项 `WorkspaceFileMutationTest.imports may land in an in-root directory alias but never escape` 在 Windows 的别名路径断言期望 usr/bin、实际 bin，该文件及其文件系统链路均未被本次修改。**未声明 workspace 全量测试通过**。

## 2026-11-07 同步评估（`903e058b9`..`fe5a28f9a`，25 提交）+ issue 扫描（#2290–#2304）

> fetch 后 `upstream/master` = `fe5a28f9a`（2026-11-07），上游已发 `3.1.2`；本轮评估 **只评不施**（用户指定暂不实施，吸收待后续批次）。`903e058b9`/`5ad19405c`/`20e9ddcc5` 三条为 11-03 批已结，本批从其后起算。

### 逐条结论

| 上游提交 | 内容 | 结论 |
|---|---|---|
| `fe5a28f9a` | bump 3.1.2 | 不跟（发版杂件） |
| `e11f30433` | 重新生成 baseline profile | 不跟（本仓 CI 无 baseline profile 流水线） |
| `64afac742` | web 欢迎页新版兔子图标（#2267） | 不跟（装饰） |
| `50bbc99bb` | 行内公式紧贴标点/中文不渲染（#2301） | **吸收候选 P1**——实质是 bettertext v0.1.4→**v0.1.5** 的库内修复（限定符只挡 ASCII 字母/数字/下划线，不再把汉字当单词字符、不再拒绝标点后的 `$`）；本仓 toml 现为 **v0.1.3**，bump 一步同时吃下下条 |
| `dfbe9a082` | 单个 `~` 删除线段首等位置不渲染（#2285） | **吸收候选 P1**（合并上条）——bettertext v0.1.3→**v0.1.4** 的库内修复（删除线解析器从不把第一个分隔符当开头）；10-31 批「不跟 BetterText 迁移」的决策针对的是渲染器迁移，本仓现已在 bettertext 上（toml 在档），bump 不属该决策范围 |
| `e011970cb` | SSH 工作区支持跳板机（Closes #2287） | **等价/本仓领先**——上游合入的即 11-03 本仓已按 xiaoyueRX 同源实现落地并加固的那条（本仓另有 lifecycle lock/看门狗/40 项 SSH 测试）；实现细节有分叉（上游靠接收管道读超时兜握手卡住，本仓用总时限看门狗），后续可 diff 一眼确认有无可借细节 |
| `ae599e8d7` | 缓存历史图片的压缩结果（Closes #2292） | 吸收候选 P2——ai 模块 `ImageEncodeCache`（78 行）+ `FileEncoder` + `ProviderManager` 三处，+100 行；多轮带图对话每次请求重压缩历史图的开销，本仓 ai 模块同构，移植面小，实施时核对本仓 `FileEncoder` 现状 |
| `88dee920c` | 世界书条目拖拽排序 | 吸收候选 P2——本仓有 lorebook 线，直套面待核 |
| `dba9fa574` | 修复收藏模型重复导致闪退 | **等价**——上游两条（normalize 去重 + 收藏按钮读最新设置）本仓 `800f9bbcf` 的 normalizeFavoriteModelIds 读写两路 + 幂等追加已覆盖（11-03 #2288 复查在档，含持久化回归测试） |
| `fcc46712a` | 顶栏加对话菜单，导出支持保存为文件 | 吸收候选 P3——功能面（导出存文件）可取，但入口设计撞本仓顶栏自有布局（4 按钮+占用读数），实施时逐项核对 |
| `4fa603737` | 消息概览改为左滑进入 | 吸收候选 P3（交互习惯类，随实机手感定） |
| `3733bac8f` | 删除对话时同步删除收藏（#2299） | **吸收候选 P1（DAO/仓库部分）**——**核对本仓存在同构 bug**：`ConversationRepository.deleteConversation` 仅靠 CASCADE 删 message_node，`FavoriteDAO.deleteByRefKey` 全仓无调用方，删对话/删节点后收藏必成孤儿（与上游修复前同构）。上游 HistoryPage 交互改版（侧滑+撤销→长按多选）**不跟**——本仓历史页有自己的撤销窗口设计（`deleteFiles=false` 保留附件即为此服务） |
| `6687f636c` | 推荐提供商区分精简与完整描述 | 不跟（用户 11-07 拍板，推荐弹窗线整体不跟） |
| `c512338d5` | update deps | 用户拍板稍后单独评估 |
| `bbae6d3a7` | 精简推荐提供商弹窗 | 不跟（用户 11-07 拍板） |
| `b40d7a273` | 顶栏按钮改为浮动胶囊 | **方案定案、暂不实施**——移植面已核：上游 = `ChatTopBarCapsule` 新组件（61 行，背景与输入框同款）+ `TopBar` 两处包裹 + 滚动判定（`canScrollBackward` 淡入）；与本仓整条穿底模糊（`ChatTopBar.kt` liquidGlassChromeEffect）互斥。用户拍板**两套共存加开关**（DisplaySetting 加顶栏样式项，胶囊背景复用本仓 `chatInputBackgroundEffect`）；**haze 维持 2.0.1**——上游顺带的 2.1.0 升级（样式按实例比较 + remember 修复）不跟，玻璃拓扑观察期不动版本。实施排期待用户指定 |
| `27ef05ede` | shell 超时/取消后不再残留孤儿进程 | 吸收候选 P1/P2——`ProotTermination`（78 行）+ ProotShellRunner/WorkspaceShellRunner，与下条配套；本仓 workspace 同构（PRoot 终端），孤儿进程问题本仓理论同在，实施时先核对 |
| `4ebfde221` | shell 支持后台运行命令（#2268，67 文件 +2844/−523，含 web-ui） | **从分支观察升级为吸收候选**——此前在 `feat/background-shell` 未合入、记账观察，本批已正式进主线。体量大（app+workspace+web-ui 三层），需专项批次；含 `WorkspaceBackgroundCommand`（118 行）等新文件，移植面实施前专项核对 |
| `133f47520` | models.dev catalog 每 4 小时刷新 | 吸收候选 P3——本仓 models.dev 快照为每日 ETag 刷新（`b9a95f0d4`），上游改 4h 属节奏调整，实施时可一并核对 |
| `1ad515117` / `f958af6a1` / `afc335e94` | readme 赞助商 | 不跟 |
| `6328f4a8d` | 自定义余额查询支持 POST 请求和 JSON 请求体 | 吸收候选 P2 |
| `8b53b5374` | 推荐提供商新增 STA1N API | 不跟（随推荐弹窗线） |
| `e85c1d901` | 压缩对话保留消息数支持手动输入（对应 #2297） | 吸收候选 P2——本仓压缩线已有自有设计，实施时核对入口 |

### issue 扫描（#2290 → #2304，open 新增）

- **#2304（bug）SSH workspace 貌似消失了**——bug 报告，本仓 SSH 工作区同构，**建议看复现条件**（11-03 跳板机落地前后是否相关待查）。
- #2303 配置文件备份——与 #2280 增量备份、#2254 备份加密是同一条需求线，本仓备份线设计时一并看。
- #2298 批量删除多轮聊天记录；#2296 消息下方显示完整用量统计；#2294 压缩范围预览与压缩记录展示优化。
- #2297 压缩保留消息数手动输入——上游已由 `e85c1d901` 实现但 issue 未关。
- **#2271（Mistral 422 reasoning_content）仍 open**，本仓同构风险在档未动（沿用 10-31 记录）。

### 2026-11-07 实施记录（用户指定「开始实施」，分批本地提交）

> 评估与实施同日完成。判定在实施中**逐条与本仓分叉核对**，四条 P2 候选经核对改判等价——「评估表预判」与「动手前实核」的差距再次印证先核分叉的必要性。

**已落地（本地提交，未推送）：**

- `1c45d8988` docs：本轮评估台账。
- `9e1baaaab` chore(deps)：bettertext v0.1.3→v0.1.5（`50bbc99bb`+`dfbe9a082`，#2285/#2301 两修复一步到位）；`:app:compileDebugKotlin` 过。
- `99355884b` fix(favorite)：#2299 同构修复——DAO 增 `deleteNodeFavoritesOfConversation`/`deleteByRefKeys`；`deleteConversation` 同事务清节点收藏；`saveConversation` 以内存态 previous/current 节点差集清理移除节点的收藏（本仓所有删除路径汇聚于此，比上游 sync-loop 钩子更集中）；撤销恢复语义与上游一致（收藏随移除清理）。
- `3d0a8ee91` feat(provider)：余额查询 POST+JSON（`6328f4a8d`）——`QuotaQuery` 增 `method`/`body`（旧配置默认 GET 兼容），单接口分支按 method 发请求、body 走模板渲染；多接口模式（本仓扩展）保持 GET 暂不扩展；编辑器加 GET/POST 切换与 body 输入，2 键 ×3 locale；`QuotaQueryRunnerTest` 补 POST 断言，`:ai:testDebugUnitTest` 过。
- `da59ed184` feat(chat)：顶栏胶囊两套共存（`b40d7a273`）——`topBarStyle`（FULL_BAR 默认/CAPSULES，缺字段回退现状）、`TopBarCapsule` 组件（背景复用 `chatInputBackgroundEffect`）、TopBar/ChatPage 接线（`canScrollBackward` 派生淡入、previewMode 不显示）、设置页 SegmentedPill + 3 键 ×3 locale；**haze 维持 2.0.1**。IME 审计 A=0/A'=0/B=4。**待用户真机验证**（胶囊档视觉、淡入手感、与背景图/玻璃可读性模式的组合表现）。

**装机验证追加修复（`cbf5d5553`，第 4 项验证引出的真机排查）：**

- 用户报告 TikZ 测试对话整幅显示源码。逐级定位（拉库取原始消息 → 临时日志上真机）：bettertext v0.1.5 无关；聊天路径**漏接 `LatexEnvironments.normalize`**（此前只在导出路径 MarkdownHtml 生效，BetterText 迁移时聊天侧丢了这步，裸 `\begin{tikzpicture}` 不进 mathBlock）；命中后仍有第二级根因：Tectonic 编译报 Undefined control sequence——模型写 `\sout{...}`（ulem 宏），bundle 157 个 sty 无 ulem/soul → 按命令名字面检测注入 `calc + \providecommand` 等价实现（rule 叠文本，\widthof 取宽）。两级修复后真机渲染通过（用户确认）。
- 方法论沉淀：adb `input tap` 坐标必须按**设备物理分辨率**（本机 1264x2780）换算——截图在展示层被缩放（908px 宽），按缩略图坐标点按全部偏移 ~39%。

**核对后改判等价（未移植）：**

- `ae599e8d7`：本仓 `MediaEncodingCache`（Yuihub 移植，内存 LRU 8MB）已覆盖「历史图片每轮重编码」热路径；上游是磁盘持久层（256MB，冷启动收益），属增强项非缺口，挂账。
- `e85c1d901`：本仓压缩对话框 `NumericDialogField` 本就直填数字（且另有保留比例字段，超集）。
- `88dee920c`：本仓世界书整页重构自带 `rememberReorderableLazyListState` 拖拽。
- `dba9fa574`：`800f9bbcf` 覆盖（11-03 已判定）。

**大体等价判定（`4ebfde221`+`27ef05ede`，缺口挂账）：**

- 后台运行：本仓 `workspace_run_background`/`workspace_task_status`/`workspace_kill_task` 三件套（peer-apps-benchmark 出身）+ TailBuffer + 30min 寿命 + 4 并发闸，与上游「run_in_background 参数 + shell_output/shell_kill」路线不同、能力对等。
- 用户面板：本仓任务中心（TaskCenter 聚合 `observeBackgroundTasks` + kill 转发 + shell 任务卡）对位上游 BackgroundTasksSheet。
- 孤儿进程：本仓 `ProcessSignals`（/proc 命令行标记定位 + 自底向上杀整棵树，真机实测记录在档）强于上游 TracerPid+SIGQUIT 方案。
- 前台保活：本仓 v1 设计明确不做（进程死=任务死），属设计取舍非缺口。
- **唯一实质缺口＝任务完成后主动通知模型**（上游 Notice/收件箱协议改造：`UIMessagePart.Notice` + `expandNotices` + MessageQueue→ConversationInbox + 压缩/记忆/导出 skip 规则 + i18n）。嫁接到本仓 MessageQueue/生成循环是协议级专项，**挂账待用户排期**；未实施期间本仓模型需自行轮询 `workspace_task_status`。

**2026-11-07 联合评估补记（草稿，未实施）**：用户要求与随机触发/记忆同步一起评估，方案见
[任务完成通知与主动同步整合稿](../design/completed/design-task-notice-inbox-and-proactive-sync.md)。
建议先复用本仓 notice 事务投递模式、保留用户队列，补 shell 终态路由与空闲续跑；步骤间 Notice
part 展开后置。随机调度独立实施，子代理默认不续跑；旧随机稿“普通定时记忆审批现状即通”
已按源码修正，需 scheduled 注入审批桥，headless 当前无记忆能力。以上为建议，待实施排期。

### 借鉴项目动态（本轮附带，未逐条评估）

- **nmoi**（`<work>\projects\nmoi`，fetch 需代理）：`origin/main` 至 **D282**（2026-11-07 晚），本地分支落后 165 提交。与本仓相关度高：**世界书多册+整页+按关键词注入+导入（D278–D282）**、上下文档位 F1–F4 接请求组装、图片临时额度（D272）、会话绑定工作区（D271，schema v18）、压缩两条线进设置。世界书多册与本仓 lorebook/card-lorebook 线撞期，单独细看时参考。
- **trickle**（`<work>\projects\juanliu_trickle`）：本地仓未配 remote，最新提交停在 2026-10-25（§15 交易拆分、§8 收口），无新动态。

## 2026-11-10 同步评估（`fe5a28f9a`..`8a837b27e`，16 提交）+ issue 扫描（#2305–#2310）

> fetch 后 `upstream/master` = `8a837b27e`（2026-11-10 HEAD）；本批 `fe5a28f9a`（3.1.2 同步点）之后共 **16 提交**。本轮**只评不施**（用户指定先评估）。判决证据以**本仓源码 grep 实核**为准（file:line），上游侧读 diff；上游推翻检查：本批区间内无 revert 提交，`git log -S` 亦未发现本批特性被上游回退。issue 用 `gh api` 直取（含 timeline；#2305 的关闭提交 `055faeb38` **不在本地 ref 内**，用 `gh api commits` 取到改动文件）。

### 总评

**16 提交：吸收 0 / 候选 8（P2×4、P3×4）/ 已有等价 2 / 不跟·不适用 6**。

本批上游重心是**上下文压缩管线**（`0cd90ef12`+`bcc649abc`）与 **Phone Use**（`25b70392a`+`ffb1c79e1`）。压缩线本仓自研已领先（多档阶梯 + 覆盖率闸 + 保留比例/目标 token），上游真正值得看的是「**一轮中途到达阈值就压缩**」这条能力缺口；Phone Use 是与本仓产品方向正交的大件（无障碍自动化 + 上游 github 渠道源集），本轮判不跟。价值密度最高的反而是两条**「上游修好了、本仓上次只吸了最小面」的旧账**：`e1667163c` 暴露出本仓 Claude 签名链路两处残件，`921427f95` 暴露出本仓 App 侧统计行仍在显示多步累计输入（`660b5d65f` 当年只吸了 stepCount）。

### 逐条结论

| 上游提交 | 内容 | 判决 | 依据 / 本仓落点 |
|---|---|---|---|
| `da498cb2d` | 内置 STA1N 提供商 | **不跟** | 本仓出厂 provider 列表已自主分叉（`DefaultProviders.kt` 无 APIMart/STA1N，另有随想AI网关、AckAI 等本地取舍），且本仓**没有 `RecommendedProviders.kt` 线**（上游同提交还改推荐列表文案）；STA1N 为第三方 RP 站点，收益仅覆盖共用用户 |
| `9bc0fd658` | 默认提供商全部默认开启（14 处布尔） | **候选 P3** | 纯布尔翻转（上游 14 处 `enabled=false→true`，+14/−14）；本仓出厂列表同为默认关闭形态（多处 `enabled=false`），但列表已分叉、只能对共有项生效；属首启 UX 策略，**需用户拍板**，量级 <0.5h |
| `5863c4e4c` | 对话地图搜索框固定在顶部 | **已有等价** | 本仓对话地图 `ChatListPreview`（`ChatList.kt:914`）搜索框已是 Box 第二子元素**叠在列表上**（`ChatList.kt:1005`）并自带 `surfaceContainerHigh` 底色、列表 top padding 预留 72dp（`ChatList.kt:944-947`），比上游「纯浮条」更可读；**小缺口**：上游在搜索词变化时 `snapshotFlow{drop(1)} → scrollToItem(0)` 回顶，本仓无（一行，P3 残件） |
| `921427f95` | web 消息统计输入 token 取最后一次请求 | **候选 P2** | 本仓 `MessageDto` 无 `lastUsage`/`stepCount`（`WebDto.kt:215`），web-ui `getNerdStats` 仍直接显 `usage.promptTokens`（`web-ui/app/components/message/chat-message.tsx:132`）；**根因是 ai 侧旧账**——上游 `660b5d65f` 的 `lastUsage`/`contextTokens` 本仓当年只吸了 `stepCount` 最小面（`ai/.../ui/Message.kt:42` 有 `stepCount`、**无 `lastUsage`**），导致 App 侧统计行同样显累计输入（`ChatMessageNerdLine.kt:78`）。落点：ai 加字段 + 生成侧写入 + `WebDto` + web-ui，~1 天 |
| `25b70392a` | Phone Use（无障碍操作手机，1100+ 行） | **不跟**（产品方向/合规，需拍板） | 上游把服务放 `app/src/github` 渠道源集（Play 版无此服务）；本仓无渠道源集拆分（`app/src` 仅 main/debug），无障碍自动化 + 支付/银行黑名单 + 悬浮窗让屏属独立产品线。**底座并非空白**：`data/ai/tools/local/LocalTools.kt`、`ui/floating/ChatFloatingWindows.kt`、`service/ChatFloatingTracker.kt`、`ui/pages/assistant/detail/AssistantLocalToolPage.kt` 均与上游同构，若用户要移植按专项批次估 2–3 天 |
| `62d6acd31` | 设置页提示授予通知权限 | **候选 P3** | 本仓权限框架齐备：`PermissionTypes.kt:72` 已有 `PermissionNotification`、`PermissionManager`、`LocalNetworkPermissionCard.kt:25`；只差通知卡组件 + `SettingPage` 条件 item（现仅本地网络卡 `SettingPage.kt:128-130`）+ 1 个字符串×3 locale；~1h |
| `7691e385d` | i18n 补 SSH 跳板机 + 压缩翻译 | **不适用** | 本仓已裁到 en/zh/zh-rTW 三 locale（`app/src/main/res` 无 `values-ar/de/ja/ko/ru`），且本仓 SSH 跳板机为自研键（`workspace_ssh_editor_jump*`，`values/strings.xml:3057` 起，三 locale 齐） |
| `9135903d1` | 后台 shell 前台服务改 specialUse | **不适用**（本仓无该服务） | 本仓无 `BackgroundShellForegroundService`（后台 shell 走任务中心，不起 FGS）；既有 `WebServerService`/`KeepAliveService` 已是 specialUse（`AndroidManifest.xml:287/302`），`MediaCreationForegroundService`/`BackupForegroundService` 的 dataSync 为短任务，不存在 6h 限额问题 |
| `1c93ca72c` | 调试页创建 500k token 对话 | **候选 P3** | 本仓 `DebugVM` 已有 3MB 超大对话、1024 条消息生成器（`DebugVM.kt:115`/`:165`），缺按 token 估算的版本；本仓压缩线正需要 token 精确的长对话做回归，~1h |
| `0cd90ef12` | 按上下文占用比例自动压缩 | **已有等价**（功能面本仓领先）+ P3 残件 | 开关/阈值/保留比例/目标 token 全在档且默认关（`Settings.kt:213/242/249/265`，UI `SettingModelPage.kt:337`），触发在轮前 `ChatService.kt:1465`→`maybeAutoCompress`（`:2302`，判据 `CompressionPlanner.kt:110`），压缩引擎为多档阶梯 + 覆盖率闸（本仓自研，强于上游单次摘要）。上游独有部分：压缩纳入会话任务槽 / `SessionActivity` / `ConversationInbox` 顺序——本仓无该派发线（以 `WorkspaceNoticeInbox`+消息队列替代）且压缩是模态对话框，**架构分叉不跟**。**残件 P3**：`compressToCheckpoint`（`ChatService.kt:2158`）内无 `withContext(Dispatchers.*)`，手工入口在 `viewModelScope`（Main），长对话组装仍可能卡主线程——上游「组装搬 IO」这点值得补（~0.5h） |
| `90fe936ed` | 信任 Android 用户安装的 CA | **候选 P3**（需拍板） | 本仓无 `network_security_config.xml`（`app/src/main/res/xml` 仅 backup/data_extraction/file_paths/shortcuts），manifest 现为 `usesCleartextTraffic="true"`（`:76`）；移植 = +1 xml + 1 manifest 行。**取舍**：信任 user CA 降低 MITM 防护、且 base-config 必须保留 cleartext 许可（否则明文回归）；对应 #2310 的 toggle 部分。量级 ~0.5h |
| `bcc649abc` | 一轮回复中途达阈值自动压缩 | **候选 P2**（真缺口） | 本仓压缩只有两条线：(a) 轮前 `maybeAutoCompress`；(b) 工具循环内 `ContextBudgetGuard` **优雅停止**（`ContextBudgetPlanner.kt:107`，剩余 <4K 硬停，`ChatService.kt:1580` 注释明确「本守卫只管优雅停止」）。工具循环层**没有**达阈值就压缩的能力 → 长 agent run 仍可能在同一轮里撑爆窗口。落点：本仓工具循环在 `GenerationHandler.kt:476` 单函数 for 循环（**非**上游 `ai/agent` AgentHooks，本仓 `ai` 模块无 `agent/`），需加 pause 出口 + 检查点插到当前回复之后 + 续跑提示词；量级 1–2 天，须与本仓 checkpoint 线（`CompressionPlanner`/`trimCompressionCheckpoints`）对齐 |
| `5b7ca774b` | 对话地图滑动卡顿 | **候选 P2** | 本仓同构热路径仍在：卡片把 `message.toText()` 全文（`ChatList.kt:981`）交给 `Text(maxLines=1)`（`:992-995`），排版仍要测量整段；`remember` 在主线程、生成中每个 chunk 可能重算。上游 `take(300)` + `Dispatchers.Default` + `conflate` 可直接借用（本仓卡片按节点而非按轮，截断常数/key 需按本仓结构调）；~0.5 天 |
| `e1667163c` | Claude 思考块回传签名校验 | **部分已有等价 + 两处残件 P2** | 本仓 11-03 前已加固且**强于上游**：redacted_thinking 保留为 Reasoning+`redactedData` 并原样回传、**无签名思考块一律不回传**（`ClaudeProvider.kt:490-504`、`:558-568`，`MessageMetadata.kt:36`；本仓 `763873803` + `7e8b440d2`）。**残件 1**：`signature_delta` 逐片**覆盖**而非累加（`claude/ClaudeStreamDecoder.kt:164-170`），多片签名丢前缀；**残件 2**：非流式相邻 Reasoning 仍被合并成一块、只留后一块 metadata（`ui/Message.kt:121-145` `mergeDelta`，非流式路径 `handleTextGenerationResult` 走它）——本仓合并甚至**没有**上游的 `reasoningType` 判等，跨类型推理也会被并。~0.5–1 天（含回归测试移植） |
| `ffb1c79e1` | Phone Use 消息标题/图标 | **不跟** | 随 Phone Use 线；本仓工具卡渲染是自有体系（`ui/components/message/tools/`），脱离工具单独移植无意义 |
| `8a837b27e` | i18n（Phone Use 自启动提示） | **不适用** | 随 Phone Use + 本仓 locale 已裁三语 |

### issue 扫描（#2305–#2310，2026-11-08 之后新增）

- **#2305 插入提示词默认追加、长按替换（closed）**——上游关闭提交 `055faeb38`（**不在本地 ref 内**，`gh api` 取到：改 `ChatInput.kt`/`ChatInputState.kt`）。**本仓已在追加语义**：快捷消息选中即 `state.appendText`（`ChatInputCompletions.kt:144`；`ChatInputState.appendText` `:70`），但**非空时不自动补换行**、且**无长按替换入口** → 需求线 P3（可选，量级 ~2h）。
- **#2306 多图上传忽略图片编辑（open）**——**本仓同构 bug 确认**：`ChatFilesPickerSheet.kt:125` `if (!skipCropImage && selectedUris.size == 1) launchImageCrop(...) else addImages(...)`，多选直接跳过裁剪/编辑，与 issue 描述一致。上游未修（open，无 diff 可借）；修法=逐张裁剪队列（多步对话框），P2/P3 待用户拍板立项。
- **#2307 web 输入 token 显累计（closed）**——已由 `921427f95` 修复；本仓缺，见候选 P2（连带 `lastUsage` 旧账）。
- **#2308 Claude 思考块合并/签名（closed）**——已由 `e1667163c` 修复；本仓两处残件，见候选 P2。
- **#2309 think 标签在「支持修改思考内容」后读不到（closed，无关联提交）**——`gh` timeline 只有 closed 事件、**无 commit 引用**，取不到上游修法。本仓 think 抽取为**锚定 `\A`**（`ThinkTagTransformer.kt:11`，本仓 `34f1f57d6`）且只处理消息开头；「预设里写 think 标签要求模型照做」属预设/提示词线，与本仓 `\A` 锚定行为同构 → **待核**（先确认本仓是否有该用户场景再立项，不编造结论）。
- **#2310 TLS/x509 客户端选项（closed）**——上游只落地「信任系统+用户 CA」（`90fe936ed`，候选 P3）；issue 并列要的 **client certificate/mTLS、应用内添加 CA、失败错误上报** 均未实现 → 需求线，本仓不立项；若做按「用户 CA 开关 + 错误可见」两步走。
- 附（同窗口内的旧号，已结/存量）：#2302 base64 持久化崩溃本仓已有等价兜底（`Base64ImageSanitizer.kt:10` / `FilesManager.kt:408` / `ConversationEntityMapper.kt:23`）；#2303 配置备份仍 open（沿 11-07 记录的需求线）；#2304 SSH workspace 消失已 closed（本仓 SSH 线在档）。

### 本轮实施状态

只评不施：未改源码、未 commit。候选 8 条中 **P2×4** 建议下一实施批优先（`bcc649abc` / `5b7ca774b` / `e1667163c` / `921427f95`，估计合计 3–4 天）；`62d6acd31` + `1c93ca72c` + `0cd90ef12` 残件 + `5863c4e4c` 回顶可合成一个「小件批」（合计 ~3h）；`90fe936ed` / `9bc0fd658` / #2306 需用户拍板后再动。

### 2026-11-10 第二轮：落地执行（本地提交，未推送）

用户拍板后本批从「只评不施」转为实施，实际吸收 3 条（其余候选未动）：

- **`e1667163c` 残件全部补齐**：`ClaudeStreamDecoder` 的 `signature_delta` 由覆盖改为按块累加、`content_block_start` 补存流式 `redacted_thinking` 的 `data`；`UIMessage.mergeDelta` 非流式路径不再拼接相邻 Reasoning 块（每块保留自己的签名/加密数据）。新增 `ai/src/test/.../claude/ClaudeThinkingReplayTest.kt`（5 例，断言下一次请求体里的 assistant blocks）。
- **`5b7ca774b` 判据按本仓结构落地**：概览卡交给 `Text` 的字符串截 300 字符（`maxLines` 不省 span 解析/断行扫描）、搜索过滤挪 `Dispatchers.Default` + `snapshotFlow.conflate()`；本仓概览按节点而非按轮，无 `toPreviewRounds`/`PreviewRound.id` 可直接对应，已说明并只做缺口。
- **`90fe936ed` 信任用户 CA**：新增 `app/src/main/res/xml/network_security_config.xml`（system + user anchors），`AndroidManifest.xml` 挂载；`base-config` 显式 `cleartextTrafficPermitted="true"`，因为声明 networkSecurityConfig 后 manifest 的 `usesCleartextTraffic` 不再生效，必须保留明文许可避免回归。
- **#2306 已自行实现**（上游仍 open）：多图逐张裁剪队列 `useMultiCropLauncher`，单图取消语义不变、多图取消不丢已选内容。
- **仍未动**：`bcc649abc` 轮中压缩、`921427f95`/web `lastUsage`、`9bc0fd658` 默认提供商全开、Phone Use 两条、`62d6acd31`/`1c93ca72c`/`0cd90ef12` 残件等，均待拍板或另立批次。

## 2026-11-11 同步评估（`8a837b27e`..`90269e39d`，6 提交）+ issue 扫描（#2311–#2312）

> fetch 后 `upstream/master` = `90269e39d`（2026-11-10 23:33 HEAD，已发 tag `3.2.0`）；本批 `8a837b27e` 之后共 **6 提交**。本轮**只评不施**。上游侧读 diff；本仓侧以源码 grep 实核（file:line）。注意：本机首次 `git fetch` 走 schannel 报 `SSL/TLS handshake`，改用 `git -c http.sslBackend=openssl fetch upstream` 成功（未改全局 config）。

### 总评

**6 提交：吸收候选 2（P2×1、P3×1）/ 已有等价 1 / 不适用 3**。

本批价值集中在 `d3ef8174b`：它把 10-31 轮就已挂账的「#2271 Mistral 422」从**风险**变成**上游已修**，且顺带修掉 content 块列表解析的**数据丢失**（非流式整段回答丢失、流式过渡帧首段文本丢失）——本仓两处解析逻辑与上游修复前**逐字同构**。`055faeb38` 是 11-10 轮 issue 扫描里挂账的 #2305 关闭提交（当时不在本地 ref），这次随 fetch 到手，改动只有 2 文件、可直接吸收。`88a11a3b2` 的模型面板手动刷新在本仓已有更强实现（模型目录线），不重复造。

### 逐条结论

| 上游提交 | 内容 | 判决 | 依据 / 本仓落点 |
|---|---|---|---|
| `055faeb38` | 快捷消息短按追加并自动换行、长按替换输入框（Closes #2305） | **吸收候选 P3** | 本仓同构两缺口：`ChatInputState.appendText`（`ChatInputState.kt:70`）直接 `append`，**非空时不补换行**；`QuickMessageButton`（`ChatInputCompletions.kt:141-145`）只有 `onClick → appendText`，**无长按替换**。移植 = `appendText` 加「current 非空且不以 `\n` 结尾则补换行」+ `combinedClickable(onLongClick)` 调 `setMessageText`（`:66` 已带 `contentEquals` 比较，符合 TextField Host Rules 的单向写回）+ 长按触感反馈；~1h |
| `88a11a3b2` | 可用模型面板手动刷新（Refs #2281） | **已有等价（更强）** | 本仓模型目录线已覆盖三点：①手动刷新按钮 + 转圈 + 状态文案（`ModelCatalogControls.kt:101` `CatalogProviderStatus`，`ProviderModelCatalogRepository.kt:83` `refresh`）；②失败保留上次列表（`lastComplete` 与 `lastAttempt.error` 分离，`catalogErrorText` 按错误类别 + HTTP 状态显示）；③请求键不含已添加模型——自动刷新只依赖**提供商 id 集合**（`ModelCatalogControls.kt:48-51`），增删/排序模型不触发远端重取。另本仓还有上游没有的缺口汇总（`catalog_missing_aggregate`）与批量刷新 |
| `d3ef8174b` | 修复 Mistral 推理模型多轮对话报 422（Fixes #2271） | **吸收候选 P2**（本仓同构风险已实核） | ①请求侧：本仓对所有 provider 有 reasoning 就发 `reasoning_content`（`ChatCompletionsAPI.kt:699-701`），仅对 Mistral 特判了 `stream_options`（`:388`）⇒ 多轮带历史思考时 422 风险仍在。②解析侧：`content` 为数组时只取 `getOrNull(0)` 的 `thinking`（非流式 `ChatCompletionsAPI.kt:877-889`、流式 `ChatCompletionsStreamDecoder.kt:115-122`）⇒ 非流式整段回答丢失（content 数组走不进 Text），流式「thinking 收尾 + 回答首段」同帧时首段文本被丢弃。移植范围：新增 `parseChatCompletionsContent`（遍历所有块，text/thinking 分别拼接）+ 两处 `parseMessage` 换用 + 请求侧 `host == "api.mistral.ai"` 时把历史思考改成 `content` 开头的 thinking 块且不写 `reasoning_content`。**本仓无 OpenRouter `reasoning_details` 回传**（只有元数据累积，无回传），故不需要上游的 `ReasoningReplayFormat` 三态枚举，用布尔参数即可；~0.5–1 天含 3 个回归测试 |
| `d10fedaf9` | bump version to 3.2.0 | **不适用** | 本仓版本号独立（`1.0.28-beta.x`） |
| `e033a47d3` | update publish skill | **不适用** | 本仓发版流程为 tag 触发 CI（`.agents/skills/publish-release` 未同步） |
| `90269e39d` | README 功能列表（Phone Use 增、暗色模式/多模态删） | **不适用** | 上游产品面文案；本仓 README 独立 |

### issue 扫描（#2311–#2312，2026-11-10 之后新增）

- **#2311 gpt-6 等模型内置图像生成报错 failed requirement（open，3.2.0 用户上报）**——崩溃点是上游 `ConversationRepository.conversationToConversationEntity` 的 `require(no base64 part)`。**本仓同族防线已在**：生成图以 `data:image/png;base64,…` 进 Image part（`StreamChunkHandler.kt:248-256`）→ 生成结束 `Base64ImageToLocalFileTransformer` 转本地文件（注册于 `TransformerChainRegistry.kt:120`）→ 保存前 `sanitizeBase64ImageParts` 再兜底转占位（`FilesManager.kt` convertBase64ImagePartToLocalFile；`ConversationEntityMapper.kt:23` 是 require 本身）。~~上游仍未修（open，无 diff 可借）~~ **勘误 2026-11-19：报告者在 fork 分支 `FYNIXqwq/rikkahub@fix/responses-image-generation` 修了 5 笔（当时扫描漏跟外链 fork 评论）——已复核并部分吸收，见「2026-11-19 issue 复核」。**
- **#2312 自定义压缩提示词（open，需求）**——**已有等价（2026-11-11 复核修正，此前误判为「无自定义位」）**：本仓全局 `Settings.compressPrompt` 可在「设置 → 模型 → 提示词 → 压缩提示词」编辑与一键重置（`SettingModelPromptPage.kt:101`，默认 `DEFAULT_COMPRESS_PROMPT`）；支持 `{content}` / `{target_tokens}` / `{additional_context}`（代码另支持 `{locale}`，UI 变量提示未列出）；手动压缩对话框另有 `additionalPrompt` 附加指令（`CompressContextDialog.kt:151`，注入 `{additional_context}`）。仅与上游要求存在粒度差异：本仓为**全局模板**而非按助手/按会话覆盖，但核心诉求（自定义摘要风格、写作连续性指令）已满足，不立项。

### 本轮实施状态

**评估阶段只评不施**；用户随后指令「开始修复」，`d3ef8174b` 已本地落地（未 commit）：

- **新增 `ChatCompletionsContent.kt`**：`parseChatCompletionsContent` 遍历 content 块列表，分别拼接 text 与 thinking（thinking 内层再遍历 text 块），字符串 content 原样返回。
- **两条解析路径换用**：非流式 `ChatCompletionsAPI.parseMessage`、流式 `ChatCompletionsStreamDecoder.parseMessage`；`reasoning_content` / `reasoning` 字段仍优先。
- **请求侧**：`buildChatCompletionRequest` 按 `host == "api.mistral.ai"` 传 `mistralThinkingReplay`；`buildAssistantMessageJson` 在该模式下**不写 `reasoning_content`**（含 backfill 分支），把历史思考写成 `content` 首块 `{"type":"thinking","thinking":[{"type":"text","text":…}]}`，再跟原有 text/image 块。本仓无 OpenRouter `reasoning_details` 回传，故用布尔开关而非上游三态枚举。
- **测试**：新增 `ChatCompletionsMistralContentTest`（5 例：流式过渡帧、非流式块列表、字符串兜底、Mistral 回传形状、默认仍回 reasoning_content）；`ChatCompletionsAPIMessageTest` 反射 helper 补第 5 参。`./gradlew :ai:testDebugUnitTest` **532 项 0 失败**。
- **`055faeb38` 快捷消息也已落地（本地未提交）**：`ChatInputState.appendText` 非空且不以换行结尾时自动补 `\n`；`QuickMessageButton` 改 `combinedClickable`，长按触感反馈 + `setMessageText` 整段替换。`ChatInputTextUpdatesTest` 补 2 项并更新追加断言；真机 PJX110 验证：空输入短按无前导换行、二次短按自动换行、长按整段替换均通过。
- **未做**：`#2311` 待真机核验（2026-11-19 已复核关闭，见「2026-11-19 issue 复核」）。Mistral 真机验证需自建 `api.mistral.ai` 的 OpenAI 兼容 provider 并做「带历史思考的多轮」对话。
- **附带修复（非上游批次）**：真机验证时复现 `MemoryTriggerBootReceiver` 在「startKoin 推迟到换库之后」窗口内解析 Koin → `NoDefinitionFoundException` 崩溃（安装后 ROM 重投 BOOT_COMPLETED 触发）；改为独立 scope + `RikkaHubApp.awaitBootReady(8s)`，等不到即放弃（下次启动 reconcile）。真机两轮 BOOT 重投无 FATAL。详见 `docs/changelog/2026-11.md` 同日条目。

## 2026-11-14 同步评估（`90269e39d`..`64452581d`，5 提交，上游 3.2.0 收口批）

> fetch 后 `upstream/master` = `64452581d`（tag `3.2.0`）。前 22 条（`fe5a28f9a..90269e39d`）已在 11-10/11-11 两节评过并多数实施，本节只覆盖剩余 5 条。**勘误 11-11 节**：「仍未动 `bcc649abc` 轮中压缩、`0cd90ef12` 残件」已过时——本仓源码 grep 实核：轮中压缩已落地（`GenerationHandler.kt:342`、`:1377-1419`，明引 bcc649abc），自动压缩开关在 `Settings.kt:219`（**有意默认 false**，上游 `66149047e` 默认 true 不跟）。

### 总评

**5 提交：吸收候选 1（P1）/ 已有等价 1 / 不适用 3**。另两项闭环确认：#2271 本仓独立修复（`ChatCompletionsContent.kt` 等）与上游 `d3ef8174b` 语义一致，**挂账正式关闭**；Phone Use 上游已迭代三件（见 11-10 节观察，本仓不跟）。

| 上游提交 | 内容 | 判决 | 依据 / 本仓落点 |
|---|---|---|---|
| `c1c3c4d12` | `message_node` 加 `(conversation_id, node_index)` 复合索引（上游 DB 32→33，纯索引迁移 33 行） | **吸收候选 P1（本轮唯一）** | 本仓 `MessageNodeEntity.kt:19` 仍只有单列 `Index("conversation_id")`，读路径同构命中（`MessageNodeDAO.kt:31` 全量 ORDER BY、`:36` LIMIT/OFFSET 分页，长会话平方级）。落点：加复合索引、删旧单列索引，version 68→69 写 `Migration_68_69` + schema json，低风险高价值，~0.5 天含护栏测试 |
| `66149047e` | 自动压缩上下文默认开启 | **不跟（有意保守）** | 本仓自动压缩默认关是净化观察期口径（见 [[context-purification-design-state]] 记忆），上游默认 true 的行为差异是有意为之 |
| `3adeba476` | 请求体日志只在调试构建打印 | **已有等价（更严）** | 本仓 `ChatCompletionsAPI.kt:120` 打 `summarizeRequestBody` 摘要、`:334` 仅打长度，release 泄漏面更小 |
| `64452581d` / `b10c16857` | Phone Use：截图位图即用即收 / 微信入禁操作名单 | **不适用** | Phone Use 是上游 github 渠道专属线（`app/src/github/` source set），本仓无此功能；无障碍高权限功能的克制边界（黑名单+前台不操作+悬浮窗可停）已记观察 |
| — | 通知权限提示（`62d6acd31`，11-10 节 P3 候选）仍未动 | 挂账 | 纯 UX 小件，与定时任务通知开关一起做 |

### 后续

- `c1c3c4d12` 待用户拍板后实施（DB 68→69）。
- Phone Use 整线（`25b70392a` 无障碍操作手机，工具面 8 类 action、0-1000 网格坐标）记为**大特性观察**：安全边界设计克制（支付/银行/微信黑名单 + 本应用前台不操作 + 悬浮窗可见可停），若本仓将来做同域功能可参考其黑名单与渠道隔离（github source set 剔除 Play 构建）写法。

## 2026-11-17 同步评估（`64452581d`..`bfac2440c`，14 提交，上游 3.3.0）

> fetch 方式：本机 7890 代理挂（https 走 127.0.0.1 全部连不上），改走 SSH：`git fetch git@github.com:rikkahub/rikkahub.git +master:refs/remotes/upstream-fresh/master`（未改 remote 配置）。上游同批发了 tag `3.3.0`（版本号 `eb33917e4`）。

### 总评

**14 提交：候选 5（P2×2、P3×3）/ 已有等价 2 / 不同构免疫 1 / 不适用 6**。issue #2330（段落拆分）、#2331（DeepSeek 语音）、#2333（超大设置 OOM）、#2335（后台任务滚动）均由本批关闭。本批与 11-15 本仓独立修复正面撞题一次（thoughtSignature 兜底——两仓同日独立修复同一问题，互证）。

| 上游提交 | 内容 | 判决 | 依据 / 本仓落点 |
|---|---|---|---|
| `f93764e6a` | **DeepSeek 当前分支聊天记录导入**（importer 265 行 + 测试 308 行） | **已有等价（本仓更强）** | 本仓 11-15/16 刚落地 DeepSeek 导入线：分支树折叠、确定性 UUID 幂等 + 前置判重、单会话异常隔离、导入互斥锁、READ_LINK/token 丢弃口径；上游仅线性「当前分支」、无幂等判重。可对照其 308 行测试补本仓漏测场景 |
| `fab0c077d` | **工作区挂载共享存储目录**：`/storage` 目录 bind 进 Rootfs，命令/终端/文件工具共用挂载表，DB 33→34 | **候选 P2 → 已落地（2026-11-17）** | 用户拍板走上游轻量方案（同路径 bind），本仓 SAF/快照重草稿保持未实施。落地：workspace 模块 `WorkspaceBindMount.writable` + `WorkspaceLayout.approvalRoots`（最长匹配 + `.`/`..` 归一化防绕过）+ `WorkspaceManager.layout(extraMounts)`/`mountsOf`/`requireMountsAvailable` → `WorkspaceMountUnavailableException`（挂载失效显式报错，不静默落回 Rootfs）；app 侧 `WorkspaceStorageMount` + `workspaces.storage_mounts` 列（DB 74→75 AutoMigration）+ `extraBindMounts()`（rootfs 工作区才下发）；文件工具写审批从硬编码 `WRITABLE_ROOT_PREFIXES` 改为 `layout.isWritable`（writable 挂载免审批）；终端接线 `createLocalTerminalTransport(extraMounts)` + 启动失败 `errorMessage`；提示词追加挂载清单 + link2symlink 不可用警告；卡片 Android 11+ 才露（本仓无 productFlavors，`MANAGE_EXTERNAL_STORAGE` 声明在主 manifest，无渠道隔离）；共享存储路径按当前 Android 用户取（`Environment.getExternalStorageDirectory`），`/sdcard` 等别名归一 |
| `27976e4da` | **安全模式清超大设置**（#2333）：超大世界书致设置 JSON 落盘 OOM、每次启动首写重现=循环闪退；安全模式列 >500 万字符字段、走 `SettingsStore.update` 内存+盘同清 | **候选 P2 → 已落地（fork `8a5d2f241`，2026-11-17）** | 本仓重写：`RESETTABLE_LARGE_KEYS` 白名单 + `collectLargeStoredFields` 纯函数（不解码看原始长度）+ `resetStoredField` 直接 `edit { remove(key) }`（本仓 decode `?: 默认值`，删 key 即默认，比 update 整份写回更稳）；UI 按钮顺序同步调整；测试 `SettingsStoreLargeFieldsTest` |
| `f361bbc11` | **DeepSeek TTS/ASR**：TTS `/v1/tools/tts` 整段合成（pcm 补 WAV 头，stella/tide 音色）；ASR `/v1/tools/asr` 非流式，120s/8MiB 强制切段；抽出共享 `pcm16ToWav` | **候选 P3 → 已落地（2026-11-28/29 核实，另一会话实施）** | speech 模块已接 `DeepSeekASRController`（`/v1/tools/asr` 非流式）+ TTS stella/tide 音色进 `TTSProviderConfigure` |
| `cfb7d9613` | **助手回复按段落拆多气泡**（#2330）：按空行拆，代码块/公式块内空行不拆、列表缩进延续归同段；只影响显示 | **候选 P3 → 已落地（fork `8a5d2f241`，2026-11-17）** | `MarkdownParagraphs` 原样移植 + 8 条单测全收；本仓 ChatMessage 为 slice/外观重构版，接线点改在 `MessageTextContent`（仅气泡模式、非切片/非预渲染路径，每段独立气泡、流式只最后一段 streaming）；入口在显示页气泡开关下 |
| `2898c3dea` | **Gemini 单独 thoughtSignature part 兜底** | **已有等价** | 本仓 d6f8140d1（11-15）同日独立修复同一问题，互证 |
| `14d60e44e` / `d3f128f34` | Gemini trace 回放测试（thoughtSignature 完整回传 / Gemini 4 混用本地函数与 Google Search 流式 trace） | **不移植（2026-11-17 定案）** | 修复已落，但本仓无整套 trace 录制/回放基建（`tools/trace/traces.yml`/`StreamTraceReplayTest` 均不存在），超出 test-only 范围；thoughtSignature 已有 `GoogleStreamDecoderTest` 等覆盖 |
| `a75f3f9cd` | 测试连接弹窗点搜索框后自动关闭：dialog 挂在 AnimatedVisibility 工具栏下，键盘弹出宿主被移出 composition | **不同构免疫** | 本仓 `ProviderConnectionTester` 宿主在 CardGroup/FlowRow 常驻节点（`SettingProviderDetailPage.kt:281`），无 AnimatedVisibility 宿主链；AGENTS.md TextField 宿主规则覆盖此坑族 |
| `8e2afbd3c` | 后台任务详情长命令展开后无法滚动（#2335，命令块限半高内部滚动） | **不适用** | 本仓后台任务 UI 为自研任务中心（领先上游一代），无 `BackgroundTasksSheet` |
| `90ef90b76` | Vertex 服务账号支持 Interactions API | **自研落地（同日晚）** | 判「不跟」当晚本仓自研接入 Vertex Gemini Interactions API（`e9569d4db`，默认关、无状态开关，复用 OAuth 与提供商代理，保留流式思考签名与工具续轮、省略无参工具 parameters），后续 `d73a6735c`/`de89a7105`/`484107bb5` 补 Deep Research 与增量续接——与上游该线**殊途同归**，后续上游在此线的新提交改按「已有等价」复核 |
| `7677f649f` | Phone Use：后台生成期间悬浮窗保持亮屏 | **不适用** | Phone Use 线本仓不跟（github 渠道专属） |
| `eb33917e4` / `bfac2440c` | bump 3.3.0 / 发布 skill 压缩 mapping 再上传 | **不适用** | 版本号与发布基础设施，本仓发布流程独立 |

### 后续

- ~~`fab0c077d` 与安全模式两件 P2~~ 两件均已落地（安全模式 `8a5d2f241`、工作区挂载 2026-11-17）；DeepSeek 导入补测与 DeepSeek TTS/ASR 两件 P3 排期随缘。
- Gemini trace 回放可在下次动 ai 模块测试时顺手补。

## 2026-11-18 同步评估（`bfac2440c..41d77f1ed`，2 提交）

> fetch 方式：SSH（`git fetch git@github.com:rikkahub/rikkahub.git` 入 Neomix 仓内 `upstream-fresh/master`，未改 remote）。本轮规模小：上游 2 提交，**候选 2（均 P3，只评不施）**，无 issue 新增。

| 提交 | 实质 | 判定 | 理由/前置 |
|---|---|---|---|
| `63a5192d8` | **消息概览标出上下文压缩点**：`ChatListPreview.kt` +82 行——压缩检查点在消息概览里单独显示为色调卡片，点击跳到对应位置，**摘要文本参与概览搜索** | **候选 P3 → 已落地（2026-11-28/29 核实，另一会话实施）**：概览条目 = 消息节点 + 压缩检查点卡片（ChatList.kt:1195） | 本仓有同构宿主：`ChatList.kt` 自研 `ChatListPreview`（搜索 + 按节点跳转，`ChatList.kt:1021`）且主列表已有 `CompactionCheckpointRow`（`ChatList.kt:646`）。实核缺口两点：① 概览列表直接用 `conversation.messageNodes`（`ChatList.kt:1048`），压缩摘要存在 `compressionSummaries` 不在其中——**摘要不可搜**；② 概览无压缩点标识行。落点 = 概览列表头部插压缩点卡片（复用 `onJumpToMessage` 跳转）+ 搜索流把摘要文本并入匹配源。与 11-10 候选 `5b7ca774b`（对话地图滑动卡顿，本仓自研实现已在档）同域不冲突 |
| `41d77f1ed` | **快速入门页 + 未配置模型提示卡片**：quickstart 双 tab（通用引导按步骤显示完成状态 / DeepSeek 导入）；聊天列表找不到可用模型时显示提示卡；未配置提供商警告卡改跳快速入门；`DeepSeekMigrator` 从 BackupVM 抽出（避免初始化请求 WebDAV/S3 列表） | **候选 P3（需拍板，onboarding 线）** | 本仓无 QuickStart/引导页（grep 零命中）。拆开判：① **通用引导 tab + 未配置模型提示卡**可取——本仓是公开发行的 fork（v1.0.27+），新用户同样「没模型到处找」；② **DeepSeek tab 不跟**——本仓 DeepSeek 导入自研线更强（分支树/幂等/隔离，见 11-17 轮 `f93764e6a` 判已有等价）；③ `DeepSeekMigrator` 抽取手法（页面复用前把重初始化逻辑从 VM 里剥出来）是**判据级**：本仓 `BackupVM` 同构（初始化即请求 WebDAV/S3），若做引导页需同款剥离。与用户 2026-11-10 拍板不跟的推荐提供商弹窗线（`bbae6d3a7`）性质不同——弹窗是打扰式推荐，这是被动式引导，不冲突 |

### 后续

- 两件均待用户拍板；`63a5192d8` 成本低（同构宿主现成），可与「一轮中途压缩」（11-10 候选）等压缩域批次一起排。
- quickstart 若立项，建议只移植通用 tab 的**步骤完成状态检测**思路（按当前设置逐项判定），UI 按本仓 CardGroup 自研。

## 2026-11-18 二次同步（`41d77f1ed..ce0e3607a`，3 新提交）

> fetch：upstream HTTPS 直连（本机 7890 代理未运行，`-c http.proxy=` 绕过）。本轮 3 新提交，**移植 1 / 已等价 1 / 不适用 1**，已移植件随本地提交。

| 提交 | 实质 | 判定 | 理由/前置 |
|---|---|---|---|
| `a8508e232` | **Android 9/10 导入含 `#` 文件名附件崩溃**：`URLConnection.guessContentTypeFromName` 在 `#` 位于最后一个 `.` 之前时以负长度 substring 抛异常（#2346）；上游抽 `guessMimeTypeFromFileName` 只传扩展名，导入与 S3 上传共用 | **已移植（2026-11-18）** | 本仓同款崩溃面在 [RemoteFileStore.kt:249](../../app/src/main/java/app/androidrik/rikkahub/data/files/RemoteFileStore.kt#L249)（S3 上传猜 MIME；本仓 DeepSeekImporter 的 mime 由导入器显式传入，无该调用）。落点：`utils/StringUtils.kt` 新增 `guessMimeTypeFromFileName`（扩展名过滤 + `x.$ext` 假名调用）+ RemoteFileStore 换用；测试补 `#` 文件名/无扩展名用例（StringUtilsTest） |
| `ce0e3607a` | 允许删除内置默认助手（原删除按钮禁用 + 设置规整按 id 补回）；空列表才恢复默认；删除走 AppScope + 按最新列表检查数量后再清理；assistantId 失效时改选剩余第一个 | **不移植（本仓已等价）** | 本仓 `AssistantVM.removeAssistant` 早已同构且更强：全部内置助手可删（`removedAssistantIds` 墓碑）、防删光（`size <= 1` 守卫）、AppScope 清理（注释明确同款理由）、指针显式重置 |
| `2cd6acac2` | 开 VPN 时应用内更新包下载失败：去掉 `setAllowedNetworkTypes` 限制 | **不适用** | 本仓无 `UpdateChecker`/应用内更新线 |

## 2026-11-21 同步（`ce0e3607a..a2479770a`，4 新提交；含借鉴克隆与上游 issues 扫描）

> fetch 全部走 SSH 重写（本机 7890 代理未运行，HTTPS 直连不稳）。上游 4 新提交 **移植 1 / 已同版 1 / 不适用 2**。

### 上游提交

| 提交 | 实质 | 判定 | 理由 |
|---|---|---|---|
| `1ed0a77cc2` | 新增商汤日日新（SenseNova）图标（Closes #2357）；NVIDIA 匹配扩展 `nemotron|英伟达` | **已移植（2026-11-21）** | 本仓 [AIIconMatcher.kt](../../app/src/main/java/app/androidrik/rikkahub/utils/AIIconMatcher.kt) 同构；落点 matcher 两处 + `assets/icons/sensenova-color.svg` |
| `358e2931bf` | bettertext 升级 v0.1.6 | **已同版，无动作** | 本仓 libs.versions.toml 已是 v0.1.6 |
| `a2479770a3` | ci: 打 tag 自动构建发布工作流 | **不适用** | 本仓发布线独立（无 tag 发布工作流需求） |
| `a9e9e53a9a` | ci: 移除自动关闭模板 Issue 的工作流 | **不适用** | 纯上游 CI 治理 |

### 借鉴克隆状态

- `rikkahub-pro` / `rikkahub-agent-src` / `rikka2-my_feature_open` / `rikka2yui`：无更新。
- `rikkahub-resources`：仅新 tag `v1`，无内容增量。
- `rikkahub-sillytavern-android`（huadeng 分支 8 新提交）：`f1fb96913` Gemini thoughtSignature 兼容——本仓 GoogleProvider 已处理（读 part 内 `thoughtSignature`）；`d4238d3db` Mistral 块列表解析统一——本仓无独立 MistralProvider（走 OpenAI 兼容 `ChatCompletionsContent`），不适用；`c988e47d7`/`15fda5f24`/`6d3301554` 为该 fork 特有的世界书/随机宏/会话绑定域，本仓无对应域。
- `BiliPai`（19 提交，v0.9.1→0.9.2）：播放器缓冲指示器/评论区长按菜单/设置搜索等，多为播放器领域特化；`5eb28b669` 列表触感与页面转场可留台账观察，本轮无必移项。

### 上游 open issues 扫描（14 个，按本仓域相关度）

与本仓近期工作域直接相关的候选：

1. **#2362 记忆注入按助手关闭/精简**（RP 场景；Learning Mode 不应强制覆盖）——与本仓记忆域（文件记忆历史/回收站）匹配，产品决策类。
2. **#2361 安全模式页增加导出数据**——与本仓刚落地的安全模式清超大设置（`8a5d2f241`）配套，值得排。
3. **#2365 发送图片 OOM 导致会话永久卡死**——bug 风险类（base64 编码进内存），需排查本仓图片发送路径是否同款。
4. **#2348 工作区提示词自定义**——与 workspace 域（挂载共享存储提示词）匹配。

其余：#2371 流式回复锚定滚动模式、#2370 生图路径自定义与提示词优化、#2369 横屏全屏聊天、#2368 导出时间戳选项、#2363 电池优化白名单、#2358 公式左滑进对话地图冲突、#2356 测试功能不支持供应商重写、#2355 ModelScope 媒体生成、#2353 无障碍服务失效、#2344 ASR 录音常亮、#2343 模型确认点击/滑动位置。

### 已关闭 issue 复核：#2335（后台任务详情无法滚动）

> 用户指定复核（2026-11-21）。issue：AI 起 `run_in_background` 后点进任务详情 sheet，命令代码块展开（20+ 行）后把页面撑爆——sheet 无滚动容器、日志区被挤掉、长命令后半段不可见。上游 11-16 当天修复关闭（completed）；修复后结构 = 外层 `verticalScroll` + 代码块 `heightIn(max)` 内部滚动 + 日志区 `reverseScrolling` 贴底（见 upstream/master `ui/components/ai/BackgroundTasksSheet.kt`）。

**不移植（本仓无同款问题）**：本仓没有上游那个 chat 侧 `BackgroundTasksSheet`；后台任务 UI 是自研三件套（[WorkspaceToolUIs.kt:877](../../app/src/main/java/app/androidrik/rikkahub/ui/components/message/tools/WorkspaceToolUIs.kt#L877) 启动卡标题截断 40 字符、状态卡输出尾部限 8 行 `maxLines`）+ 详情页任务行（命令预览 60 字符单行省略，[WorkspaceBasicTab.kt:529](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/extensions/workspace/WorkspaceBasicTab.kt#L529)）。设计上没有「展开完整命令块」的交互路径，撑爆场景不存在。若未来给任务卡加命令展开交互，需按上游修复结构办：展开块必须 `heightIn(max)` + 内部 `verticalScroll`，宿主保持滚动容器（与 AGENTS.md TextField 宿主规范同族）。

## 2026-11-19 issue 复核（#2311 关闭 + fork 分支评估 + mimeType 吸收）

> 起因：复核 11-11 节 issue 扫描时发现「上游无 diff 可借」是**漏判**——#2311 唯一评论是报告者指到自己 fork 分支 `FYNIXqwq/rikkahub@fix/responses-image-generation`（5 笔提交，2026-11-10/11），扫描时只看了 upstream/master 没跟外链。今日全量拉取复核。issue 本体：上游仍 OPEN、无上游修复提交；崩溃机制 = Responses API `image_generation` 服务端工具把 data URL 图片写进 Image part 后，**ChatPage Paging collect 驱动的随流式写库**撞上 `conversationToConversationEntity` 的 `require(no base64 part)`（上游源码 :392）。

### fork 5 笔逐条判决

| fork 提交 | 实质 | 判决 |
|---|---|---|
| `6b901177e` | 核心修复：落库前持久化生成图。**保留 require（只加 message）**、改数据侧：mimeType 感知 data URL、流式空占位不落库（`decodeGeneratedImage` 返 null）、仅头部解码防内存暴涨 | **核心语义本仓已等价覆盖**（见下「结构性免疫」）；mimeType 部分今日吸收 |
| `63d0e64f3` | 模型级生图参数设置（280 行 UI + ChatRequestFactory +85/-9） | **不吸收**：本仓阶段 4 M1 `modelCapabilities`（66292d343）形态更强（能力+凭据引用） |
| `750de4fb5` | GPT Image 2.5 与聊天推理隔离（TwoStepImageSession +117） | **不吸收**：Response API 原生工具行为优化，非崩溃修复；本仓统一媒体生成线已自建管线 |
| `6138b4da4` | GPT Image 2 省略 complexity 参数 | **不吸收**（同上） |
| `c782bbbe9` | native Responses 生图前先 plan（IndependentImageToolSession +151） | **不吸收**（同上） |

另 fork 解码器带 `completeImage` 终态兜底（`response.completed` output 数组补收漏图 + `completedImageIds` 去重，避免 output_item.done 与终态响应双发图片）——**未吸收**：本仓 `output_item.done` 路径已守空 result（`takeIf(String::isNotEmpty)`），双发场景未实见，留观察。

### 本仓结构性免疫（#2311 观察项正式关闭）

关键差异在**写库拓扑**：上游崩溃栈是 `ChatPage → Paging collect → insertConversation`（流式期间随时写库）；本仓 `insertConversation` 调用点仅 ChatService:603/:3291 + 备份导入 + DebugVM，**无 UI 驱动的随流式写库**。三条生成写库路径全部先转图：① 正常完成走 transformer 链 `onGenerationFinish`（GenerationHandler.kt:709，注册于 TransformerChainRegistry.kt:120）；② 半截失败草稿（#1812）ChatService.kt:2183 显式 convert（注释注明「Failure skips onGenerationFinish」）；③ 停止生成 `persistStoppedGeneration`（ChatService.kt:3986，NonCancellable）。converter 本身永不抛：`sanitizeBase64ImageParts`（FilesManager.kt convertBase64ImagePartToLocalFile，P1-6）失败降级为可见占位文本并递归处理 Tool.output 嵌套图。`ConversationEntityMapper.kt:23` 的 require 保留为 tripwire（与 fork「保留 require」哲学一致）。

**勘误**：11-11 节防线第三层原写「`Base64ImageSanitizer`」类名不存在，实为 `sanitizeBase64ImageParts` helper；`ConversationEntityMapper.kt:23` 引用是 require 本身非兜底点。

### 吸收件：ImageSnapshot mimeType 感知（fork `6b901177e` 局部）

- `StreamChunk.ImageSnapshot` 新增可空 `mimeType`（null = decoder 未知 → handler 保留部件已有前缀，**不覆盖** ImageStart 已设的非 png mime——Google 线 ImageStart 带真 mime；全仓只有 Responses decoder 发 Snapshot）。
- `StreamChunkHandler` 两分支：冷启动 `data:{mime ?: png}`；替换优先 `chunk.mimeType` → 部件已有前缀 → png（fork 同构）。
- `ResponseApiStreamDecoder` 两发射点（output_item.done / partial_image）传 `output_format` 派生 mime；新增 `JsonObject.imageGenerationMimeType()`（ResponseAPI.kt，fork 同款映射 jpeg/jpg/webp→真 mime，缺省 png）。
- 测试 +3：handler 冷启动 mime / 不降级 ImageStart mime / decoder 透传（ResponseApiStreamDecoderTest 11 项、StreamChunkHandlerTest 12 项全绿）。
- 未动：`Message.kt` 非流式合并路径的 png 前缀（raw base64 场景 mime 本质未知，fork 亦未动）。

## 2026-11-21 issue 排查：#2349（KaTeX `\fcolorbox` 文本模式报错——**非回归，不跟**）

> 上游 [#2349](https://github.com/rikkahub/rikkahub/issues/2349)（closed as answered）：用户 2.5.6 → 3.3.0 后，用 LaTeX `\fcolorbox` 包 `array` 做的「群聊头部」模板显示红色源码，2.5.6 正常出框，疑为回归。

### 根因（re-ovo 定性：非回归，渲染引擎更换的语法差异）

- 2.5.6 用 **JLatexMath** 渲染，语法宽松；3.x 换成 **KaTeX 兼容渲染器**（bettertext-latex），按 KaTeX 规则解析。
- KaTeX 规则：`\fcolorbox`（及 `\colorbox`）第三个参数是**文本模式**，不能直接放 `\begin{array}` 这类数学环境 → `Can't use function '\begin' in text mode` → 渲染失败显示源码。同段代码放 KaTeX 官网或其他 KaTeX/MathJax 网页一样报错。
- 解法（用户侧/模板侧）：在第三参数里用 `$...$` 把 array 包回数学模式——`\fcolorbox{…}{…}{$\begin{array}{l}…\end{array}$}`。若模板来自预设/提示词，改模板即可。

### 对本仓判定：**无需行动**

- 本仓同用 bettertext-latex，行为与上游 3.x 一致——这是引擎语义差异而非缺陷，**无 diff 可借**（上游未改渲染器，answered 关闭）。
- 时间线相关性：本仓 2026-11-21 刚 bump bettertext `v0.1.6`（多重积分/度数符号宽度修复），与本题同属 bettertext-latex 但无交集；未来若上游用户再报「旧版能渲染新版不能」的 LaTeX 问题，先查 JLatexMath→KaTeX 语义差异再看 bettertext 更新。
- 附带认知：re-ovo 明确建议 LaTeX 只用于数学公式、别拿来模拟 UI——本仓提示词类文档如出现 `fcolorbox+array` 组合模板，按 KaTeX 语义书写。

## 2026-11-21 issue 立项：#2294（压缩范围预览与压缩记录展示——自研方案）

> 上游 [#2294](https://github.com/rikkahub/rikkahub/issues/2294)（报告者 Caellux）：① 压缩执行前预览并确认本次被压缩的消息范围（起止边界片段）；② 压缩摘要显示序号/条数/时间；③ 压缩历史显示当前未压缩数与总数。上游以 `63a5192d8`（消息概览标压缩点，11-18 已列候选未移植）关闭，**未覆盖报告者主需求，报告者反驳成立**——本仓自研。用户拍板立项，方案已定稿：[design-compression-confirm.md](../design/completed/design-compression-confirm.md)（手动压缩两阶段对话框预览确认；DB 78→79 加 `seq`/`batch_count`；折叠行「现 N 条（总 M 条）」；自动/中途压缩不加确认）。待实现。

## 2026-11-21 issue 立项落地：#2368（导出标注消息时间戳——贴本仓体系）

> 上游 [#2368](https://github.com/rikkahub/rikkahub/issues/2368)（报告者 FENICEV，enhancement）：希望在导出的 md 文件里增加用户发送的时间戳，便于回顾。上游当天由 re-ovo 以 [`e4646a772`](https://github.com/rikkahub/rikkahub/commit/e4646a772e3e8313cebc94bce01e0cedc4d774b9) 关闭（completed，`a2479770a3` 之后的 1 新提交）。

### 上游修法（+2/-1，仅 Markdown 导出）

`buildMarkdownExport` 角色行 `$role:\n\n` → `$role · *${message.createdAt.toJavaLocalDateTime().toLocalString()}*:\n\n`——**无条件、无开关**，所有消息（含 User）角色后附本地化时间（到秒）。

### 本仓吸收落地（用户拍板「立项，贴本仓体系」）

- **数据层**（[ExportDisplayLabel.kt](../../app/src/main/java/app/androidrik/rikkahub/data/export/ExportDisplayLabel.kt)）：`ExportDisplayConfig` 加 `timestamp: ExportTimestampMode`（`HIDDEN` 默认 / `SHOW`），serde 缺字段回默认值、旧 JSON 兼容；新增 `resolveExportMessageTimestamp`（`yyyy-MM-dd HH:mm`，与 `{date}`/`{time}` 占位符同口径，无秒）。**与上游最大差异：走本仓三级覆盖体系（消息 > 会话 > 全局）+ 默认关**——默认关闭贴本仓「隐私显式打开」哲学（时间戳属个人作息信息），存量导出产物不变。
- **三导出器统一接线**：Markdown 角色行 `**User** · *2026-11-21 14:30*:`（模型标签括号后接时间，[ExportMarkdown.kt](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ExportMarkdown.kt#L42-L65)）；HTML 角色行 `.message-time` span（[ExportHtml.kt](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ExportHtml.kt#L134-L142)）；PNG 消息头 bodySmall 时间 Text（[ExportImage.kt](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ExportImage.kt#L501-L545)）。上游只动了 Markdown，本仓按自家「三处共用同一决策点」惯例全覆盖。
- **全角色生效**：本仓 `resolveExportModelLabel` 对非 assistant 返回空，issue 主诉求（用户消息时间）上游修法恰好覆盖了这一点——本仓时间戳 resolver 不分角色，User/System 都标注。
- **UI**：`ExportDisplaySchemeSheet` 加「消息时间戳」档位 chips + 预览样例行（[PersonalizationEditors.kt](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/components/PersonalizationEditors.kt#L621-L637)）；设置页摘要行加状态（设置页 [SettingPreferencesUIPage.kt](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesUIPage.kt)）；会话/消息级覆盖复用同一面板自动继承。
- **strings 三语**（en/zh/zh-rTW）+ 单测 3 条（默认关 / User 消息 SHOW 格式 / 时分补零），`ExportDisplayLabelTest` 全绿。



## 2026-11-22 问题排查：原版导入聊天记录后「压缩历史」入口消失

用户反馈导入前能在聊天加号菜单看到「压缩历史」，导入后该项消失。截图未提供原版版本、导入方式或导入后的助手设置，以下依据源码判断可能的触发路径。

- **优先排查会话所用助手的「上下文消息限制」。** 原版 3.3.0 只在 `assistant.contextMessageLimit <= 0` 时渲染该入口，默认值 `0` 表示不限。原版备份还原会读取 `settings.json` 中的助手设置，导入的会话也可能关联到另一个助手。这两种情况都可能让会话用到正数限制。验证时保持会话不变，把它所用助手的限制设为 `0`，重新打开加号菜单。入口恢复即可确认触发了这条显示规则。 [原版入口条件](https://github.com/rikkahub/rikkahub/blob/3.3.0/app/src/main/java/me/rerere/rikkahub/ui/components/ai/FilesPicker.kt#L223) · [助手解析](https://github.com/rikkahub/rikkahub/blob/3.3.0/app/src/main/java/me/rerere/rikkahub/data/model/ConversationConfig.kt#L94) · [备份恢复](https://github.com/rikkahub/rikkahub/blob/3.3.0/app/src/main/java/me/rerere/rikkahub/data/sync/BackupManager.kt#L138)
- **旧版还存在矮屏裁切。** 原版 3.1.1 的加号面板主列表无法滚动，排在底部的压缩入口可能被挤出。上游 `a046505a6` 为主列表加了滚动，3.1.2 已包含该修复。 [上游 #2258](https://github.com/rikkahub/rikkahub/issues/2258)
- **本仓判定。** Neomix 的加号菜单始终渲染「压缩历史」，容量面板也可打开同一个压缩对话框。加号面板已在 `64e808d6a6` 加入滚动。助手的条数限制仍参与请求上下文组装，因此导入这项设置会影响发给模型的历史范围，同时两个压缩入口照常显示。当前源码已覆盖以上两条入口消失路径，本次未用原反馈的备份做真机复现。 [加号面板](../../app/src/main/java/app/androidrik/rikkahub/ui/components/ai/FilesPicker.kt#L153) · [压缩入口](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatPage.kt#L996) · [请求组装](../../app/src/main/java/app/androidrik/rikkahub/data/ai/PromptAssembly.kt#L282)

## 2026-11-23 同步（`a2479770a..2435dbdf4`，5 新提交；含 BiliPai 与上游 issues 扫描）

上游 3.3.1 发版批。5 条中 1 条版本号、2 条已有等价、2 条候选。

| 提交 | 实质 | 判定 |
|---|---|---|
| `2435dbdf4` | bump 3.3.1 | 不适用（版本号） |
| `2d93676e4` | **安全模式页支持导出/导入备份**（Closes #2361）：崩溃进不去主界面时在安全模式页导出完整备份（设置/聊天记录/附件）或导入覆盖后重启生效；**Room 打不开库（迁移失败/降级安装）时改为只读打开库文件直接拍快照，保留盘上 schema 版本，恢复时再走迁移** | **候选 P2**。本仓 `SafeModeActivity` 目前只有清超大设置。可移植判据：① 安全模式页加导出/导入入口复用 `BackupManager`；② 「只读拍快照绕过 Room 迁移失败」是关键判据——本仓 BackupManager 依赖正常打开 Room，迁移失败场景同样兜不住 |
| `fbfb9926f` | Google 模型列表缺 displayName 时回退 modelId（原来 `!!` 让整个列表解析失败） | **已有等价**：本仓模型目录走 [ModelCatalog.kt](../../ai/src/main/java/app/androidrik/ai/provider/ModelCatalog.kt#L214) `catalogString("displayName") ?: id`，天然兜底，无 `!!` 炸点 |
| `48a68f873` | 模型名最多显示两行 | **已有等价**：本仓 #2320 已改 `ModelList` maxLines=2（2026-11-15） |
| `b7cf74ddc` | **PhoneUse：识别被系统停掉的无障碍服务并提示重开**（#2353）：ColorOS 等划掉最近任务会停服务但设置仍显示开启；区分「没开」与「勾选但服务未运行」，工具调用时最多等 2 秒连接，仍未连上提示关掉重开+最近任务锁定+允许自启动；本地工具页红字/开关按两种状态分别显示，从系统设置返回时重查 | **候选 P2 → 已落地（2026-11-28/29 核实，另一会话实施）**：PhoneController.kt:131-「勾选了不代表服务在运行」状态区分已落 | 本仓 PhoneUse 同构存在；判据与上游逐字对齐（状态区分 + 等待窗口 + 引导文案 + resume 重查） |

### 上游 issues 扫描（#2363–#2379，2026-11-21 后新增）

- **#2363**（设置通知增加「请求电池优化白名单」）→ **已有等价**：本仓定时任务页已做电池优化白名单检测+跳转（2026-11-21）。
- **#2366/#2367**（bettertext 多重积分公式挤压）→ **已修**：本仓 2026-11-21 已 bump bettertext `v0.1.6`。
- **#2372**（`conversation_search` 未按当前助手过滤跨助手串台）→ **已有等价**：本仓工具族原生按 `assistantId` 过滤（[ConversationTools.kt](../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/ConversationTools.kt#L99-L100)）。
- **#2374**（压缩上下文按钮丢失）→ 本仓加号面板常驻压缩入口（2026-11-22 排查已覆盖显示规则与矮屏两条路径），暂判不适用。
- **#2375**（异步生图 API 客户端不显示已生成图片）→ 本仓 mediagen 独立实现，**待复核**其 API 轮询/取图路径是否同构。
- **#2376**（模型页自定义 body 的 tools 字段覆盖助手本地工具）→ 本仓支持自定义 body，**待复核**合并语义。
- **#2377**（长时间 Phone Use 后崩溃）→ **待复核**，与 `b7cf74ddc` 候选一起排查 PhoneUse 稳定性。
- **#2379**（删除记忆 md 后做梦无法再生成）→ 本仓做梦/记忆同构，**待复核**删除路径的状态机。
- **#2371**（流式回复锚定开头的第三种滚动模式）→ 已实施（2026-11-26）：`DisplaySetting.chatListScrollMode` 三态（bottom/anchor_start/none）+ `migrateScrollMode()` 读时迁移（旧 `enableAutoScroll=false` → NONE，三处 decode 点套用），ChatList 锚定分支（loading 起手把回复首条滚至视口顶后放手，拖动中放弃）+ 设置页 SegmentedPill 三态 + strings 三语言。
- **#2378**（按 Telegram forum topic 拆分会话，closed 未实施）→ 不跟。

> 借鉴克隆：BiliPai 增量见 [bilipai.md](../references/other-projects/bilipai.md) 2026-11-23 节。kelivo 本轮顺手同步至 `fe41aaf5`（v1.3.7），非常设借鉴集（文档无基线），暂不评估；若要跟踪需先立项。

## 2026-11-24 同步（上游与 kelivo 零新提交；BiliPai 26 提交 → v0.10.0）

上游 `master` 停在 `2435dbdf4`（3.3.1）无新提交；kelivo 停在 `fe41aaf5` 无新提交；BiliPai 增量评估见 [bilipai.md](../references/other-projects/bilipai.md) 2026-11-24 节（判据记账 5 条：玻璃组件统一收口、菜单滚动提示几何、主题切换转场、内存 trim 延续、测试导入门禁）。

### 上游 issues 扫描（新增 2 条）

- **#2383**（消息队列直接插话）→ enhancement **观察**：生成中往队列插话与现有队列机制的关系需先看上游方案，暂不立项。
- **#2382**（自托管 OpenAI Realtime ASR 无服务端 VAD）→ enhancement **观察**：本仓 speech 模块 ASR 未走 realtime WS 路径，暂不适用。

昨日待复核项（#2375/#2376/#2377/#2379）无新进展。

## 2026-11-25 同步（`2435dbdf4..1fb091529`，7 新提交；BiliPai → v0.10.2）

上游 mediagen/压缩/图片 OOM 批。7 条中 2 条高相关候选、2 条小候选、1 条部分已有等价、2 条观察/等价。

| 提交 | 实质 | 判定 |
|---|---|---|
| `f37f66b31` | **降低发送图片像素上限并在 OOM 时提示**（#2365）：多张原图 base64 请求体上百 MB 序列化 OOM；历史图片每轮重发导致该会话后续请求全部失败；`OutOfMemoryError` 不是 Exception 只落 AppScope 打日志，界面无任何提示 | **部分已有等价**。本仓 [AttachmentLimits.kt](../../ai/src/main/java/app/androidrik/ai/util/AttachmentLimits.kt#L14) 上限已是 8MP（低于上游旧 16MP）且 [FileEncoder.kt](../../ai/src/main/java/app/androidrik/ai/util/FileEncoder.kt#L204-L223) 已有 2 的幂次采样。**缺口**：① 发送链无 `OutOfMemoryError` 兜底——上游新增 catch 转界面错误提示，本仓仅 SafeMode/RecoveryExport 有；② 上限 8MP vs 上游新 4MP，多图 base64 体积可再降。**候选 P3 → 已落地（2026-11-28/29 核实，另一会话实施）**：ChatService.kt:2402 catch OOM→界面错误+暂停消息队停止损；上限已降 4MP（AttachmentLimits.kt:16） |
| `7f11a5f15` | **手动压缩上下文改为对话中后台进行**（Closes #2337）：`compressConversation` 只启动任务不等结果，失败报对话错误；弹窗确认即关，聊天页显示压缩中提示，停止生成可取消 | **候选 P2 → 已落地（2026-11-28/29 核实，另一会话实施，走方案 A）**：`ManualCompressionRegistry` + design-manual-compress-background §4.1（弹窗保留为确认+范围预览，任务后台化） |
| `eb417de21` | 通知设置新增忽略电池优化入口 | 已有等价（本仓定时任务页已有检测+跳转，入口位置不同；上游放设置通知项） |
| `cc8735431` | ASR 录音时保持屏幕常亮 | **候选 P3** 小改（本仓 speech 录音页对照加 FLAG_KEEP_SCREEN_ON） |
| `e258d9de2` | mediagen generate/watch 默认轮询间隔 15s→5s | **候选 P3 → 改判不适用（2026-11-29 核实）**：本仓 mediagen 无固定轮询循环（任务续查机制，ImageTools/媒体执行器均无 delay 常量），无可改的间隔 |
| `22b3473db` | mediagen 新增 APIMart 提供商（GPT-Image / MiniMax H3） | 观察（新增提供商，无用户诉求不跟） |
| `1fb091529` | 连接测试使用「模型的」提供商重写配置（多 key/模型级覆写时测试走错配置） | **待复核 P3**：本仓连接测试链是否同构支持模型级覆写 |

### 上游 issues 扫描

gh API 本轮 TLS 超时（3 次），无法全量扫描。从提交引用确认：**#2337**（压缩弹窗阻塞）已由 `7f11a5f15` 关闭；**#2365**（发图 OOM）大概率由 `f37f66b31` 关闭（待下次扫描确认）。昨日待复核项（#2375/#2376/#2377/#2379）与 #2382/#2383 无新提交触及。

> 借鉴克隆：BiliPai 15 提交 → v0.10.2（门控层零触及）见 [bilipai.md](../references/other-projects/bilipai.md) 2026-11-25 节。kelivo 同步至 `78dd1784`（45+ 提交创作大版本：图片/视频生成工作台整合进聊天、sidebar 重做、#1518 minimap 搜索性能、**#1539 大会话级联删除补 DB 索引**——与本仓长会话物理清理/附件删除链对照的判据，观察级）。评估记账（2026-11-26：主线路径无吸收主体，恢复语义实弹对照等 3 判据 + 2 观察）见 [cuplivo-kelivo.md](../references/other-projects/cuplivo-kelivo.md) §五。

## 2026-11-28 同步（`1fb091529..c08d72003`，5 新提交；16 来源全量复检）

全量克隆同步轮（距 11-18 全量 10 天，期间 11-23/24/25 三轮只追了上游+BiliPai+kelivo）。fetch 方式：github 来源 SSH（`ssh-fresh/*` 临时 ref），镜像仓（OpenHands/SDK/kelivo）走 origin，Miffan/agentd 走 gh api；SillyTavern 本地 fork `Fantasycvh/SillyTavern` 已被删除，改跟踪上游 `SillyTavern/SillyTavern` staging（锚点 `0a85854ee` merge-base 核验通过）。总评：**吸收 0 / 候选 6（P2×1 + P3×5）/ 已有等价 ~10 / 销账 ~7 / 判据记账 ~30 / 不适用其余**。本轮价值最高的是一颗**在场活 bug**（悬浮球阴影缓存 OOM）与一处**数据正确性缺口**（KB 嵌入模型切换静默错检）。

| 提交 | 实质 | 判定 |
|---|---|---|
| `3aade2e59` | **长时间工具调用中途定期落库**（#2377）：一批工具执行完且距上次落库满 30 秒时 `session.flush()`，崩溃不丢整轮；失败只记日志，结束时仍存一次 | **已有等价（本仓更强）**。本仓 ChatService 有 2s 节流流式检查点（[ChatService.kt:222](../../app/src/main/java/app/androidrik/rikkahub/service/ChatService.kt#L222) `STREAM_CHECKPOINT_INTERVAL_MS` + :2157 检查点写入），且带 `checkpointGeneratingNode` + 未完成标记（崩溃恢复不把半截内容当正常回复）+ id 寻址节点反查；上游 30s 仅工具边界，覆盖面窄于本仓。**#2377 复核销账** |
| `b2b4eca6a` | **悬浮球变形阴影缓存无限增长 OOM**（#2377 根因之二）：`Modifier.dropShadow` 把渲染器连同模糊位图按 Shape 缓存在窗口 ShadowContext 里从不淘汰，变形轮廓每帧新 Shape 实例 → 生成十几分钟内存耗尽；修法 `drawBehind` + 直接构造 `DropShadowPainter`（不经缓存） | **候选 P2（在场活 bug，逐字同构可移植）**。本仓 [ChatFloatingContent.kt:160](../../app/src/main/java/app/androidrik/rikkahub/ui/floating/ChatFloatingContent.kt#L160) 逐帧 `logoMorphShape` + 同款 `Modifier.dropShadow`，全仓唯一 dropShadow 站点。~15 行修法可直接移植，长期 Phone Use/悬浮聊天场景必复现 |
| `2afc907d2` | **发送后用户消息滚到顶部，回复在下方展开不跟随**（#2371 上游实装）：新增 ChatScrollAnchor（182 行）；末节点最小高度补白让短回复也能锚到顶；加载行并入末条 item（补白在加载行下方） | **判据记账 1 + 候选 P3**。#2371 本仓已同日落地三态（ANCHOR_START = [AnchorReplyStartEffect.kt](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/AnchorReplyStartEffect.kt)），但缺上游的**末节点最小高度补白**——尾部内容不足一屏时 `requestScrollToItem` 被钳制，锚定到不了真正的顶。补白 + 加载行并入末条 item 两判据同构宿主现成（~半天） |
| `55a0631fe` | **workspace_shell 新增可选 description 参数**：有 description 时标题显示它，命令移到摘要（等待审批时仍能看到实际命令） | **候选 P3**。本仓 [WorkspaceTools.kt:518](../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/WorkspaceTools.kt#L518) schema 与 [WorkspaceToolUIs.kt:500](../../app/src/main/java/app/androidrik/rikkahub/ui/components/message/tools/WorkspaceToolUIs.kt#L500) ShellToolUI 同构，无 description 参数。审批可见性是核心判据（标题换 description 后命令必须在摘要露出） |
| `c08d72003` | **移除聊天页未配置模型时的快速入门卡片**：判断条件与设置页/快速入门页不一致，选完模型紧接着发送时淡出卡片残留在消息上方 | **销账**。11-18 候选 2「快速入门页（onboarding 线需拍板）」上游自己撤回了聊天页入口——本仓未立项正好；将来若立项只参考「快速入门仍从设置页进入」的形态 |

### 前两轮遗留复核销账（本轮全部清完）

- **#2377**（长时间 Phone Use 崩溃）→ 关闭：中途落库已有等价（上表 `3aade2e59`）；悬浮球 OOM 是真缺口（上表 `b2b4eca6a` 候选）。
- **#2376**（模型页自定义 body 的 tools 字段覆盖助手工具）→ 关闭：上游定性「单独适配 ds，别滥用自定义请求」，无合并语义改动可借。本仓 `mergeCustomBody` 同名键 JsonObject 递归合并语义与上游同构，`REASONING_OVERRIDE_BODY_KEYS` 告警面已覆盖滥用风险。销账。
- **#2375**（异步生图 API 客户端不显示已生成图片）→ 关闭：本仓 mediagen 独立架构（请求 ID 对账 + 查无待确认两场景已真机实弹），不适用。销账。
- **#2379**（删除记忆 md 后做梦无法再生成）→ 关闭（上游无修复提交触及，疑似用户侧关闭）：**本仓无同构病灶**——整理基线 `consolidationSince` 持久在 Assistant 设置（[MemoryConsolidation.kt:34](../../app/src/main/java/app/androidrik/rikkahub/data/ai/MemoryConsolidation.kt#L34)），删除记忆文件不卡死状态机，新回合照常累积触发重建；备注=删除后需新回合积累，立即重建走手动。销账。
- **`1fb091529`**（连接测试用模型级覆写重写配置）→ **已有等价**：本仓 [ProviderConnectionTester.kt:147](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/components/ProviderConnectionTester.kt#L147) 已 `testModel.findProvider(...)` 取重写后配置。销账。
- **#2384**（deepseek 总是缓存未命中，closed）→ 上游定性预期行为（系统提示词带当天日期，跨天缓存必丢）。无需行动。

### 上游 issues 扫描（#2384–#2389 新增）

- **#2385**（Kimi 联网搜索 Pro / 网页抓取）→ enhancement 观察：本仓 search SDK 无 Kimi，无用户诉求不立项。
- **#2386**（自动归纳复用 Prompt Cache + 做梦与定期整理拆分模型配置）→ 观察/记账级：本仓做梦与压缩共用 `resolveCompressionModel`，拆分是配置面增强；Prompt Cache 复用依赖前缀稳定，与系统提示词日期变量冲突（同 #2384 教训）。
- **#2387**（压缩上下文后删除旧消息的模式）→ 观察：与 NMoi 候选①「压缩分界线可撤回」同族（删线即删旧 vs 分支树保旧），等压缩域批次一起拍板。
- **#2388**（对话分组功能增强）→ 观察：本仓无对话分组（IA 大特性，真未立项残留）。
- **#2389**（OpenAI TTS provider response_format 可配）→ 记账级小改：本仓 speech 模块 TTS 参数面核对后可跟（无诉求不排期）。

### 借鉴克隆复检（16 来源，锚点全部报出）

| 来源 | 锚点 → HEAD | 新增 | 判决摘要 |
|---|---|---|---|
| NMoi | `a0c80bb` → `1c374470`（main） | 150（D340–D443） | 候选 1 → **当日落地核查反转为已有等价（吸收 0）**：本仓 `EditedFilesList`（[ChatMessageEditedFiles.kt](../../app/src/main/java/app/androidrik/rikkahub/ui/components/message/ChatMessageEditedFiles.kt)，`ChatMessage.kt:381` 已接线）就是工具调用聚合形态的变更卡片——`workspace_write_file`/`workspace_edit_file` 去重聚合、默认 3 条 chips + N 展开、点按出导出/分享 sheet，同 NMoi 芯片+详情形态。**11-28 节初判「本仓无变更聚合展示」漏检了该组件，勘误**；NMoi 超出部分只有 shell 侧写入归属（共享扫描器），列观察级不立项。记账 ~6：D342 先摘图+提示行说清撤了什么；D343 read_file 48KB 分页 force_full 不豁免；D355–D367 分页五页缓存+「滑动中读库撤回」revert 教训（与懒加载台账互证）；D346–D353 后台预渲染整页+页面自报 ready；D359 启动七段计时；D360 滑动 120 帧/钉高刷。已有等价：tokenizer 自写（本仓真 BPE）、usage 落库、attachments 连删（kelivo #1539 互证） |
| BiliPai | `7a1ce1ef7` → `5e17eea67`（v0.10.7） | 70 | 候选 0；记账 ~5：玻璃透镜+提色缓存复用（`2d0e27d97`）；超长组合宿主拆分（`a3ac6b569`，与 longfile 台账互证）；自适应帧率（`217c33726`，与 NMoi D360 三源互证）；多节点并行分块下载自适应并发（`a4095e284`，与工具车道并行同族）；过载/弱网一键降级提示（`d2b19dd2b`，诚实降级族）。其余 Wear OS/Cast/截图识字/播放器域不适用 |
| PurrCat | `a085aad` → `502d465` | 32 | **候选 1（P3）：KB 嵌入模型切换静默错检——本仓实锤同病**。`updateKnowledgeBase` 直接改 `embeddingModelId`（[RagRepository.kt:109](../../app/src/main/java/app/androidrik/rikkahub/data/rag/RagRepository.kt#L109)），存量向量不重建/无过期标记，检索跨向量空间比 cosine；手动 reindex 按文档存在但无「该重建」信号。PurrCat 判据=模型变更重建索引+opt-in 原子切换（`5ca56af`/`fece8f7`，~1 天）。记账 ~5：置信度衰减+遗忘调度持久化（`5972b13`/`7b39c13`）；BM25 等权 RRF+分数外显（`c7ba6c3`/`26eaea8`，11-18 判据延续）；配置文件版本化+启动自动迁移（`872cd4a`）；空搜索返回最近 3 条缓存（`a277d2e`）；短时记忆注入条数上限（`18b0a4a`） |
| 华灯 | `df96dff40` → `e5006f36c`（v3.3.1-huadeng） | 20 | 免疫确认 2：`#` 文件名导入崩溃（`7767af6a1`）——本仓存储名走 `buildUuidFileName` UUID 重生成（[FileUtils.kt:28](../../app/src/main/java/app/androidrik/rikkahub/data/files/FileUtils.kt#L28)），`#` 不落路径；连接测试覆写（`205136326`，与上游 `1fb091529` 同源互证）。记账 ~4：静态快捷方式挂 activity-alias（本仓已注明「切 alias 后不可见属预期」，跟随 alias=行为变更需拍板）；正则总开关接管子项（本仓逐条 enabled 无总开关）；数据救助页与上游 2d93676e4 安全模式导出互证（P2 候选维持）；随机宏按回合取值=宏引擎域外。已在候选池 2：图片像素上限（`227441be7`）、mediagen 5s 轮询（`c64774d34`） |
| dsh-Go | `01c2d6bab` → `c4b6f481`（v1.4.1） | fp 260（非 merge 13） | 候选 1（P3）：终端键盘重唤起+复制粘贴（`a99b5e19`，本仓 terminal 同源，对照排查）。记账 ~3：头像静帧内存压力释放+离开预览放掉整图解码（`3fa1a5e3`）；等主机空闲再发送（`c4b6f481`）；首启隐私说明（`dc2874fb`）。其余 companion/1.4.x perf 批/ohos/workshop 域外 |
| bigeye | `4f4c0cf` → HEAD | **0** | 零新增（HEAD 仍为锚点值） |
| OpenHands | `6fa7686d3` → `4adc3d6d0` | 134 | **已有等价（更强）1**：loopback DNS rebinding+CSWSH 防护（`be48abe25`）——本仓 WebRequestSecurity 字面量地址白名单（不解析 DNS）+ Origin 同源校验 + Sec-Fetch-Site 拒跨站，同威胁模型已覆盖（[WebRequestSecurity.kt](../../web/src/main/java/app/androidrik/rikkahub/web/WebRequestSecurity.kt)）。记账 2：损坏会话隔离（`ccdc5f51c`）；auto-refresh 节流（`4adc3d6d0`）。其余 deps/域外 |
| SDK | `06f643ca4` → `cf8158bc2` | 112 | 记账 2：校验错误不拆散 tool-call 批次（`3f1ddad8f`，#2317 拦截族同域）；sub-agent usage 按 model 归账（`ce9206efb`，本仓 UsageSource 已做）。其余 deps |
| kelivo | `78dd1784` → `ae246a09` | 6 | 已有等价 1：DB 原子可恢复升级（`03ba7b6d`，本仓 MigrationSnapshotStore）。记账 1：迁移进度展示（`19edb25a`，本仓迁移无进度 UI，P3 级）。观察 2：Realtime TTS（`69144d44`）；聊天与媒体共享原图（`643cfcaf`）。其余域外 |
| Miffan | `45dc6e941`（11-13） → `39e3f23b0`（11-26，4.10.6） | 12 | 记账 1：模型列表 metadata 非原始类型字段容错（`dbcc64eb3`）。其余 relay/IM 域外（QUIC/UDP relay、partner approvals） |
| SillyTavern | `0a85854ee` → `c96a1d0c6`（staging，1.19.1） | 18 | 记账 1：保存锁不 settle 时释放（`ada8c4958`，锁卡死族，与 BC egress pin deadlock `ae9cfcb0d5` 互证）。其余 web 域外（glm-5.3 条目；私有地址过滤=本仓 web 模块已有更强） |
| billion-context | `a446a3c1c` → `5a17dedd0e`（v0.1.216） | 829（抽样） | 记账 ~3：attach 校验对端会话目录一致（`43fac6b383`）；egress diff occurrence-aware 删除不幽灵（`7904d44c05`，节点差集钩子同族）；回归修复按开关收窄范围（`571426984c`）。其余内部基建（egress op-log/store lanes） |
| archify | `7bd5526e1` → `b42e7d7fd7` | 857（抽样） | 候选 0；GEO/SEO 营销线+发版工程，不适用 |
| Yuihub | `08825f5a7` → HEAD | **0** | 零新增 |
| senera | `614b11176` → HEAD | **0** | 零新增 |
| rikkahub-agent | `a88f5854b`（9-24） | **0** | 零新增（仓库停更） |
| solab | `72d28b149` → HEAD | **0** | 零新增 |
| agentd | `eb554bfa9`（10-13） | **0** | 零新增（连续五轮） |

#### 只读调研克隆的存放位置（2026-12-03 迁移）

以前调研仓是直接 `git fetch` 进本仓 `.git` 的（`ssh-fresh/*`、`ro-*` 命名空间），把 `.git` 撑到 2.5GB 且分支数离谱。5 个来源已全部迁到各自的独立克隆，本仓对应 ref 已删除（回收后 `.git` 1.1GB、fsck 零错误）：

| 来源 | 本地路径 | 迁移后状态 |
|---|---|---|
| archify | `<work>\projects\archify` | 249 分支 + main 已更到 `3dccf8168`（12-01，调研点 `b42e7d7fd7` 在历史内） |
| billion-context | `<work>\projects\billion-context` | 2072 分支，master 已更到 `331b0417b`（12-03，调研点 `5a17dedd0e` 在历史内） |
| 华灯（huadeng） | `<work>\projects\rikkahub-sillytavern-android` | 沿用既有克隆；`origin/huadeng` 更到 `e5006f36c`（11-26），本地 `huadeng` 保留上游 force-push 前的老历史孤本 |
| Miffan | `<work>\projects\Miffan` | 38 分支，master 已更到 `39e3f23b0`（11-27，4.10.6，调研点 `45dc6e941` 在历史内） |
| agentd | `<work>\projects\agentd` | 2 分支，main 仍为 `eb554bfa9`（10-14，仓库停更；调研锚点即 HEAD） |
| L3Hub（AndyerNotFound 同源 fork） | `<work>\projects\L3Hub-RikkaHub-Fork-WFadnf` | 独立完整克隆，master `594e33367`（12-02，已合上游 3.3.3）。旧的部分克隆 `<work>\projects\fork-l3hub` 停在 `e5f7e196`（11-02），已过期。提交信息是 GBK 双重编码，读 log 需转码（见 [l3hub.md](../references/other-projects/l3hub.md) 附） |

后续调研直接到上述目录 `git fetch`，不要再往本仓拉。**新 peer 一律独立克隆到 `<work>\projects\<名字>`。**本仓现只剩 `origin` + `upstream` + `upstream-fresh`（上游自身快照）三类 ref。

**迁移踩坑记录**：①从 shallow 源仓向新仓 fetch 必须带 `--update-shallow`，否则静默只成 4 个 ref 并报 `shallow roots are not allowed to be updated`；②中断的 clone 会留下 0 字节 `index.lock` 且无 `.git/index`，清锁 + `git reset --hard` 即可恢复，不必重新下载；③`git gc` 后 `fsck` 若报大量 `Could not read <sha> from object database for commit-graph`，是陈旧 commit-graph 缓存而非对象损坏——删 `objects/info/commit-graphs` 后 `git commit-graph write --reachable` 重建即归零。

### 本轮候选池（按优先级）

1. **悬浮球 dropShadow 缓存 OOM**（P2，在场活 bug，~半天）：上游 `b2b4eca6a` 逐字同构移植（`morphingDropShadow` = drawBehind + 直接 DropShadowPainter），本仓唯一站点 ChatFloatingContent.kt:160。
2. **KB 嵌入模型切换重建提示**（P3，~1 天）：PurrCat 判据，本仓同病实锤（无过期标记无重建信号）。
3. **workspace_shell description 参数**（P3，~半天）：上游 `55a0631fe`，同构宿主。
4. **ANCHOR_START 末节点最小高度补白**（P3，~半天）：上游 `2afc907d2` 判据，短回复锚顶能力。
5. ~~workspace 会话文件变更摘要卡片~~ → **销账（已有等价）**：`EditedFilesList` 已覆盖芯片+展开+详情形态（见上表 NMoi 行勘误）；shell 侧扫描器归属列观察级。
6. **终端键盘重唤起+复制粘贴对照排查**（P3，需先核对本仓是否同病）：dsh-Go `a99b5e19`。

### 2026-11-28 当日落地记录（用户拍板「分批实现」，四批本地提交未推送）

| 批 | 内容 | 提交 |
|---|---|---|
| 1 | 悬浮球 OOM（候选 1，P2）：`morphingDropShadow` 直绘 | `4f7e810a28` |
| 2 | KB 嵌入模型/维度变更作废向量+打回未索引（候选 2）：updateKnowledgeBase 检测变更清向量+文档打回未索引，重建走现有按文档 reindex；说明文案三语言 | `81a8c7ed5e` |
| 3 | workspace_shell description 参数（候选 3）：schema+标题/摘要分工 | `8dc022d4b8` |
| 4 | ANCHOR_START 末节点最小高度补白（候选 4）：rememberAnchorTailMinHeight 并入末行自身测量防抖 + 生成窗口内纠偏闩锁 | `b6273c3d16` |
| 5 | workspace 变更卡片（候选 5）→ 落地核查**已有等价**（EditedFilesList），销账并勘误 |

验证：`:app:compileDebugKotlin` + 全模块 `compileDebugKotlin` 绿、`:app:testDebugUnitTest` 绿。UI 类改动待真机验证（用户亲自跑）：悬浮球长时间聊天内存、短回复锚定置顶、shell 审批摘要、KB 切换模型后重建提示。

## 2026-12-01 专项落地：IME 与回复锚定竞争（参考上游 `27f123daf`）

用户指定先实施 IME 与锚定竞争部分。保留本仓 BOTTOM / ANCHOR_START / NONE 三态及「回复开头」锚点；借鉴上游滚动协调机制，不移植其用户消息置顶或 120dp 露出语义。

- `ImeLazyListAutoScroller` 增加动态滚动许可；逻辑跳转待处理时不让 IME 补偿打断定位，ANCHOR_START 生成窗口内持有锚点时拦截收键盘的负向滚动。保留主线程调度。
- 被拦截的帧以及完全收起的 0 高度帧仍更新高度基线，避免放行或再次弹出键盘时补滚旧距离。
- 首次锚定、IME 和后续布局纠偏共享按会话/生成轮次/滚动模式重置的 `ReplyStartAnchorState`。用户拖动、主动消息跳转或主动贴底后交还视口；等待中的回复不再抢回定位。
- 修复相邻状态问题：纠偏协程按新轮次状态重启，避免持有上一轮已释放的闩锁；启停与拖动状态纳入补白快照，生成结束即撤销补白。

首轮验证：隔离包 `app.androidrik.rikkahub.nativeverification.debug` 构建通过；PJX110（Android 15 / API 35）设备运行 `AnchorReplyStartEffectTest` + `ImeReplyAnchorTest`，**6/6 通过**。后者用可控 IME 高度和同步缩放的真实 LazyColumn 视口逐帧验证收起至 0、被拦截高度不重放、动态许可更新、主动释放与下一轮重新锚定。

**2026-12-02 追加完整聊天页真机验收（用户授权验收后提交）：**

- 设备 PJX110，Android 15 / API 35，系统版本 `PJX110_15.0.0.500(CN01)`，真实输入法 Fcitx5。使用隔离 Debug 包中的正式 `RouteActivity`、ChatPage、输入框、Room、ChatService 和 OpenAI 流式传输；模型响应来自本机回环 SSE 夹具，无外部接口或用户凭据。
- 真机重复验收发现相邻缺陷：BOTTOM 模式偶发把 IME 补偿引发的 `isScrollInProgress` 当成用户滚动，清掉贴底闩锁，后续输出停在旧位置。本轮补上 IME 滚动来源标记，跟随逻辑同时观察滚动开始/结束，不因 IME 补偿放弃跟随；手动拖动及主动跳转仍可接管。
- 新增 `ImeChatPageDeviceAcceptanceTest`，实际触摸输入框/发送键、真实滑动列表、重开键盘。覆盖长用户输入 + 快速短回复、首字延迟 1200ms、流式增长不跟随、手动拖动后不抢视口、重开/收起键盘、下一轮恢复锚定，以及 BOTTOM 继续贴底 / NONE 保持阅读位置。
- 最终 **9/9 设备测试通过**（原有 6 项 + 完整页面 3 项）。6 段显示帧记录共 **1544 帧**；快速、延迟和拖动后下一轮三个锚定场景均验证落定后的每一帧不再偏移，末段锚点波动 **0px**。已查看关键场景实际截图。此 ROM 的根 View IME inset 只报告 0/1069px 两个值，连续高度门控由可控 IME 回归补充覆盖，不把该端点采样当作连续 inset 动画证据。
- 可复现命令：`python scripts/verification/build_ime_anchor_host.py`，随后 `python scripts/verification/run_ime_anchor_device.py --serial <device>`；脚本检查隔离 application ID 后才安装。最终日志、截图、逐帧 CSV、汇总位于 `build/ime-anchor-device/`。IME 审计 A=0、A'=0（其余为既有告警），脚本自测 **15/15 通过**，diff 检查通过。本次按用户授权本地提交，不推送。

## 2026-12-03 #2404/#2405 专项验证与 #2405 修复

先验证后按用户指令修复 #2405。本仓验证基于 `8bc13462da`，使用 PJX110 / Android 15、隔离 Debug 包、正式 ChatPage 和本机回环 SSE 响应，不使用外部模型或用户凭据。

- **#2404 本机未复现**：生成中切后台再返回，短回复锚定、主动阅读历史、BOTTOM、NONE 四种场景符合设置。短回复与主动阅读的消息 ID/像素偏移保持不变；BOTTOM 对后台新增内容继续贴底，NONE 保留原阅读位置。临时专项探针与原始证据位于 `build/issue2404-2405/`。
- **#2405 确认残留**：BOTTOM 模式下，手势、“下一项”、音量翻页回到旧尾部后，新内容仍停在旧视口；双箭头“到底”按钮对照正常。原因是旧跟随闩锁仅在 `dragging && isAtBottom()` 同时成立时恢复，指针松开、惯性阶段和程序化翻页可能重新清掉跟随意图。
- **修复**：显式记录用户滚动待决状态，观察拖动状态及滚动结束，按最终位置恢复/暂停跟随。音量键及前后项翻页在执行前登记待决状态，覆盖同一帧内结束、观察不到 `isScrollInProgress=true` 的短滚动。保留最近一次用户视口位置和抵底状态，避免刚抵达旧尾部时的输出增长被误判为用户再次离开。IME 补偿与普通布局增长不改变跟随意图；ANCHOR_START / NONE 语义保持原样。
- **持久回归**：在 `ImeChatPageDeviceAcceptanceTest` 增加四条回到底部路径。每条先向上阅读并接收一批新输出，断言消息 ID 与未裁剪像素偏移不变；再回到底部，接收第二批输出，断言新尾部可见。将帧坐标改为未裁剪的 `positionInRoot`，避免顶端裁剪把不同阅读位置都记为 0 而造成假稳定。
- **验证结果**：隔离构建成功，PJX110 真机 **13/13 通过**（原有 9 项 + 手势/下一项/音量键/到底按钮 4 项），已查看三条原失败路径恢复跟随后的实际截图。IME 审计 A=0、A'=0，其余为告警；审计脚本自测 **15/15 通过**，`git diff --check` 通过。复现脚本仍为 `scripts/verification/build_ime_anchor_host.py`、`scripts/verification/run_ime_anchor_device.py`；最终日志、截图和逐帧 CSV 位于 `build/ime-anchor-device/`。本轮按用户授权本地提交，不推送。

## 2026-12-03 #2402 专项落地：HTML / SVG 默认预览选择

- 在「界面偏好设置 → 代码显示」的高级分组增加「HTML / SVG 自动预览」开关，并纳入设置搜索（HTML / SVG / 自动预览 / 源码）。默认开启，保持本仓既有行为；关闭后默认源码，每个代码块仍可手动切换内联预览或打开完整预览。
- `DisplaySetting.codeBlockAutoPreview` 随设置持久化、备份恢复；旧配置缺少该字段时默认开启。仅影响闭合的 HTML / SVG 代码块，不改变 Mermaid / TikZ 行为。保留单块显式选择及现有自动 WebView 并发上限 2；关闭全局自动预览会释放对应自动名额。
- JVM 定向测试 **4/4 通过**：旧配置兼容、Preferences 与备份往返，以及现有名额注册表两项回归。
- 23076RA4BC / Android 15（API 35）实体机，隔离 Debug 包 `app.androidrik.rikkahub.nativeverification.debug`，生产 `HighlightCodeBlock` + 实际 Android WebView **3/3 通过**：全局开关即时释放/重新申请名额且保持上限；源码默认下 HTML / SVG 手动切换及显式选择保留；未闭合块等待闭合、其他语言仍显示源码。MIUI 拦截 ActivityScenario 后改用 shell 启动隔离宿主，未依赖设备权限调整。
- 可复现：`python -B scripts/verification/build_code_preview_host.py`，随后 `python -B scripts/verification/run_code_preview_device.py --serial <device>`；构建及运行日志位于 `build/code-preview-host.log`、`build/code-preview/device/instrumentation.log`。本轮按用户授权本地提交，不推送。

## 2026-12-04 peer 全量复检（14 来源，克隆迁出后的首轮）

距 11-28 全量轮 6 天。本轮 peer 仓已全部迁到 `<work>\projects` 下的独立克隆（见「只读调研克隆的存放位置」节），本仓 `.git` 不再承载 peer 对象；各仓就地 `git fetch`，对比锚点仍用 11-28 那轮记录的 HEAD。

| 来源 | 锚点 → HEAD | 新增 | 判决摘要 |
|---|---|---|---|
| **dsh-go** | `c4b6f481` → `5f2321a14`（12-03） | 363（fp） | **候选 1（P2）：Phone Use 截图无像素级敏感遮蔽**（`98ffd708f` + `9d0927eae`）。本仓 `screenshot` 把整张屏幕像素直接交给模型（`PhoneUseTool.kt:406` 只 `hidingOverlays { screenshot() }` + `saveScreenshot`，无任何 redact），而本仓脱敏管线 `Redactor` 只覆盖文本；注释自己也写「像素会发给模型服务商」。dsh-go 的做法是 OCR 定位验证码/密码矩形→用 Canvas `drawRect` 把对应像素涂灰（`LocalOcrVisual.redactions` + `ScreenShooter` 的 ARGB_8888 可变位图直绘），只在找不到框时才整图 omit。**数据泄漏面，P2**。记账 1：工具审批无空闲超时——dsh-go `505608fbb` 把手机任务审批保留 30 分钟空闲后释放（`Decision.TIMEOUT` 语义明确「用户未回应」≠ 拒绝），本仓 `ToolApprovalState` 无超时，生图/长任务审批可永久挂住。其余 80 条 `fix(phone)`/29 条 `feat(phone)`/companion/feel/pet 属手机操作域，不适用 |
| **purrcat** | `502d465` → `2e72ab0e`（12-03，v1.2.0） | 128 | 候选 0；已有等价 1：压缩边界在时间线可见（`1f4ef7a7` + `1fd87fc9` 归档压缩前历史）——本仓 `CompactionCheckpointRow` 折叠行「已压缩 N 条」+ 展开原文 + 计数行（#2294）已覆盖同判据。记账 2：`18f185b2` 混合检索里「强 FTS 命中不被低相似度向量分淹没」——本仓 RAG 是纯 cosine（`RagRepository.kt:379`）无 FTS 混合，属特性非 bug，需 DB 改动，观察级；`6125db9a` 压缩 handoff 摘要持久化（本仓压缩摘要已可编辑并随检查点落库，等价）。其余 evolve/plugin-marker/genui/desktop-installer 域外 |
| **NMoi** | `1c374470` → `9525af9`（12-03） | 71（D444–D498） | **已有等价（本仓更强）**：D493/D494/D496 三轮「真词表接进估算器 → 判据与切点同一估算器 → 词表随包带」——本仓 `TokenizerRegistry` 是 DeepSeek 官方词表字节级 BPE（`RikkaHubApp.kt:558` 后台预热 + `TokenCountDiskCache` 持久计数缓存 + 预热期字符启发式兜底），`ContextBudgetPlanner`/`CompressionPlanner` 全部走同一 `estimateTokens`（`ContextLength.kt:89/134`）。NMoi 才刚换 1017 词表、还把 cl100k 退役；本仓早已是官方词表 + 磁盘缓存。记账 ~6：D472 世界书作者注释/示例消息四种 AN/EM 落点（本仓 lorebook 无 AN/EM 位置位——若做 ST 兼容可参考）；D473 `{{outlet::名字}}` 具名出口宏；D471 换库失败回滚「旧库先留着」（本仓 DowngradeQuarantineStore 同族）；D484 7z 8 线程并行；D476 备份页转圈；D475 设置独立路由。其余 kelivo 导入/Kelivo 供应商导入/PTY 终端域外 |
| **BiliPai** | `5e17eea67` → `61801a5cc`（12-03，v0.11.5） | 69 | 候选 0；记账 ~3：`a2907141e` 左右侧悬浮导航竖栏+首页顶栏自适应（本仓导航形态不同，观察）；`c2d2adc93` 全转场预设真半径背景模糊（本仓 haze 门控层已有等价）；`71ff597d3`/`5af898042` 冷启动预热首个可见视频（本仓无视频域）。其余折叠屏铰链/播放器/播客/投屏/评论点赞/媒体3 域外 |
| **OpenHands** | `4adc3d6d0` → `9e276ba43`（12-03，1.48.0） | 62 | 候选 0；记账 2：`840fad0a3` 长 GFM 表格线性解析（8000 行表格流式每帧重解析的 quadratic；本仓用 bettertext Kotlin `TableCard`，不是 remark-gfm，需实测本仓长表格流式开销后再定，列观察）；`e53082b2b` diff-viewer 空 gutter 菜单存活的清理（本仓 DiffView 可对照）。其余 automations/factories/cloud/enterprise/deps 域外 |
| **SDK** | `cf8158bc2` → `8c182e7b0`（12-03，v1.66.0） | 40 | **已有等价（本仓更强）**：`77df19434` #7161「压缩时跳过仍在等确认的 action」——本仓 `midTurnCompressionPlan`（`CompressionPlanner.kt:254`）遇到首个 `hasUnfinishedToolCalls()`（待审批/执行中/结果未回写）节点起**整批保留**，外加 `alignCutIndex` 处理 `ToolCall`/`ToolResult` 骑线回退，判据比上游「切到第一个 pending 之前的最后一个 manipulation index」更细，且有单测。记账 2：`484543940` settings.json 不可读时 fail-closed；`9f5fada63` 启动中到达的 pause 不能丢。其余 deps/model 名单域外 |
| **billion-context** | `5a17dedd0e` → `202f50e34`（12-03） | 177 | 候选 0（本仓不适用），但**记录一条高价值事故**：`34fea80d6` #8193——压缩失败回执本身占上下文，2729 条消息的会话里「压前沿→太小→滑窗」循环 37 分钟、146 次 gate 失败、每次回执 300–500 tok，上下文从 144.8k 涨到 262k 后撞窗口 400 死会话；断路器拦住循环的同时也把唯一的紧急逃生口焊死了。本仓对照：`CompressionLadder` C0→C4 阶梯的最后 C4 是确定性截断、**必然成功**，不存在「压缩 API 反复被拒」的失败闭环；`decideMidTurnCompression` 的 `replyAlreadyTried` 也保证同一条回复只试一次。**风险面主要是「失败诊断文本是否进上下文」**——本仓失败走 Log + 退档，不把诊断写进消息流，故不立项，列观察。其余 egress op-log/store lanes 域外 |
| **archify** | `b42e7d7fd7` → `3dccf8168`（12-01，v3.3.4） | 208 | 候选 0；全是 GEO/SEO 营销线 + code-analysis/atlas 站点 + release manifest，不适用 |
| **kelivo** | `ae246a09` → `f5e785a15`（12-03，1.3.8） | 95 | 候选 0；已有等价 2：`984fcc4f5` 备份可选 ChaCha20-Poly1305 加密——本仓 `EncryptedBackupZip` 已是 zip4j AES（只缺算法选择，无必要改）；`79d9cbf89` 生成图片回复内存 bound——本仓 `sanitizeBase64ImageParts`（base64 转本地文件不落库）+ `FilesManager` 4096px 采样解码 + `MediaCreationFiles` 同款 bounds 解码。记账 2：`314b5a5ac` 消息级 token 用量重设计（本仓 `UsageRecorder`/`ContextUsageRingButton` 已有 usage 台账，UI 形态不同）；`f622e5fe8` 跨 text part 的 Markdown 连续性（本仓 BetterMarkdown 按 part 渲染，多 part 边界断裂是共性观察）。其余 iOS/macOS/Windows installer/桌面 pin 按钮域外 |
| **SillyTavern** | `c96a1d0c6`（staging，1.19.1） | **0** | 零新增（staging 仍停在 11-21） |
| **Miffan** | `39e3f23b0`（11-27，4.10.6） | **0** | 零新增（锚点即 HEAD） |
| **agentd** | `eb554bfa9`（10-14） | **0** | 零新增（连续六轮，仓库停更） |
| **senera / Yuihub / bigeye** | HEAD | **0** | 三者零新增（senera 1.21.3、Yuihub 3.0.1、bigeye 仍 `a67fab1`） |

### 本轮候选池

1. **P2｜Phone Use 截图像素级敏感遮蔽**（~半天）：dsh-go `98ffd708f` 判据可移植——OCR/无障碍节点定位到验证码、密码、令牌矩形后，在交给模型前把这些矩形涂黑（找不到框就整图 omit 并告知模型），而不是本仓现在「整张原图直发」。本仓宿主现成：`PhoneUseTool.kt:406` 的 `screenshot` 分支 + `Redactor` 已有敏感词/凭据识别层可复用为「框定位」的语义输入。**这条与既有脱敏管线（文本侧已实施）互补，缺口在图像侧。**
2. **P3｜工具审批空闲超时**（~2 小时）：dsh-go `505608fbb` 的 30 分钟语义——超时给模型「用户未回应，未执行」的明确回执，不当成拒绝。本仓 `ToolApprovalState` 无超时。
3. **观察｜本仓长表格流式解析开销**：OpenHands `840fad0a3` 的判据是「一个 8000 行表格是一整块，流式回复每帧重解析 → quadratic」。本仓 bettertext 是 Kotlin 实现，需先实测长表格流式帧耗时再决定是否立项，不做无证据移植。
4. **观察｜压缩失败闭环风险**：billion-context `34fea80d6` 事故的形态在本仓不成立（C4 必然收敛），但「失败诊断不进上下文」这条不变量值得在压缩改动时守住——建议后续给 `CompressionLadder` 失败路径补一条断言/测试。

## 2026-12-05 同步（`c08d72003..496c6311d3`，19 新提交，版本号到 3.3.4；issues #2390–#2420）

> 距 11-28 轮 7 天。期间本仓只做过三次专项落地（12-01 IME 与回复锚定竞争、12-03 #2405、12-03 #2402），没有完整同步轮，所以本轮锚点仍是 `c08d72003`。fetch：`upstream` 远端直连 HTTPS 一次通过（`upstream/master` = `496c6311d3`）。19 条里 10 条是文档 / 版本号 / i18n / 仓库内 agent 技能文件，9 条功能性。总评：**候选 2（P2×1 + P3×1）/ 已有等价 4 / 已专项处理 1 / 其余 10 条不适用**；issues 另出候选 2。

| 提交 | 实质 | 判定 |
|---|---|---|
| `7f0a050436` | **OpenAI Realtime 听写停止时提交音频并等待最终转写**（Closes #2382）：llama.cpp 等无服务端 VAD 的自建后端只转写客户端 commit 的音频，原来停止时固定等 500ms 就断开，最后一段永远拿不到结果。现在停止时先发 `input_audio_buffer.commit`，等「提交得到答复且所有轮次转写完成」（上限 5 秒）再关连接；停止阶段的错误（如 `commit_empty`）不再报错。核心是可单测的 `PendingTranscription` 状态机 + `PendingTranscriptionTest` | **候选 P2（在场缺口）**。本仓 [OpenAIRealtimeASRController.kt:115-132](../../speech/src/main/java/app/androidrik/asr/providers/OpenAIRealtimeASRController.kt#L115) 的 `stop()` 正是修复前写法（取消录音 → `delay(500)` → `close`），从不发 commit。**更正 11-24 结论**：当时判「本仓 ASR 未走 realtime WS 路径，暂不适用」是错的——本仓 9 月已吸收上游 `580e05d604` 的一部分（`f34d0980be`，只取了 voiceTurn 事件接入）。移植需手工适配（本仓事件分发是旧结构，没有 `input_audio_buffer.committed` 分支），~1–2 小时含状态机单测；顺带可补 `580e05d604` 当时没取的「过期 webSocket 事件丢弃」守卫 |
| `6e709e04a2` | **Gemini 支持 xhigh 推理档**：`useThinkingLevel` 分支里 `XHIGH, MAX -> thinkingLevel "xhigh"`（+`GoogleThinkingConfigTest`） | **候选 P3（在场缺口，~5 行）**。本仓枚举已有 `XHIGH`（[Reasoning.kt](../../ai/src/main/java/app/androidrik/ai/core/Reasoning.kt)），但 [GoogleProvider.kt:440-443](../../ai/src/main/java/app/androidrik/ai/provider/providers/GoogleProvider.kt#L440) 仍是上游改动前的同一段：`else -> "high" // HIGH, XHIGH`——用户选 XHIGH 时 Gemini 3/4 实际发出 `high`。本仓无 `MAX` 档，只需加一个分支 + 测试 |
| `463ac23c72` | **按会话持久化输入草稿**（Closes #2393）：`filesDir/chat_drafts/<id>.json`，停顿 300ms 保存、离开补写、清空即删；编辑草稿恢复时原消息已删或已变就退出编辑；删会话连带删草稿并通知仍打开的页面；回不去的未落库新会话草稿离开即丢；启动清理 7 天未动的草稿 | **已有等价（独立实现，本仓早一天）**：`0f20960e7d`（11-29），`data/draft/ChatDraftStore.kt`（300ms 防抖、`onConversationDeleted` 广播、`reconcileDeletedEditingTarget` 编辑目标被删的调和）。策略差异两条，非缺口：本仓按条数上限裁旧（`trimOldestLocked`），上游按 7 天清理；本仓在编辑目标被删且用户已改写时保留附件转普通草稿，上游只留文字和新附件 |
| `27f123dafd` `17739023ec` `dfcf07dcba` | **发送后滚动方式三连**：`27f123dafd` 修 IME 收起与置顶滚动相互打断、用户消息超 120dp 只露底部、量不到回复时留一屏空白；`17739023ec` 把自动滚动开关改成「发送后」二选一（置顶我的消息 / 跟随回复，#2405）；`dfcf07dcba` 默认改回跟随回复 | **已专项处理**：12-01 借鉴 `27f123dafd` 的滚动协调机制落地（`ImeLazyListAutoScroller` 动态许可 + `ReplyStartAnchorState`，真机 1544 帧 0px 漂移），12-03 修本仓 #2405。保留本仓三态与「回复开头」锚点，**不移植**用户消息置顶 / 120dp 露出语义。上游默认值两次摇摆后回到「跟随回复」，与本仓默认 BOTTOM 口径一致。web-ui 的设置类型变更不适用 |
| `a45e436749` | 发送图片长边上限降到 8000px（Fixes #2391：OpenAI 单边 8192 限制，历史图片每轮回传，一张超限图让整个会话每次 400） | **已有等价（更严）**：[AttachmentLimits.kt](../../ai/src/main/java/app/androidrik/ai/util/AttachmentLimits.kt) `IMAGE_MAX_DIMENSION = 4096` + `IMAGE_MAX_PIXELS = 4M`，[FileEncoder.kt:205](../../ai/src/main/java/app/androidrik/ai/util/FileEncoder.kt#L205) 两个上限同时生效 |
| `562b9427d8` | `conversation_search` 只搜当前助手（Fixes #2372） | **已有等价**：[ConversationTools.kt:100](../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/ConversationTools.kt#L100) `searchMessagesForAssistant(assistantId, query)`。#2372 观察项正式关闭 |
| `496c6311d3` | Google 模型列表缺 `supportedGenerationMethods` 时 `!!` 抛 NPE，整个列表获取失败 | **已有等价**：[ModelCatalog.kt:212](../../ai/src/main/java/app/androidrik/ai/provider/ModelCatalog.kt#L212) 安全转换，缺字段记为不可用条目而不是崩溃 |
| 其余 10 条 | README 赞助商 ×4、版本号 ×3（3.3.2 / 3.3.3 / 3.3.4）、泰语 i18n、清理注释、移除仓库内 agent 技能文件 | 不适用 |

### 上游 issues 扫描（#2390–#2420 共 31 个编号，实存 27 条；#2392 / #2397 / #2406 / #2407 为已删除条目，2026-12-05 经 API 复核）

- **#2418**（打开超长会话必崩：`message_node.messages` 反序列化失败）→ **候选 P3（防御）**。上游未定位根因（无维护者评论），现象是存储的 JSON 在某条工具输出文本处语法断裂。本仓写路径全是 kotlinx 序列化、不会自己产出坏 JSON，但**读路径的坏行隔离只覆盖 `IllegalStateException` / `SQLiteBlobTooBigException`**（[ConversationNodeStore.kt:98-110](../../app/src/main/java/app/androidrik/rikkahub/data/repository/ConversationNodeStore.kt#L98)），JSON 解码 `toMessageNode` 在 try 之外（`:113`）——导入的上游或别家备份若带进坏节点，打开会话即抛。修法：把 `SerializationException` 纳入现有单行收窄隔离，~1–2 小时。
- **#2411**（把 MCP 服务端 `instructions` 转发给模型）→ **候选 P3**（~2–3 小时）。本仓 MCP 客户端是自研（`McpManager` / `McpSessionRegistry` + 两个 transport），`data/ai/mcp/` 下 `instructions` 0 命中。上游也未实现。
- **#2403**（更严格的工作区安全选项：禁访问外部目录 / 拦截命令 / 隔断网络 / 路径屏蔽）→ 观察。措辞与 [L3Hub](../references/other-projects/l3hub.md) 安全 Tab 的四个开关逐项对应，说明这不是个别需求——给 L3Hub 候选「拦截命令规则 / 联网隔离 / 路径掩盖」各加一票。
- **#2416**（内嵌预览，正文附外链分支 `LongLongSol/rikkahub@pr/inline-preview`）→ **观察**。外链是个 39 文件 +3605/−726 的实质改写（2 提交，12-04），作者自述「未运行 Gradle、未上设备」。三条判据值得对照本仓内联预览：① **API 31–32 上硬件加速 WebView 滚出视口时的原生崩溃路径**（RenderThread 仍持有已录制的 Chromium draw functor，崩溃不进 Kotlin 处理器；它的修法是首帧前切 `LAYER_TYPE_SOFTWARE` + 一次性释放 + 延迟 destroy）——本仓 [WebView.kt](../../app/src/main/java/app/androidrik/rikkahub/ui/components/webview/WebView.kt) 有 `onRenderProcessGone` 但没有任何 `setLayerType` 分支，手头真机都是 Android 15，无法验证；② 文档驱动高度（ResizeObserver 经桥接上报）对比本仓固定高度；③「`isReleased` 先行置位，清理抛异常时永不 destroy」——本仓 destroy 包在 `runCatching` 里，不受影响。
- **#2412**（特定 4.14 内核 + Android 17 上工作区 shell 对任何外部二进制都挂起）→ 观察（同病）。根因在 proot 的 `clone(2)` 重试循环，报告者实测兼容模式也不管用，上游未修。本仓同为 proot 5.1.107.96，等上游修法。
- **#2408 / #2409**（硅基流动 + DeepSeek-V4-Pro：正文被渲染进思考框）→ 观察。本仓 `7400f1f94`（仅转换完整闭合的思考标签）处理的是同族问题，是否覆盖此例需实测样本。
- **#2415**（release 构建把完整响应体写 logcat）→ **已有等价**：本仓 `ResponseAPI` 日志全走 [LogRedaction.kt](../../ai/src/main/java/app/androidrik/ai/util/LogRedaction.kt) 的摘要（`chars=N` / 事件类型），不输出内容。
- **#2394**（助手按 ID 读历史会话）→ 已有等价（`createReadConversationTool`，限当前助手）。
- **#2396**（按需加载 MCP 工具定义）→ 已有等价（`559e1a1e16` 原生延迟工具加载）。
- **#2398**（Scheduled AI Tasks）→ 已有等价。
- **#2419**（自定义主题指定气泡色）→ 已有等价（`ChatAppearance.kt:147` `userBubbleColorHex` / `assistantBubbleColorHex`）。
- **#2399**（HTTPS WebDAV + 应用内导入自签证书）→ 已有等价一半：本仓 WebDAV 走系统信任，自签证书可装成用户 CA（11-10 已落地信任用户 CA）；应用内导入 / 指纹固定没有，观察。
- **#2390**（思考开关随机失效）、**#2401**（缓存一直 2.0k）→ 维护者判非 bug（前者是 DeepSeek 自行决定是否思考，后者只影响 UI 显示）。
- **#2391 / #2393 / #2395 / #2400 / #2402 / #2404 / #2405** → 已由上表提交或本仓专项关闭。
- **#2410**（phone_use 增加 intent 动作）→ 观察（本仓无此动作，产品决定）。
- **#2413**（应用内文档跳转错）→ 不适用（本仓无应用内文档）。
- **#2414**（Android 17 上选择光标漂移、与顶栏和键盘重叠）→ 观察（需 Android 17 真机）。
- **#2417**（展开思考内容后持续掉帧，Android 10）→ 观察；本仓 `fe0aad06f2` 已做思维链降载，未在低端机复测。
- **#2420**（空标题）→ 无内容。

### 本轮候选池（按优先级，均未实施、待拍板）

1. **Realtime 听写停止时提交音频并等待最终转写**（P2，~1–2 小时）：上游 `7f0a050436`，手工适配 + 移植 `PendingTranscriptionTest`。
2. **节点 JSON 解码失败纳入坏行隔离**（P3，~1–2 小时）：#2418 引出的防御项，复用现有单行收窄机制。
3. **Gemini xhigh 推理档**（P3，~5 行 + 测试）：上游 `6e709e04a2`。
4. **MCP `instructions` 转发**（P3，~2–3 小时）：#2411。

### 勘误

- 11-24 节「#2382 … 本仓 speech 模块 ASR 未走 realtime WS 路径，暂不适用」**判错**：本仓有 `OpenAIRealtimeASRController`（`f34d0980be`，9 月），且带同一个末段丢失的缺陷。
- #2372（`conversation_search` 跨助手串台）观察项关闭。

## 2026-12-06 同步（`496c6311d3..8dd1d5824`，9 提交）

> 同步点更新为 **`8dd1d5824`**（2026-12-05，上游 `3.3.4` 之后 9 条）。**口径勘误**：12-06 全量克隆轮记的「上游 +204」是 `master..upstream/master`（fork 未 ff 同步的累计差异），不是待评估量；按本文件约定的评估点口径，真实欠账只有 **9 条**（同「取数方式」一节的教训：区间大小 ≠ 待评估量）。

| 提交 | 实质 | 判定 |
|---|---|---|
| `8dd1d5824` | Kimi 搜索服务（`tools/search_pro` + `tools/fetch`） | **已落地**（fork `2efd4cbb25`；本仓补多 key、启停/换 key 与添加菜单登记点） |
| `b5a2b6f2d` | mediagen 供应商级自定义请求头 | 已有等价：`MediaGenerationProviderSetting.customHeaders`（M3b-1）+ 模型级 `customHeaders/customBodies`（M3a-2） |
| `6a903da37` | 移除 `battery_level` 占位符（每次请求变化 → 前缀缓存失效） | **候选 P2**：本仓 `PlaceholderTransformer` 仍保留，与 §一 稳定前缀纪律直接冲突 |
| `460ab5a9e` | 音量键翻页：`LocalActivity` + 设置/内边距实时读 | **候选 P2**：本仓已用 `LocalActivity`，但 `DisposableEffect(activity, conversation.id, state)` 内闭包捕获首帧 `settings`/`innerPadding`（`settings: Settings` 是普通参数），改设置或键盘弹出后翻页量仍用旧值 |
| `3f9d0d1a7` | 发布版不把对话内容写进 logcat | 已有等价且更强：`RequestLoggingInterceptor` + `SseTraceRecorder` + 显式开关 + `LogRedaction` |
| `c96450544` | 助手设置页文本选择手柄浮层 | **待对照 P3**：本仓对应页面结构不同，需 Android 17 真机复现 |
| `716288868` | 落单代理字符导致会话打不开（`SurrogateUtils` + 读取/FTS/收藏 + 2 测试） | **候选 P2**：本仓无对应工具类，坏 UTF-16 代理项可打断整条会话读取 |
| `7704b3549` | Thinking Machines 图标 | **候选 P3**：svg + matcher + 测试，低成本 |
| `1faa51c3d` | `ling`/`ring` 子串误认 Inkling 等模型为百灵图标 | **候选 P2**：本仓 `PATTERN_LING` 用 `ling/ring/百灵` 子串匹配，与上游修复前一致，`Inkling`/`kling`/`spring` 都会误判 |

总评：**已落地 1 / 已有等价 2 / 候选 5（P2×4 + P3×1）/ 待对照 1**。

**落地回写（同日）**：候选 1–4 已实施并验证——落单代理字符防御（写入侧 `replaceLoneSurrogates` + 读取侧 `ConversationNodeStore.decodeMessagesOrThrow` 先还原再跳过）、音量键翻页实时读取、移除 `battery_level` 占位符、`ling/ring` 图标匹配收紧。`:app:compileDebugKotlin`、`SurrogateUtilsTest` / `ConversationNodeStoreSurrogateTest` / `AIIconMatcherTest`、IME 审计（A=0 A'=0）与 docs 审计（0/0/0）均通过。候选 5（Thinking Machines 图标）按用户要求跳过，保留待办。

### 本轮候选池（均未实施、待拍板）

1. **落单代理字符防御**（P2，~半天）：移植 `SurrogateUtils`，接入 `ConversationRepository` 读取路径、`MessageFtsManager`、`NodeFavoriteAdapter`，带原生 2 个测试。
2. **音量键翻页实时读取**（P2，~1 小时）：`rememberUpdatedState(settings.displaySetting)` + `rememberUpdatedState(innerPadding)`，或把二者加入 `DisposableEffect` key。
3. **移除电池占位符**（P2，~30 分钟）：删 `PlaceholderTransformer` 的 `battery_level` 与对应字符串（9 语言）。
4. **图标匹配收紧**（P2，~30 分钟）：`PATTERN_LING` 改 `\b(ling|ring)(?![a-z])|百灵`，补 `AIIconMatcherTest`。
5. **Thinking Machines 图标**（P3，~20 分钟）：新增 svg + matcher 条目 + 测试。

## 2026-12-06 落地：思考强度切换改为 MD3 Expressive 展示（参考上游 `80c6b07d` + `2b0d882d5a`）

**背景**：原面板是三段并列——居中小标题 + hint、32dp 图标 + 档位名、滑块 + `ReasoningScale` 底部七格刻度，共三处重复表达同一件事（当前档位），且拖动时什么都不变、松手才跳一下。上游 #1998 用 Expressive 把它收敛成一个「头部即当前值」的面板；当初 fork 判「维持不跟」的唯一理由是 BOM/material3 未升级（第 472 行原判定），依赖现已到位，改判。

**改动**（未提交，本地工作区）：

| 文件 | 内容 |
|---|---|
| `ui/components/ai/PickerHeader.kt`（新增） | `PickerValueHeader` / `PickerHero` / `PickerValueLabel`：小标题 + 当前值 + 说明在左，72dp 变形形状在右；形状用 `MaterialShapes` + `Morph` 连续过渡，随位置旋转 30°×index，颜色分三档（关闭中性 / 低中档 primaryContainer / 高档以上 primary）；值名切换时按方向上下滚动并自动缩字（`TextAutoSize`）。`PickerHero` 的 `heroSize` 可调、`shapes` 少于 2 个时安全退化——为后续其它 picker 复用留口 |
| `ui/components/ai/ReasoningPicker.kt` | ①头部改为 `PickerValueHeader`，档位名/形状/颜色随拖动实时预览；②粗轨滑块（40dp 轨、4×52dp 竖条拇指）+ 跨档 `HapticFeedbackType.SegmentTick`；③滑块下方新增**档位语义描述**（复用此前完全未被引用的 `reasoning_*_desc` 字符串），拖动时 `Crossfade` 跟随；④预设 chip 由竖排 `fillMaxWidth` 改 `FlowRow`（2–3 个预设从 3 行压到 1 行）；⑤面板内移除 `ReasoningScale`（与滑块重复表达），该组件保留给会话配置盒；⑥`ReasoningButton` 图标改为 `AnimatedContent` 淡入缩放；⑦`ReasoningScale` 刻度宽高改 `animateDpAsState`，配置盒里切档不再是两帧硬跳 |
| `res/values{,-zh,-zh-rTW}/strings.xml` | 标题去掉「模型」（对齐上游）；新增 `reasoning_xhigh_desc` / `reasoning_max_desc`（这两档原本没有 desc，面板会缺一行） |

**fork 语义保留（上游无对应物，不能照抄）**：

- 自定义预设：`presets` / `selectedPresetId` / `onSelectPreset` 全部保留；预设绑定时头部显示预设名，拖动滑块后显示档位名（`headerLabel`）。
- 自定义请求体冲突提示：`overrideKeys` 的 `errorContainer` 警示原样保留在头部之下。
- **拖回原档不再触发提交**：`snappedIndex != currentIndex` 才调 `onUpdateReasoningLevel`，否则「拖出去又拖回来」会顺手解掉预设绑定（fork 有 preset 概念才有这个问题）。

**验证**：`:app:compileDebugKotlin` 通过（`ReasoningPicker.kt` / `PickerHeader.kt` 零 warning）；`:app:testDebugUnitTest --tests "*Reasoning*" --tests "*UpstreamConfigControls*"` 通过；`audit_app_skin.py` 无新增未审条目（`ReasoningPicker.kt` 的 `RoundedCornerShape(999.dp)` 仍为唯一一处，例外清单 count=1 不变）；`audit_ime_trap.py` A=0 / A'=0 不变。

**未做**：搜索选择器未跟（理由见上）；无真机/模拟器（本机无 AVD、无 adb 设备），视觉未截图验收，需真机确认变形形状与 40dp 轨道的观感。

## 2026-12-09 同步（`8dd1d5824..619fe7c753`，14 提交）+ issue 扫描（#2421–#2440）+ peer 全量复检

> 同步点更新为 **`619fe7c753`**（2026-12-08 17:24 +0800，3.3.4 之后 **14 条**，本轮无版本号提交）。`upstream` 直连 HTTPS 一次通过；本仓 HEAD `ff075551ca`（12-07）。**评估阶段只读**，随后按用户指令落地 P2×4（见文末「落地回写」）；评估时工作树仅保留原有的 `docs/design/drafts/design-companion-next-steps.md` 改动与未跟踪的 `.workbuddy/`。
>
> peer 侧 19 个克隆逐个 fetch 默认分支：**12 个有新增、共 1385 条**；7 个零新增（SillyTavern `staging` 上游仍停在 `c96a1d0c6`，agentd / senera / Yuihub / MineChat / huadeng / RP-Hub 均无新提交）。OpenHands 全量 blob 拉取 20 分钟未完成，改 `--filter=blob:none` 后 1 分钟内完成；SillyTavern 的 `origin` 是无权限 SSH fork，改从 `https://github.com/SillyTavern/SillyTavern.git` 直取。

总评：**候选 10（P2×4 + P3×6）+ 依赖批 1（P2，需拍板）/ 已有等价 4 / 不跟或 N/A 3**；issue 侧另有 P2×2、P3×3 与一批 P3 挂账。没有必须立刻修的线上崩点；最值得先做的是翻译目标语言（一处语义错误，成本最低）与提示词 saved-state 闪退（与 #2426 同构）。

| 提交 | 实质 | 判定 |
|---|---|---|
| `29d9dd13c5` | Web 端遵守 `enableLatexRendering`（#2431）：关闭时公式仍识别语法，但以等宽源码显示 | **候选 P3**。本仓 app 端开关齐全（[DisplaySettings.kt:312](../../app/src/main/java/app/androidrik/rikkahub/data/datastore/DisplaySettings.kt#L312)），但 [WebDisplaySettingDto:67](../../app/src/main/java/app/androidrik/rikkahub/web/dto/WebSettingsDto.kt#L67) 白名单没有这个字段，[markdown.tsx:129](../../web-ui/app/components/markdown/markdown.tsx#L129) 无条件 `rehypeKatex`。要跟需 DTO + 映射 + `settings.ts` + 渲染四处，~1–2 小时 |
| `da47c6296d` | 消息默认不显示模型图标和名称 | **不跟**。本仓 [DisplaySettings.kt:236-237](../../app/src/main/java/app/androidrik/rikkahub/data/datastore/DisplaySettings.kt#L236) 默认 `true`，这是产品取向而非缺陷；改默认值会让现有用户消息头突然变化 |
| `6e59d18378` | 思考链新增「文本」样式（795 行）：去掉卡片和时间线，步骤图标 + 单行文字，整组默认收成一行摘要，生成中显示当前思考标题/计时/运行中工具，结束后汇总时长与工具数，失败工具标红 | **观察 P3，不移植**。本仓 [ChainOfThoughtStyle](../../app/src/main/java/app/androidrik/rikkahub/data/datastore/DisplaySettings.kt#L87) 是 CARD/QUOTE/MINIMAL/CUSTOM 四皮肤，宿主已分叉；只借鉴「摘要行 + 当前工具 + 失败标红」的信息架构，等有 UI 批次再评估 |
| `83800635ae` | 新增「小力孩文游」提供商 | **不跟**。国内第三方文游 provider，本仓 provider 列表已分叉 |
| `360b8ea7e4` | Codex 客户端版本 0.163.0 → 0.174.0（#2429） | **已落地**：先随 `1d07ad42da` 升到 0.174.0；2026-12-12 再按官方 release 升到 `0.177.3`（`rust-v0.177.3`），见 [CodexSupport.kt:24](../../ai/src/main/java/app/androidrik/ai/provider/providers/openai/CodexSupport.kt#L24) |
| `556a687fad` | 依赖批：AGP 9.4.1、Kotlin 2.5.0、Compose BOM 2026.12.00、M3 1.5.0 正式版、CameraX 1.7.0、OkHttp 5.5.1、Coil 3.7.0、serialization 1.13.0、nav3 1.2.2、haze 2.2.0、room 2.8.5 | **P2 依赖批（需单独拍板）**。本仓 [libs.versions.toml:2-58](../../gradle/libs.versions.toml#L2) 分别为 9.4.0 / 2.4.20 / 2026.09.00 / 1.5.0-rc01 / 5.4.0 / 3.5.0 / 1.12.0 / 1.2.0 / 2.0.1 / 2.8.4。注意上游 `quickjs = 1.1.3` 与本仓 `wang.harlon.quickjs:wrapper-android 3.2.3` **不是同一版本线**，不能照抄。建议单分支、先 Kotlin 2.5 + Compose BOM（Compose 1.13 要求 compileSdk ≥ 37.1，本仓库模块已是 37.2），再 AGP，逐项编译 + baseline profile 验证 |
| `cead9c200f` | 移除「随想AI网关」提供商 | **不跟**（本仓没有） |
| `836d040143` | 修复导入大段系统提示词后切后台闪退（#2426）：`rememberTextFieldState` / `rememberSaveable` 会把整段文本和撤销历史写进 saved state，超限触发 `TransactionTooLargeException` | **候选 P2**。本仓 [AssistantPromptPage.kt:208](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantPromptPage.kt) 走 `rememberPersistedTextFieldState`，钩子内部 [PersistedTextFieldState.kt:80](../../app/src/main/java/app/androidrik/rikkahub/ui/hooks/PersistedTextFieldState.kt#L80) 正是 `rememberTextFieldState`；[ConversationSystemPromptCard.kt:70](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ConversationSystemPromptCard.kt#L70) 直接 `rememberTextFieldState`。最稳改法：钩子加 `saveable: Boolean = true`，提示词/消息模板/预设正文传 `false` 并在内部改用 `remember { TextFieldState(v) }`；会话系统提示卡同改。~1–2 小时，含切后台、旋转、进程重建验证 |
| `82855e960f` | MIMO 提供商默认余额查询（#2430）：`{{baseUrl}}/platform/balance` + `balance_infos[0].total_available` | **候选 P3**。[DefaultProviders.kt:290](../../app/src/main/java/app/androidrik/rikkahub/data/datastore/DefaultProviders.kt#L290) 的 MIMO 条目没有 `quotaQuery`。~15 分钟；小米自有平台路径，先用真 key 确认返回结构再合 |
| `ab5acac8e4` | 左滑进入对话地图的设置开关（#2358） | **N/A**。本仓无对话地图 |
| `be3c8ba214` | happywan 模型匹配通义图标：`PATTERN_QWEN` 加 `happywan` | **候选 P3**：[AIIconMatcher.kt:83](../../app/src/main/java/app/androidrik/rikkahub/utils/AIIconMatcher.kt#L83) 仍是 qwen、qwq、qvq、wanx 系列的并集，没有 happywan。~5 分钟 + 测试 |
| `b46848bed9` | 阿里云默认模型新增 `happywan` 视频模型 | **候选 P3**：[MediaGenerationProviderSetting.kt:119-120](../../mediagen/src/main/java/app/androidrik/mediagen/provider/MediaGenerationProviderSetting.kt#L119) 只有 `qwen-image-3.0` / `wan3.0-video`。与图标项合并做，~10 分钟 |
| `92a2ca6264` | 翻译提示词的目标语言改用英文语言名（#2423）：locale 代码 `it` 会被模型当成代词，意/印尼语译文跑偏 | **候选 P2（建议先做）**。[TranslationGenerator.kt:65](../../app/src/main/java/app/androidrik/rikkahub/data/ai/TranslationGenerator.kt#L65) 仍是 `"target_lang" to targetLanguage.toString()`；改为 `getDisplayName(Locale.ENGLISH)`，与同文件 qwen-mt 分支一致。一行 + 单测（Italian / Indonesian），~20 分钟 |
| `619fe7c753` | 库模块 compileSdk 升 37.2 以满足 Compose 1.13 | **已有等价**：本仓 [AndroidLibraryConventionPlugin.kt:16-18](../../build-logic/src/main/kotlin/AndroidLibraryConventionPlugin.kt#L16) 已是 `minorApiLevel = 2` |

### 上游 issues（#2421–#2440，实存 16 个新编号 + 7 个旧编号复核）

- **#2440**（悬浮窗崩进程）→ **候选 P2**。12-09 关闭但无评论、无对应提交；报告是 `FxPermission.isGranted` 返回 true 而系统实际拒绝 overlay，`installBubble()` / `show()` 抛 `BadTokenException`。本仓 [ChatFloatingWindows.kt:207](../../app/src/main/java/app/androidrik/rikkahub/ui/floating/ChatFloatingWindows.kt#L207) 同样只信 `FxPermission`，[:249](../../app/src/main/java/app/androidrik/rikkahub/ui/floating/ChatFloatingWindows.kt#L249) / [:261](../../app/src/main/java/app/androidrik/rikkahub/ui/floating/ChatFloatingWindows.kt#L261) 的 `install` 与 `show()` 无 try/catch。修法：`Settings.canDrawOverlays` + `AppOpsManager` 双判，或统一 catch `RuntimeException` → 清空窗口并提示重新授权。~1 小时。
- **#2436**（自定义 JS 编辑器 1000+ 行输入卡死/ANR）→ **候选 P2/P3**。本仓 [SettingSearchDetailPage.kt:976](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingSearchDetailPage.kt#L976) 对整段搜索脚本跑 `HighlightCodeVisualTransformation`，每个键全量重算，同因。修法：脚本长度超阈值（如 20k 字符）关闭高亮或只高亮可视行。~1–2 小时。
- **#2334 / #2434**（`sandbox:/workspace/...` 链接点了无反应或落到浏览器）→ **候选 P3**。本仓 `BetterMarkdown` 只把 `/workspace/...` **图片**解析成宿主机路径（[BetterMarkdown.kt:271-280](../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/BetterMarkdown.kt#L271)），链接没有 sandbox scheme 处理；`WorkspaceRepository` 已有解析能力。~2–3 小时，含未绑定工作区时回退「复制路径」提示。
- **#2423**（翻译语言）→ 见 `92a2ca6264`，候选 P2。
- **#2426**（提示词闪退）→ 见 `836d040143`，候选 P2。
- **#2429 / #2430 / #2431** → 见对应提交，均 P3。
- **#2414**（助手基础设定页光标水滴漂移、污染界面）→ **12-06 挂账 P3**：上游 `c96450544` 的修法未移植，本仓页面结构不同，需 Android 17 真机复现后再定。
- **#2371**（流式回复第三种滚动模式）→ 上游已把这条线转成思考链文本样式（`6e59d18378`），本仓保留自己的滚动与思考链体系，无动作。
- **#2413**（文档「快速开始」跳错页）→ **N/A**（本仓文档结构不同）。
- **#2421**（Inkling 误判百灵图标）→ **部分已有等价**：`PATTERN_LING` 已在 12-06 收紧，Inkling 不再误判；仍缺 Thinking Machines 图标（12-06 候选 5，用户要求跳过，继续挂账）。
- **#2422**（音量键翻页用旧设置）→ **已有等价**：12-06 候选 2 已落地实时读取；上游也只合了前半，翻页按钮被拒。
- **#2425**（Gemini `AQ.` key 拿不到模型列表）→ **已有等价**：本仓 `fetchModelCatalog` 分页 + `x-goog-api-key`，不依赖 list 首屏。
- **#2418**（超长会话反序列化崩）→ **已落地**：12-06 候选 1 把 `SerializationException` 纳入逐行隔离（[ConversationNodeStore.kt:405](../../app/src/main/java/app/androidrik/rikkahub/data/repository/ConversationNodeStore.kt#L405)）。
- **#2415**（ResponseAPI 整包日志）→ **已有等价**：本仓已用 `summarizeErrorBody` / `summarizeSseEvent`，不整包打印。
- **#2412**（PRoot 内核兼容性崩溃）→ **不跟**。上游结论是内核 bug，改 PRoot/JNI 无效；本仓无确认复现前不动。
- **#2424**（引用被拆分的单气泡）→ **P3 挂账**。本仓有段落拆气泡与整条引用，没有按段落引用；属功能请求。
- **#2433**（web 文件夹滚轮 + 置顶消息）→ **P3 挂账**（本仓 web-ui 独立演进）。
- **#2435**（温度不支持）→ **无动作**：维护者定性为助手未开温度时本就不发。
- **#2438**（批量迁移历史会话）→ **P3 观察**，导入线先做。
- **#2439**（IME/overlay 过渡重叠）→ **观察**；本仓 IME 线改动多，需真机复现再立项。

### peer 复检（19 个克隆）

| 克隆 | 新增 | tip | 判读 |
|---|---|---|---|
| dsh-go | 300 | `b8efca831` | 酒馆/角色卡/小岛与 canvas 为主，域外；仅记「世界书同优先级保序」「PRoot 版本」「正则深度边界」三条观察，不立项 |
| purrcat | 42 | `0f891251` | Agent 框架。可借鉴：90% 上下文压缩阈值、**搜索片段截断**（本仓 `SearchTools` 不截断，P3）、二进制响应拒绝 |
| NMoi | 113 | `c39b0b0` | 媒体/ASR 线。可借鉴：**按类型媒体上限**（本仓只有图片 5MB/4M 像素，视频/音频共用 100MB 总限，P3）、OpenAI 兼容批量转写端点（本仓只有 realtime WS，P3 观察）；MCP stdio 超时 N/A（本仓无 stdio），视频抽帧工具 N/A（本仓无视频工具） |
| BiliPai | 124 | `e73e989ef` | B 站视频域。设置搜索预热 N/A（本仓是人工静态索引）；帧守卫/设置流去重只是通用 perf 思路 |
| OpenHands | 76 | `576b3c77e1` | 云端 IDE。deps 与 projects 侧栏，全 N/A |
| SDK | 65 | `b2c30a3fb` | Agent SDK。轨迹云上传、加密 profile，N/A |
| billion-context | 304 | `9e0e7afc2` | 上下文工程研究。turn-aligned 折叠、summary 不刻画用户、egress 硬失败；本仓压缩已更强（MultiPass/Ladder/Group），只把「折叠边界是否切在一轮中间」列为对照项，不立项 |
| archify | 246 | `f12817338` | 官网 SEO/赞助商文档，N/A |
| kelivo | 68 | `956625953` | Flutter 客户端。可借鉴：**历史图片按缓存友好策略保留/裁剪**（本仓无历史图片保留策略，P3 概念，不直接移植）、token 估算对账与重启恢复（本仓有 usage 统计但无对账，P3 观察）、压缩面板/长会话续跑 |
| Miffan | 19 | `f4bbedf7` | Workspace/relay。JSch `ChannelBytePipe` 修复：本仓 [SshConnection.kt](../../workspace/src/main/java/app/androidrik/workspace/ssh/SshConnection.kt) 无 resizable pipe，N/A；远端导出/后台传输可观察 |
| L3Hub | 27 | `6253db969` | 同源 RikkaHub fork。合并恢复修复 N/A（本仓合并只并会话对象）；tool 详情按 provider 闸门本仓已有 `ToolOutputCompressor` + 预算；WorkManager 心跳兜底本仓已有；子代理 bridge 是 LLL 专有，N/A |
| bigeye | 1 | `4f4c0cf` | 单条 11-09 旧提交（侧栏分类/MCP 管理/语音历史），非新动向 |
| 其余 7 个 | 0 | — | SillyTavern `staging` 上游仍 `c96a1d0c6`；agentd / senera / Yuihub / MineChat / huadeng / RP-Hub 零新增 |

### 本轮候选池（P2×4 已落地，其余待拍板）

**P2（建议本批做）**

1. **翻译目标语言用英文名**（~20 分钟）：`TranslationGenerator.kt:65` 改用英文语言名，并显式区分中文简繁；补 Italian / Indonesian / 简繁单测。**已落地 `ec478af9f1` + `e12a198ff5`**
2. **提示词 saved-state 闪退**（~1–2 小时）：`rememberPersistedTextFieldState` 加 `saveable` 开关，提示词/模板/预设正文与会话系统提示卡走 `remember`；验证切后台、旋转、进程重建。**已落地 `a50eed2b66`**
3. **悬浮窗权限崩溃防护**（~1 小时）：`ChatFloatingWindows.render()` 与 `installBubble` / `installPanel` 统一 try/catch + 权威权限双判，失败清窗口并提示。**已落地 `aad62ad04a`**
4. **自定义 JS 高亮 ANR 防护**（~1–2 小时）：脚本超阈值关闭 `HighlightCodeVisualTransformation`，或只高亮可视行。**已落地 `0b12e7badb`**

**P3（低成本，可顺手）**

5. **Codex 客户端版本**（~10 分钟）：`CodexSupport.kt` 一行。**已落地 `1d07ad42da`（0.174.0）→ 0.177.3（2026-12-12）**
6. **MIMO 默认余额**（~15 分钟）：`DefaultProviders.kt:290` 补 `quotaQuery`，真 key 验证。
7. **happywan 图标 + 阿里云默认视频模型**（~15 分钟）：`AIIconMatcher` 与 `MediaGenerationProviderSetting` 两处，合并做。
8. **Web LaTeX 开关**（~1–2 小时）：`WebDisplaySettingDto` + `toWebSettingsDto` + `settings.ts` + `markdown.tsx`。
9. **sandbox 工作区链接**（~2–3 小时）：解析 `sandbox:/workspace/...` 到宿主机路径并打开，未绑定工作区时提示复制路径。
10. **思考链文本样式信息架构**（观察）：不等同移植，等 UI 批次。

**依赖批（P2，需单独拍板）**：Kotlin 2.5.0 + Compose BOM 2026.12.00 + M3 1.5.0 正式版为一组，AGP 9.4.1 / OkHttp 5.5.1 / Coil 3.7.0 等为第二组；不建议一次全上。

### 上轮候选销账

- 12-05 四条：Realtime 听写末段提交（[OpenAIRealtimeASRController.kt:170](../../speech/src/main/java/app/androidrik/asr/providers/OpenAIRealtimeASRController.kt#L170) 已有 `input_audio_buffer.commit` + `PendingTranscription`）、节点 JSON 坏行隔离（[ConversationNodeStore.kt:405](../../app/src/main/java/app/androidrik/rikkahub/data/repository/ConversationNodeStore.kt#L405)）、Gemini xhigh（[GoogleProvider.kt:444](../../ai/src/main/java/app/androidrik/ai/provider/providers/GoogleProvider.kt#L444)）、MCP `instructions`（[McpManager.kt:103](../../app/src/main/java/app/androidrik/rikkahub/data/ai/mcp/McpManager.kt#L103)）——全部已落地。
- 12-06 四条落地（代理字符、音量键、电池占位符、`ling/ring` 收紧）；仅 Thinking Machines 图标仍挂账。

### 落地回写（2026-12-09，12-10 补简繁）

| 提交 | 内容 | 验证 |
|---|---|---|
| `ec478af9f1` | 翻译目标语言英文名（#2423）：新增 `translationTargetLanguageName`，普通路径与 Qwen-MT 路径共用同一口径 | `TranslationTargetLanguageTest` 3 条通过 |
| `e12a198ff5` | 中文目标语言区分简繁（#2423 后续）：`zh-Hant` / `TW` / `HK` / `MO` → Traditional Chinese，`zh-Hans` / `SG` → Simplified Chinese | `TranslationTargetLanguageTest` 4 条通过 |
| `a50eed2b66` | 大段提示词不写 saved state（#2426）：hook 加 `saveable`，助手提示词页 5 个字段 + 会话系统提示卡 | `:app:compileDebugKotlin` 通过；真机切后台 / 旋转待验收 |
| `aad62ad04a` | 悬浮窗权限（#2440）：`Settings.canDrawOverlays` 权威判断 + install / show / hide 兜异常 | 编译通过；待真机撤销权限复现 |
| `0b12e7badb` | 超长代码跳过全文高亮（#2436）：20k 字符上限，超长退化为等宽纯文本 | `CodeHighlightGuardTest` 2 条通过 |

**验证**：`:app:compileDebugKotlin` 通过；`:app:testDebugUnitTest --tests "*TranslationTargetLanguageTest" --tests "*CodeHighlightGuardTest"` 6 条通过；`audit_ime_trap.py` A=0 / A'=0 不变；`audit_docs_status.py` L=0 / P=0 / N=0。**未做**：无真机，悬浮窗权限撤销、提示词切后台 / 旋转、超长 JS 编辑三条只做了编译与静态核对，需真机确认。

**未实施**：思考链信息架构（观察）与依赖批（需拍板）。P3 其余各项已全部落地——Codex 0.177.3（`98fe494ca7`）、MiMO 余额与 happywan（`1d07ad42da`）、Web LaTeX 开关（`ae9cb7ebfc`，12-10）、sandbox 工作区链接（`fc351f9e43`，12-10）；状态于 2026-12-12 同步轮核实改写。

**说明**：评估判定依据源码逐处核对（文件 / 行号见正文）；peer 数据落在 `build/peer-*.log` 与 `build/peer-summary*.txt`。

## 2026-12-12 同步（`619fe7c753..077924ae2c`，9 提交，版本号到 3.4.0）+ issue 扫描（#2441–#2450）+ peer 全量复检

> 同步点更新为 **`077924ae2c`**（2026-12-12 18:39 +0800，`3.4.0`）。`upstream` 直连 HTTPS 一次通过；本仓 HEAD `62ec5cb8af`（12-12）。**评估阶段只评不施**，评估期间工作树干净；评估后用户拍板「除第 7 点外的候选，待拍板的那两项先搁置」，候选 1–6 当日落地并提交（见「落地回写」）。
>
> peer 侧 23 个克隆逐个就地 fetch 默认分支：**13 个有新增，合计约 506 条**（含合并提交；Cuplivo 按提交日期取 12-07 之后的 16 条），10 个零新增。两处口径变化：① SillyTavern 克隆里没有名为 `upstream` 的 remote（只有以 URL 命名的 remote 和已失效的 SSH `origin`），照 12-09 的做法从 `https://github.com/SillyTavern/SillyTavern.git` 直取进 `refs/remotes/upstream/staging`；② Cuplivo 12-04 重写过历史（`30f4fa05f`），12-06 的锚点 `6ae01cfbd` 已不是 master 祖先，改按提交日期口径，新锚点 `54df9e1866`。

总评：**候选 7（均 P3：上游侧 4 + peer 侧 3）/ 需拍板 2（ChatGPT 订阅登录迁移、IM 模式）**，另有 6 条上轮或更早的挂账核实已落地（见「销账」）；其余为已有等价、观察与不适用。没有线上崩点。上游这轮最该顺手做的是三件小事（`localeFilters`、月日日期格式、导出多选工具栏的无障碍标签），peer 侧是 `BackupForegroundService` 的裸 `stopSelf()`。逐源明细见 [peer-verdicts §十五](../research/peer-verdicts-2026-11-08.md)。拍板与落地状态见「落地回写」。

| 提交 | 实质 | 判定 |
|---|---|---|
| `3fd69c8423` | **IM 模式首页**（#2432，42 文件 +3197 / −143）：开关放在 SharedPreferences；首页是「会话列表 + 助手网格」两个 tab，聊天页变成二级页面；会话表加 `preview` 列（落库时算最后一条消息摘要，DB 升到 35 并回填）；宽屏 ≥840dp 用 `ListDetailSceneStrategy` 并排；新建会话先选助手；另含一处月日日期格式修复 | **需拍板，不整体移植**（见候选池 9）。可独立取的一条：月日日期格式（候选 2）。`preview` 列与「分组逻辑提取」列观察：本仓抽屉不显示最后一条消息预览，加列要走 DB 85→86 与逐列存储的六处同步 |
| `4e57c83034` | 用量详情从贴边 `RichTooltip` 改为底部 Sheet（#2442）：上下文占用条、多步合计 input / cached / output、速度、时长 | 观察 P3。本仓 [ChatMessageNerdLine.kt](../../app/src/main/java/app/androidrik/rikkahub/ui/components/message/ChatMessageNerdLine.kt) 只有内联一行，没有点击详情；数据都在（`usage` 是整轮口径），缺的只是展示 |
| `af8901eef1` | 无障碍本地化（#2447）：`localeFilters` 补 `zh-rCN`；顶栏 Messages / New Message 与一批写死英文的 `contentDescription` 改为可翻译文案，装饰性图标改 `null` | **候选 1**（`localeFilters`，已实测）。另记一条挂账：本仓 `contentDescription = "…"` 英文字面量 35 处 |
| `9d93b25052` | 导出多选工具栏补 `paneTitle` 与两个按钮标签（#2448） | **候选 3** |
| `1af0dbdb4e` | 自定义 JS 编辑器卡死（#2436）：废弃的 `VisualTransformation` 换成 `TextFieldState` + `OutputTransformation`，抽出 `CodeTextField`；自定义 body 的 JSON 框不再每输一个合法 JSON 就重排 | 已有等价。本仓 [HighlightCodeBlock.kt:684-694](../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/HighlightCodeBlock.kt#L684) 的 20k 上限写在变换类内部，三个调用点（`PropertyEditor.kt:214`、`SettingSearchDetailPage.kt:976/1012`）全覆盖；JSON 框在 [PropertyEditor.kt:157-173](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/assistant/detail/PropertyEditor.kt#L157) 本来就是输入过程保留原文。`CodeTextField` 统一属架构整理，观察 |
| `c900684ca3` | 内置「钠API」提供商 | 不跟（推荐提供商线，用户已定不跟） |
| `38da3b042b` | 内置「Sean AI」提供商：默认开启并预填公开体验 key | 不跟 |
| `ef18caf818` | 从默认提供商与默认 TTS 提供商里移除 AiHubMix | 观察。上游撤的是自家推广位；本仓 [DefaultProviders.kt:67](../../app/src/main/java/app/androidrik/rikkahub/data/datastore/DefaultProviders.kt#L67) 仍内置带 aff 链接的 AiHubMix，是否跟随是产品决定 |
| `077924ae2c` | bump 3.4.0 | 不适用 |

### 上游 issues（#2441–#2450，10 个新编号，全部实存；评论里没有外链 fork 或分支）

- **#2441**（开启 LaTeX 渲染后，回答里的块级公式复制不了，行内公式正常）→ **候选 4（需真机先确认）**。本仓 [BetterMarkdown.kt:299-313](../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/BetterMarkdown.kt#L299) 的 `FormulaBlock` 渲染后没有任何复制入口；消息级「复制」走的是原文，可能不受影响。
- **#2442** → 见 `4e57c83034`，观察。
- **#2443**（创建分支时只携带最后一次压缩之后的对话）→ 已有等价：[ChatService.kt:5305](../../app/src/main/java/app/androidrik/rikkahub/service/ChatService.kt) `forkConversationFromCompressionWindow`，复制摘要 + 边界后的原文，比请求的形态更完整。
- **#2444**（支持 A2UI 协议，用 `androidx.a2ui` 渲染声明式界面）→ 观察。产品向，不立项。
- **#2445**（后台回复状态适配 Android 17 Live Updates / 灵动岛，减少对悬浮窗的依赖）→ 观察 P3。本仓有后台完成通知与悬浮窗，没有 promoted ongoing 通知；需 Android 17 真机。
- **#2446**（ChatGPT 订阅登录迁移到官方 Sign in with ChatGPT）→ **需拍板**（见候选池 8）。
- **#2447** → 见 `af8901eef1`。
- **#2448** → 见 `9d93b25052`。
- **#2449**（3.3.4 点 Gemini 服务商的「模型」或「高级设置」闪退）→ 已有等价。`3.3.4` tag 不含 `496c6311d3`（修复提交在 bump 之后），崩溃就是 Google 模型列表缺 `supportedGenerationMethods` 的 NPE；本仓 [ModelCatalog.kt:212](../../ai/src/main/java/app/androidrik/ai/provider/ModelCatalog.kt#L212) 早已安全转换。
- **#2450**（开代理 / VPN 时 DeepSeek 报 `stream was reset: CANCEL`）→ 已有等价。上游未修；本仓 [GenerationErrorPolicy.kt:22](../../app/src/main/java/app/androidrik/rikkahub/data/ai/GenerationErrorPolicy.kt#L22) 对 `IOException` 家族按预算重试，`StreamResetException` 在内。

### peer 复检（23 个克隆）

| 克隆 | 旧锚点 → 新 tip | 新增 | 判读（明细见 peer-verdicts §十五） |
|---|---|---|---|
| L3Hub | `6253db9691` → `97dcb20b58` | 74（72） | 候选 5、7；收件箱 / 工具并发闸 / 结果选择器本仓已有；**子代理运行时从 Rust 内核搬回 Kotlin**；已合上游 3.3.4 与依赖批 |
| Eta | `33be0314b1` → `3dc41f20b5` | 33（30） | 候选 6；新增对外 MCP 服务（本仓「MCP host」条目的已上线对照件）；首轮 4 条候选仍未动 |
| 华灯 | `e5006f36c` → `dc7d2ea2c` | 5 | 把上游 3.3.x 的修复补齐；逐项核对后本仓都已有 |
| Cuplivo | 历史重写 → `54df9e1866` | 16 | 群聊 MCP 属主校验（本仓结构不同、不受影响）；3 条 agent 规则判据 |
| Kelivo | `956625953f` → `5275d06601` | 9 | 并发助手委派、助手级 app control 带撤销（观察） |
| NMoi | `c39b0b0` → `9618fdf449` | 55 | `reasoning_content` 回传规则本仓更强；多会话并发「串味」三判据；SecretHandle / Vault、作者注释与示例消息（观察） |
| SillyTavern | `c96a1d0c6a` → `1bcdeee8f1` | 2（1） | `staging` 发版合并（#6323 客户端命名），不适用 |
| SDK | `b2c30a3fb9` → `09115bcf24` | 27 | 判据 3 条 |
| OpenHands | `576b3c77e1` → `81aeb84a75` | 63 | Web 端、依赖、GitLab、自动化，不适用 |
| billion-context | `9e0e7afc21` → `935d3ae325` | 87（75） | egress 默认开、server-issued identity；压缩结论不变 |
| BiliPai | `e73e989ef2` → `bc7031e1aa` | 43（39） | CI 体积门禁、低模糊预算守卫（判据） |
| archify | `f128173388` → `e49d268e89` | 14（11） | 官网与赞助商文档，不适用 |
| dsh-Go | `b8efca8311` → `5f8d072ea3` | 78 | proot 升到 5.1.107.105（观察）；精简模式、防投毒提示页 |
| 其余 10 个 | — | 0 | purrcat `0f891251ee`、Miffan `f4bbedf70d`、MineChat `32d4b05962`、RP-Hub `9124647ff4`、bigeye `4f4c0cf71e`、agentd `eb554bfa9b`、senera `614b11176b`、Yuihub `08825f5a74`、rikkahub-agent `a88f5854b4`、SoLab `72d28b149f` |

### 本轮候选池（评估快照；1–6 已落地、7 暂缓、8–9 搁置，见「落地回写」）

以下是同步当时的评估快照：文件与行号描述的是**落地前**的状态，当前状态以文末「落地回写」为准。

**P3，低成本，建议顺手做**

1. **`localeFilters` 补 `zh-rCN`**（约 1 行）：[app/build.gradle.kts:153](../../app/build.gradle.kts#L153) 只写了 `en` / `zh` / `zh-rTW`。Material3 与 Compose 库的简体中文字符串放在 `values-zh-rCN`，被整个滤掉。已实测 12-12 的 release APK：`resources.arsc` 的 locale 配置只有 `zh` 与 `zh-rTW`；`m3c_bottom_sheet_drag_handle_description`、`m3c_bottom_sheet_dismiss_description`、`not_selected`、`close_sheet` 都只有默认英文和繁体。简体中文系统上 TalkBack 读的是英文。**已落地 `db397df2e4`。**
2. **月日日期格式**（约 10 行）：[TimeUtil.kt:59-92](../../app/src/main/java/app/androidrik/rikkahub/utils/TimeUtil.kt#L59) 仍是手写国家表（US / PH / CA / CN）。繁体环境落到日月在前那支，显示成「12 12月」；简体是「12月 12」，中间多一个空格。改成 `DateFormat.getBestDateTimePattern(locale, "MMMd")`，调用点两处（[ConversationList.kt:296](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ConversationList.kt#L296)、[ChatDrawerVM.kt:303](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatDrawerVM.kt)）不用动。**已落地 `fbfc325ad0`。**
3. **导出多选工具栏的无障碍标签**（约 10 行 + 3 个字符串键）：[ChatList.kt:1007-1057](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatList.kt#L1007) 的 `HorizontalFloatingToolbar` 没有 `paneTitle`，取消 / 全选 / 确认三个图标按钮的 `contentDescription` 是 `null`，只有长按才出现的 Tooltip 文案。**已落地 `de138305a7`。**
4. **块级公式长按复制源码**（约 30 行，需真机先确认）：#2441，同上游修法方向。**已落地 `8d1ff646a7`；真机确认仍欠。**
5. **重复或复用的 `tool_call_id` 合并串扰**（约 1 小时，需真实样本定改法）：[Message.kt:169-181](../../ai/src/main/java/app/androidrik/ai/ui/Message.kt#L169) 按 id 找到已有 Tool 分片就 `merge`，而 [UIMessagePart.kt:208-229](../../ai/src/main/java/app/androidrik/ai/ui/UIMessagePart.kt#L208) 的 `merge` 把 `toolName`、`input`、`output` 直接拼接。同一轮里两条调用同 id，或中转在多轮之间复用 `call_0` 这类 id，会把两次调用并成一条坏分片。L3Hub `341e077c5` 的做法是 `requireUniqueToolCallIds` 直接拒绝、本地更新按 `(messageId, partIndex)` 定位。本仓是兼容优先（[ChatCompletionsStreamDecoder.kt:252](../../ai/src/main/java/app/androidrik/ai/provider/providers/openai/ChatCompletionsStreamDecoder.kt#L252) 空 id 续接上一个工具），改成 fail-fast 还是消歧要先有样本。**已落地 `14ef95ce4b` + `46a4f79ae3`；走的是兼容优先的做法，不是 fail-fast。**
6. **`BackupForegroundService` 的裸 `stopSelf()`**（约 10 行）：[BackupForegroundService.kt:98](../../app/src/main/java/app/androidrik/rikkahub/service/BackupForegroundService.kt#L98)、[:120](../../app/src/main/java/app/androidrik/rikkahub/service/BackupForegroundService.kt#L120)、[:130](../../app/src/main/java/app/androidrik/rikkahub/service/BackupForegroundService.kt#L130) 三处。Eta `da635d42` 实测的崩溃路径：任务 A 收尾与新任务 B 的 `startForegroundService` 交错，服务在 B 调 `startForeground()` 之前被销毁，抛 `ForegroundServiceDidNotStartInTimeException`。本仓 [KeepAliveService.kt:111-138](../../app/src/main/java/app/androidrik/rikkahub/service/KeepAliveService.kt#L111)、`ScheduledTaskRunService`、`PhoneUseDisplayForegroundService` 都已按 `stopSelf(startId)` 写，只剩这一个服务。**已落地 `72bcc2ee1b`。**
7. **任务清单回执瘦身**（约半天，要权衡）：[TodoTools.kt:114-139](../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/local/TodoTools.kt#L114) 每次调用都回显整张清单加 `next` 指引，而参数里本来就有一份完整清单，历史里每次更新存两份。L3Hub `5c3b6e339` 改成回执固定 Succeed、`{index, status}` 增量更新、提醒只带当前任务一行。本仓提醒已经是尾部合成消息（[PromptAssembly.kt:408](../../app/src/main/java/app/androidrik/rikkahub/data/ai/PromptAssembly.kt#L408)），前缀缓存不受影响，差的只是 token 量；`next` 指引是本仓治「建完清单不复更」的手段，不能直接删。**暂缓（用户 12-12 拍板）。**

**需拍板**

8. **ChatGPT 订阅登录迁移到官方 Sign in with ChatGPT**（#2446，约 1–2 天，产品仍在 Preview）。本仓和上游一样复用 Codex CLI 的身份：[ChatGPTAuth.kt:14](../../app/src/main/java/app/androidrik/rikkahub/data/ai/account/ChatGPTAuth.kt#L14) 的 `client_id`、[:33-34](../../app/src/main/java/app/androidrik/rikkahub/data/ai/account/ChatGPTAuth.kt#L33) 的 `codex_cli_simplified_flow` 与 `originator=codex_cli_rs`，推理走 `chatgpt.com/backend-api/codex`（[CodexSupport.kt:42](../../ai/src/main/java/app/androidrik/ai/provider/providers/openai/CodexSupport.kt#L42)）。OpenAI 现在给开源应用提供了官方流程，文档已核实（`developers.openai.com/siwc/token-sharing-open-source`，2026-12-12 读取）：首次登录用 `client_id=dynamic_agent_client` 加 `ext_agent_host_id` 与 `agent_name_hint`（应用真实名称）动态注册；授权端点 `auth.openai.com/api/accounts/authorize`，令牌端点 `…/api/accounts/oauth/token`；scope 多一个 `chatgpt.tokens.use.direct`，推理前要确认已授予；推理必须走 `POST https://api.openai.com/v1/responses`，`store:false` 且 `stream:true`，原文明说「不要指向 ChatGPT 的 backend-api 端点」。条款（2026-11-04 生效）要求「登录时使用应用自己的名称，不得冒充 OpenAI、另一个应用或另一个开源项目」，并保留暂停违规应用接入的权利。Preview 阶段的限制：不支持 `temperature` / `top_p` / `max_output_tokens`，拒绝显式 system 消息，不支持图片生成等工具。**没有核实到的两点**：官方页面没有说继续用 Codex CLI 身份被禁止（Codex 本身开源，`client_id` 是公开的）；issue 里引用的「Codex App Server 允许已使用其认证机制的本地应用继续使用」在那页上没找到对应句子。所以账号风险既没被证实也没被排除，是否迁移是产品决定；上游尚未回应。**搁置（用户 12-12 拍板）。**
9. **IM 模式首页**（`3fd69c8423`，多日工程）：产品向大特性。本仓的导航栈、抽屉与聊天页已深度分叉（`GlassTopBarScaffold`、`ChatScalingDrawer`、群聊、会话配置盒），整体移植等于重做。若要做，建议拆成「跨助手会话列表 + 最后消息预览」单独立项；`preview` 列要走 DB 85→86。**搁置（用户 12-12 拍板）。**

**观察（不立项）**：用量详情 Sheet（#2442）；Android 17 Live Updates（#2445）；A2UI（#2444）；35 处英文 `contentDescription` 字面量；Eta 对外 MCP 服务（本仓「MCP host 模式」的已上线参照：Origin / Host / Bearer 校验、认证失败按来源限速、敏感分级每次在手机通知里确认）；Eta「主子会话请求前缀对齐以复用 KV Cache」；NMoi 的 SecretHandle + Vault、角色卡作者注释与示例消息导入（本仓 ST 卡导入有 `alternate_greetings` 与 `system_prompt`，没有 `post_history_instructions` / `mes_example`）；Cuplivo 会话回收站（本仓只有记忆回收站与 LAN 墓碑）；Kelivo 助手级 app control 带撤销；dsh-Go 精简模式与防投毒提示页。

**观察（依赖）**：dsh-Go 已把 proot 钉到 Termux `5.1.107.105`（`.104` 从 Termux 源下架；`.105` 只改 `canon.c`，Android 上路径中间某级目录 `stat` 得 EACCES 时按目录处理）。本仓 [workspace/src/main/jniLibs/](../../workspace/src/main/jniLibs/) 的 `libproot_exec.so` 是 `5.1.107.96`。`.96` 到 `.105` 之间的修复没核对，#2412（4.14 内核 `clone(2)` 挂起）是否在内也未知，建议先查 Termux proot 包的提交记录再决定是否重编静态库。另：L3Hub 已合入上游依赖批（Kotlin 2.5.0、Compose BOM 2026.12.00、M3 1.5.0、haze 2.2.0）并由 CI 编译，可作为 12-09 那条「依赖批 P2」的可行性旁证；它提醒 `compileSdk` 必须所有模块同步到 37.2（本仓由 convention plugin 统一，已满足）。

### 销账（本轮核实已落地）

- 12-09 候选 8「Web LaTeX 开关」→ `ae9cb7ebfc`；候选 9「sandbox 工作区链接」→ `fc351f9e43`。12-09 那节文末的「未实施」一行已同步改写，剩思考链信息架构（观察）与依赖批（需拍板）。
- 旧挂账「ASR 录音期间屏幕常亮」→ 已有：[ChatInputActionRow.kt:255-257](../../app/src/main/java/app/androidrik/rikkahub/ui/components/ai/ChatInputActionRow.kt#L255) 录音中与生成中共用 `KeepScreenOn`。
- 旧缺口「后台任务完成主动通知模型」→ 已有：[WorkspaceNoticeInbox.kt](../../app/src/main/java/app/androidrik/rikkahub/service/WorkspaceNoticeInbox.kt)，持久化外部通知，覆盖后台任务终态与子代理 RESUME 投递。
- dsh-Go「Phone Use 截图缺像素级敏感遮蔽」→ `94648a8354` + `bf79c62910`。
- L3Hub 首轮 14 条候选：另一会话已于 12-05 落地 11 条（`2defc143d1` 宽容解码、`80a7bf684b` 命令分档 + 拦截规则 + 路径掩盖、`e8724fb8db` 轮中引导 + 截断重试、`c700abf3d4` SSH 写工具与后台命令、`77a460298c` ProviderGuard + 费用与余额、`b21e2fe7f1` `list_agents` + Sheet 退场 + 应用锁 + 界面缩放 + 守卫测试）；联网隔离 seccomp 不跟，改为预设屏蔽规则（[ShellCommandBlockRules.kt:33](../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/ShellCommandBlockRules.kt#L33)，兼容性理由）；SSH 凭据清理未见对应提交，仍挂账。

### 落地回写（2026-12-12）

用户拍板「除第 7 点外的候选，待拍板的那两项先搁置」。候选 1–6 当日落地，分 7 笔提交（提交号见各行，文档另起一笔），已推送并随 `1.0.28-beta.29` 发布。debug 包当晚已装到 Redmi Note 12R（`app.androidrik.rikkahub.debug`，`install -r`，冷启动 0 FATAL），下面「待真机」的四项仍待手测。

| 候选 | 改动 | 验证 |
|---|---|---|
| 1 `localeFilters`（`db397df2e4`） | [app/build.gradle.kts:155](../../app/build.gradle.kts#L155) 加 `zh-rCN` | debug 资源产物实测：locale 配置为 `zh` / `zh-rCN` / `zh-rTW`，`m3c_bottom_sheet_drag_handle_description` 有 `(zh-rCN) 拖动手柄`；`generateLocaleConfig` 的产物不变（en-US / zh / zh-TW，它只看 app 自己的 res 目录） |
| 2 月日日期格式（`fbfc325ad0`） | [TimeUtil.kt:75](../../app/src/main/java/app/androidrik/rikkahub/utils/TimeUtil.kt#L75) 改用 `DateFormat.getBestDateTimePattern(locale, "MMMd")`，删掉手写国家表与 `isMonthFirstLocale`；两个调用点不动 | `MonthDayFormatTest` 5 条通过：zh-CN 与 zh-TW「12月12日」，US「Dec 12」，UK「12 Dec」，德国「12. Dez.」 |
| 3 导出多选工具栏（`de138305a7`） | [ChatList.kt:1013](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatList.kt#L1013) 加 `paneTitle`，取消 / 全选 / 确认三个图标补 `contentDescription`；新增字符串键 `chat_list_select_messages_to_export` | 编译通过；TalkBack 朗读待真机 |
| 4 块级公式复制（`8d1ff646a7`） | [BetterMarkdown.kt:328](../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/BetterMarkdown.kt#L328)：KaTeX 与 TikZ 两条渲染路径都加长按，首版复制的是解析后的公式正文，定界符已被 BetterText 剥离。12-13 修复后复制时统一补回 `$$`，可粘贴重渲染；提示用 Android `Toast`，因为这个组件的宿主可能是浮窗或导出预览，不一定提供 `LocalToaster`，与同文件沙箱链接的处理一致；新增 `markdown_formula_copy` / `markdown_formula_copied` | `DisplayMathNormalizerTest` 覆盖普通公式和 TikZ 的复制后重解析，长按手势待真机 |
| 5 同 id `tool_call_id`（`14ef95ce4b` ai 模块、`46a4f79ae3` app 模块） | 已执行（带结果）的分片视为定稿，同 id 的新调用另起一条，按 id 改写时只动「尚未执行」的那一条。ai 模块：[UIMessagePart.kt:240-253](../../ai/src/main/java/app/androidrik/ai/ui/UIMessagePart.kt#L240) 新增 `isUnexecutedToolCall` 与 `indexOfToolCallUpdateTarget`；[Message.kt:160-184](../../ai/src/main/java/app/androidrik/ai/ui/Message.kt#L160) 非流式合并；[StreamChunkHandler.kt:202](../../ai/src/main/java/app/androidrik/ai/ui/StreamChunkHandler.kt#L202)、`:216`、`:393`、`:530` 四处。app 模块：[GenerationHandler.kt:358](../../app/src/main/java/app/androidrik/rikkahub/data/ai/GenerationHandler.kt#L358) 的 `applyToolOutput` 只替换结果所属的那一条，`:1433` 的审批态回写只改未执行的；[ChatService.kt:2039-2075](../../app/src/main/java/app/androidrik/rikkahub/service/ChatService.kt) 审批流程四处加「未执行」限定 | 新增 `ToolCallIdReuseTest`（ai 7 条、app 3 条）通过；其余按 id 写入的点逐个复核过，见下 |
| 6 `BackupForegroundService`（`72bcc2ee1b`） | [BackupForegroundService.kt:98-133](../../app/src/main/java/app/androidrik/rikkahub/service/BackupForegroundService.kt#L98) 三处裸 `stopSelf()` 改 `stopSelf(startId)`，与 `KeepAliveService` 同一契约 | 编译通过；交错启动的崩溃路径没法稳定复现，未做真机验证 |

**验证**：`:app:compileDebugKotlin` 通过；全量 `:ai:testDebugUnitTest` 650 条、`:app:testDebugUnitTest` 4640 条，0 失败 0 错误（跳过的 2 条是既有用例：`PurgeCausalityExperimentTest`、`StorageUsageManagerTest` 各 1 条）；`audit_ime_trap.py` A=0 / A'=0；硬编码中文严格门禁无新增；`audit_longfile.py` 没有新增命中（本轮改到的 `ChatService` / `GenerationHandler` / `ChatList` 三个超长文件是既有待裁决项，其余改动文件都在 800 行以内；带 `--fail-on-new` 会因既有的 52 个待裁决文件退出 1，是仓库现状，与本次改动无关）；`audit_docs_status.py` L=0 / P=0 / N=0。

**12-13 复查与修复（候选 5，晚于 beta.29）**。串行调用也能复现串扰。前一步已执行、后一步正等审批时点停止，旧快照曾把第二次调用替换成第一次的结果。回归测试也复现了共享记忆的授权标记被后续同 ID 工具清空、审批决定被沿用和相邻工具回放时 ID 冲突。

- 已执行的记忆结果保留各自的授权记录。停止恢复按消息 ID 和工具序号查找，并核对调用 ID、名称与参数。见 `GenerationToolLoopTest`。
- 定时记忆和子代理审批按任务、消息和工具序号定位。只更新仍在等审批的调用，旧通知不能替下一轮做决定。见 `ScheduledMemoryApprovalBridgeTest` 和 `SubagentApprovalTest`。
- 回放时遇到同批重复 ID 就另起一批。Chat Completions、Responses、Claude 和 Google Interactions 在请求内为重复 ID 分配新值，调用和结果成对使用，持久化历史不变。见 `ChatCompletionsAPIMessageTest` 和 `ResponseAPIMessageTest`。

**没有改的一处**：`tool_outputs/` 下的落盘文件名只按 id 取（`<id>.txt`、`overflow-<id>.txt`、`guard-<id>.txt`，三个写入点同此），同 id 的后一次调用会覆盖前一次的全文。这是既有行为，跨消息、跨会话本来就互相覆盖；该目录启动即清（[RikkaHubApp.kt:866](../../app/src/main/java/app/androidrik/rikkahub/RikkaHubApp.kt#L866)）、不进备份，历史里的指针本就按「可能悬空」处理。本轮不动；要治的话给文件名加内容哈希后缀即可，列为可选跟进。

**没有覆盖**：同一次响应里的并行调用同 id——解码器按「下标 ↔ id」映射，到处理层已分不开，要治只能在解码层拒绝；`zh-rHK`（库里 303 条）没有加进 `localeFilters`。

**待真机**：日期标签（简体、繁体、英文系统各看一次）、导出多选工具栏的 TalkBack 朗读、公式长按复制、备份任务收尾时再启动一次备份。

**暂缓与搁置**：候选 7（任务清单回执瘦身）按用户意见暂缓；候选 8（ChatGPT 订阅登录迁移）、9（IM 模式首页）搁置。上一节列的观察项与依赖批不变。

## 2026-12-20 同步（`077924ae2c..5ba2690245`，10 提交）+ peer 全量复检

> 同步点更新为 **`5ba2690245`**（2026-12-19 21:28 +0800，版本号仍为 `3.4.0`，无 bump 提交）。`upstream` 直连 HTTPS 一次通过；本仓 HEAD `fb174f0980`。**评估阶段只评不施**（未改源码、未提交）。另 23 个 peer 克隆逐个就地 fetch，13 源有新增、9 源零新增，见下方「peer 复检」与 [peer-verdicts §十六](../research/peer-verdicts-2026-11-08.md)。本轮未做 issue 扫描（只评提交）。
>
> 总评：**候选 5（均 P3：强制 HTTP/1.1 开关、/tmp 粘滞位、proot 5.1.107.105、导出图片思考链字体缩放、Codex 0.177.4）/ 需拍板 1（自研悬浮窗替换 FloatingX）/ 不跟 1（砂糖酒馆推荐提供商）/ 已有等价 1（导出正文已跟随聊天字体）/ 不适用 3（README 赞助商两条、版本号无）**。上游这轮 10 条里 6 条落在同一 PR（#2468 proot + /tmp）与悬浮窗替换两件事上。

| 提交 | 实质 | 判定 |
|---|---|---|
| `526cc33d9` | fix(provider): Codex 客户端版本升到 `0.177.4`（Fixes #2452） | **候选 5**（P3，一行）：本仓 [CodexSupport.kt:24](../../ai/src/main/java/app/androidrik/ai/provider/providers/openai/CodexSupport.kt#L24) 为 `0.177.3`，`ChatGPTProvider.kt` 走同一常量拼 `/models?client_version=` |
| `3e5c0f288` | feat(provider): 内置并推荐「砂糖酒馆」提供商（`DefaultProviders.kt` + 新增 `RecommendedProviders.kt` + 图标 + `AIIconMatcher` 带 aff=ESIF 注册链接） | **不跟**（推荐提供商线，11-07 用户已拍板不跟；本仓无 `RecommendedProviders.kt`，`DefaultProviders.kt` 的内置列表不动） |
| `52c54de5d` | feat(chat): 导出图片使用聊天字体和字号缩放（`ConversationExport.kt` 36 增 10 删） | **候选 4**（P3，小），部分已有等价：本仓 [ExportImage.kt:381](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ExportImage.kt#L381) 已取 `rememberChatFontFamily(settings.displaySetting)`，正文 `:463-464` 已按 `appearance.typography.sizeRatio` 缩放 `bodyMedium`；缺口是思考链 [ExportedReasoningStep](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ExportImage.kt#L551) 的 `MarkdownBlock(style = MaterialTheme.typography.bodySmall)` 未带 fontFamily 与缩放（调用点 `:424`） |
| `a257c2561` | feat(network): 新增强制 HTTP/1.1 选项（Closes #2456）：SharedPreferences 键 `network_force_http1`，`OkHttpClient` 构建时 `readBooleanPreference` 为真则 `protocols(listOf(Protocol.HTTP_1_1))`；说明里写明须重启生效（client 启动即建）；网络设置页加 `switchItem` + 9 语 strings | **候选 1**（P3，小）：本仓 [DataSourceModule.kt:288-300](../../app/src/main/java/app/androidrik/rikkahub/di/DataSourceModule.kt#L288) 手写 `OkHttpClient.Builder()` 挂了 `SettingsProxySelector` / 代理认证 / `SocksCredentialRegistry`，无 `protocols` 设置；[SettingPreferencesNetworkPage.kt](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesNetworkPage.kt) 无此开关。本仓只有 values / values-zh / values-zh-rTW 三语目录，补 2 个 key×3。动因与 #2450（代理/VPN 下 `stream was reset: CANCEL`）同族：12-12 已判「IOException 自动重试」为兜底等价，这个开关是根因侧（HTTP/2 大请求被代理重置）的对策，两者不冲突 |
| `dd4325200` | fix(floating): 用自研悬浮窗替换 FloatingX，修复 Android 10 悬浮窗不显示（Fixes #2466）。根因：FloatingX 首次定位前把系统窗口设成 `GONE`，Android 10 及以下 WMS 不给 GONE 窗口布局，内容量成 0×0 永远等不到定位。新增 `:ui` 模块 `OverlayWindow.kt`（449 行，系统悬浮窗贴边吸附）与 `DraggableOverlay.kt`（60 行），窗口从不设 GONE（定位前透明且不接收触摸，隐藏用 `INVISIBLE`）；删 `FloatingWindow.kt`（59 行）；`TTSController.kt` 与 `ChatFloatingWindows.kt` 重写；`libs.versions.toml` 去掉 floatingx；Manifest 补 `SYSTEM_ALERT_WINDOW` | **需拍板**（见候选池外条目）：本仓无 `:ui` 模块；`FloatingWindow.kt` 基于 `com.petterp.floatingx` 3.0.0，使用方有 `TTSController.kt`、`ChatFloatingWindows.kt`、`PerfFloatingWindows.kt`、Phone Use 的 `PhoneUseDisplayOverlay.kt`（fork 独有虚拟屏保活）与 `androidTest/.../FloatingWindowTest.kt`，另有 fork 权限降级（`Settings.canDrawOverlays` 检查）。整体移植 ≈ 新模块 + 5 处调用面；若不立项，Android 10 机型仍会踩 #2466，可评估「只取结论做规避」是否可行 |
| `f635764d4` | fix(overlay): RTL 下拖动浮层方向相反并被拖出屏幕（`DraggableOverlay.kt` 3 行） | 随 `dd4325200`（同一新类），单独无落点 |
| `73770b626` | docs(readme): 新增 MIYU's AI 赞助商 | 不适用 |
| `8263ac23b` | docs(readme): MIYU's AI 赞助商移到下载章节 | 不适用 |
| `7336c1857` | fix(workspace): 升级 proot 至 `5.1.107.105`（#2468）：`libproot_exec.so` arm64 274352→322720、x86_64 289568→339504（`libproot_loader.so` 不变 18136）；修复：读 `/proc/self/uid_map` 不再空、跨 PRoot 实例 socket 对端身份一致（根因修 Claude Code 跨会话消息 socket）、共享存储硬链失败不再把原文件改名成 `.l2s.*`、命令被信号杀死退出码 128+N。so 来自 `rikkahub/termux-packages@f43b50c5d1` 的 CI 构建；`WorkspaceReminderTransformer.kt` 共享存储提示改为不再提 link2symlink 改名原文件 | **候选 3**（P3，依赖升级）。本仓 [libproot_exec.so](../../workspace/src/main/jniLibs/arm64-v8a/libproot_exec.so) 为 `5.1.107.96`（274352 字节，10-17），[WorkspaceReminderTransformer.kt:248-251](../../app/src/main/java/app/androidrik/rikkahub/data/ai/transformers/WorkspaceReminderTransformer.kt#L248) 仍是旧版「失败改名 `.l2s.*`」提示文本。与 12-12 观察「dsh-Go 钉 Termux 5.1.107.105」同一版本号；上游这轮给出了可复现的构建来源（termux-packages 提交），落地前核 `.96→.105` 的 Termux diff 与 fork 静态链接来源 |
| `5ba269024` | fix(workspace): 修复 `/tmp` 缺少粘滞位（#2468）：`RootfsPatcher.ensureTempDirs` 对 `tmp` / `var/tmp` 用 `Files.setAttribute(path, "unix:mode", 0b001_111_111)`（1777）设粘滞位，`runCatching` 跳过解析不到的悬空软链接；注释「无粘滞位的 /tmp 会被 Claude Code 等工具判为不安全而拒绝建 socket」；两个 JVM 用例（设粘滞位 / 悬空软链接不失败） | **候选 2**（P3，小，与候选 3 同 PR）。本仓 [RootfsPatcher.kt:249-262](../../workspace/src/main/java/app/androidrik/workspace/RootfsPatcher.kt#L249) 的 `ensureTempDirs` 只 `setReadable/setWritable/setExecutable(true, false)`，无粘滞位；每次开终端/执行命令前都会走这里，已有工作区无需重装。`java.nio.file.Files.setAttribute` 需 API 26+，本仓 minSdk 已满足；注意 `linuxDir` 下 tmp 可能是绝对路径软链接，需照上游包 `runCatching` |

### peer 复检（23 个克隆）

| 克隆 | 旧锚点 → 新 tip | 新增 | 判读（明细见 peer-verdicts §十六） |
|---|---|---|---|
| L3Hub | `97dcb20b58` → `040208e1ae` | 235（230） | 候选 2（SavedState 体积闸门 P3；出站敏感过滤需拍板）；已有等价 3（压缩/MAX 门限改 input tokens、Custom JS 20k 长度闸、原版备份按列名合并）；负面样本：多批提交自述未跑编译/单测 |
| 华灯 | `dc7d2ea2c` → `0833c31821` | 14（11） | `4790cf091` 合入上游 3.3.2~3.4.0 修复（与本轮上游条目逐条对上：Codex 0.177.4、强制 HTTP/1.1、落单代理字符、大段 Custom JS、导入闪退、Web LaTeX）；`f21971d54` 主动消息与前台共用工具集/无头拒 HITL（本仓不同构）；NovelAI 共享协议线（不跟） |
| Eta | `3dc41f20b5` → `87a9f5c12b` | 54 | 候选 1（瞬态错误文案扩展 P3）；已有等价 3（同源推理回放 + Mistral、MCP 目录模式、Gemini functionResponse 隔离）；判据 2（观察者脱离不取消后台运行、mksh 32 位回绕） |
| Cuplivo | 锚点失效（重写）→ `64eb59606f` | 新链 `bbf714e47..` 23 | 6.2.0–6.4.0：LAN sync 批次（大小写折叠路径、取消与加固，判据）；WebView+JS 插件系统、群聊主题、远程 DeepSeek Harness（观察/不同构） |
| Kelivo | `5275d06601` → `f4d25d0593` | 45 | 自身产品线（模型/供应商、生图分层、语音克隆、子代理模型独立配置、压缩保留原始时间）；观察 3、候选 0 |
| NMoi | `9618fdf449` → `abecca71e2` | 94 | 候选 1（`usage.reasoning_tokens` 落库 P3）；需拍板 1（明文凭据扫描 + 原地脱敏）；已有等价 1（shellguard 换行分段）；观察 2（MCP 图片进上下文、导入体积上限/写前问盘） |
| SillyTavern | `1bcdeee8f1` → `8a0aec666a` | 131（130） | 标题级：服务端多用户/安全加固为主，不适用；记账 2（World Info 角色过滤三态 #5666、Gemini thoughtSignature 跨合并 turn 保留 #6362） |
| SDK | `09115bcf24` → `e677905b39` | 85 | 标题级：依赖 bump 与推理回放路由；判据 2（profile 名大小写折叠去重、推理回放走原始路由） |
| OpenHands | `81aeb84a75` → `5bb24e7224` | 119 | 标题级：Web 端功能与 lint 重构，不适用 |
| billion-context | `935d3ae325` → `ccbe45e445` | 333（246） | 标题级：egress 平面/记录协议内部重构，不适用；判据 2（流式分块读、匿名请求 fail closed） |
| BiliPai | `bc7031e1aa` → `e44cced2a4` | 155（148） | 标题级：B 站客户端与插件运行时 v2（QuickJS + ECDSA 签名源），不适用；观察 1 |
| archify | `e49d268e89` → `7b8bf79125` | 441（320） | 标题级：官网/导出算法，不适用 |
| dsh-Go | `5f8d072ea3` → `64a9e4fd2b` | 82（80） | 标题级：v2.x 多 Agent 后端/蜂巢/插件插槽；已有等价 1（已存 SSH 密钥不预填表单）；观察 1 |
| Miffan | `f4bbedf70d` → `702c19a835` | 5 | 标题级：desktop computer-use 驱动与信任授权，不适用 |
| 其余 9 个零新增 | — | 0 | purrcat `0f891251ee`、MineChat `32d4b05962`、RP-Hub `9124647ff4`、bigeye `4f4c0cf71e`、agentd `eb554bfa9b`、senera `614b11176b`、Yuihub `08825f5a74`、rikkahub-agent `a88f5854b4`、SoLab `72d28b149f` |

### 本轮候选池（均 P3，未实施、待拍板）

1. **强制 HTTP/1.1 开关**（上游 `a257c2561`，约 30 行 + 6 个字符串）：[DataSourceModule.kt:288](../../app/src/main/java/app/androidrik/rikkahub/di/DataSourceModule.kt#L288) 的 builder 链加一行按 `network_force_http1` 设 `protocols`；[SettingPreferencesNetworkPage.kt](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesNetworkPage.kt) 加开关（文案注明需重启）。Repository 里手写 `OkHttpClient` 的地方不止 DI 一处时需一起核（如 WebDAV / TTS / MCP 各自 client 是否也要跟）。
2. **`/tmp` 粘滞位**（上游 `5ba269024`，约 15 行 + 2 用例）：[RootfsPatcher.kt:249-262](../../workspace/src/main/java/app/androidrik/workspace/RootfsPatcher.kt#L249) `ensureTempDirs` 改为设 `unix:mode` 1777（保留现有 `setReadable/setWritable/setExecutable` 或整段换 `Files.setAttribute`），包 `runCatching`。
3. **proot 升级到 `5.1.107.105`**（上游 `7336c1857`，依赖升级）：替换 `workspace/src/main/jniLibs/*/libproot_exec.so`（配 `libproot_loader.so` 核对），并更新 [WorkspaceReminderTransformer.kt:248-251](../../app/src/main/java/app/androidrik/rikkahub/data/ai/transformers/WorkspaceReminderTransformer.kt#L248) 的提示文本与相关单测。
4. **导出图片思考链跟随聊天字体与字号缩放**（上游 `52c54de5d`，约 10 行）：[ExportImage.kt:551](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ExportImage.kt#L551) `ExportedReasoningStep` 传入 `chatFontFamily` 与 `appearance.typography.sizeRatio`，`MarkdownBlock` 的 `bodySmall` 按 `fontSize * ratio` / `lineHeight * ratio` 复制；正文已有（`:463-464`）。
5. **Codex 客户端版本 `0.177.4`**（上游 `526cc33d9`，一行）：[CodexSupport.kt:24](../../ai/src/main/java/app/androidrik/ai/provider/providers/openai/CodexSupport.kt#L24) 常量，与 `:19` 的注释一致更新。
6. **SavedState 体积闸门**（L3Hub `661a3bc07`，约 0.5 天）：L3Hub 新增 `SavedStateBudget.kt`(161 行) / `SavedStateText.kt`(53) / `SavedStateTrimPlan.kt`(40) + 3 个单测，并在 `RouteActivity` 与 5 个页面接入（`rememberSaveable` 长文本改走预算保存器）。本仓 [RouteActivity.kt](../../app/src/main/java/app/androidrik/rikkahub/RouteActivity.kt) 无 `onSaveInstanceState` 闸门，[SkillsPage.kt:685](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/extensions/skills/SkillsPage.kt#L685)、[QuickMessagesPage.kt:266](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/extensions/QuickMessagesPage.kt#L266)、`SkillDetailPage.kt:374`、[ChatFloatingContent.kt:777](../../app/src/main/java/app/androidrik/rikkahub/ui/floating/ChatFloatingContent.kt) 的 `rememberSaveable` 草稿文本会整段进 `Bundle`，量大时 `TransactionTooLargeException` 不可捕获。
7. **`usage.reasoning_tokens` 落库**（NMoi `ba0f922`，约 30 行）：本仓 [Usage.kt:10-21](../../ai/src/main/java/app/androidrik/ai/core/Usage.kt#L10) `TokenUsage` 无 `reasoningTokens` 字段；补字段后 provider 解析、JSON 宽容解码与展示口径一起核（旧消息默认 0）。
8. **瞬态错误文案扩展**（Eta `20be6a88`，约 15 行）：本仓 [GenerationErrorPolicy.kt](../../app/src/main/java/app/androidrik/rikkahub/data/ai/GenerationErrorPolicy.kt) 的 `RATE_LIMITED_MARKERS` / `CONTEXT_OVERFLOW_MARKERS` 是锚定词组；Eta 在无状态码的流内文案里补了 transient 类词（如 `overloaded`、`upstream_stream_read_error`、`socket hang up`）并给超窗判断加了排除，便于无状态码流错误走重试。落地要防宽泛词误把 400 重试。**观察优先**，有报错样本再扩。

### 需拍板（本轮不立项）

- **自研悬浮窗替换 FloatingX**（上游 `dd4325200` + `f635764d4`）：结构与成本见上表。**已落地（2026-12-20，`61d87656e3`，销账）**：新增 `:ui` 模块（[OverlayWindow.kt](../../ui/src/main/java/app/androidrik/ui/overlay/OverlayWindow.kt)、[DraggableOverlay.kt](../../ui/src/main/java/app/androidrik/ui/overlay/DraggableOverlay.kt)），删除 `FloatingWindow.kt` 与 FloatingX 依赖；TTS 改 `DraggableOverlay`，ChatFloatingWindows / PerfFloatingWindows / PhoneUseDisplayOverlay 全部切到自研窗口；新增 `OverlayWindowTest` 4 用例并通过。
- **出站敏感文本过滤 / 明文凭据原地脱敏**（L3Hub `6fc592b62`、NMoi `64871d9`）：两者分别改「发给 provider 的请求内容」与「落盘工作区文件」，都会改动用户数据。本仓已有 `Redactor`（日志/展示脱敏）、`ComposerCredentialDetector`（L1/L2/L3 检测）与 `CompressionTraces` 脱敏计数，缺的是这两层；需先定策略（默认关/每提供商开关/命中后是拦截还是替换）。

### 已有等价（勿立项）

- **L3Hub 自动压缩/MAX 门限改用 input tokens**（`6cf6ab549`）→ 本仓 [ContextBudgetPlanner.kt:88-89](../../app/src/main/java/app/androidrik/rikkahub/data/ai/ContextBudgetPlanner.kt#L88) 已只取助手消息的 `usage.promptTokens`。
- **L3Hub 大段 Custom JS 编辑卡死**（`1af0dbdb4`）→ 本仓 [HighlightCodeBlock.kt:681-685](../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/HighlightCodeBlock.kt#L681) `CODE_HIGHLIGHT_MAX_CHARS = 20_000` + `shouldHighlightCode`，[SettingSearchDetailPage.kt:976/1012](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/setting/SettingSearchDetailPage.kt#L976) 两个 JS 编辑器都走 `HighlightCodeVisualTransformation`，与上游 20k 阈值同档（`CodeTextField` 统一属架构整理，观察）。
- **L3Hub 原版 RikkaHub 备份按列名合并**（`1751f282b`）→ 本仓 [LegacyBackupConverter.kt](../../app/src/main/java/app/androidrik/rikkahub/data/sync/LegacyBackupConverter.kt) 按 `PRAGMA table_info` 列名映射共享列 `INSERT OR REPLACE`，缺必需列跳过，不按列序。
- **NMoi shellguard 换行绕过**（`f4bd550`）→ 本仓 [ShellCommandApproval.kt](../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/ShellCommandApproval.kt) 已把 `\n` 当分段符（`| && || ; \n` 与子 shell / `eval` / `source` / `.` 递归）。
- **华灯合入上游 3.3.2~3.4.0 修复**（`4790cf091`）→ 逐项对上本轮与 12-12 的上游条目：Codex 0.177.4（候选 5）、强制 HTTP/1.1（候选 1）、落单代理字符（本仓 `SurrogateUtils.replaceLoneSurrogates` 已有）、大段 Custom JS（已有等价）、原版备份导入闪退（已有等价）、Web LaTeX（12-12 已落地 `ae9cb7ebfc`）。
- **dsh-Go 已存 SSH 密钥不预填表单**（`196493ec1`）→ 本仓 [WorkspaceSshEditorPage.kt](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/extensions/workspace/WorkspaceSshEditorPage.kt) 的 `SshJumpDraft` 编辑已有工作区时密码/私钥/口令留空沿用已存密文（[SshWorkspaceSettings.kt](../../app/src/main/java/app/androidrik/rikkahub/data/model/SshWorkspaceSettings.kt) 的 `encryptedPassword` / `encryptedPrivateKey` / `encryptedPassphrase` 经 `SecretCipher` 加密），不把已存密钥读进明文草稿。
- **Eta Chat Completions 同源推理回放 + Mistral 兼容**（`df63c3f5`）→ 本仓 [ChatCompletionsAPI.kt:409/779](../../ai/src/main/java/app/androidrik/ai/provider/providers/openai/ChatCompletionsAPI.kt#L409) Mistral 不接受 `reasoning_content`（思考并入 content 的 thinking 块）、`:786-808` 回填，[ToolReasoningBackfill.kt](../../ai/src/main/java/app/androidrik/ai/provider/providers/openai/ToolReasoningBackfill.kt) 记有 DeepSeek/GLM/Qwen/Kimi 实测；本仓按消息原样保留 reasoning 分片，不存在跨模型切换剥离异源块的问题。
- **Eta MCP 工具超过 64 自动目录检索模式**（`c29df3a4`）→ 本仓 [DeferredToolCatalog.kt:60](../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/DeferredToolCatalog.kt#L60) 含 `ask_user`，[ChatToolFactory.kt:498-655](../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/ChatToolFactory.kt#L498) 的 `nativeDeferredToolLoading` / `DeferredToolProtocol` 已是延迟加载目录（机制不同；是否按 64 阈值自动切换未核，但能力已具备）。
- **Eta Gemini functionResponse 与 steering 用户回合隔离**（`6d293584`）→ 本仓 [GoogleProvider.kt](../../ai/src/main/java/app/androidrik/ai/provider/providers/GoogleProvider.kt) 逐条 `functionCall` / `functionResponse` 成对写 `model` / `user`，没有把用户 steering 与工具结果并成同一 turn 的扁平化路径。

### 观察（不立项）

- **Kelivo 压缩保留原始消息时间**（`1b74e360e` #1681）与**部分缓存命中显示**（`32689b3b6` #1677）：本仓压缩视图保留原文、`usage.cachedTokens` 已有；是否在 UI 显示部分命中未列项，观察。
- **Kelivo 子代理部分进度与恢复**（`f4d25d059` #1710）、**清理失败隔离与孤儿目录恢复**（`46c794fae` #1685）、**清理含符号链接的孤儿会话**（`6868f3932` #1714）：本仓清理/孤儿恢复走 `AnchoredFileAccess` 与现有隔离，观察。
- **NMoi MCP 工具返回图片进上下文 + 按设置压缩**（`2871aa7` D550）：本仓图片上下文管理已有清单/淘汰/View-Image 线（P1 已落地），MCP 返回图片路径观察。
- **NMoi 导入体积上限 + 写回前问磁盘 + 不跟随 symlink**（`1cb4ade` D567）、**7z 解压前核对尺寸**（`25bedf4` D572）、**URL 控制字符拒收**（`7410b61` D568）、**Vault AAD 绑定/按文件锁**（`4881cca` D574）、**备份可选加密 PBKDF2+AES-GCM**（`5df1caf` D575）：容错/安全纵深，待专项批次对照本仓导入导出与备份加密线。
- **SillyTavern World Info 角色过滤三态 OR/AND/NOT + persona**（`518013e28` #5666）、**Gemini `thoughtSignature` 跨合并 turn 保留**（`843eb8a28` #6362）：记账，待世界书过滤/思考签名专项核对。
- **Cuplivo LAN sync 大小写折叠路径**（`a00a2354f` #1163）：本仓 LAN 同步（`data/sync/lan/`）是否需要大小写折叠去重，观察。
- **Cuplivo WebView + JS 插件系统**（`b0c340cad` #1156）、**BiliPai 插件运行时 v2**（QuickJS + ECDSA 签名源）：本仓 `plugin-api` / `plugin-manager` 的签名与权限模型对照件，观察。
- **dsh-Go 插件插槽**（`64a9e4fd2` NA v1.5）与**蜂巢多 Agent 协作**（`82dd2e670`）：架构不同，观察。
- **Eta 对外 MCP 服务**（12-12 已记）在本轮无新提交；**Eta mksh 32 位回绕校验**（`94c61060`）与**观察者脱离不取消后台运行**（`87a9f5c1`）：判据见 peer-verdicts §十六 16.5。
- **Kelivo / BiliPai / Cuplivo / archify / OpenHands / billion-context / SDK / Miffan 其余提交**：各自产品线与内部重构，不适用。

### 零新增锚点（下轮核对用）

purrcat `0f891251ee`（12-09）、MineChat `32d4b05962`（11-22）、RP-Hub `9124647ff4`（11-06）、bigeye `4f4c0cf71e`（11-09）、agentd `eb554bfa9b`（10-14）、senera `614b11176b`（11-02）、Yuihub `08825f5a74`（10-26）、rikkahub-agent `a88f5854b4`（09-24）、SoLab `72d28b149f`（09-12）。

### 异常与方法论

- **fetch 超时不必立刻换方案**：kelivo 与 software-agent-sdk 并行 fetch 首轮报 `fetch-pack: invalid index-pack output` / 断连，单仓改显式 refspec（`git fetch --no-tags <url> '+refs/heads/master:refs/remotes/origin/master'`）重试即成功；子 shell 日志没落盘时以 `rev-parse` 的 ref 已更新为准，别凭日志缺失判失败。
- **remote URL 坏了也不改配置**：OpenHands 的 `origin` 指向 `https://ghfast.top/https://github.com/OpenHands/OpenHands.git`（该镜像域名不可解析），且是 `--filter=blob:none` 的 partial clone。做法是临时 `git remote set-url origin https://github.com/OpenHands/OpenHands.git` → `git -c http.proxy= -c https.proxy= fetch --no-tags --filter=blob:none origin '+refs/heads/main:refs/remotes/origin/main'` → 立刻恢复原 URL；结束前 `git remote -v` 复核 origin URL 仍是原值。
- **SillyTavern 仍没有 `upstream` remote**（默认分支 `release`），照 12-12 的做法直接按 URL 取 `+refs/heads/staging:refs/remotes/upstream/staging`。
- **Cuplivo 第二轮锚点失效**：12-04 的 `feat!: Cuplivo identity on the Kelivo v1.3.10 baseline`（`bbf714e47`）重写了历史，旧锚点 `54df9e1866` 已不是 `origin/master` 祖先（merge-base 退到 `885be3b2e4`），本轮按新链 `bbf714e47..64eb59606f` 计 23 条、新锚点 `64eb59606f`。跨轮锚点每轮都要 `git merge-base --is-ancestor` 重验。
- **`-c http.proxy= -c https.proxy=` 直连本轮 24 仓全部一次通过**（含 OpenHands partial clone 仅取 commit/tree 未拉 blob，所以 `git log` 与 stat 可用，没跑 `git show` 全文 diff）。

## 2026-12-20 issue 扫描（#2451–#2478）+ 上游追加 2 提交（`5ba2690245..7a8a55164`）

> 同步点更新为 **`7a8a55164`**（2026-12-20 16:41 +0800，版本仍 `3.4.0`）。`5ba2690245` 之后追加 2 提交：`12d343db0`（safe-mode 崩溃报告复制提示）、`7a8a55164`（工作区文件页新建文件夹 + 多选导入，Fixes #2471）。issue 扫描用 `gh issue list`（`since=2026-12-12`）覆盖 **#2451–#2478**，另复核 #1805、#1899、#2439、#2444–#2446 等旧编号；#2454/#2458/#2473/#2476 在 API 为 404（已删除或转出，不计），#2432 为 PR 且已于 12-12 merged（即 12-12 已评的 IM 模式首页）。**评估阶段只评不施**：未改源码、未提交、未推送。
>
> 总评：**新增候选 6（P2×1 + P3×5）/ 需拍板 1 / 已有等价 7 / 其余不适用、不跟或观察**。最值得先看的是 **#2464**：Gemini 同时开内置搜索与 MCP 工具时，本仓回传历史会把同一条 model 响应拆成 `model → user → model`（`groupPartsByToolBoundary` 把 `ServerTool` 归 Content 组）并把后续帧的搜索结果用 `set(position)` 写回首次位置，与 issue 的 A/B 两个场景逐条对上，可触发 400 缺 `thought_signature`。

### 上游追加提交

| 提交 | 实质 | 判定 |
|---|---|---|
| `12d343db0` | feat(safe-mode): 崩溃报告标题下方新增「可复制下方报错信息报告给作者」一行（9 语 strings `safe_mode_report_hint`） | **候选 P3**（~10 行）：本仓 [SafeModeActivity.kt:239-255](../../app/src/main/java/app/androidrik/rikkahub/ui/activity/SafeModeActivity.kt#L239) 与上游同构（`safe_mode_crash_report` 标题行 + `safe_mode_copy` 按钮），加一行 `Text(stringResource(R.string.safe_mode_report_hint), style = bodySmall, color = onSurfaceVariant)` + values / values-zh / values-zh-rTW（本仓只有三语）三个字符串 |
| `7a8a55164` | feat(workspace): 文件页支持新建文件夹和多选导入（Closes #2471）：`WorkspaceBackend.createDirectory(area, path)`（`LocalWorkspaceBackend` / `SshWorkspaceBackend` 各自实现）、`WorkspaceFileSystem.createDirectory` + `WorkspacePathExistsException`（重名报错）、`WorkspaceManager.createDirectory(root, path, area)`；UI 路径栏加「新建文件夹」按钮（重名提示）、导入改 `OpenMultipleDocuments`（多选 + 进度条 + 单文件失败不阻断 + 失败清单 + 目标目录固定为选文件时所在目录）、批量导出整体失败改页面顶部错误条不弹窗、17 个字符串键补齐 9 语 | **候选 P3**（~半天）：本仓文件动作在 [WorkspaceFileActions.kt:137](../../app/src/main/java/app/androidrik/rikkahub/ui/components/workspace/WorkspaceFileActions.kt#L137)（`importFiles = { picker.launch(arrayOf("*/*")) }`，`OpenDocument` 单选），落盘走 [WorkspaceRepository.importFile:628](../../app/src/main/java/app/androidrik/rikkahub/data/repository/WorkspaceRepository.kt#L628)；[WorkspaceBackend.kt:16](../../workspace/src/main/java/app/androidrik/workspace/WorkspaceBackend.kt#L16) 无 `createDirectory`（`LocalWorkspaceBackend` / `SshWorkspaceBackend` 也没有暴露建目录，`SshConnection` 只有底层 `mkdirs`），`WorkspaceFileSystem` / `WorkspaceManager` 需补方法与异常；再改 `WorkspaceDetailVM.importFile` 支持多 URI 与进度/失败聚合、`WorkspaceFileActions` 换 `OpenMultipleDocuments` + 新建文件夹对话框 + 三语 strings |

### 上游 issues（#2451–#2478）

| issue | 内容 | 本仓判定 |
|---|---|---|
| #2451（closed） | 数据库 v34→v35 迁移结构校验失败（3.3.4 → 3.4.0） | **不适用**：上游回滚迁移不丢数据，排查方向为混合/非官方构建（re-ovo 回复）；本仓 schema 与数据库版本独立（DB 85/86 口径），不走该迁移 |
| #2452（closed） | Codex 6.3 模型未生效 / 内置版本号旧 | **已有等价（已落地 `c2c3398256`）**：`CodexSupport.kt` `CODEX_CLIENT_VERSION = "0.177.4"` 即上游 `526cc33d9`（Fixes #2452） |
| #2453（closed） | 网络变化超时重连后思考被丢弃、切后台被冻结 | **不跟**：上游回复没有「继续思考」API；后台冻结属厂商 ROM 行为 |
| #2455（open） | Vertex AI 开 + Service Account 关（API key）时报 `aiplatform.endpoints.predict` denied，走了 project/location 路由 | **观察 / 不适用**：本仓与上游当前同构，[GoogleProvider.kt:125-133](../../ai/src/main/java/app/androidrik/ai/provider/providers/GoogleProvider.kt#L125) 的 API-key 分支已是 global `https://aiplatform.googleapis.com/v1/$path`（`:130-131`），project/location 只在 `useServiceAccount` 分支（`:128-129`）；issue 所报路径在本仓不存在，待上游核实（未回应） |
| #2456（closed） | 建议增强制 HTTP/1.1 选项（对应长上下文 `stream was reset: CANCEL`） | **已落地 `6a4582876c`**（对应上游 `a257c2561` 的开关；issue 已随该提交关闭） |
| #2457（closed） | 按时间段自动启用/禁用模型 | **不跟**：上游 wontfix（「use case 太窄，反而要改不少代码」） |
| #2459 / #2466（closed） | 小米 8（Android 10）后台悬浮窗不显示 | **不适用**：上游回复为权限/开关配置问题（closed）；属 ROM 悬浮窗限制，本仓浮窗已换自研 `OverlayWindow`（不使用 FloatingX 的 GONE 定位缺陷） |
| #2460（open） | 百炼 `fun-asr-realtime` 不可用：DashScope 适配器只实现了 `/api-ws/v1/realtime`（OpenAI Realtime 风格） | **候选 P3**（~0.5–1 天，需真实 key 验证）：本仓 [DashScopeASRController.kt:82-86](../../speech/src/main/java/app/androidrik/asr/providers/DashScopeASRController.kt#L82) 只发 OpenAI Realtime 事件（`OpenAI-Beta: realtime=v1` / `session.update` / `input_audio_buffer.append`），[ASRProviderSetting.kt:66](../../speech/src/main/java/app/androidrik/asr/ASRProviderSetting.kt#L66) 默认 URL 还是 `/api-ws/v1/inference`（`ASRProviderConfigure.kt:218` placeholder 却是 `/realtime`）；经典协议 `run-task`/`result-generated` 与 `WorkspaceId` 未实现。需按模型名分流两套协议并补配置字段 + 单测；`qwen3-asr-flash-realtime` 官方 2027-03 下线、迁移目标 `fun-asr-realtime` |
| #2461（closed） | DeepSeek 1214 更新后思考变短/把回复放进思考链 | **不跟**：上游已测无 App 侧复现，定性为模型自身输出行为（手动 body 加 `thinking` 效果有限） |
| #2462（closed） | DeepSeek 模型名一直是 Flash、内置 Sean AI 名称不一致 | **不适用**：`deepseek-flash` 模型 ID 未变，非 App 问题；Sean AI 为内置第三方渠道（12-12 已判不跟） |
| #2463（open） | 助手记忆支持导出/导入（同路径覆盖，提示新增/更新/未变化/跳过数量） | **候选 P3**（~半天，先定设计）：本仓 [AssistantMemoryPage.kt](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantMemoryPage.kt) 有记忆浏览/管理/回收站，无导出导入；本仓记忆分 `MemoryMode.ENTRIES`（DB 条目）与 `FILES`（文件记忆）双模式，需先定导出格式与合并键（路径/内容哈希），并覆盖两模式 |
| #2464（open） | Gemini 内置搜索与 MCP 并行调用时，回传历史重排 parts 或拆分 model 消息 → 400 缺 `thought_signature` | **候选 P2（本仓同构，~半天 + trace 用例）**：详见下节「#2464 本仓对应点」 |
| #2465（open） | 夸克网盘 skill 报「无法识别当前 Agent 环境」 | **不适用**：第三方 skill 的运行环境检测，非 App 代码 |
| #2467（open） | 3.4.0 内嵌预览改进提案（HTML/SVG/Mermaid，附社区补丁/APK） | **包 1–5 已全部落地**：详细设计与实施记录见 [design-interactive-cards-and-selection-quote-2026-12-26.md](../design/drafts/design-interactive-cards-and-selection-quote-2026-12-26.md)。包 1（划选引用 `#2255`）、包 2（统一自适应卡片引擎 + 方案 C 本地预置可视化库）、包 3（可视化引导）、包 4（卡片交互桥/状态持久化/可选社区兼容）与包 5（T1：物理移除 TikZ 原生编译链约 81.25 MB 未压缩资产/库，保留历史 SVG 只读缓存与源码兜底卡）均已落地 |
| #2468（closed） | 工作区内置 proot 5.1.107.96 过旧（Claude Code 报 user namespace without a uid mapping） | **已落地 `d8cd94848f`**（proot 5.1.107.105；同轮 `/tmp` 粘滞位 `5ba269024`） |
| #2469（open） | 安卓端上传 `.dat` 等未知扩展被白名单直接拒绝，Web 端嗅探文本放行 | **需拍板（P3）**：本仓 [ChatUtil.kt:36-65](../../app/src/main/java/app/androidrik/rikkahub/ui/navigation/ChatUtil.kt#L36) 的 `isAllowedFileType` 与上游同构（MIME 集合 + 扩展名集合，未知扩展直接拒）；要跟需加「未知类型按文本嗅探 / 按纯文本读取」或放宽白名单，涉及任意文件上传安全面 → **已落地销账 `c099d38624`（12-29 内容嗅探去白名单，同时关闭 `#2492`）** |
| #2470（open） | 工作区生成文件以附件/文件卡片回传对话 | **已有等价**：本仓已有 `workspace_present_file` 工具（[WorkspaceTools.kt:707](../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/WorkspaceTools.kt#L707)，免审批、属交付类 [ToolEffect.kt:36](../../app/src/main/java/app/androidrik/rikkahub/data/ai/ToolEffect.kt#L36)）与可见文件卡片 UI（[WorkspaceToolUIs.kt:719-726](../../app/src/main/java/app/androidrik/rikkahub/ui/components/message/tools/WorkspaceToolUIs.kt#L719)），issue 建议的 `workspace_present_file` 名称与本仓已有工具一致 |
| #2471（closed） | 工作区文件页缺新建文件夹入口、导入只能单选 | **候选 P3**：由 `7a8a55164` 关闭，见上表 |
| #2472（open） | GitHub alert 语法（NOTE/TIP/IMPORTANT/WARNING/CAUTION）、主题配色生成逻辑、官方配色/圣诞配色 | **观察 / 不跟**：本仓主题/皮肤自研且与上游已分叉（近期 skin/audit 批次改动多）；GitHub alerts 属渲染库能力（[BetterMarkdown.kt](../../app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/BetterMarkdown.kt) 无相关处理，依赖 BetterText 库）；三条诉求混合，不立项 |
| #2474（open） | 搜索功能多 API key，额度用完自动沿用其它 key | **已有等价**：本仓 [SearchTools.kt:179-202](../../app/src/main/java/app/androidrik/rikkahub/data/ai/tools/SearchTools.kt#L179) 的 `withSearchKeyFailover` + `search.effectiveApiKeys` / `splitSearchApiKeys` 已支持多 key 轮换（含 `SearchServicesLoadTest`） |
| #2475（open） | 对话页面嵌入可操作 HTML | **包 1–5 已全部落地**：`DisplaySetting.enableVisualCardGuidance` 引导开关接入 `PromptAssembly.VISUAL_CARD_HINT`（助手级三档覆写），渲染层为包 2 卡片引擎；包 4 落地受控交互桥（`window.RikkaCard` + 点击授权 + 发送确认框 + `card_states` 持久化 + 可选 `TavernHelper` 子集）；包 5（T1）正式移除 TikZ 原生编译链（`libtex_poc.so`/ICU78/`libc++_shared.so`/CMake 桥/bundle/字体/`:texcompile`/`tools/tex-poc/`，恢复基准 `eaa06c4ec1`），`DIAGRAM_HINT` 彻底移除，`enableDiagramRendering` 仅作 `@Deprecated` 序列化兼容字段保留；历史 TikZ 命中 `tikz_cache` 矢量回放，未命中走语法高亮源码卡并支持一键填入输入框转 HTML/SVG 卡片；HTML 导出内联 SVG 与 `html-card` iframe（本地资产内联），PNG 长图对 SVG 矢量直出、对动态 HTML/Mermaid 离屏预热快照（单卡 3s 超时回退）。设计见 [design-interactive-cards-and-selection-quote-2026-12-26.md](../design/drafts/design-interactive-cards-and-selection-quote-2026-12-26.md) |
| #2477（open） | OpenRouter 准入限流可能使整轮中断 | **12-25 已修正**。原有通用重试缺失流式 HTTP 状态和服务端等待信息，详见文首实施复核。 |
| #2478（open） | S3 备份可配置 folder/prefix 与文件名设备标签 | **候选 P3**（~1–2 小时）：[S3Sync.kt:81-86](../../app/src/main/java/app/androidrik/rikkahub/data/sync/S3Sync.kt#L81) 硬编码 `rikkahub_plus_backups/` 与 `backup_` 过滤前缀，[S3Config.kt:6-13](../../app/src/main/java/app/androidrik/rikkahub/data/sync/s3/S3Config.kt#L6) 只有 endpoint/accessKeyId/secretAccessKey/bucket/region/pathStyle，无 prefix/deviceTag。加字段（默认空保持旧行为）+ 统一 `backupPrefix(config)` 供上传/列表/恢复/删除 + 设置页输入框 + 三语 strings；issue 主要面向 `rikkahub-server`（本仓无服务端），Android 侧同缺口 |

**旧编号复核**：

- **#1805**（open，12-12 更新：回复末尾显示路由与模型）→ **已有等价**：本仓 [ChatMessageNerdLine.kt:192-207](../../app/src/main/java/app/androidrik/rikkahub/ui/components/message/ChatMessageNerdLine.kt#L192) 有 `settings.showGenerationSource` 开关，读取消息落盘的 `providerNameSnapshot` / `modelNameSnapshot` 双快照显示「路由 · 模型」，删除模型/重建不悬空。
- **#2439 / #2444 / #2445 / #2446 / #1899**：维持 12-09 / 12-12 判决（界面过渡观察、A2UI 观察、Live Updates 观察、ChatGPT SIWC 搁置、远程服务器模式观察），本轮无新信息。
- **#2442 / #2447 / #2448 / #2449 / #2450**：12-12 已评（`4e57c83034` 观察、`localeFilters` 已落地、导出工具栏无障碍已落地、Gemini 闪退已有等价、`stream reset` 已有等价），本轮不重复。
- **#1723**（非 GPT 模型消息掺入 Responses 报错，8 月已闭）：旧账无新增提交，本仓 Responses 消息转换不适用。

### #2464 本仓对应点（12-20 修复前快照，12-25 处理结果见文首）

issue 的两个场景都能在本仓代码里找到对应逻辑：

1. **拆消息**（场景 B）：[GoogleProvider.kt:713-752](../../ai/src/main/java/app/androidrik/ai/provider/providers/GoogleProvider.kt#L713) 的 `addModelMessage` 用 [groupPartsByToolBoundary:55](../../ai/src/main/java/app/androidrik/ai/provider/providers/ProviderMessageUtils.kt#L55) 按「已执行 `UIMessagePart.Tool` / 其它 part」切组。`UIMessagePart.ServerTool` 不是 `Tool`，会落入 `Content` 组并 `flushTools()`；随后 `toGoogleParts`（`:819-834`）为它输出 `toolCall` + `toolResponse` 两个 part。于是 assistant 消息 `[Tool MCP1, Tool MCP2, ServerTool(google:search)]` 输出为 `model(functionCall ×2) → user(functionResponse ×2) → model(search toolCall + toolResponse)`，与 issue 场景 B「拆成多条消息」逐项一致。
2. **重排 parts**（场景 A）：[parseMessageParts:601-627](../../ai/src/main/java/app/androidrik/ai/provider/providers/GoogleProvider.kt#L601) 用 `serverTools` map 记首次出现下标、后续帧同 `toolCallId` 用 `set(position, existing.copy(...))` 回写。搜索调用在前而结果在后续帧时，结果被回填到首次位置（搜索调用旁），MCP 调用被留在后面的 `Tools` 组，形成 issue 场景 A「搜索调用 → 搜索结果 → 4 个 MCP 调用」。
3. **共同根因**：回传 `contents` 时没有保持单条 model 响应的原始 part 顺序与消息边界——`ServerTool`（Google 服务端工具 `toolCall`/`toolResponse`）被当成普通 Content，与客户端 `functionCall`/`functionResponse` 的 model↔user 切分交错。修复方向：把 `ServerTool` 视为 model 侧 part，按原 part 顺序输出，MCP 工具组只在响应末尾（或原位置）成对输出 model/user，不再把同一响应拆多段；并加 Gemini 搜索+MCP 的 trace 重放用例（本仓已有 `GoogleSearchTraceReplayTest` 可扩展）。

### 候选汇总（本轮均未实施）

> **实施状态回写（2026-12-31 晚，详见文首总回写 B 表）**：6 项候选中 5 项已落地（`#2464` `6e5531d4b2`、工作区新建文件夹/多选 `7a8a551646`、safe-mode 提示 `9f378d791a`、S3 路径 `d0dd1bcdb3`、助手记忆导出导入 `a67a95c89e`），仅 `#2460` 百炼 Fun-ASR 经典协议未做；需拍板 `#2469` 亦已由 `c099d38624` 落地销账（关闭 `#2492`）。

| 优先级 | 项 | 来源 | 量级 |
|---|---|---|---|
| P2 | Gemini 内置搜索+MCP 回传 parts 重排/拆消息 | #2464 | ~半天 + trace 重放测试 |
| P3 | 工作区文件页新建文件夹 + 多选导入 | `7a8a55164`（#2471） | ~半天（workspace 后端 3 文件 + UI/VM + 三语 strings） |
| P3 | 百炼 Fun-ASR 经典协议支持 | #2460 | ~0.5–1 天（需真实 key 验证） |
| P3 | safe-mode 报错可复制提示 | `12d343db0` | ~10 行 + 3 语 strings |
| P3 | S3 备份前缀/设备标签可配置 | #2478 | ~1–2 小时 |
| P3 | 助手记忆导出/导入 | #2463 | ~半天（先定导出格式与合并语义） |
| 需拍板 | `.dat` 等未知扩展上传按文本放行/嗅探 | #2469 | ~半天（安全策略取舍） |

## 2026-12-21 早间增量（上游 `7a8a55164..00154fa00`，3 docs 提交；#2478 后无新 issue）

> 评估时只评不施（未改源码、未提交）；同步点推进到 **`00154fa00`**。上游 3 提交全在文档层：README 赞助商文案 1 条 + 新增 `docs/rust-server-migration/`（`README.md`、`message-design.md`、`provider.md`、`execution.md`，约 360 行，基于 `7a8a55164` 的设计提案）。issue 侧自 #2478（12-20 08:48Z）之后 0 条新增或更新。

| 提交 | 实质 | 判定 |
|---|---|---|
| `328d9b7fd` | docs(readme): 更新 MIYU's AI 赞助商描述（三语 README 各 1 行） | 不适用（README 文案） |
| `1f8672458` + `00154fa00` | docs: 新增 Rust Server 迁移方案四篇：`README.md`（目标架构/存储恢复/迁移/验收/P0–P6 阶段）、`message-design.md`（消息格式 v2、树形会话、指令更新、旧消息迁移）、`provider.md`（Provider/Service/Protocol 分离、providerOptions、独立服务与聊天内置功能、异步任务）、`execution.md`（工作区与设备执行的能力归属、授权、离线恢复） | **观察（架构路线，不跟，无代码）**：设计提案，不是实现。要点与判据见下 |

### Rust Server 迁移方案要点（记账观察）

- **目标架构**：Rust 引擎持有会话、生成任务、工具审批与数据；Android 走 UniFFI（Embedded）或 HTTPS/WSS（Remote）发命令、订阅状态；计划移除 Android 内置 Web 服务、Web 客户端与旧 `/api`。**本仓不跟**：无 Rust 引擎/独立服务，本仓有 `:web` 模块与独立演进分支；若上游执行「W 移除 Web」或 P6 默认切换，未来同步成本会上升，先记账观察（触及本仓架构时再评估）。
- **消息格式 v2（可借鉴的判据）**：以「一次模型响应」为存储单位、保留每批工具调用边界（旧 AgentLoop 合并响应后分不清 `A→B+C` 与 `A+B→C`）；并行调用按完成顺序推送进度、按声明顺序写入历史；跨协议切换只转换兼容内容、不转发原协议私有推理/签名/句柄，无法表达时返回 `unsupported_history`；压缩/指令基线增量（`InstructionUpdate`）保持请求前缀稳定。本仓不重建存储模型，但方向与本仓判据一致（思考签名原样回放、`tool_call_id` 隔离、压缩前缀稳定），可在 #2464（Gemini 回传保持模型响应边界）与消息模型整理时引用。
- **Provider / Service / Protocol**：能力按服务（chat/embedding/rerank/search/image/video/TTS/ASR）拆分，协议实现独立于厂商；`providerOptions` 命名空间保存厂商特有参数，切换模型/厂商时保留但不发送不匹配命名空间；自定义字段禁止覆盖认证、模型、消息、工具定义与已生成参数（与本仓 12-20 `c0f720411d` 的 custom body 处置边界同向）。
- **执行节点与设备能力**：Server 服务、节点能力（工作区/Shell/终端/本地 MCP）、设备能力（Phone Use/剪贴板/日历/录音等）分层；设备保留最终授权权；审批绑定 `invocationId` + 目标 + 资源版本 + 参数摘要；离线恢复遵循「已记录意图 → 结果未知 → 禁止自动重跑」（与本仓 `WorkspaceNoticeInbox` 与工具结果幂等纪律同族）。

### 本地进度快照（12-20 晚 → 12-21 早）

- `origin/master` 已推进到 **`b39e21b56d`**（HEAD == origin/master；`c0f720411d..HEAD` 共 **18 笔**新提交已推送）。工作树仅 `docs/planning/upstream-analysis.md`、`docs/research/peer-verdicts-2026-11-08.md` 两份评估文档未提交。
- 主题：**IM 模式阶段 1+2 落地**（`9d9d3f6892` 阶段 1 + `6463d14820` 阶段 2，DB 升至 v91 加 `preview` 列与宽屏双栏；后续 4 笔修复 `ddbd6bed83`/`27bf896fa2`/`e4dc835868`/`b39e21b56d`）、**性能/Batch 5**（`da18689cf1` 启动隔离、`f1dd2a2a5c` WebView 采样与定时器、`a2b9d17cf8` 内存/Coil、`794a2d08f4` Shimmer、`295a8d818c` 设置搜索索引缓存、`33dd4d365f` `GenerationHandler.runLoop` 拆分、`8e1f1ea714` 双 Profile CI、`5063c1ef3b` DEX 棘轮、`fb8a60ce0d` Batch 5 启动错峰/温控守卫）、`f8335b1b3a` BiliPai 性能评估文档。
- 与 12-20 候选的衔接：`7572e79410` 在「签名工具与最终答复合并在同一条消息」时解除压缩锁（补强 `9db3cceffb` 的 `SignedToolRoundGuard`）；`997066840d` 关闭思考时仅清理请求配置、保留结构化输出与工具参数（修正 `c0f720411d` 的剥离范围）。12-20 的 12 项落地（上游 5 + 悬浮窗 + peer 3 + Eta 3，11 笔代码提交）+ IM 模式 2 阶段均已推送。
- **仍未动**：本轮 issue 补扫候选（P2 `#2464`、P3×5：`7a8a55164`/`#2460`/`12d343db0`/`#2478`/`#2463`；需拍板 `#2469`，`c0f720411d..HEAD` 18 笔未见触及 `GoogleProvider`/`workspace`/`speech`）；旧挂账（12-09 思考链信息架构与依赖批、Thinking Machines 图标、L3Hub SSH 凭据清理、12-12 候选 7 暂缓、ChatGPT SIWC、出站敏感过滤/凭据脱敏、记账项）。

## 2026-12-24 同步（`00154fa00..3a6ee1224`，6 提交，版本 3.4.1）+ issue 扫描（#2479–#2486）+ peer 全量复检

> 同步点更新为 **`3a6ee1224`**（2026-12-22 12:14 +0800；**tag `3.4.1` = `52656fa1f`**，Release 2026-12-21 23:19 +0800）。`upstream` 直连 HTTPS 一次通过；本仓 HEAD `f4679a0c83`（12-24 早间文档基线提交）。**评估阶段只评不施**（未改源码、未提交）。另 23 个 peer 克隆逐个就地 fetch：15 源有新增合计约 **510 条**（−merges 437），8 源零新增。issue 扫描 **#2479–#2486**（8 条；#2454/#2458/#2473/#2476 之前已判 404 不计）。
>
> 总评：**候选 5（P1×1 + P3×4）/ 已有等价 1 / 观察或需拍板 4 / 不适用 2**。最优先是 **P1 `a09e4dc54` 数据库损坏保护**：本仓 [DataSourceModule.kt:202-220](../../app/src/main/java/app/androidrik/rikkahub/di/DataSourceModule.kt#L202) 的 `RequerySQLiteOpenHelperFactory` 仍沿用默认 `onCorruption`，遇到任何 `SQLITE_CORRUPT`（含仅 FTS 索引不一致的 `SQLITE_CORRUPT_VTAB`）会删除库文件重建；[MessageFtsManager.kt:75](../../app/src/main/java/app/androidrik/rikkahub/data/db/fts/MessageFtsManager.kt#L75) 无「仅索引损坏则重建」入口，[ConversationRepository.kt:1016](../../app/src/main/java/app/androidrik/rikkahub/data/repository/ConversationRepository.kt#L1016) 的 `rebuildAllIndexes` 无损坏恢复接线。上游 #2479 即用户全部会话消失的实报（老版本，机制相同）。

| 提交 | 实质 | 判定 |
|---|---|---|
| `a09e4dc54` | fix(db): 数据库报损坏不再删除库文件，FTS 索引损坏只重建索引（Fixes #2479 类问题）：新增 `SQLiteConfiguration.kt` 包装 `KeepFilesOnCorruptionFactory`/`Callback`，`onCorruption` 只记日志保留文件（打不开则崩溃进安全模式可导出）；`MessageFtsManager.resetIfOnlyIndexCorrupt()` 先 `PRAGMA quick_check`，仅 `message_fts` 报问题时删表重建；`ConversationRepository` 加 `withIndexRecovery`（索引操作捕获 `SQLiteDatabaseCorruptException`，`NonCancellable` 删表+后台重建，主库损坏原样抛）、`rebuildIndexMutex`、重建每会话读写同事务；新增 `MessageIndexCorruptionTest` | **候选 P1（数据丢失防护，~0.5 天）**：本仓同构风险已确认（见下「DB 损坏候选落点」）。迁移：给 [DataSourceModule.kt:202-220](../../app/src/main/java/app/androidrik/rikkahub/di/DataSourceModule.kt#L202) 的 `openHelperFactory` 套同款包装（本仓 `MessageFtsManager`/`ConversationRepository` 接口签名不同需对照适配）；补齐 3 组单测 |
| `8248807a0` | feat(backup): S3 备份支持自定义存放路径（Closes #2478）：`S3Config` 加 `path: String = "rikkahub_backups"` + `backupPrefix()`（trim 斜杠，空为 bucket 根）；`S3Sync` 上传/列表/过滤改用前缀；`S3Tab` 加 `OutlinedTextField`（复用既有 `backup_page_path` 字符串） | **候选 P3（~1 小时）**：即 12-20 issue 扫描 #2478 候选的上游实现。本仓 [S3Sync.kt:55/81/86](../../app/src/main/java/app/androidrik/rikkahub/data/sync/S3Sync.kt#L55) 仍硬编码 `rikkahub_plus_backups/`，[S3Config.kt:6-13](../../app/src/main/java/app/androidrik/rikkahub/data/sync/s3/S3Config.kt#L6) 无 `path`；[S3Tab.kt](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/backup/tabs/S3Tab.kt) 加输入框。**默认值取本仓既有前缀 `rikkahub_plus_backups`**（保留旧备份可见）；`backupPrefix()` 加入 S3Config |
| `411cda2ca` + `52656fa1f` | feat(web): 文件夹栏滚轮横向滚动 + 发送后置顶我的消息（Closes #2433）；修复置顶判断用错 role 大小写（Web DTO role 是枚举名 `USER`，配套把 `MessageDto.role` 收窄为 `MessageDtoRole` 类型） | **候选 P3（web-ui，~0.5 天，可选）**：即 12-09 挂账 #2433 的上游实现。本仓 `web-ui` 无 `conversation-pin.tsx` 与 `use-horizontal-wheel-scroll.ts`，[dto.ts:67](../../web-ui/app/types/dto.ts#L67) 仍是 `role: string`；若要保持 web 端对齐再移植（含类型收窄；仅 web 端，Android 侧不受影响） |
| `3e70c0115` | chore: bump version to 3.4.1 | **不适用**（版本号） |
| `3a6ee1224` | OpenRouter 余额核实超时 429 自动重试（#2477） | **12-25 已吸收**。保留本仓重试预算与其他账户级限流的换密钥路径，详见文首实施复核。 |

### DB 损坏候选落点（P1 `a09e4dc54`）

- **风险链**：本仓 Room `openHelperFactory(RequerySQLiteOpenHelperFactory(...))`（[DataSourceModule.kt:202-220](../../app/src/main/java/app/androidrik/rikkahub/di/DataSourceModule.kt#L202)）没有自定义 `onCorruption` ⇒ 沿用 androidx 默认：删掉 `.db` + `-wal` + `-shm` 后重建空库。FTS5 倒排索引与内容不一致会报 `SQLITE_CORRUPT_VTAB`，只坏搜索索引也能触发整库删除（上游 commit message 明确点出）。本仓现有 `MessageFtsManager`（:75）只有 `indexConversation`/`deleteAll`/`search` 等，无损坏检测/重置；`rebuildAllIndexes`（[ConversationRepository.kt:1016](../../app/src/main/java/app/androidrik/rikkahub/data/repository/ConversationRepository.kt#L1016)）逐会话索引但未包事务/互斥、无 `withIndexRecovery`。
- **迁移要点**：① 工厂包装：`KeepFilesOnCorruptionFactory(delegate)` + `KeepFilesOnCorruptionCallback(delegate)`（覆写 `onConfigure/onCreate/onUpgrade/onDowngrade/onOpen` 转发，`onCorruption` 只 `Log.e`）；② `MessageFtsManager.resetIfOnlyIndexCorrupt(): Boolean`（`PRAGMA quick_check` 只接受 `ok` 与 `... FTS5 table main.message_fts`，否则 false；`database.withTransaction` 内 drop+重建 `message_fts`/`message_fts_rowid`）；③ `ConversationRepository` 注入 `AppScope`（本仓已有全局 scope 可对照）、`withIndexRecovery` 包住 `indexConversation`/`deleteConversation`/`search` 等索引调用点，`NonCancellable` 删除+后台 rebuild，`rebuildIndexMutex` + 每会话读/写同事务；④ 回归：`MessageIndexCorruptionTest`（索引损坏删表重建、主库损坏原样抛）+ FTS 搜索/保存/删除正常路径。
- **旁证**：L3Hub `d2e70bd65`（fix(db): 保留报损数据库并自动恢复消息索引）同轮独立实现同族修复，并兼容 LWA 工具归档；Peers 侧无额外候选，方向一致。

### 上游 issues（#2479–#2486）

| issue | 内容 | 本仓判定 |
|---|---|---|
| #2479（closed） | 2.2.6 老版本 AI 卡死后切助手，全部历史消失；用户导出检查主库空、附件时间戳集中在故障时 | **观察（不进候选）**：上游回复不支持长期未更新的老版本、建议备份；与 `a09e4dc54` 同一数据丢失机制，是本轮 P1 候选的直接佐证（本仓现行默认删库行为同样危险） |
| #2480（open） | 使用 SSH 工作区时无法调用/创建 skill | **观察（样本不足）**：描述仅一句。本仓本地 proot 终端通过 `-b skillsDir:/skills`、`builtinSkillsDir:/builtin_skills`（[WorkspaceTerminalSession.kt:72](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/extensions/workspace/WorkspaceTerminalSession.kt#L72)），SSH 远端宿主机没有这层挂载；需复现/明确「调用/创建」指哪侧再评估 |
| #2481（open） | 新版 Codex 额度合并/3 倍额度，是否需要更新内置版本 | **观察**：上游 3.4.1 未动客户端版本号（issue 未回应）；本仓已对齐 `0.177.4`（`c2c3398256`），等上游发版本号再跟 |
| #2482（open） | Vertex 渠道 Gemini 开内置谷歌搜索后，调用记忆/搜索工具报 `thought_signature` 缺失（`default_api:memory_read`，position 3；并行调用只有第一个 functionCall 带签名） | **强化既有 P2 `#2464`**：同一根因族（历史回传时 model 响应 parts 重排/拆消息/丢签名）。本仓 `GoogleProvider.addModelMessage`/`parseMessageParts` 结构同构（见 12-20 issue 扫描节），上游 3.4.1 未修 |
| #2483（open） | markdown 单个 `~` 被渲染成删除线（模型输出范围/大约用 `~` 时成片删除线） | **观察（待复现）**：渲染引擎本仓为本地 `bettertext-markdown` 模块；[MarkdownParser.kt:260/512-513](https://github.com/Fantasycvh/bettertext/blob/deb43d3b5e7f1517d9c4732c0803654516046291/markdown/src/main/java/me/rerere/bettertext/markdown/MarkdownParser.kt#L260) 只见 `~~strikethrough~~`/`del` 类的 LineThrough，未见到单波浪号规则；先拿 issue 样本复现再决定是否候选 |
| #2484（open） | Vertex AI Gemini 启用 Keenable MCP 后 `Invalid JSON payload: Unknown name "deprecated" at tools[0].function_declarations[175].parameters.properties[5]` | **本仓已处理**。评估时 Google 与 Interactions 均漏过滤 `deprecated`。现由 [ToolSchemaNormalizer.kt](../../ai/src/main/java/app/androidrik/ai/util/ToolSchemaNormalizer.kt) 分别执行 Gemini 白名单与 Interactions 过滤规则，请求与估算共用。 |
| #2485（open） | 提议新增 Ateve 搜索源（Ateve 团队自荐，附 API 文档/免费额度） | **不跟 / 待拍板**：第三方搜索源商业提案，上游未响应；本仓 `search` 模块已有自身 provider 列表，是否接入属产品决定，本轮不列候选 |
| #2486（open） | 小数逗号 locale（芬兰/瑞典/德/法…）下助手背景透明度滑条失效（`AssistantBasicPage.kt:501` 浮点解析只认小数点，回退 `?: 1.0f` 永远是 100%） | **候选 P3（真实 bug，~15 分钟 + 单测）**：本仓同构——[AssistantBasicPage.kt:602](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantBasicPage.kt) 同样 `backgroundOpacity = it.toFixed(2).toFloatOrNull()?.coerceIn(0f, 1f) ?: 1.0f`，[StringUtils.kt:56/120-121](../../app/src/main/java/app/androidrik/rikkahub/utils/StringUtils.kt#L56) 的 `toFixed` 用 `"%.2f".format(this)` 默认 Locale；逗号 locale 产出 `0,50` → `toFloatOrNull()` 为 null → 回退 1.0f。改 `Locale.US` 格式化或 `(it * 100).roundToInt() / 100f`；注意 `toFixed` 他处调用面不要误伤 |

### peer 复检（23 个克隆）

| 来源 | 旧锚点 → 新 tip | 新增 | 判读（明细见 peer-verdicts §十七） |
|---|---|---|---|
| L3Hub | `040208e1ae` → `007cd3e4e`（12-23） | 46（45） | 含上游 6 提交（哈希一致）；自家：Telegram 式助手会话栏/双翼 FAB/输入栏菜单裁剪/上下文看板 Input 口径；`d2e70bd65` DB 保留与索引自愈（与 P1 同族旁证）；观察 |
| 华灯 | `0833c31821` → `257df9a35`（12-23） | 8 | 全部 README/Release 赞助商文案 → 不适用 |
| Eta | `87a9f5c12b` → `043e9e95`（12-23） | 11（10） | AppFunctions 工具（Android 16）、Gemini Helium 适配、豆包 TTS 3.0 独立协议、Nano Banana 3/8K 预设、纯空白思考块过滤 → 观察（自家模型/语音线） |
| Cuplivo | `64eb59606f` → `de1499c21`（12-23） | 9 | 插件系统（每页 WebView、回收站草稿、仅调用中显示卡片）+ 设备名同步 → 不适用/观察 |
| Kelivo | `f4d25d0593` → `561fcd0f1`（12-23） | 13 | 全屏代码/表格阅读器（#1724）、独立终端字体、分数缩放+代码字号（#1727）、524 不重复提交（#1705）、用量总 token → 观察（自家产品线；524 判据记账） |
| NMoi | `abecca71e2` → `264d2e1`（12-23） | 10 | 压缩摘要改合成历史（D594/595）、备份恢复六条（D596）、加密思维链回传+发送历史思考开关（D592/593）→ 观察（压缩/备份线对照） |
| SillyTavern | `8a0aec666a` → `b48ed9ad1`（12-23） | 13（12） | 服务端加固、TTS 段落过滤、元数据保存等 → 不适用 |
| SDK | `e677905b39` → `e463c498d`（12-24） | 27 | agent-server `message_id` 去重、补齐漏发审批通知、插队用户消息时保持 tool batch 结果成组（`f766ac46a`）→ 判据记账 |
| OpenHands | `5bb24e7224` → `c7815b7b0e`（12-24） | 38 | Web 部署/卡片/队列功能 → 不适用 |
| billion-context | `ccbe45e445` → `2c66a1811`（12-24） | 257（189） | egress 内核/记录重构 → 不适用 |
| BiliPai | `e44cced2a4` → `2f6f85de9`（12-23） | 44（42） | B 站客户端 0.15.x → 不适用 |
| archify | `7b8bf79125` → `bca5338f3`（12-24） | 4 | 官网 SEO/mermaid → 不适用 |
| dsh-Go | `64a9e4fd2b` → `da15c4d81`（12-24） | 24 | 2.2.1–2.3.3 多端/蜂巢/Skydive → 不适用 |
| RP-Hub | `9124647ff4` → `639b130`（12-24） | 5 | 2.0.7 启动恢复生图密钥覆盖修复 + 公告 → 观察/不适用 |
| bigeye | `4f4c0cf71e` → `18382b0`（12-24） | 1 | 记忆召回/反思链路与知识模板重构 → 观察 |
| 其余 8 源 | Miffan `702c19a8`、purrcat `0f891251`、MineChat `32d4b05`、agentd `eb554bf`、senera `614b1117`、Yuihub `08825f5a`、rikkahub-agent `a88f5854`、solab `72d28b1` | 0 | 零新增（锚点沿用，下轮核对用） |

### 本轮候选汇总（评估快照；2026-12-24 晚吸收状态见下）

> **全部闭环（2026-12-31 晚核对）**：候选 1–4 与候选 5 的文件夹栏滚轮已于 12-24 晚落地（见 12-24 晚吸收节）；候选 5 的「发送后置顶」维持拍板不移植；表格下方「P2（既有 `#2464`）」已于 12-25 以 `6e5531d4b2` 落地（同时覆盖 `#2482`）。

| 优先级 | 项 | 来源 | 量级 |
|---|---|---|---|
| **P1** | 数据库损坏不再删库 + FTS 仅损坏重建 | `a09e4dc54`（#2479 佐证） | ~0.5 天（工厂包装 + FTS reset + repo 恢复/互斥/事务 + 测试） |
| P2（既有，被 #2482 强化） | Gemini 搜索 + 客户端工具混用时回传 parts 重排/拆消息 | 12-20 `#2464` + 12-23 `#2482` | ~半天 + trace 重放 |
| P3 | S3 备份自定义 `path`（默认保留 `rikkahub_plus_backups`） | `8248807a0`（#2478） | ~1 小时 |
| P3 | 透明度滑条小数逗号 locale | `#2486` | ~15 分钟 + 单测 |
| P3 | Gemini function declarations 剥离 `deprecated` | `#2484` | ~10 分钟 + 单测（同步 `ToolSchemaSize`） |
| P3（web-ui 可选） | web 文件夹栏滚轮横向滚动 + 发送后置顶 | `411cda2ca`+`52656fa1f`（#2433） | ~0.5 天 |

### 2026-12-24 晚吸收实施（工作树未提交）

- **P1 `a09e4dc54` 已落地**：新增 `KeepFilesOnCorruption.kt`（`SupportSQLiteOpenHelper.Factory/Callback` 包装，`onCorruption` 只记日志保留 `.db/-wal/-shm`）并套在 `DataSourceModule` 主库的 requery 工厂外；`MessageFtsManager.resetIfOnlyIndexCorrupt()` 先 `PRAGMA quick_check`，仅 `message_fts` 报问题时删表重建；`ConversationRepository` 增加 `appScope`（Koin 注入，测试默认 null 同步重建）、`rebuildIndexMutex` 与 `withIndexRecovery`，包住插入/更新/删除/搜索/压缩前缀清理的索引调用；`rebuildAllIndexes` 保留本仓单事务设计（`deleteAll` 起即持写锁）并加互斥；复审后删除会话与清理索引在同一事务内执行，确认索引损坏后重试一次。清空索引前写入重建标记，重建中断可在下次启动继续。启动期直连 SQLite 也保留损坏文件。初次测试：`KeepFilesOnCorruptionTest`（2 条 JVM）通过；真机 `MessageIndexCorruptionTest` **OK (1 test)**（删 `message_fts_data` 后库文件保留、会话仍可读、后台重建后索引恢复且再保存正常）——证据 `build/verify-host/instrumentation-result.txt`。
- **P3 `8248807a0` 已落地**：`S3Config` 加 `path: String = "rikkahub_plus_backups"`（保留本仓既有前缀）与 `backupPrefix()`；`S3Sync` 上传 key、列举 prefix 与 `backup_` 过滤改用 `backupPrefix()`；`S3Tab` 在 Bucket 后加 Path 输入框（`rememberPersistedTextFieldState` + `backup_page_path`）。复审补充了目录隔离、路径编码和去抖写入期间的操作保护。
- **P3 `#2486` 已落地**：`StringUtils.roundToHundredths()` 直接 `(value * 100).roundToInt() / 100f`，`AssistantBasicPage` 透明度滑条改用它，不再经 `"%.2f".format` + `toFloatOrNull()`（小数逗号 locale 不再回退 1.0）；`StringUtilsTest` 加量化用例。
- **P3 `#2484` 已落地**：`GoogleProvider` 与 `ToolSchemaSize` 共用 `googleFunctionSchema`，剥离 `deprecated` 等关键字并保留同名参数；新增 `GoogleProviderFunctionSchemaTest`（反射实际请求体，验证嵌套 `deprecated` 被剥离且其它字段保留），`ToolSchemaSizeTest` 补「带/不带 deprecated 估算一致」。`InteractionsAPI` 仅剔 `propertyNames` 的路径未改（上游同）。
- **P3 web `411cda2ca`+`52656fa1f` 部分落地**：移植 `web-ui/app/hooks/use-horizontal-wheel-scroll.ts` 并接入 `conversation-sidebar.tsx` 的 FolderBar（悬停滚轮横向滚动 + 细滚动条）；`web-ui/app/types/dto.ts` 增加 `MessageDtoRole` 并把 `MessageDto.role` 收窄（本仓 API 已按 `role.name` 大写序列化）。**未移植** `conversation-pin.tsx` 与发送后置顶：上游按 `displaySetting.chatScrollMode === "pin_message"` 开关，而本仓 DisplaySetting 只有三态 `chatListScrollMode`，且历史评估（本文件 `27f123dafd` 条）已明确保留三态并「不移植用户消息置顶 / 120dp 露出语义」；若以后要上 web 置顶需先定产品开关（不能复用 `anchor_start` 冒充）。web-ui `pnpm run typecheck` 通过（先 `pnpm install --offline` 补齐本地 node_modules，此前缺失导致 `:web:buildWebUi` 失败）。
- **验证**：`:ai:testDebugUnitTest`（全量，含新增 `GoogleProviderFunctionSchemaTest` 与 `ToolSchemaSizeTest` 新用例）、`:app:testDebugUnitTest` 定向（`StringUtilsTest`/`S3ConfigTest`/`KeepFilesOnCorruptionTest` 与仓库回归 `ConversationInjectionPrimitiveTest`/`IncrementalNodeSaveTest`/`StreamCheckpointIndexTest`）、`:app:compileDebugKotlin`、`:app:compileDebugAndroidTestKotlin` 全绿；真机测试宿主按同包方案临时生成（`build/verify-host/`，gitignored），测试后已按普通 `:app:assembleDebug` 重建产物。

**未动旧挂账（含 12-20 issue 扫描候选）**：12-20 候选 `7a8a55164`（工作区新建文件夹+多选导入）、`12d343db0`（safe-mode 提示）、`#2460`（百炼经典 ASR 协议）、`#2463`（记忆导出导入）；需拍板 `#2469`（未知扩展上传白名单）；12-09 思考链信息架构与依赖批、Thinking Machines 图标、L3Hub SSH 凭据清理、12-12 候选 7 暂缓、ChatGPT SIWC、出站敏感过滤/凭据脱敏、记账项。

**判据记账（不立项）**：SDK `f766ac46a`（用户消息插进 tool batch 时结果仍成组，同 12-12 同 id `tool_call_id` 纪律族）；Kelivo `4b639b718`（HTTP 524 不重复提交生成请求）；Eta `538d076c`（全链路过滤纯空白思考块）；NMoi `2786414`（加密思维链回传 + 发送历史思考开关，等产品决定）。

## 2026-12-27 同步（上游 20 提交 + issue #2485–#2495）

> 范围：`rikkahub` 本地克隆 `git fetch upstream`，`3a6ee1224..ad431bc5b` 共 **20 提交**（逐条读提交说明与 diff 并回本仓 HEAD `dccde53276` 核对）；issue 经 `gh` 拉取 #2485–#2495 正文、评论与 timeline。本仓 12-24 之后已自行落地一批同族修复（#2486 opacity、#2470 SSH 文件卡片、#2480 SSH 技能、记忆导入导出、新建目录等），下列「已有等价」均以本仓当前代码为准。本轮**只评不施**，未改任何源码。

### 上游 20 提交逐条判决

| 提交 | 内容（改动量） | 判决 | 本仓核对与落点 |
|---|---|---|---|
| `ad431bc5b` | feat(workspace)：同时绑定多个工作区（1 本地主 + 多 SSH，`extraWorkspaceIds`，多绑时工具加必填 `workspace` 参数、工作区标识带 ID 前缀防名称复用误执行、按目标审批，17 文件 +640/−226） | **需拍板** | 本仓 `Assistant.kt:190` 只有单个 `workspaceId`；工具 schema 与审批/提示词变化较大（详见拍板点） |
| `b9d502933` | fix(assistant)：逗号小数 locale（Close #2486）——opacity 直接 `(it*100).roundToInt()/100f`，Temperature/TopP 用 `parseDecimalOrNull`（1 文件） | **已有等价（opacity）+ P3 残件（Temperature/TopP）** | opacity 本仓已落地 `3f91e830f2`（`roundToHundredths`）；但 `AssistantBasicPage.kt:393/398`（Temperature）与 `:446`（TopP）仍是 `toFloatOrNull()`，逗号 locale 下解析失败 |
| `ec23f9c38` | fix(ui)：切换界面键盘残留（`Navigator` 加 `onBeforePop` 清焦点收键盘，`NavDisplay.onBack` 改走 `navigator.popBackStack()`；`ChatPage` 抽屉改监听 `drawerState.targetValue`） | **观察（慎改，须过 IME 纪律）** | 本仓 `NavContext.kt:82` `popBackStack` 无 `onBeforePop`，`RouteActivity.kt:566` `onBack` 未统一收口；但本仓 AGENTS.md 有严格 TextField Host / IME 防回归规则（多次历史事故），键盘与焦点改动需按 IME 审计门槛专项验证，不单列无脑小件 |
| `1792d746f` | feat(memory)：记忆导出导入 JSON（按路径合并，支持当前助手库或全局库；Ref #2463） | **已有等价（主体）** | 本仓 `a67a95c89e` 已落地助手记忆导入导出（按预览版本校验、解析移出主线程）；上游「按路径合并、当前助手或全局库」为合并粒度/入口差异，不另列候选 |
| `ee8079944` | fix(provider)：补回 ChatGPT `session-id` 并加 `thread-id`/`x-client-request-id`（均为会话 ID，修 SIWC 下提示缓存不命中；Ref #2446） | **观察（本仓链路不同）** | 本仓 `ChatGPTProvider.kt:120` 已有 `session-id`，但走 Codex `backend-api` 而非 SIWC `api.openai.com`；三头在 backend-api 下的缓存增益未实测，若拍板 SIWC 则随包落地 |
| `d02925f23` | fix(provider)：避免 ChatGPT 重复注册客户端（`chatGPTRegistrations` 持久化 `client_id`、登录界面复用账号） | **并入 SIWC 拍板包** | SIWC 链路的配套修复，见 `52073b7f1` |
| `52073b7f1` | feat(provider)：ChatGPT 登录迁移官方 SIWC（35 文件 +1006/−458；`api.openai.com/v1`、函数工具改 `additional_tools`、动态注册 client_id、清旧 Codex 凭据、凭据不进备份/不推 Web、用量改跳网页） | **需拍板** | 更新 12-12 搁置的「ChatGPT SIWC」挂账：上游已带两个补丁走完完整链（详见拍板点） |
| `244cbe0ab` | chore(deps)：core-ktx 1.20.0、media3 1.11.2、mcp4k 0.2.0、quickjs 1.1.4、kotlinx-datetime 0.9.1、jsoup 1.24.1、haze 2.3.0 等 | **并入依赖批挂账** | 本仓 MCP 用 `io.modelcontextprotocol:kotlin-sdk` 0.14.0、QuickJS 用 `wang.harlon.quickjs` 3.2.3，版本不可直接照抄 |
| `abf370ac8` | feat(mcp)：支持 MCP 服务器提供的技能（SEP-2640 `skills/list`，详情「技能」页开关，`use_skill` 加 `server` 参数按需读取） | **需拍板** | 上游代码耦合 `mcp4k.ext.SkillsClient`（依赖先迁 mcp4k）；本仓 mcp-kotlin-sdk 0.14.0 需自写 JSON-RPC 封装（详见拍板点） |
| `f9d2df555` | feat(chat)：MCP 工具调用显示服务器图标和工具标题（无图标回退通用 MCP 图标，无标题回退去前缀工具名） | **观察** | UI 展示增强，非缺陷；随 MCP serverInfo 改版一并考虑 |
| `20de8ce43` / `dc85b8eeb` | feat(i18n)：MCP 标题统一改为「连接器 (MCP)」 | **不跟** | 上游品牌文案口径，本仓设置/术语体系独立 |
| `90c6ba1a3` | style(mcp)：重做详情页工具列表（分组卡片，收起两行描述+开关，展开显描述与审批不再显示参数） | **观察** | 上游 MCP 详情 IA 风格，本仓刚完成第五轮 IA 减负，非缺陷不自动跟 |
| `0fd273067` | feat(mcp)：服务器头像/serverInfo 持久化、详情 OAuth 授权/登出入口；**改服务器地址时丢弃 `oauth` 并 `cancelAuthorization`**（14 文件） | **P2 子集候选（OAuth 安全小修）**；头像/serverInfo/改版部分观察 | 本仓同构缺陷已核实：`SettingMcpPage.kt:830-835` 改 URL 仅 `config.copy(url = url)` 保留 `commonOptions.oauth`，`:138-150` 保存时整体替换 `newConfig`——旧服务器令牌会发给新地址（详见候选落点） |
| `62a77fa9c` | refactor(mcp)：MCP 客户端从 `mcp-kotlin-sdk` 迁到 `mcp4k` | **观察（不单独迁移）** | 上游为跟进 MCP 新规范（含 `mcp4k.ext` 技能）做的迁移；本仓 mcp-kotlin-sdk 0.14.0 链路稳定，无单独迁移收益 |
| `87a191901` | feat(search)：DeepSeek 搜索置顶，不再允许添加「RikkaHub 搜索」 | **不适用** | 上游自营「RikkaHub 搜索」服务收口；本仓搜索源列表无上游自营项绑定，DeepSeek 搜索本仓已有自家适配线 |
| `9c2afcaa0` | feat(search)：新增 AnySearch 搜索服务（`/v1/search` + `/v1/extract`，Key 可空走匿名按 IP 限额，单次结果 ≤10；Close #2490） | **P3 候选** | 上游作者本人合入（非厂商自荐搁置项），本仓 `search`/app 内无 AnySearch；产品口味可再拍板（落点见下） |
| `ded60289b` | fix(ui)：DiffView 单行超 1000 字截断并标 `… +N chars`，避免切断 surrogate pair（Fixes #2491，2 文件 +40/−1，附 3 单测） | **P2 候选** | **本仓同构已核实**：`app/.../ui/components/richtext/DiffView.kt:80` 同为 `.width(IntrinsicSize.Max)` 且行 `Text` 无截断（详见候选落点） |
| `d13986710` | docs(readme)：更新云彩 AI 与 CheapAI 域名 | **不适用** | 上游赞助商 README 链接 |
| `920ad00cb` | docs：Rust 设计文档迁至 `rikkahub-core`（主仓删 `docs/rust-server-migration/`） | **观察（架构信号）** | 上游 Rust 迁移方案文档从主仓迁至独立仓 `rikkahub-core`（4 文件 −327 行文档）；印证 Rust 线从主仓 docs 阶段向独立代码仓演进，继续观察不跟 |

### 新候选落点（5 项，均未实施）

1. **P2 `ded60289b` DiffView 超长行截断（Fixes #2491，~15–30 分钟）**
   - 现象（上游 #2491）：模型发含 base64/压缩 JS 等超长单行工具调用 diff 后，切后台崩溃；`diff` 随消息落库，**重开该会话立即再次崩溃**（`IllegalArgumentException: Can't represent a width of 282483 and height of 0 in Constraints`）。
   - 本仓同构：`app/src/main/java/app/androidrik/rikkahub/ui/components/richtext/DiffView.kt:80` `.width(IntrinsicSize.Max)` 按最长行测宽，`:87`/`:117` 的 `Text` 直接渲染整行，无长度截断。
   - 做法：照搬上游 `DIFF_LINE_MAX_CHARS = 1000` 与 `truncateDiffLine`（`maxChars - 1` 处为高代理项时退 1 避免切断 surrogate pair，拼 `… +${line.length - end} chars`，只影响显示不改数据）；`remember(line)` 包裹。配 `DiffViewTest` 3 用例（限内不变、截断计数、emoji 不切断）。
2. **P2 `#2494` Web 端公式含 `<` 后续整段不显示（上游 open 未修，本仓实测复现且已验证解法，~15–30 分钟）**
   - 现象：公式如 `$x<y$`（`<` 紧跟字母/斜杠，且其后到消息结尾没有 `>`）时 Web 端从 `<` 起整段消失，App 原生端正常。
   - **本仓实测证据**：本仓 `web-ui` 用 `Streamdown`（`web-ui/app/components/markdown/markdown.tsx:145`，`package.json` 写 `streamdown: ^2.2.0`，本地 lock 解析 `streamdown@2.5.0` + `remend@1.3.0`）。直接 node 调用本仓 `node_modules` 里的 `remend@1.3.0`：
     - `remend("A $x<y$ B")` → **`"A $x"`**（截断复现）
     - `remend("A $x<y$ 后无闭合")` → **`"A $x"`**
     - `remend("A $x < y$ B")` → 正常
   - **已验证修复路径**：下载 `remend@1.5.3` tarball 实测，上述两条均原样返回 `"A $x<y$ B"`、`"A $x<y$ 后无闭合"`（官方已修）。
   - 建议做法：优先最小变更——在 `web-ui/package.json` 用 `pnpm.overrides` 锁 `remend` ≥ `1.5.3`（或把 `streamdown` 升到含修复的版本如最新 `2.8.4`，需先核对它声明的 `remend` 依赖范围），然后跑 `pnpm install` 更新 lockfile + `pnpm run typecheck` + 本仓已有 `test:latex` / `test:markdown` 脚本，并在浏览器实测 `A $x<y$ B`。注意 Streamdown 若对 `remend` 有封装参数，锁 overrides 比全量升 Streamdown 引入其它 Markdown 行为变化更稳。
3. **P2 `0fd273067` 子集：MCP 修改服务器地址时丢弃 OAuth 并取消进行中授权（安全小修，~1 小时）**
   - 本仓缺陷：`SettingMcpPage.kt:830-835` URL 变更仅 `copy(url = url)` 不动 `commonOptions.oauth`，`editState` 保存（`:138-150`）直接以 `newConfig` 替换；`McpServerConfig.serverUrl` 作 OAuth canonical resource，但改 URL 后旧 token 未失效清理。
   - 做法：保存回调中比较 `old.serverUrl != newConfig.serverUrl`（或直接 `newConfig.serverUrl` 变更时），`newConfig` 的 `commonOptions.oauth` 置 `null`，并调用 `McpOAuthCoordinator` 对应取消授权方法（参考 `McpManager` / `McpOAuthCoordinator.kt` 已有的 cancel/clear 路径，确保进行中的回调不会把新拿的 token 写回）。JSON 导入/批量粘贴导入路径顺带核对。单测覆盖「URL 未变保留 oauth / URL 变了清 oauth / 仅改 name 或 headers 保留 oauth」。
4. **P3 `b9d502933` 残件：Temperature / TopP 输入接受逗号小数点（~15 分钟）**
   - `AssistantBasicPage.kt:393/398`（Temperature）与 `:446`（TopP）改用 `parseDecimalOrNull()`（`replace(',', '.').toFloatOrNull()`），与已落地的 `roundToHundredths()` 同属 #2486 完整修复；可顺带全局搜一遍参数输入框是否还有同类 `toFloatOrNull` 直解析。
5. **P3 `9c2afcaa0` AnySearch 搜索源（可选，~2 小时）**
   - 上游已正式合入：通用搜索 `POST https://api.anysearch.com/v1/search` + 网页抓取 `/v1/extract`，Key 留空不带 `Authorization`（匿名按 IP 限额），单次结果上限 10，字段 `title/url/snippet`（`content` 补充）映射，附 `anysearch-color.svg` 与设置页接入。本仓无 AnySearch，按 `search` 模块既有 provider 接口实现即可。是否扩充内置搜索源列表可按产品口味拍板。

### 需拍板 4 项（大特性 / 路线方向）

1. **ChatGPT 登录迁移官方 SIWC（`52073b7f1` + `d02925f23` + `ee8079944`，更新 12-12 搁置项）**
   - 上游现状：已完整落地（35 + 10 + 3 文件）——放弃借用 Codex CLI `client_id` 与 `chatgpt.com/backend-api`，改用官方 Sign in with ChatGPT 动态客户端注册，按账号持久化 `client_id` 避免在 ChatGPT 后台重复产生无法删除的客户端；对话走 `api.openai.com/v1/responses`，函数工具放 `additional_tools` 而非顶层 `tools`，支持 `web_search` 不支持 `image_generation`；带 `session-id`/`thread-id`/`x-client-request-id` 命中套餐缓存；退出撤销服务端 session；无用量接口改跳 ChatGPT 设置页；**清除旧 Codex 凭据要求重登**；ChatGPT 凭据不进备份、不推 Web。
   - 本仓现状：仍走 Codex backend-api（`ChatGPTProvider.kt` `CODEX_BASE_URL` + `originator` + `ChatGPT-Account-ID`，带 `session-id`，App 内 `wham/usage` 订阅用量窗口可用，`CODEX_CLIENT_VERSION` 已对齐 0.177.4）。
   - 拍板要点：收益是摆脱借 Codex 身份的合规/封禁风险并跟上上游主线；代价是用户必须重新登录、函数工具改走 `additional_tools` 协议需适配验证、失去 App 内 Codex 用量窗口且模型列表/能力可能与 Codex 端点不同。约 1–1.5 天（含 `additional_tools` 适配与凭据迁移清理测试）。
2. **同时绑定多个工作区（`ad431bc5b`，~1–1.5 天）**
   - 上游形态：助手/会话加 `extraWorkspaceIds`，本地工作区固定为主工作区（工作目录、路径补全、终端入口跟随），远程 SSH 多选；绑多个时 `workspace_*` 工具加必填 `workspace` 参数并在系统提示逐个介绍，工作区标识带 ID 前缀（改名/删除复用名称后旧调用直接报错，不会在错的机器上执行）；审批按目标工作区判定；选择面板本地单选 + 远程开关多选；删主工作区自动递补。
   - 本仓现状：仅单 `Assistant.workspaceId`（另有群聊 `GroupWorkspace` 授权体系，需先理顺两者关系）。拍板要点：是否引入多 SSH 绑定；工具 schema 增加必填参数对存量助手与模型调用的影响（上游用「仅一个可用时参数不变」缓解）。
3. **MCP 服务器技能（SEP-2640，`abf370ac8`，~1 天，且取决于 SDK 路线）**
   - 上游依赖 `mcp4k.ext.SkillsClient`（先迁 mcp4k 再实现）：连接时 `skills/list` 同步名称与描述（失败不影响工具连接）、详情页「技能」页逐个开关、`use_skill` 加 `server` 参数按需拉取正文与附属文件、与本地技能重名必须指定 `server`。
   - 本仓选项：A) 留在 mcp-kotlin-sdk 0.14.0 自写 `skills/list` JSON-RPC 请求与 `resources/read` 读取；B) 先评估迁移 mcp4k（`62a77fa9c` + `244cbe0ab` mcp4k 0.2.0），迁移面涉及 `McpSessionRegistry` 与各 transport，成本显著上升。建议若只需要技能，走 A 并先验证本仓 transport 的自定义请求支持。
4. **工作区终端 API Key 保险库（issue `#2488`，上游 open 未实现，中-大成本需设计）**
   - 提案：Android Keystore（AES/GCM）加密存密钥、排除云/Auto Backup；AI 只见 key 别名（`list_secrets`）并在需要时触发遮蔽输入卡（`request_secret`）；执行 `workspace_shell` 时内存注入 `$ALIAS` 环境变量、`{{secret:ALIAS}}` 改写为 `${ALIAS}`；支持从命令输出捕获生成的新密钥（`save_secret_alias` / `RIKKAHUB_SECRET_SET:ALIAS=VALUE`）并**只对模型可见输出做原始密钥抹除**。
   - 价值与难点：避免用户把密钥贴进对话暴露给 LLM 提供商，方向与本仓凭据脱敏/工具参数脱敏线契合；难点在**流式命令输出跨 chunk 的密钥擦洗**、子进程 env 生命周期清理、proot/SSH 两后端的注入与排除备份规则一致性。属差异化新功能，不建议当小件顺手做。

### issue #2485–#2495 判决

| issue | 状态 / 上游处置 | 判决 |
|---|---|---|
| `#2485` Ateve 搜索源 | open（厂商自荐） | 不跟（维持 12-24 判） |
| `#2486` opacity 逗号小数 locale | closed（`b9d502933`） | opacity 部分**本仓已落地**（`3f91e830f2`）；Temperature/TopP 残件列上方 **P3** |
| `#2487` 可灵 AI 双区远程 MCP 收录 | closed（无关联代码提交，timeline closed 无 commit） | **不跟**：厂商生态团队推广收录诉求，上游未加预设代码即关闭；用户可自行填 Streamable HTTP URL |
| `#2488` 工作区 API Key 保险库 | open | **需拍板**（见上） |
| `#2489` 日历工具按日历查询/更多自定义字段 | open | 观察（低优先小功能扩展，本仓日历工具已有基础能力，不主动扩） |
| `#2490` AnySearch Custom JS 示例 | closed（`9c2afcaa0` 直接做成内置搜索源） | 并入 **P3 候选 `9c2afcaa0`**（上游做法比文档示例更彻底） |
| `#2491` 后台长工具 diff 崩溃、重进会话再崩 | closed（`ded60289b`） | 并入 **P2 候选 `ded60289b`**（本仓 `DiffView.kt` 同构已核实） |
| `#2492` `.eml`（`message/rfc822`）上传被拒 | open | **强化既有需拍板 `#2469`**：本仓 `ui/navigation/ChatUtil.kt:50` 扩展名集合同样无 `eml`；`.eml` 本质纯文本邮件，比 `.dat` 更无争议，若拍板放宽白名单建议与 `.eml`/`message/rfc822` 或文本嗅探一并处理 |
| `#2493` 一键导入角色生成世界书/提示词/工作区 | open | 观察：描述宽泛（角色文件跨生成世界书 + 提示词 + 工作区三项产物），本仓已有角色卡与世界书导入体系，生成质量口径未定义，不列候选 |
| `#2494` Web 公式含 `<` 后续整段不显示 | open（上游未修） | **P2 候选**（本仓 remend 1.3.0 实测复现，`remend@1.5.3` 实测已修，见候选 2） |
| `#2495` Keenable 搜索源 | open（免 Key 公共接口或 API Key） | 不自动跟（同 `#2485`：外部搜索源请求，上游未合入；若拍板扩搜索源可与 AnySearch 一并考虑） |

### 本轮候选汇总

> **实施状态回写（2026-12-31 晚）**：新候选 5 全部已落地（`ef5f82e0fe` / `28a0e14a9d` / `d9e8648a19` / `3e67c182b0` / `31df575925`）；需拍板 4 项中 SIWC、mcp4k+MCP 技能、多工作区已落地（`1da6f23bd6` / `41900b8f47`+`70b33a25df` / `aba5430bcb`），`#2488` 保险库拍板不做；既有 `#2469`/`#2492` 已由 `c099d38624` 落地关闭。

- **新候选 5**：P2 `ded60289b`（DiffView 截断）、P2 `#2494`（remend 升级修 `<` 截断）、P2 `0fd273067` 子集（MCP 改 URL 清 OAuth）；P3 `b9d502933` 残件（Temperature/TopP 逗号输入）、P3 `9c2afcaa0`（AnySearch）。
- **需拍板 4 + 既有强化 1**：ChatGPT SIWC 三包、`ad431bc5b` 多工作区、`abf370ac8` MCP 技能（SEP-2640）、`#2488` API Key 保险库；既有 `#2469` 白名单拍板项并入 `#2492` `.eml`。
- **peer 侧**：本轮 peer 新候选 **0**（详见 `peer-verdicts-2026-11-08.md` §十八）；Eta 定时认领推进与损坏 SKILL 隔离经核对**本仓已有等价**。

## 2026-12-29 同步（上游 14 提交）

> **实施状态回写（2026-12-31 晚，覆盖下方「本轮只评不施」快照）**：本节新候选 6 项与需拍板 2 项**当日已全部实施落地**（提交号见文首总回写 B 表与各候选行内标记）；同轮 peer 唯一新候选 Kelivo 并行工具共享 stream index 亦已由 `bd67c360d6`（加固 `f3ecc43817`）落地。issue `#2497` 原「未接」判断经核实有误（实际已于 12-26 `c7bbbd7661` 落地），已在下方表格行内更正销账。

> 范围：上游 `ad431bc5b..4da52bd79`（14 提交，`versionName` 仍 `3.4.1`；12-27 晚至 12-29）。逐条读 diff/说明并回本仓代码核对；issue 扫描覆盖 `#2496–#2505`。**本轮只评不施**（未改源码；评估时本仓工作树含并行会话未提交改动，HEAD `a57281d604`）。peer 侧 23 克隆复检见 [peer-verdicts §十九](../research/peer-verdicts-2026-11-08.md)。

### 1. 提交逐条判决

| 提交 | 内容 | 判决 |
|---|---|---|
| `439e2fd5e` + `a8857476b` | 云沙箱工作区：按 E2B 协议新增第三种工作区，预设 E2B / 千问 AI 平台 / 自定义；AI 首次使用时创建、记实例 ID、闲置暂停或删除、暂停的自动唤醒、公网访问端口；API Key 加密保存、请求不记日志不跟重定向；`WorkspaceDAO` 改按列更新、DB 升 36 | **需拍板（大件）**：本仓 workspace 为本地 PRoot + SSH，无沙箱抽象，引入需外部沙箱服务与 API Key、DB 迁移及全套 UI，约 2 天以上 |
| `a9295d9fa` / `95a26fa4b` | 赞助商 Logo/文案 | 不适用 |
| `179cf36be` | 压缩上下文卡住且失败无提示：压缩一律流式（不看助手流式开关）、停止即断开、无结束原因报错、重试显示失败原因/次数、失败错误卡不自动消失且每会话只留最新一条（4 文件 +127/−25） | **P2 候选 1**：本仓 `CompressionSummaryRunner.kt:181/261` 仍走 `generateText` 非流式；`ErrorCard.kt:118` 恒 5 秒消失；`ChatVM.kt:455` 暴露全局错误不按会话过滤 |
| `7b028a40c` | 降低长对话发送/保存内存：请求体用 `encodeToStream` 直写 okio 分段缓冲（`toJsonRequestBody()`，字节不变），消息节点每 32 条一批序列化写入、同一事务（8 文件） | **P2 候选 2**：本仓 Claude/Google/Interactions/ChatCompletions/ResponseAPI 仍 `encodeToString(...).toRequestBody`；节点保存虽已 id-diff，但 `computeNodeDiff` 仍一次编码全部待写行 |
| `051cadede` | 内置并推荐「新希望」提供商（带推广文案/链接/图标） | **不跟**：商业推荐位；本仓当前无 `RECOMMENDED_PROVIDERS`，默认源不做商业增补 |
| `db68fa6d4` | 提供商列表按类别筛选：`ProviderCategory`（按内置 provider id 查表，不写设置）、搜索框下 FilterChip、筛选时禁用拖动排序 | **P3 候选 6**：本仓 `SettingProviderPage.kt:93-125` 同为搜索 + reorderable 列表，缺类别维度 |
| `26c320077` | 流式压缩完整性判断 + 错误卡片残留：Interactions 结束原因只取 `interaction.completed`、Chat Completions 收到 `[DONE]` 补 `finish_reason=stop`、提前结束抛 IOException 可重试；错误卡按会话显示/清理且开始压缩时清旧失败卡 | **并入 P2 候选 1**；解码器两处可独立小修：本仓 `InteractionsStreamDecoder.kt:71,88` 仍会把 status_update 写进 `status`；`ChatCompletionsStreamDecoder.kt:51` `[DONE]` 时 finishReason 为空（聊天主链因 `sawExplicitEnd` 不判不完整，但压缩完整性/落盘 finishReason 受影响） |
| `559c1dafc` | Google/Vertex 工具参数由黑名单改白名单：`SUPPORTED_KEYWORDS`（保留 type/properties/required/items/anyOf/default 等，`properties` 递归参数行、`items`/`anyOf` 递归），删 `Request.kt` 的 `removeElements`，补组合与 schema 测试 | **候选 5 已落地**（`561f075747`）。`9670c8aa40` 将规则移至 [ToolSchemaNormalizer.kt](../../ai/src/main/java/app/androidrik/ai/util/ToolSchemaNormalizer.kt)，只在 schema 位置过滤，保留用户属性名及默认值。 |
| `4768fe365` | skill-creator 避免写到远程工作区：限定本地工作区 `/skills`；无本地工作区（仅 SSH/云沙箱）改为输出完整 SKILL.md 或提示选择本地工作区 | **已有等价**：本仓 `app/src/main/assets/builtin_skills/skill-creator/SKILL.md:14-15` 已区分本地 PRoot 与 SSH（SSH 用 `save_skill`/`install_skill`、远端不写 `/skills`），且本仓无云沙箱 |
| `194e83f1b` | 长附件改为按需读取：>2 万字符只附 1 千字预览，模型用 `read_document`（offset/query 搜索）读取；PDF/Word/PPT/EPUB 解析缓存落盘、删附件同清；重生成较早回复时只能访问该回复前附件；xlsx/doc 等无解析器二进制不再按文本发送；修 Word 表格行首竖线、支持 UTF-16（17 文件 +800/−91） | **P2 候选 4（大件）**：本仓 `DocumentAsPromptTransformer.kt:14,69` 每次请求重解析并内联至多 20 万字符，无缓存无 `read_document`；`DocumentFormat.fromMime` 不认识的 `application/msword`/`ms-excel` 等走 `file.readText()`，会发乱码（实证缺陷） |
| `f9b7ba02c` | 上传文件按内容识别文本：去掉扩展名白名单，白名单文档格式之外看开头内容（UTF-16 BOM、0 字节即二进制、控制字符占比 >2% 判二进制）；选择与读取共用（6 文件） | **已在 `c099d38624` 落地**。解决 `#2469/#2492` 所涉扩展名限制，选择和读取共用 `detectTextCharset`。 |
| `4da52bd79` | 自动审批：快速模型审核需审批的工具调用（全局开关在默认模型页、默认开启；仅明确 ALLOW 执行，失败/超时/参数 >24k/含糊转手动，ask_user 不参与；审核输入 JSON 标注来源并去工具输出防注入；新增 AutoApproved 状态、理由与用量来源；40 文件 +882） | **需拍板（大件）**：默认开启涉及隐私外发与提示注入防线，且依赖上游 `AgentLoop` 审批状态机；本仓为自研权限三档 + `GenerationToolExecutor`，适配约 1.5 天以上 |

### 2. 候选池（评估时均未实施）

1. **P2 压缩流式化 + 压缩失败错误卡常驻（`179cf36be` + `26c320077`，约 0.5–1 天）** ✅ **已落地 `96c3c28b0c`**（加固 `ed998c1ebd`）
   - 本仓落点：`service/CompressionSummaryRunner.kt` 通过 `CompressionTextHandler.generateText`（`ChatServiceKoinAdapters.kt:115-126` 包装非流式 `wrapped.generateText`）请求摘要，长摘要期间无数据易被网关断开后等 10 分钟读超时；`service/ChatErrorReporter.kt` 无 `autoDismiss` 概念、`ui/components/ui/ErrorCard.kt:118` 恒 5 秒自动消失，`ChatVM.kt:455` 直接把全局错误交给所有聊天页。
   - 做法：给 handler 增加流式入口（`streamText` + 收集成消息，校验收到 `Finish` 且 reason 非空，失败抛 `IOException` 以进入重试）；`CompressionSummaryRunner` 传 `onRetry`/`onReceiving` 回调到 `ChatCompressionController` 进度状态；错误加 `autoDismiss` 与每会话只留最新一条（按 `conversationId`）；`ChatVM` 过滤当前会话 + 全局（`conversationId == null`）错误、`clearAllErrors` 按会话清；开始压缩时清同会话旧失败卡；同步解码器两处小修。
   - 范围：`CompressionSummaryRunner.kt`、`ChatServiceKoinAdapters.kt`、`ChatCompressionController.kt`、`ChatErrorReporter.kt`、`ChatVM.kt`、`ErrorCard.kt`、`InteractionsStreamDecoder.kt`、`ChatCompletionsStreamDecoder.kt` + 单测。

2. **P2 请求体流式 JSON 编码 + 手动保存节点分批（`7b028a40c`，约 0.5 天，节点分批为 P3 附加）** ✅ **已落地 `2786e67859`**
   - 本仓落点：`ClaudeProvider.kt:114,161`、`GoogleProvider.kt:207,278`、`InteractionsAPI.kt:210`、`ChatCompletionsAPI.kt:120`（另 `:212` 为日志保留串编码路径需分开处理）、`ResponseAPI.kt:190,224` 全部先 `encodeToString` 再 `toRequestBody`，长对话带 base64 图片时产生多份连续大内存。
   - 做法：新增 `ai/src/main/java/app/androidrik/ai/util/JsonRequestBody.kt`（`JsonElement.toJsonRequestBody()` 用 `json.encodeToStream` 写 `okio.Buffer` 再 `snapshot().toRequestBody()`，长度已知可重发）；逐处替换并加字节一致性/可重写单测（照上游 `JsonRequestBodyTest`）。节点分批：`ConversationNodeStore.saveMessageNodes` 目前 `computeNodeDiff` 一次性编码全部 `toWrite`；长会话首次保存/导入可改为每 32 节点编码 + `insertAll` 一批（同一事务内），前提是保持 id-diff 签名语义与分批后索引连续。

3. **P2 上传文件按内容识别文本（`f9b7ba02c`，已在 `c099d38624` 落地）**
   - [ChatUtil.kt](../../app/src/main/java/app/androidrik/rikkahub/ui/navigation/ChatUtil.kt) 的 `isAllowedFileType(mime, isText)` 直接接受允许的 MIME 和 `text/*`，其余文件由 `FilesManager.isTextContent` 读取开头 8 KiB。选择器、聊天页和分享入口使用同一判定。
   - [AttachmentDocumentReader.kt](../../app/src/main/java/app/androidrik/rikkahub/data/files/AttachmentDocumentReader.kt) 的 `detectTextCharset` 优先识别 UTF-16 BOM，其他文件遇零字节或控制字符占比超过 2% 时判为二进制。打开失败时交给后续复制流程报告读取错误。

4. **P2 长附件按需读取（`194e83f1b`，约 1–1.5 天，大件）** ✅ **已落地 `36ac1697f2`**（开关见 `#2517` 落地 `9773f8579d`）
   - 本仓落点：`DocumentAsPromptTransformer.kt:14,69`（一次性 `readAllText` + `take(200_000)`，每条请求重解析）；`document` 模块 `DocumentFormat`/`DocumentReader` 已有 `readAllText` 与分片读取接口可复用；`FilesManager` 管上传目录；`ChatToolFactory` 装配工具；`WorkspaceToolUIs`/`ToolUI` 加 `read_document` 展示。
   - 建议拆分落地：先做 **低风险半件**（未知/二进制文档不按文本发送、UTF-16 识别、Word 表格竖线修复、解析结果按文件哈希缓存到 `cacheDir`），再做 **`read_document` 工具**（>2 万字符改预览 + 工具按 `offset`/`query` 分段/搜索，附件 id 用短哈希，工具候选按“该回复之前的附件”过滤，避免重生成时看到未来附件）。

5. **P3 Google/Vertex 工具参数改白名单（`559c1dafc`，已落地）**
   - [ToolSchemaNormalizer.kt](../../ai/src/main/java/app/androidrik/ai/util/ToolSchemaNormalizer.kt) 中的 `googleFunctionSchema` 按 `googleSupportedKeywords` 过滤，沿 `properties`、`items` 和 `anyOf` 递归，保留参数名与 `default` 数据，补齐数组缺失的 `items`，不发送 `format` 和 `enum`。Interactions 使用独立的 `googleInteractionSchema`，剔除 `propertyNames` 和 `deprecated`。

6. **P3 提供商列表类别筛选（`db68fa6d4`，约 0.5 天）** ✅ **已落地 `7c945ea7f6`**（修正 `c0a4ff45d6`）
   - 本仓落点：`ui/pages/setting/SettingProviderPage.kt`（搜索框 + `ReorderableLazyList`，搜索时已重置拖动）；新增 `data/datastore/ProviderCategory.kt`（按本仓 `DefaultProviders.kt` 的内置 id 分类：官方/聚合/第三方，未登记为 CUSTOM；加测试防漏登记）；搜索框下加 FilterChip 行、筛选或搜索时禁用拖动、新增提供商时清空类别与搜索；补中英文及繁体字符串。

### 3. 需拍板 / 不跟

- **云沙箱工作区（`439e2fd5e`+`a8857476b`，约 2 天+）**：上游新增 E2B 协议沙箱后端（E2B、千问 AI 平台、自定义）、工作区表/DB v36、闲置暂停/删除、公网端口、API Key 加密与不跟重定向。本仓工作区是本地 PRoot + SSH 两档，需先定是否引入第三方云沙箱产品线（涉及外部账号/计费/密钥托管与 [workspace] 后端抽象扩展），本轮不自动跟；若要做建议单独立项并复用上游 `workspace/sandbox/` 设计。
- **快速模型自动审批（`4da52bd79`，约 1.5 天+）**：默认全局开启，自动放行需审批的工具调用；把工具参数与对话摘要发给快速模型（隐私外发），且有提示注入/误放行风险（上游用来源标注、去工具输出、仅明确 ALLOW、超时/失败转手动兜底）。本仓已有权限三档（`SessionPermissionMode`）与 `ShellCommandApproval` 只读命令自动放行，是否再引入“模型审模型”需产品/安全拍板。
- **新希望提供商（`051cadede`）**：商业推荐位（含推广链接）且本仓当前无推荐提供商列表，不跟。

### 4. 已有等价

- **skill-creator 远端规避（`4768fe365`）**：本仓 `builtin_skills/skill-creator/SKILL.md` 早已区分本地 PRoot（`/skills` 可写）与 SSH（`save_skill`/`install_skill`，远端不写），并明确无工作区时输出 SKILL.md，覆盖上游意图。

### 5. issue #2496–#2505

| issue | 状态 | 判决 |
|---|---|---|
| `#2496` 备份无法备份工作区文件 | open | 观察（本仓不适用）：本仓 `BackupArchiveWriter.kt:112` 已通过 `WorkspaceBackupHelper` 打包各工作区文件 |
| `#2497` DeepSeek Search API 图片搜索 | open | ~~观察：本仓搜索源未接~~ → **已落地销账（更正）**：本仓已于 12-26 以 `c7bbbd7661` 接入 DeepSeek 图片搜索（以文搜图、以图搜图与区域框选，`DeepSeekSearchService` / `SearchImageSheet` / `SearchImageToolUI` / 工具计费全链路），原「未接」系漏查，关闭观察 |
| `#2498` 长文本按键位置设计冲突 | open | 观察：UI 布局偏好类 |
| `#2500` 数学公式在等宽 112% 下截断 | open | 观察：本仓渲染链不同，待样本复现 |
| `#2501` 自定义提供商语音模型（OpenAI 兼容 ASR/TTS） | open | 部分已有等价 + 观察（12-31 晚复核）：TTS `OpenAI` 配置已支持自定义 `baseUrl`/`model` 走 `/audio/speech`，ASR `OpenAIRealtime` 支持自定义 `websocketUrl`/`model`；仅「统一复用聊天提供商模型作语音」未立项，不列候选 |
| `#2502` DeepSeek 旧会话切 GPT Responses 报 `input content` 数组长度错误 | closed（与 `#1723` 同族） | 观察：本仓 `ResponseAPI` 空文本/工具消息拼装已有自身处理，未复现，不列候选 |
| `#2504` 对话内嵌渲染 HTML 与网络 SVG（QuickChart） | open | 观察：本仓有 HTML/SVG 卡片与富文本渲染线（近期卡片/可视化能力库），按需再评估 |
| `#2505` 自动标题默认提示词包含对象名 | open | 观察：提示词微调，不列候选 |

### 6. 异常与方法论

- **OpenHands** 的 `origin` 仍为 `ghfast.top` 镜像，沿用临时 `remote set-url` 官方 URL + `--filter=blob:none` fetch 后立即恢复；**SillyTavern** 无 `upstream` remote，按官方 URL 直取 `staging`。其余 21 个 peer 就地 `fetch origin` 一次通过。
- **Cuplivo 锚点再次失效**（旧锚点 `de1499c214be` 非祖先，`merge-base` 为 `04979dbd`，12-29 发布 6.6.0 并再次重写基线），按新链 `59b564124b96` 重建锚点（详见 peer-verdicts 19.4）。
- **评估时本仓工作树含并行会话未提交改动**（涉及 `WorkspaceRepository`、`PreferencesStore`、`ChatService`、`ChatVM`、`ChatPage`、`CrashHandler` 等 29 个文件）；本轮仅追加评估文档与 memory，未触碰这些文件、未提交。

## 2026-12-30 同步与分批吸收（上游 `4da52bd79..d5ff9163d`）

> 范围：补记前批 `4da52bd79..fa19282c3`（3 提交）与本批 `fa19282c3..d5ff9163d`（8 提交，上游版本号升至 `3.5.0` / `3.5.1`）。本轮均已在本地分批验证并提交（未推送远端）。

### 1. 前批吸收补记（`4da52bd79..fa19282c3`）

| 上游提交 | 内容 | 判决与本仓提交 |
|---|---|---|
| `a676fe05c` | WebView 渲染进程崩溃回收与离屏页防护 | 已吸收并全仓补漏：`214b313844` |
| `e9ced3b54` + `fa19282c3` | Markdown 划选防持续重组 & 块级公式接入 BetterText 选区 | 已吸收：`ce8c690734` |

### 2. 本批逐条判决与吸收记录（`fa19282c3..d5ff9163d`）

| 上游提交 | 优先级 / 内容 | 判决与本地提交 | 本仓适配与补强要点 |
|---|---|---|---|
| `5b0ce0008` | **P0** · `fix(workspace)`：清理和删除目录不跟随软链，避免误删共享存储（`#2513`） | **已吸收**：`287145bab6` | 新增 `FileDeletion.kt`（`deleteRecursivelyNoFollow()`）并替换 `:workspace` / `:app` 全部可写目录删除；额外补齐本地独有 `SkillDirectoryScan.kt`、`GroupWorkspaceStore.kt`，加固 `WorkspaceManager.startupTempDirs()`，并将 `StorageUsageManager.deleteTree` 改走 `deleteRecursivelyNoFollow()` 修复悬空软链漏删 |
| `94a1c7f2e` | **P2** · `feat(chat)`：支持打开消息里的工作区文件链接与 `sandbox:` 图片（`#2334`、`#2434`） | **已吸收**：`58eb8cf6f4` | 新增纯 Kotlin `workspaceFilePath`（零 Android `Uri` 依赖）、`Context.openFile` 与 `WorkspaceUriHandler`（经 `exportRootfsFile` 打通 Local / SSH / Cloud Sandbox 三后端、按路径哈希分目录保留文件名防 `#2126` 碰撞、接入 Sonner 无限时长进度 toast 精确取消），移除 `BetterMarkdown.kt` 旧本地专属 `sandboxUriHandler` 避免遮蔽，扩展 `WorkspaceReminderTransformer` 主/从工作区与图片能力引导，补全三语（含 `zh-rTW`）与 `WorkspaceFilePathTest` |
| `7c4d608b1` | **P2/P3** · 云沙箱交互式终端 + 断线按键重连 + 空闲续期与重置关终端 | **已吸收**：`3daa192038` | 引入 `RemoteShell` / `SandboxShell` 与 `E2bEnvd` PTY RPC，将 `SshTerminalTransport` 升级为 `RemoteTerminalTransport`（同步更新 `AGENTS.md`）；保留 `SandboxSessions` 既有 `replaySafe` / `shorten` / `QWEN` 守卫、`E2bEnvd` token 脱敏与 `pid <= 0` 校验、`WorkspaceTerminalSessionManager` 的 `LeasedTerminalTransport` 包装，并在 `SandboxShell.reconnect()` 启用 `replaySafe = true`（不唤醒则自动唤醒重连）；三语同步更新 `workspace_sandbox_status_none` |
| `c8a5486ce` | **P3** · 创建分支可选从上次压缩检查点开始 & 无更早历史时不显示可还原说明 | **已吸收**：`b9dd2d68a6` | 针对本仓「原生 `CompressionSummary` + 导入/根 `isContextCheckpoint` + 稀疏路径」双轨结构重实现 `canForkFromCheckpoint` / `resolveForkCheckpoint`；`fromLastCheckpoint = true` 时按原生/导入检查点裁切并迁移 `CompressionSummary` 计数与 v3 指纹，`false`（选「完整对话」）时将落在前缀内的有效 `CompressionSummary` 重绑迁移到新会话保持折叠，同时在 `ChatList.kt` 为根检查点补齐 `checkpointPrefixPruned` 兜底，接入 `onForkMessage` 与 `/fork` |
| `090f23017` | 选择文字引用回复（ActionMode 拦截 `LocalClipboard` + 输入框上方 quoted block） | **不跟（本仓领先）** | 本仓已有结构化 `UIMessageAnnotation.QuotedMessage`、`BetterText` 原生 `BetterSelectionTextToolbar` 划选引用、引用角标跳转与独立测试 |
| `1b76bd44d` | 终端一直显示加载中（`#2510`，在 `WorkspaceDetailVM.init` 无条件调用 `loadWorkspace()`） | **不同构免疫** | 本仓 `WorkspaceDetailVM.init` 本就无条件调用 `loadWorkspace()`，不存在该回归 |
| `f7f429f41` / `d5ff9163d` | `chore: bump version to 3.5.0` / `3.5.1` | **不适用** | 版本号独立维护 |

## 2026-12-31 同步与 issue 复检（`d5ff9163d..80c0440ae` 2 提交 + issue `#2506–#2522`）

> **实施状态更新（2026-12-31 晚）**：本节 2 个新候选（`#2522` `2ef669ff48`、`#2517` `9773f8579d`）与 peer 侧 2 个新候选（`9171484858`、`06f9678306`）已于当日晚全部实施并本地提交（评估文档归档 `5d090d8e5c`，均未 push）。下方「本轮只评不施 / 评估时均未实施」仅为评估当时快照。另本轮 issue 复核外，已把历史台账中「标未实施但源码已落地」及 `#2497`/`#2469`/`#2492` 等一并回源码核实并销账，汇总见文首「2026-12-31 晚 台账销账总回写」。

> 范围：上游 `upstream/master` 由本地旧 ref `4da52bd79` 拉取至 **`80c0440aed5c3b706207de818f2ecb0eeb95f70d`**（2026-12-31 16:50 +0800，`versionName` 仍 `3.5.1`）。12-30 已评估并分批吸收至 `d5ff9163d`（见「2026-12-30 同步与分批吸收」），故代码增量区间取 `d5ff9163d..80c0440ae`（2 提交，无 tag 变化）。issue 扫描接 12-29 的 `#2505` 覆盖 **`#2506–#2522`**（共 17 个新 issue，含 `#2510/#2513/#2514` 等 12-30 已处理/免疫项）。评估时本仓 HEAD `cc21a7f0fe`，工作树干净。**本轮只评不施**（只 fetch 本地克隆、回写评估文档，未改源码、未提交）。

### 1. 代码提交逐条判决（2 提交）

| 提交 | 内容 | 判决 |
|---|---|---|
| `7e8ec7057` | `chore(provider)`：内置与推荐提供商 STA1N 的 API 地址、官网链接与 README 赞助链接由 `https://sta1n.ai` 统一改为 `https://cdn.sta1n.cn`（提交说明明示「已保存的 baseUrl 不会随升级更新，老用户仍走旧域名」） | **不适用**：全仓 `.kt`/`.xml` 检索无 `sta1n`，本仓未内置 STA1N 源，也无 `RECOMMENDED_PROVIDERS` 推荐位（沿用 12-29 不跟商业推荐位结论）。旁注：RP-Hub 同日 `1a51cdb` 也换该域名但额外加了旧 URL 兼容别名，值得作为内置源换域名的通用判据（见 peer-verdicts §二） |
| `80c0440ae` | `docs(readme)`：MIYU's AI 赞助位改为顶部横幅 | **不适用**：赞助位/文档排版调整 |

### 2. issue `#2506–#2522` 判决

| issue | 状态 | 判决与依据 |
|---|---|---|
| `#2506` 离线端侧 ASR（TinyASR） | open | 观察（语音模块自研）：本仓 speech 模块自研 ASR/TTS 链，端侧小模型离线 ASR 未立项，不主动跟 |
| `#2507` 选中部分文字提问（引用提问） | closed | **已有等价**：本仓已有结构化引用 `UIMessageAnnotation.QuotedMessage`、`pendingQuote` 与划选引用 `onQuoteSelection`（见 [ChatPage.kt](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatPage.kt)），上游 3.5.x 对应功能已于此前实现并关单 |
| `#2508` 世界书 Sticky（关键词触发后保持 N 轮） | open | **已有等价**：本仓世界书条目已有 `sticky: Int = 0`（[Assistant.kt:868](../../app/src/main/java/app/androidrik/rikkahub/data/model/Assistant.kt)），由 `WorldBookTiming` 维护保持条数，`elapsed <= sticky` 内无须再次命中关键词且不扩大 `scanDepth`，另有 `cooldown` 冷却 |
| `#2509` 长按选中已完成回复后滚动聊天列表卡顿 | open | 观察（本仓 12-30 已吸收同域修复）：本仓 12-30 已吸收 `e9ced3b54`+`fa19282c3` Markdown 划选防持续重组与 BetterText 块级选区（本仓提交 `ce8c690734`）；上游此 issue 是否被同一修复覆盖待上游后续修复对照，本仓建议真机做一次「长按选区滚动多段落含表格回复」验证，不单列候选 |
| `#2510` 3.5.0 SSH 工作区终端停在「正在加载工作区…」 | closed | **不同构免疫**（同 12-30 `1b76bd44d`）：本仓 `WorkspaceDetailVM.init` 无条件调用 `loadWorkspace()`，不存在该回归 |
| `#2511` 从会话底部向上翻阅卡顿（历史会话首次 / 流式每次） | open | 观察：报告未选中文字，首次卡顿与流式期间每次卡顿未给火焰图；本仓 `ChatList` 采用显式「加载更早」按钮 + 稳定 key，不与上游自动补页完全同构。记判据：长列表上翻卡顿需先分离首帧布局/图片解码与流式重组，凭本仓真机帧耗再议 |
| `#2512` 日历工具补修改/删除/周期事件（`calendar_update`/`calendar_delete`） | open | 观察：本仓已有 `Calendar` 本地工具（查询/创建），补按事件 id 修改/删除属小功能扩展；删除需预览与审批。未拍板不立项，记需求信号 |
| `#2513` 开机批量删除 `/sdcard` 目录（7657 条删除事件） | closed | **已闭环（12-30 P0）**：上游根因为目录清理跟随软链误删共享存储（`5b0ce0008`），本仓已于 12-30 吸收为 `287145bab6`（`FileDeletion.deleteRecursivelyNoFollow()` + 本地 Skill/群工作区/存储用量删除补漏） |
| `#2514` 3.5.0 本地工作区终端打不开（一直加载） | closed | **不同构免疫**：同 `#2510`/`1b76bd44d`（12-30 已核实本仓 init 路径无条件加载） |
| `#2515` MCP 服务器支持手动自定义图标 | open | 观察：上游维护者此前拒绝自动抓 favicon（`#1973` closed），本 issue 仅求手动图标；属 UI 个性化小特性，未立项 |
| `#2516` 工作区可用但无法通过 UI 打开（一直「正在打开工作区」） | open | 观察（同终端打开链）：与 `#2510`/`#2514` 同属工作区终端入口打开态；本仓打开链与上游 3.5.0 不同构，保留观察不列候选 |
| `#2517` 希望为长文件按需读取功能添加开关 | open | ✅ **已落地 `9773f8579d`**（原判决：P3 新候选 1，见 §3.2）：新增 `Settings.documentOnDemandRead`（默认开），关闭时不注册 `read_document` 并直接内联全文 |
| `#2518` `ask_user` 表单输入框长按/选词唤起工具栏崩溃 | open | **不同构免疫 + 反向印证不跟 `090f23017` 正确**：崩溃栈 `IllegalArgumentException: Extracting native reference is only supported from androidx.compose.ui.platform.AndroidClipboard instances` 源于把自定义 `Clipboard` 包装塞进 `LocalClipboard`（上游 `090f23017` ActionMode 拦截路径即此写法，本仓 12-30 判「不跟」）。本仓生产源码无 `LocalClipboard provides`、无自定义 `Clipboard` 实现类，`ask_user` 表单走原生文本输入，不触发该崩溃。2027-01-01 补记：证据、7 项 JVM 测试及真机未验证边界见 [Q3 上游询问栏长按崩溃排查](../troubleshooting/q03-upstream-ask-user-clipboard-crash.md)。 |
| `#2519` MCP Custom Timeout（自定义 MCP 超时） | open | ✅ **已落地 `085226dfb4`**（12-31 晚）：新增 `McpCommonOptions.timeoutSeconds`（默认 120s，范围 10–3600s，兼容旧配置），替换原硬编码 `120.seconds` 与 `mcpTimeoutMillis = 180_000L`；外层兜底为请求超时 +60s（默认仍 180s），折叠桥 `mcp_tool_call` 与群聊 MCP 同步生效，编辑弹窗与 JSON 导入均支持，附 `McpToolTimeoutTest` |
| `#2520` 「做梦」功能单独指定模型 | closed | **已有等价**：本仓记忆整理已有独立模型设置 `memoryConsolidationModelId`（[Settings.kt:115](../../app/src/main/java/app/androidrik/rikkahub/data/datastore/Settings.kt)，key `memory_consolidation_model`），与对话主模型解耦 |
| `#2521` SSH 工作区 `sudo` 密码安全输入（一次性弹窗 `sudo -S` / 环境变量） | open | 观察（安全方向判据，需拍板才立项）：痛点真实——密码写进 shell 命令会进入对话历史与模型请求。本仓 SSH shell 工具支持密码经 stdin 传入的基础设施未接交互弹窗；建议记安全判据：凭据不拼进 `command`、不落对话与上下文，优先环境变量/交互式 stdin 通道。是否立项需拍板 |
| `#2522` Keep current message after editing（编辑历史消息保留当前已输入内容） | open | ✅ **已落地 `2ef669ff48`**（原判决：P2 新候选 1，见 §3.1）：`previousDraft` 快照恢复，退出/提交编辑不再覆盖原草稿 |

### 3. 本轮新候选（均来自 issue 反馈核对；2 项均已于 12-31 晚实施落地，见本节顶部实施状态更新）

#### 3.1 P2 编辑历史消息保留并恢复原未发送草稿（`#2522`）

- **本仓同构证据**（精确到当前 HEAD `cc21a7f0fe`）：
  1. [ChatPage.kt:1921-1924](../../app/src/main/java/app/androidrik/rikkahub/ui/pages/chat/ChatPage.kt) `onEdit` 直接执行 `inputState.editingMessage = it.id; inputState.setContents(it.parts)`，`onEditSegment`（:1927）同理。
  2. [ChatInputState.kt:121-135](../../app/src/main/java/app/androidrik/rikkahub/ui/hooks/ChatInputState.kt) `setContents` 调 `setMessageText(text)` 把输入框文本直接替换为被编辑消息正文，原输入框中未发送的文本/附件/引用在内存态被覆盖。
  3. 持久化层二次放大：`toDraft()`（`ChatInputState.kt:226-250`）把 `textContent.text` 写进 `ChatDraft.text`（此时已是被编辑消息正文），`ChatPage.kt:431-433` 的 `snapshotFlow { inputState.toDraft() }` 触发 `ChatVM.onInputDraftChanged` → `chatDraftStore.save`（`ChatVM.kt:385-389`），把被编辑消息正文**写入 `chat_drafts.json` 覆盖原草稿**。
  4. `exitEditingMode()`（`ChatInputState.kt:80-84`）只清编辑元数据（`clearEditingFields`），**保留 `textContent` 里被编辑的文本**，既不恢复原草稿，也不把编辑内容与普通草稿分开。
- **修法建议（约 0.5 天）**：
  - 在 `EditingDraftState` 增加 `previousDraft: ChatDraft? = null`（可空默认 null 向后兼容，注意避免嵌套 `editing` 自引用——保存前把 `previousDraft.copy(editing = null)` 快照存进去），或仅在 `ChatInputState` 内存暂存 + `toDraft` 中写入该字段。
  - 从非编辑态首次进入编辑态（`editingMessage == null` → 非 null）时快照原草稿存入 `editing.previousDraft`；连续切换编辑目标（`editingMessage` 从 A 换到 B）保留最初 `previousDraft` 不覆盖。
  - 取消编辑（`exitEditingMode` / 编辑目标被删除走 `reconcileDeletedEditingTarget`）恢复 `previousDraft` 并清空 `editing`；编辑提交（`ChatVM.kt:376` 附近成功后走清空分支）按产品口径清空编辑态文本并恢复原未发送草稿（推荐恢复原草稿，与「编辑一条、下一条接着写」心智一致，或产品拍板清空）。恢复时 `snapshotFlow` 自然触发一次 `onInputDraftChanged` 把持久化草稿写回正确值。
  - 单测：`ChatInputState` 进入编辑覆盖→退出恢复原草稿；连续切换两条编辑目标不覆盖首次快照；草稿 JSON 序列化/反序列化（旧数据无 `previousDraft` 兼容）；`ChatVM` 提交编辑后不残留原草稿污染。

#### 3.2 P3 长文件按需读取增加开关（`#2517`）

- **本仓落点**：`DocumentAsPromptTransformer.kt:81` `previewOnly = canReadMore && text.length > MAX_INLINE_DOCUMENT_CHARS`（`DocumentTools.kt:24` 常量 `20_000`），`canReadMore` 由 `TransformerContext.canReadDocuments` 决定。目前一旦开启按需读取能力，长文档**无开关强制只发预览**。
- **修法建议（约 0.5 天）**：新增全局开关（如 `Settings.documentOnDemandRead: Boolean = true`，走 `SettingsPreferencesCodec` + `BackupContentFilter` 标准三件套，默认 `true` 保持现有行为），置于模型/上下文或文件设置页；开关关闭时 `canReadDocuments = false`（不注册 `read_document` 工具且 `DocumentAsPromptTransformer` 全量注入，走原有截断上限），`TransformerContext` 实参与预览同步透传。补 codec 往返测试与 transformer 开关两态测试。
- **上游侧动向观察**：上游截至 `80c0440ae` 尚未实现该开关（issue 仍 open），属本仓可先行补齐的反馈项。

### 4. 已有等价与免疫汇总（本轮不新增候选的部分）

- 已有等价：`#2508` 世界书 sticky（`Assistant.kt:868` + `WorldBookTiming`）；`#2507` 划选/引用提问（`QuotedMessage` + `onQuoteSelection`）；`#2520` 整理模型独立（`memoryConsolidationModelId`）。
- 已闭环：`#2513` 软链误删共享存储（12-30 P0 `287145bab6`）。
- 不同构免疫：`#2518` 自定义 `LocalClipboard` 崩溃（本仓未引入上游 `090f23017` 的 `LocalClipboard` 包装，原生输入框不受影响）；`#2510`/`#2514` 终端停在加载中（`WorkspaceDetailVM.init` 无条件 `loadWorkspace()`）。
- STA1N 换域名（代码提交 `7e8ec7057`、peer RP-Hub `1a51cdb`）：本仓无 STA1N 源，均不适用。

### 5. 异常与同步方法说明

- 上游 `rikkahub` 克隆 `upstream` remote 为 `git@github.com:rikkahub/rikkahub.git`，本轮 `git -c http.proxy= fetch upstream master` 一次通过，`refs/remotes/upstream/master` 从 `4da52bd79` 推进到 `80c0440ae`。12-30 专项同步时该本地 remote-tracking ref 未推进，已在文档头部把口径补齐（12-30 评估吸收到 `d5ff9163d` 的事实不变）。
- peer 24 个克隆就地 fetch（仅更新远端跟踪引用，不 checkout、不动任何克隆本地分支与工作树）：BiliPai 直连报 `schannel: SSL/TLS connection failed`，改用 `https://gh-proxy.com/https://github.com/jay3-yy/BiliPai.git` + 显式 refspec 拉取成功（未改 origin 配置）；OpenHands 直接用官方 URL + 显式 refspec 更新 `refs/remotes/origin/main`，**无需再临时改 `origin` URL**（origin 保持 `ghfast.top` 原配置）；SillyTavern 直取官方 `staging` 写入 `refs/remotes/upstream/staging`。
- Eta 旧锚点 `28c4cdd5a7f1` 非新 tip 祖先（分支历史重排，`merge-base` 为 `ff71595cbd8e`），本轮按重排后 `ff71595cbd8e..origin/main` 区间评估增量并重建锚点（见 peer-verdicts 20.4）。Cuplivo 本轮 `59b564124b` 为 `8a46981b53` 祖先，未再发生历史重写。

## 关联

[peer-apps-benchmark.md](../research/peer-apps-benchmark.md)（A1 前台服务取舍/落地顺序基准）、[handoff-2026-09-04.md](handoff-2026-09-04.md)、[design-partial-failure-draft.md](../design/completed/design-partial-failure-draft.md)
