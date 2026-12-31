# docs —— 文档索引

本目录按**用途 + 生命周期**分层：

- **功能与使用文档**：[`features/`](features/README.md)（功能与上游差异）、[`guides/`](guides/README.md)（下载安装与构建）、[`acknowledgements/`](acknowledgements/README.md)（致谢）、[`troubleshooting/`](troubleshooting/README.md)（排查 Q/A）。
- **设计类文档**：[`design/`](design/) —— `in-progress/`（有明确未完条目的进行中稿）→ `drafts/`（规划/待评审/评估/部分完成待收口与留档稿）→ `completed/`（本稿范围已落地归档）；实施与验收证据在 `design/verification/`。
- **规划、交接与上游同步**：[`planning/`](planning/)（roadmap、开发交接文档、上游吸收评估记录）。
- **调研、审计与复盘**：[`research/`](research/)（竞品 benchmark 与判决、第三方项目借鉴评估、bug 审计、端点实测与历史复盘）。
- **其他固定目录**：[`references/`](references/)（上游管线说明与同类应用评估原文）、[`releases/`](releases/)（发布说明存档）、[`samples/`](samples/)（可运行示例）、`img/` / `sponsors/`（图片与赞助素材）。

> **2026-12-31 目录整理说明**：本次整理把原先散在 `docs/` 根目录的 12 篇规划/调研类文档归入 `planning/` 与 `research/`，把 `docs/design/` 根下散落的 7 篇稿子按确认状态归入归档档，将带空格的 `references/other projects/` 改名为 `references/other-projects/`，并按各稿头部状态行与验收记录对 `drafts/`、`in-progress/` 做了一轮重归档。所有移动均通过 `git mv` 完成，文中相对链接已同步改写。

## ⚠️ 阅读约定

- 本仓由私有开发仓的成果重建：**提交短哈希已重映射**为本仓历史里的对应提交；映射不上说明该提交未随本仓发布。
- `changelog/`（逐日落地日志）与 `docs/references/turbo-*`（内部审计）**是「删掉」而不是「没来过」**：两者都曾随本仓提交，
  `changelog/` 于 **2026-12-05 `c588a888d5`**（`docs: refresh project records and remove changelog`）整目录移除，
  `turbo-*` 于 **2026-10-11 `cbc6ef75a2`**（`docs: 只保留设计类文档…`）移除。内容完整留在 git 历史里，按需取：
  `git show c588a888d5^:docs/changelog/2026-11.md`、`git show cbc6ef75a2^:docs/references/turbo-bugs-audit.md`。
  因此文中这两类引用按「历史索引」读，**当前工作树没有对应文件是预期状态——不是待修的死链，也不要再写成「未随本仓发布」**。
  逐日口径的替代真相源 = `design/` 各稿状态行 + `design/verification/`。
- 形如 `<work>` / `<device>` / `<tmp>` 的尖括号串是路径与设备信息的占位符。
- 引用**上游**的内容（issue/PR 编号、上游 commit 哈希）可直接在 [`rikkahub/rikkahub`](https://github.com/rikkahub/rikkahub) 查看。
- 涉及**发布**的段落（`v1.0.x` / `Latest` / tag / versionCode 递增 / `gh release` 流程）属**私有开发仓时期的历史记录**；
  本仓现行发布约定见 [`guides/download-install.md`](guides/download-install.md)（根 README 只保留简短版本指引）：**自 `1.0.28-beta.7` 起随 release 提供 arm64-v8a APK 资产**（tag 触发的
  CI 发版流水线自 `beta.14` 起启用），签名为自签测试密钥、换密钥需卸载重装；
  各版发布说明原文存档在 [`releases/`](releases/)。

## 功能、指南与致谢

| 目录 | 内容 |
|---|---|
| [`features/`](features/README.md) | 功能与上游差异：定制功能明细、继承上游清单、与上游的关系、未在设备上验证 |
| [`guides/`](guides/README.md) | 版本状态与下载安装、构建指南、原生库说明 |
| [`acknowledgements/`](acknowledgements/README.md) | 致谢与借鉴明细（根 README 仅列项目与链接） |
| [`troubleshooting/`](troubleshooting/README.md) | 排查 Q/A：每个已知问题独立成篇 |

## samples/ —— 可运行示例

- [外置语言包](samples/language-packs/README.md)（[English](samples/language-packs/README.en.md)）：日语基础包、同 ID 增量补丁、目录结构、字段说明与打包导入步骤。
- [JSON 规则插件](samples/plugin-rules/README.md) / [JS 插件](samples/js-plugins/README.md)。

## design/ —— 设计类文档

> **分档口径（2026-12-31 复核）**：`in-progress/`（11 篇）保留有明确未实施/暂缓/实弹挂账主线条目的稿；`drafts/`（27 篇）是规划、待评审、评估、部分完成待收口与留档稿；`completed/`（直属 130 篇 + 专题目录 `deepseek-tools-api-adapt/`）收录**本稿声明的实施范围已全部落地**的稿子（部分稿的后续扩展属于后续独立批次或留作扩展，已在条目注记中说明）。
> 目录归属只反映整理时点口径，**每篇头部状态行仍是该稿状态的真相源**；验证与验收记录统一见 [`design/verification/`](design/verification/)（85 篇 Markdown 记录，另有 5 份 longtext JSON 汇总附件）。

### design/in-progress/（进行中，11 篇）

| 文档 | 当前状态与未完项 |
|---|---|
| [`design-agent-task-runtime.md`](design/in-progress/design-agent-task-runtime.md) | P0/P0.5/P1a/P1b/P3/P4a/P4b 已落地；**P2 嵌套派发待启动**（同时接管 design-subagent-context Phase 3） |
| [`design-context-boundaries-and-overflow-recovery.md`](design/in-progress/design-context-boundaries-and-overflow-recovery.md) | 阶段一/二均已实现（`470253ee4e`、`e8b9a1fed5`）；仅剩真机超窗实弹验证（台账 §三 #19/#20） |
| [`design-context-purification.md`](design/in-progress/design-context-purification.md) | rev8：P0 dry-run 已随 `1.0.28-beta.12` 发布（观察期中）；P1 暂缓（结构性） |
| [`design-conversation-lazy-load.md`](design/in-progress/design-conversation-lazy-load.md) | 阶段 1–11 已全部实施；待决问题 1（窗口预算）/4（触底加载形态）未决（稿内注明保留 in-progress） |
| [`design-media-provider-expansion.md`](design/in-progress/design-media-provider-expansion.md) | 阶段 0–3a/3b 已落地；**阶段 3c（厂商直连）暂缓**（原稿未入旧索引，本次补录） |
| [`design-memory-consolidation-trigger.md`](design/in-progress/design-memory-consolidation-trigger.md) | rev4：P0+P1+cron 已落地；子代理执行仍缓做 |
| [`design-memory-recycle-bin.md`](design/in-progress/design-memory-recycle-bin.md) | 阶段 1/2/4 已落地（`1a910c620`）；**阶段 3 过期 sweep 未实现** |
| [`design-multi-pass-compression.md`](design/in-progress/design-multi-pass-compression.md) | 二期主线（滚动摘要/精炼遍/token 分块）已落地；第 3 步语义分段暂缓、containment 阈值待真机标定 |
| [`design-storage-management.md`](design/in-progress/design-storage-management.md) | Phase 1+2 已实现并真机验证；**Phase 3 仅部分落地** |
| [`design-subagent-context.md`](design/in-progress/design-subagent-context.md) | Phase 1+2 已落地；Phase 3+ 由 agent-task-runtime P2 接续；并行上限/预算耗尽真机验证有缺口 |
| [`design-unified-media-generation.md`](design/in-progress/design-unified-media-generation.md) | 统一入口/模型目录/按任务授权/定时模板与 M1–M3 已落地；厂商按请求 ID 对账实弹与 Google 真 Key 实弹挂账 |

### design/drafts/（规划 / 待收口 / 留档，27 篇）

> **状态提醒**：本目录**不全是「未实施」**——多数稿子已有部分或主体代码落地，但因本稿内仍有待验收/未收口/待拍板边界或属留档评估而保留在此；上线状态以各稿头部状态行为准。

| 文档 | 内容与未归档原因 |
|---|---|
| [`design-backup-overhaul-local-snapshot-lan-sync.md`](design/drafts/design-backup-overhaul-local-snapshot-lan-sync.md) | 增量备份保留 + 局域网双向对称同步 + 本地自动备份：一期/二期主体已落地验证；**跨 Wi-Fi 切换与 Android 17 权限分支仍待验收** |
| [`design-companion-next-steps.md`](design/drafts/design-companion-next-steps.md) | 主动消息 / 群聊 / 可视记忆**后续扩展总规划入口**（汇总扩展、依赖与验收目标，跟踪未完成项） |
| [`design-deepseek-deferred-tool-loading.md`](design/drafts/design-deepseek-deferred-tool-loading.md) | DeepSeek 延迟加载工具（已实现 `559e1a1e16`）；**真机协议验收 9 例 6 过 3 败，未收口** |
| [`design-deepseek-export-import.md`](design/drafts/design-deepseek-export-import.md) | DeepSeek 官方导出包导入（已实现，编译+单测通过）；**待真机全量导入验证** |
| [`design-deepseek-image-search-2026-12-26.md`](design/completed/design-deepseek-image-search-2026-12-26.md) | DeepSeek Search API 图片搜索完整适配设计（2026-12-26 自 `design/` 根归入；**设计已确认，待实施**） |
| [`design-dshgo-kotlin-migration-assessment.md`](design/drafts/design-dshgo-kotlin-migration-assessment.md) | dsh-go → Kotlin 迁移评估（**评估稿，未立项**） |
| [`design-file-conversation-link.md`](design/drafts/design-file-conversation-link.md) | 文件管理页显示所属会话并跳转（Phase A+B 已实施并真机验证；**多会话 Sheet 分支无多引用数据未真机验**） |
| [`design-group-chat-g06-linux-integration-preparation.md`](design/drafts/design-group-chat-g06-linux-integration-preparation.md) | G06 本地 Linux 正式接入实施准备稿（后续正式实现与验收见 [`design-group-chat-g06-linux.md`](design/completed/design-group-chat-g06-linux.md)） |
| [`design-history-tools-and-delta-emit.md`](design/drafts/design-history-tools-and-delta-emit.md) | `history_search/read` 历史查回工具 + GenerationHandler 增量 emit（**草案待批准，暂不实现**） |
| [`design-interactive-cards-and-selection-quote-2026-12-26.md`](design/drafts/design-interactive-cards-and-selection-quote-2026-12-26.md) | 划选引用、统一交互式卡片与可视化引导：包 1–5 全部实施完成；v3 增补 C0–C3 已接入演练，**普通版本默认切换尚未放开** |
| [`design-manual-compress-background.md`](design/drafts/design-manual-compress-background.md) | 手动压缩后台化（已批准并实施 2026-11-25；未附独立真机终验记录，保留待收口） |
| [`design-minechat-round2-adoption.md`](design/drafts/design-minechat-round2-adoption.md) | MineChat 第二轮借鉴吸收改进计划（**draft，待实施**） |
| [`design-native-16kb-alignment.md`](design/drafts/design-native-16kb-alignment.md) | 原生库 16 KB 页对齐（P1–P3 曾实施；原生 TikZ 链于包 5 移除后范围收窄，**arm64 16 KB 终验待完成**） |
| [`design-nav-stats.md`](design/drafts/design-nav-stats.md) | 导航统计 P0-4 埋点（M1 已提交、R8 keepnames 修复已重验通过；头部状态行仍写「待提交」未回填） |
| [`design-phoneuse-target-mode.md`](design/drafts/design-phoneuse-target-mode.md) | Phone Use 操作目标三态选项（已实施 `2026-11-23`；**待真机验证**） |
| [`design-proactive-memory-extension-preparation.md`](design/drafts/design-proactive-memory-extension-preparation.md) | 主动消息与可视化记忆扩展：实施准备（P01/P02/M01 已在后续稿落地；**P05 群主动跟进等仍未实现**） |
| [`design-saltui-spike.md`](design/drafts/design-saltui-spike.md) | SaltUI 3.0.0 隔离 Spike（Debug 对照页与首轮验证完成；**未拍板引入生产**） |
| [`design-session-permission-modes.md`](design/drafts/design-session-permission-modes.md) | 会话级权限三档（plan / guarded / full）（**待评审**初稿） |
| [`design-skins-batch2-engineering-ios.md`](design/drafts/design-skins-batch2-engineering-ios.md) | 皮肤第二批：工程感 / iOS 风（M1–M3 已实施；**M4 真机验收中**） |
| [`design-skins-batch3-premium-dark.md`](design/drafts/design-skins-batch3-premium-dark.md) | 皮肤第三批：浅蓝 / Premium Blue（M1–M3 已接入；**M4 待验收**） |
| [`design-tavern-regex-parity.md`](design/drafts/design-tavern-regex-parity.md) | ST 正则语义对齐实施计划（P0–P3 与导入导出已提交；**系统文件选择器全流程待人工验证**） |
| [`design-thinking-guard-rewrite-fix.md`](design/drafts/design-thinking-guard-rewrite-fix.md) | 思考退化护栏：续写判据重修（**占位草稿，未展开未动代码**） |
| [`design-tikz-html-svg-parity-evaluation-2026-12-27.md`](design/drafts/design-tikz-html-svg-parity-evaluation-2026-12-27.md) | TikZ → HTML/SVG 替代与补全能力全量扩展评估（0+1+2+3 级；已确认混合复用方案，**分批实施中**） |
| [`design-tool-output-budget.md`](design/drafts/design-tool-output-budget.md) | 工具输出预算与降级（阶段 1 与阶段 2/3 **主体**已落地，尾项见稿内状态行） |
| [`design-ui-round4-chat-ia-visual-polish.md`](design/drafts/design-ui-round4-chat-ia-visual-polish.md) | UI 第四轮改造：Batch **A–C 已实施；D 与旧生图 Stage 0 正在收口** |
| [`design-workspace-external-directories.md`](design/drafts/design-workspace-external-directories.md) | 工作区访问外部指定目录（SAF/快照**重方案未实施留档**；需求已由上游轻量 `/storage` bind 挂载方案落地） |
| [`plan-enhanced-markdown-batch6-2026-12-29.md`](design/drafts/plan-enhanced-markdown-batch6-2026-12-29.md) | 增强 Markdown 第六批（**已实施核心功能**，具体范围与差异见[第六批验收](design/verification/markdown-second-round-batch6-2026-12-30.md)） |
| [`plan-tikz-html-svg-parity-2026-12-27.md`](design/drafts/plan-tikz-html-svg-parity-2026-12-27.md) | TikZ 重绘扩展实施计划（第一、二批代码及真机隔离验证已完成；**真实 AI 重绘端到端抽测待验**及后续批次） |

### design/completed/（本稿范围已落地归档，直属 130 篇 + 1 套专题目录）

> 均已实施本稿范围并留有实施记录/测试或验收证据；各条链接显示名取自稿件标题，细节以各稿头部状态行为准。

**群聊 / 主动消息 / IM 模式（15 篇）**
- [多助手群聊首版](design/completed/design-group-chat.md)
- [G02 生成参数补齐与 G04 多成员点名](design/completed/design-group-chat-g02-g04.md)
- [G05 群公开记忆与 G06 首批群工具](design/completed/design-group-chat-g05-g06.md)　（本批 G05+内置工具完成；MCP/技能/工作区见后续各篇）
- [G06：可安装的本地 Linux / Python 群工具](design/completed/design-group-chat-g06-linux.md)　（正式接入已验收；后续联网/多文件扩展见稿尾）
- [G06 手机本地 Linux/Python 原型](design/completed/design-group-chat-g06-local-linux-prototype.md)
- [G06 MCP 按工具授权](design/completed/design-group-chat-g06-mcp.md)
- [G06 隔离群 Shell](design/completed/design-group-chat-g06-shell.md)
- [G06 群技能](design/completed/design-group-chat-g06-skills.md)
- [G06 独立群文件工作区](design/completed/design-group-chat-g06-workspace.md)
- [G07 有界轮询与主持人发言策略](design/completed/design-group-chat-g07.md)　（本批范围已验收；受控自由发言留后续批次）
- [群聊下一阶段：G01–G03 实施记录与规划](design/completed/design-group-chat-next-phase.md)
- [IM 模式首页与现行模式共存设计方案（阶段 1 + 阶段 2）](design/completed/design-im-mode-coexistence.md)
- [可视记忆与主动跟进：首批闭环](design/completed/design-memory-follow-up-loop.md)　（首批闭环已验收；自主候选/重复/群内跟进属后续设计）
- [记忆星图：第二批可切换视图](design/completed/design-memory-star-map.md)
- [主动跟进与记忆证据：P01 / P02 / M01](design/completed/design-proactive-memory-extension.md)

**ChatService 与架构重构（7 篇）**
- [ChatService 下一轮职责划分 · P15–P21](design/completed/design-chatservice-business-boundaries-2026-12-16.md)
- [ChatService 生成主流程与定时记忆审批 · P27–P31](design/completed/design-chatservice-generation-scheduled-memory-2026-12-17.md)
- [ChatService 职责划分架构重构实施规划稿（第四轮](design/completed/design-chatservice-responsibility-refactoring-2026-12-13.md)
- [ChatService 会话生命周期、停止恢复与依赖收敛](design/completed/design-chatservice-session-stop-2026-12-17.md)
- [聊天与设置架构整理规划稿 · 2026-12-13](design/completed/design-longfile-architecture-2026-12-13.md)
- [超长文件拆分重构台账（分析稿）](design/completed/design-longfile-split-refactoring.md)
- [定时记忆证据写入的跨轮隔离与终态保护 · P32–P33](design/completed/design-scheduled-memory-evidence-isolation-2026-12-17.md)

**增强 Markdown / 卡片 / 长文本（14 篇）**
- [长文 P0：固定样本与设备基线](design/completed/longtext-p0-baseline.md)
- [长文 P2：显示文档与 BetterText 区块接口](design/completed/longtext-p2-display-document.md)
- [长文 P3：静态消息内部懒加载](design/completed/longtext-p3-static-lazy.md)
- [长文 P4：流式增量显示](design/completed/longtext-p4-streaming.md)
- [长文 P5：超大原子块与可选分段编辑](design/completed/longtext-p5-large-atoms.md)
- [增强型 Markdown 与原生可视化体系 · 第一批实施规划](design/completed/plan-enhanced-markdown-batch1-2026-12-29.md)
- [增强型 Markdown 与原生可视化 · 第十批流向、层级和关系](design/completed/plan-enhanced-markdown-batch10-2026-12-30.md)
- [增强型 Markdown 与原生可视化体系 · 第二批实施规划](design/completed/plan-enhanced-markdown-batch2-2026-12-29.md)
- [增强型 Markdown 第三批 · 数据可视化](design/completed/plan-enhanced-markdown-batch3-2026-12-29.md)
- [增强型 Markdown 与原生可视化体系 · 第四批实施规划](design/completed/plan-enhanced-markdown-batch4-2026-12-29.md)
- [增强型 Markdown 与原生可视化体系 · 第五批实施规划](design/completed/plan-enhanced-markdown-batch5-2026-12-29.md)
- [增强型 Markdown 与原生可视化体系 · 第七批实施规划](design/completed/plan-enhanced-markdown-batch7-2026-12-30.md)
- [增强型 Markdown 与原生可视化体系 · 第八批实施规划](design/completed/plan-enhanced-markdown-batch8-2026-12-30.md)
- [增强型 Markdown 与原生可视化 · 第九批统计图和评分](design/completed/plan-enhanced-markdown-batch9-2026-12-30.md)

**会话 / 消息 / 分支（11 篇）**
- [ask_user 待答期间的新消息与队列滞留（设计稿）](design/completed/design-ask-user-interrupt.md)
- [会话批量迁移到指定助手（设计稿）](design/completed/design-conversation-batch-assistant-migration.md)　（已实现 `19317bcd74`，单测覆盖）
- [对话导入导出（自家格式往返）设计稿](design/completed/design-conversation-import-export.md)
- [会话列表「自定义顺序」设计稿（上游 #1995 的延伸）](design/completed/design-conversation-manual-order.md)
- [设计：会话树形分支（线性主干 + 节点内候选 → 真树）](design/completed/design-conversation-tree-branching.md)
- [收藏管理改造（设计稿）](design/completed/design-favorite-management.md)
- [设计：生成失败时保留半截回复为可见草稿（#1812 对策）](design/completed/design-partial-failure-draft.md)
- [重生成语义：scope 可选 + 撤销（设计稿）](design/completed/design-regenerate-scope.md)
- [侧边文件栏内联文件管理（设计稿）](design/completed/design-side-file-panel.md)
- [翻译历史：翻译页的「最近 100 条」](design/completed/design-translation-history.md)
- [整轮折叠（思考 + 执行过程收进一个可展开块）](design/completed/design-whole-turn-folding.md)

**记忆（11 篇）**
- [助手级双记忆模式](design/completed/design-assistant-memory-modes.md)
- [记忆 V3：做梦（整理）框架](design/completed/design-memory-consolidation.md)
- [记忆纪律与渐进披露（V1 / V2 均已落地）](design/completed/design-memory-discipline.md)
- [记忆注入的分层与位置设计（L0–L3）](design/completed/design-memory-injection-tiering.md)
- [记忆的三种类型：画像 / 话题 / 事务（设计稿）](design/completed/design-memory-kinds.md)
- [记忆卡片拖拽排序（仅显示顺序）](design/completed/design-memory-manual-order.md)
- [记忆取回与整理补全（检索动作 / 存量历史 / 建议应用）](design/completed/design-memory-retrieval-and-consolidation.md)
- [D：记忆检索回归集与主题组织](design/completed/design-memory-retrieval-evaluation.md)
- [记忆注入打分校准 + 预算截断（设计稿）](design/completed/design-memory-scoring.md)
- [定时任务随机触发 + 主动消息记忆同步](design/completed/design-scheduled-random-trigger-and-memory-sync.md)
- [共享记忆库](design/completed/design-selective-memory-sharing.md)

**压缩 / 上下文 / 脱敏（5 篇）**
- [自动压缩（harness 式）设计与评估](design/completed/design-auto-compaction.md)
- [压缩参数可配置化 + 压缩配置档（设计稿）](design/completed/design-compress-presets.md)
- [压缩前范围预览确认 + 压缩记录计数展示（#2294 立项方案）](design/completed/design-compression-confirm.md)
- [脱敏管线：压缩侧密钥再脱敏 + 导出侧内容脱敏](design/completed/design-redaction-pipeline.md)　（定稿已实施；真机实弹挂账见稿尾）
- [工具循环上下文闸 + MediaEncodingCache（设计稿，批次 1）](design/completed/design-tool-context-gate.md)

**备份 / 存储 / 数据导入导出（10 篇）**
- [原版 RikkaHub 备份导入兼容（只读兼容）](design/completed/design-backup-legacy-import.md)
- [备份 Manifest v2 + 恢复校验/预览 + A 档安全备份（设计稿，批次 3）](design/completed/design-backup-manifest-and-safety.md)
- [设计：B 档备份恢复 —— staged 换库 + 启动应用 + 失败回滚](design/completed/design-backup-staged-restore.md)
- [工作区文件备份（B 方案）设计稿](design/completed/design-backup-workspace-files.md)
- [角色卡内嵌世界书（character_book）导入 — 设计稿](design/completed/design-card-lorebook-import.md)
- [设计：数据库降级重建 —— 启动期隔离旧库 + 全新起库 + 升级回归可恢复](design/completed/design-db-downgrade-rebuild.md)
- [导出文件留存与「真落地」设计稿](design/completed/design-export-retention.md)
- [增量备份设计稿：文件区内容寻址 + DB 分层增量](design/completed/design-incremental-backup.md)
- [媒体素材远端存储](design/completed/design-media-upload.md)
- [只读挂载快照 ReadOnlyMountSnapshots（设计稿，批次 2）](design/completed/design-readonly-mount-snapshots.md)

**UI / 皮肤 / 设置 IA / 外观（27 篇）**
- [AppSkin 组件覆盖清单](design/completed/app-skin-component-coverage.md)　（`scripts/audit_app_skin.py` 生成物）
- [AppSkin 组件迁移](design/completed/design-app-skin-component-migration.md)
- [AppSkin：WebView、终端与画布](design/completed/design-app-skin-embedded.md)
- [AppSkin 契约、统一解析与基础组件](design/completed/design-app-skin-foundation.md)
- [AppSkin 顶栏、抽屉与复杂卡片槽位](design/completed/design-app-skin-panels.md)
- [气泡内置 Shader 模板与参数](design/completed/design-bubble-shader-templates.md)
- [图片纹理与气泡图层](design/completed/design-bubble-textures-and-layers.md)
- [聊天外观统一契约](design/completed/design-chat-appearance-contract.md)
- [会话配置盒模式开关：盒呈现 + 附件面板/输入栏合并 · 立项方案](design/completed/design-chat-config-consolidation.md)
- [自定义主题增强（主题内核 + 角色覆写 + 外观快照导入导出）— 设计稿](design/completed/design-custom-theme.md)
- [统一接口收敛·第二轮评估（用量流水 / 文档解析 / 完成通知）](design/completed/design-interface-convergence-round2.md)
- [轻量个性化（头像框 + 输入框背景 + 思维链样式）— 设计稿](design/completed/design-light-personalization.md)
- [模型卡片大小自定义（连续缩放）](design/completed/design-model-card-scale.md)
- [设置分级与适度整合（第一轮）：呈现层减负、全设置面统一与搜索索引清债规划](design/completed/design-settings-ia-round-a-2026-12-31.md)
- [设置治理第二轮（Round-B）：持久化残骸清理与工程收口规划](design/completed/design-settings-round-b-2026-12-31.md)
- [设置页全局搜索设计](design/completed/design-settings-search.md)
- [画板移植](design/completed/design-sketch-port.md)
- [AppSkin 明暗、大字体、对比度与性能验收](design/completed/design-skin-acceptance.md)
- [皮肤↔聊天外观联动升级：绑定 + 可解绑覆写模型](design/completed/design-skin-chat-binding.md)
- [本地皮肤资源包 v1](design/completed/design-skin-packages.md)
- [整套 AppSkin 试穿、撤销与版本回滚](design/completed/design-skin-trials-and-rollback.md)
- [UI 改造初步调研：控件、风格与竞品（2026-11）](design/completed/design-ui-overhaul-research.md)　（调研底稿，七方向已全落地）
- [UI 第三轮改造设计稿：皮肤档位 / 气泡几何 v2 / IA 三件 / motion tokens](design/completed/design-ui-round3-skins-geometry-motion.md)
- [UI 第五轮交互体验与界面复杂度设计稿：Yuihub × MineChat 形态融合方案](design/completed/design-ui-round5-yuihub-minechat-synthesis.md)
- [UI 重设计：以 Yuihub 为参考，并改进其缺陷](design/completed/design-ui-yuihub-inspired.md)
- [RikkaHub Neomix 应用图标 · 风格描述与生成指南](design/completed/icon-design.md)
- [全页面皮肤验收矩阵](design/completed/skin-acceptance-matrix.md)　（脚本生成物）

**工具 / 插件 / 定时任务 / 规则（11 篇）**
- [设计：会话内 Agent 生图工具（上游 #2123）](design/completed/design-agent-image-tool.md)
- [设计稿：交付物契约 + 收尾闸门（loop-end gate）](design/completed/design-deliverable-gate.md)
- [可组合插件运行时设计：借鉴 DeepSeek Harness](design/completed/design-plugin-composable-runtime.md)
- [插件开发者修订通道（运行时切换 / 热生效）设计草案](design/completed/design-plugin-dev-revision-channel.md)
- [设计稿：隐形会话 + AI 管理任务（含「真无头」不做声明）](design/completed/design-proactive-task-management.md)
- [探索/落地守卫 + 声明式规则引擎（设计稿）](design/completed/design-rule-engine.md)
- [定时 AI 任务（design-scheduled-ai-tasks）](design/completed/design-scheduled-ai-tasks.md)
- [任务完成后自动恢复对话](design/completed/design-task-completion-wait-and-resume.md)
- [保留任务并立即处理新消息](design/completed/design-task-handoff-and-immediate-message.md)
- [任务完成主动通知模型：收件箱、随机触发与记忆同步整合评估](design/completed/design-task-notice-inbox-and-proactive-sync.md)
- [设计：工具步骤执行耗时 + token 计数修正（上游 8bb488e3a / e7f2c04f7 / 660b5d65f）](design/completed/design-tool-timing-and-usage-fix.md)

**媒体生成 / Phone Use（4 篇）**
- [会话内媒体创作](design/completed/design-chat-media-creation.md)　（首期图片生成+参考图编辑已实施并真机验收；视频留作后续扩展）
- [媒体生成（图片/视频）移植](design/completed/design-media-generation.md)
- [Phone Use：AI 通过无障碍服务操作手机](design/completed/design-phone-use.md)
- [Phone Use 虚拟屏保活（前台服务 + 看门狗）设计稿](design/completed/design-phoneuse-display-keepalive.md)

**提供商 / 代理 / OAuth / 用量 / 接口收敛（8 篇）**
- [DeepSeek Search API 图片搜索完整适配设计](design/completed/design-deepseek-image-search-2026-12-26.md)　（原头部状态行为「待实施」，经确认已完成，2026-12-31 归入归档）
- [Codex 订阅登录（ChatGPT 账号）设计稿（Draft）](design/completed/design-codex-subscription-login.md)　（设备码路线，已被 OAuth 路线取代，历史存档）
- [统一模型目录刷新与缺失提醒](design/completed/design-provider-model-catalog-refresh.md)
- [两层代理设计（per-provider 为主 + 可选全局兜底）](design/completed/design-proxy-two-layer.md)
- [上游 OAuth 订阅登录全量移植评估（路线 A）](design/completed/design-upstream-oauth-port.md)
- [用量统计筛选：时段（含自定义区间）+ 提供商 + 模型](design/completed/design-usage-filter.md)
- [用量统计：从「扫消息 JSON」到「请求流水」](design/completed/design-usage-stats.md)
- [New API 真实余额计算——方案设计](design/completed/new-api-balance-design.md)

**工作区 / SSH（3 篇）**
- [SSH 工作区设计稿（Draft）](design/completed/design-ssh-workspace.md)
- [工作空间后台任务三件套](design/completed/design-workspace-background-tasks.md)
- [工作区「长按多选导出」评估（设计稿）](design/completed/design-workspace-multiselect-export.md)

**性能 / 工程基建 / 其他（4 篇）**
- [BiliPai 性能改进吸收排期稿 · 2026-12-20](design/completed/design-bilipai-perf-adoption-2026-12-20.md)
- [真 tokenizer（Kotlin BPE）设计稿](design/completed/design-tokenizer.md)
- [世界书 sticky / cooldown 持久化与分支校正（仅时序语义）](design/completed/design-worldbook-timing-state.md)
- [请求内容预览性能：阶段计时、分词缓存、在飞合并](design/completed/prompt-preview-performance.md)

专题目录：

- [`design/completed/deepseek-tools-api-adapt/`](design/completed/deepseek-tools-api-adapt/README.md)：DeepSeek Tool API 适配全套（契约摘编 / 仓库审计 / 设计 / 计划与实施记录；P0+P1+P1b+P2 已落地，唯一挂账 = OCR DEEPSEEK 后端图片入口实弹闭环）。

## planning/ —— 路线图、交接与上游同步（4 篇）

| 文档 | 内容 |
|---|---|
| [`roadmap.md`](planning/roadmap.md) | 规划方向 + 「不做」决策与理由（§八 起为**日志索引**；逐日落地日志原按月存于 `changelog/`，该目录 2026-12-05 已移除，内容在 git 历史） |
| [`handoff-2026-09-04.md`](planning/handoff-2026-09-04.md) | 主开发交接文档：**待办全量盘点（§三）**、现状快照、验证习惯、发布流程（§二.2 = 「带资产发布」定式）。时效见下方新鲜度表 |
| [`handover-2026-12-27.md`](planning/handover-2026-12-27.md) | 12-27 专项交接：上游吸收与拍板项实施进度（含 ChatGPT 登录迁移官方 SIWC 后交接、多工作区续办实施记录） |
| [`upstream-analysis.md`](planning/upstream-analysis.md) | 上游逐条评估记录与「吸收 / 不吸收」结论（体量约 560 KB，按日期/上游 commit 分节检索） |

> **已移除的 `changelog/`**：逐日落地日志（2026-08-12 起按月记录）于 **2026-12-05 `c588a888d5`** 整目录移除，只存在于 git 历史（`git show c588a888d5^:docs/changelog/2026-11.md`）；现行落地口径看 `design/` 各稿状态行 + `design/verification/`。

## research/ —— 调研、审计与复盘存档（8 篇）

| 文档 | 内容 |
|---|---|
| [`peer-apps-benchmark.md`](research/peer-apps-benchmark.md) | 同类客户端 / 竞品调研：**索引 + 跨应用汇总**（落地状态表、通用判据、不做清单）；每个应用的评估原文在 [`references/other-projects/`](references/other-projects/) |
| [`peer-verdicts-2026-11-08.md`](research/peer-verdicts-2026-11-08.md) | peer 增量轮判决与判据总集（常设判据与教训、各轮判决记录、挂账快照） |
| [`purrcat-analysis.md`](research/purrcat-analysis.md) | PurrCat 借鉴评估：A1/A3/A4.1/A4.2 已落地，A2 未动工（2026-11-03 回写）；引用第三方说法注意标注「自述」 |
| [`ui-simplification-proposal.md`](research/ui-simplification-proposal.md) | UI 复杂度证据基线（**改前快照**；改后状态见 `design/completed/design-ui-yuihub-inspired.md` §7） |
| [`tikz-rendering-tectonic-postmortem.md`](research/tikz-rendering-tectonic-postmortem.md) | TikZ 原生渲染链复盘（**历史存档**）：原生链已在包 5（T1，#2475）移除，最后存在提交 `eaa06c4ec1` |
| [`PLUGIN_SYSTEM_DESIGN_DRAFT.md`](research/PLUGIN_SYSTEM_DESIGN_DRAFT.md) | 插件系统最初调研底稿（借鉴 BiliPai；已落地，现行稿见 `design/completed/design-plugin-composable-runtime.md`，本文不再维护） |
| [`bug-audit-2026-10-27.md`](research/bug-audit-2026-10-27.md) | bug 审计快照（已分 6 批落地修复，存档） |
| [`deepseek-endpoint-notes-2026-10-28.md`](research/deepseek-endpoint-notes-2026-10-28.md) | DeepSeek 端点行为实测记录（证据时效留档） |

## 参考资料、发布存档与素材

| 目录 / 文档 | 内容 |
|---|---|
| [`references/chat-generation-pipeline.md`](references/chat-generation-pipeline.md) | 上游：对话生成管线说明 |
| [`references/other-projects/`](references/other-projects/) | 同类应用评估**原文**（按应用一文件，共 19 个文件，含 rikkahub-dc 与 cuplivo-kelivo 合篇）：索引入口见 [`research/peer-apps-benchmark.md`](research/peer-apps-benchmark.md) |
| [`releases/`](releases/) | 发布说明存档（顶层只留最新一版存档与 [`releases/README.md`](releases/README.md) 登记表，历史存档在 [`releases/legacy/`](releases/legacy/)） |
| [`design/verification/`](design/verification/) | 实施 / 真机验收与审计记录（85 篇 `.md` + 5 份 JSON 汇总）；其中 [`longfile-audit-2026-12-05.md`](design/verification/longfile-audit-2026-12-05.md) 是周度超长文件盘点首份基线（脚本 `scripts/audit_longfile.py`） |
| `icon.png` / `donate.png` / [`img/`](img/) / [`sponsors/`](sponsors/) | 上游 README 用图、图标与赞助素材 |

## 🕒 文档新鲜度（盘点待办前先看这里）

这几份文档是**混合体**：「已落地」与「规划中/未立项」写在同一篇里，正文还含大量**评估当时的原文存档**。
**不要按文档标题里的日期判断有效性**，按该文档的**状态行 / 待办表**取最新口径：

| 文档 | 待办/状态最新刷新 | 说明 |
|---|---|
| [`planning/handoff-2026-09-04.md`](planning/handoff-2026-09-04.md) | **2026-12-05**（§〇 快照 → beta.27 (331)/DB 88） | **待办的第一真相源**，但 **§三.1 表最后逐项回核是 2026-11-17**，此后未见回写；11-19~12-05 的落地以 `design/` 各稿状态行 + `design/verification/` 为准（`changelog/` 仅记到 11-18），§三 顶部已加口径横幅 |
| [`planning/roadmap.md`](planning/roadmap.md) | **2026-12-05**（头部快照刷新；§八 日志索引） | §八 只保留**日志索引 + 检索约定**（日志文件已于 2026-12-05 移除，最新条目用 `git show c588a888d5^:docs/changelog/2026-11.md` 取）；§一~§七 的规划判断**可能已被日志推翻**，冲突时以日志（git 历史）+ handoff §三 为准 |
| `changelog/2026-11.md`（已移除） | **2026-11-18**（最后一条） | 逐日落地日志（**只追加**），2026-11 共 44 条；2026-12-05 随 `c588a888d5` 整目录移除，**2026-12 从未建账**，12-01 起落地见 `design/` 各稿状态行与 `design/verification/` |
| [`research/peer-apps-benchmark.md`](research/peer-apps-benchmark.md) | **2026-12-06**（新增 #20 Eta + 20 来源全量同步轮；§十一 11-28 判决 + 12-05 L3Hub #19/上游同步轮） | 本页**只剩索引与汇总**：落地状态看「§三」（唯一口径）；各应用评估原文已迁 `references/other-projects/`；12-05 明细见 peer-verdicts §十二与 `l3hub.md`，12-06 Eta 见 §十三、全量同步见 §十四 |
| [`planning/upstream-analysis.md`](planning/upstream-analysis.md) | **2026-12-06**（同步点 `8dd1d5824`） | 已评估到上游 `8dd1d5824`（`496c6311d3` 之后 9 条）；Kimi 搜索 + 四条修复已落地，Thinking Machines 图标按用户要求跳过（逐条见「2026-12-06 同步」） |
| [`research/purrcat-analysis.md`](research/purrcat-analysis.md) | **2026-11-03**（状态回写；原评估 2026-10-30） | 全篇为**评估原文**；**A1/A3/A4.1/A4.2 已落地，A2 仍空**；引用第三方项目的说法一律标注「自述」并附源码核验 |
| `design/verification/longfile-audit-*.md` | **每周一份**（最新 2026-12-13） | 周度超长文件盘点快照（阈值 800 行）；**行数只在当周有效**，现况一律以 `python scripts/audit_longfile.py` 为准，裁决记录在 `scripts/longfile_decisions.json` |

> **一条教训（2026-10-12）**：`handoff` §三 表头曾写「2026-10-05 复核」，但 10-05 之后落地的 4 项
> （`read_conversation`、记忆整理器、MCP schema 分层加载、启停抽象化）仍挂在表内，且与 `changelog/`（原 `roadmap` §八，现仅存于 git 历史）的
> 「已落地」记录**互相矛盾**。**盘点待办必须用代码事实（`git log -S` / 符号是否存在）逐项回核**，
> 不能照抄表头日期，也不能只看一处——同一份文档里两处可能一旧一新。

