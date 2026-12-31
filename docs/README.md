# docs —— 文档索引

分为三类：**功能与使用文档**在 [`features/`](features/README.md)、[`guides/`](guides/README.md)、[`acknowledgements/`](acknowledgements/README.md)、[`troubleshooting/`](troubleshooting/README.md)；**设计类文档**在 [`design/`](design/)（按 `completed/` 已落地 → `in-progress/` 进行中 → `drafts/` 评估/规划/未归档三档存放）；**规划/记录/调研类文档**在本目录。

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

## design/ —— 设计类文档（三档）

> **2026-11-14 整理，2026-12-06 按代码与各稿状态行复核**：`in-progress/` 保留「有明确未完条目」的稿（12 篇）；`drafts/` 是评估/规划/已实施但尚未归档的混合区（46 篇）；`completed/` 为已落地归档（83 篇 + 1 套专题目录）。
> 每篇头部状态行为该稿口径的真相源；目录归属只反映整理时点的状态——**drafts 里大量稿件已实施**（见下方分组注记），不要按目录名判断是否上线。

### design/in-progress/（进行中，12 篇）

| 文档 | 内容 |
|---|---|
| [`design-agent-task-runtime.md`](design/in-progress/design-agent-task-runtime.md) | Agent 任务运行时：P0/P0.5/P1a/P1b/P3/P4a/P4b 已落地，**P2 嵌套派发待启动**（同时接管 design-subagent-context Phase 3） |
| [`design-chat-media-creation.md`](design/in-progress/design-chat-media-creation.md) | 会话内媒体创作：图片生成 + 参考图编辑**已实现**（2026-11-28），视频工具留作后续扩展 |
| [`design-context-boundaries-and-overflow-recovery.md`](design/in-progress/design-context-boundaries-and-overflow-recovery.md) | 上下文安全切点与输入超窗恢复：**阶段一/二均已实现**（`470253ee4e`、`e8b9a1fed5`，2026-11-21）；仅剩真机超窗实弹验证——对应台账 §三 #19/#20 |
| [`design-context-purification.md`](design/in-progress/design-context-purification.md) | 上下文净化 rev8：P0 已随 beta.12 发布（观察期中），P1 暂缓（结构性） |
| [`design-conversation-lazy-load.md`](design/in-progress/design-conversation-lazy-load.md) | 会话懒加载/稀疏加载：**阶段 1–11 已全部实施**（2026-11-15）；待决问题 1（窗口预算）/4（触底加载形态）未决 |
| [`design-memory-consolidation-trigger.md`](design/in-progress/design-memory-consolidation-trigger.md) | 记忆整理触发器 rev4：P0+P1+cron 已落地；子代理执行/MONTHLY 缓做 |
| [`design-memory-recycle-bin.md`](design/in-progress/design-memory-recycle-bin.md) | 记忆回收站：阶段 1/2/4 已落地（`1a910c620`）；**阶段 3 过期 sweep 未实现** |
| [`design-multi-pass-compression.md`](design/in-progress/design-multi-pass-compression.md) | 多步压缩：二期主线（滚动摘要/精炼遍/token 预算分块）已落地（2026-11-27）；**第 3 步语义分段暂缓** |
| [`design-redaction-pipeline.md`](design/in-progress/design-redaction-pipeline.md) | 脱敏管线：**定稿已实施**（2026-11-21）——压缩请求侧密钥再脱敏 + 导出/备份侧内容脱敏 |
| [`design-storage-management.md`](design/in-progress/design-storage-management.md) | 缓存管理：Phase 1+2 已实现并真机验证；**Phase 3 部分** |
| [`design-subagent-context.md`](design/in-progress/design-subagent-context.md) | 子代理上下文信封：Phase 1+2 已落地；Phase 3+ 由 agent-task-runtime P2 接续 |
| [`design-unified-media-generation.md`](design/in-progress/design-unified-media-generation.md) | 统一媒体生成：入口/模型目录/按任务授权/定时模板直跑/能力下沉 M1–M3 已落地；厂商按请求 ID 对账实弹与后续阶段待做 |

### design/drafts/（评估 / 规划 / 未归档，46 篇）

> **状态提醒**：本目录不是「全未实施」。群聊 G01–G07、主动消息与记忆星图、工具输出预算二/三期、UI 第三轮与皮肤二/三批、手动压缩后台化等**均已实施**（部分仅剩终验，证据在 [`design/verification/`](design/verification/)），只是尚未归档到 `completed/`；是否上线以各稿头部状态行为准。

| 主题 | 文档 |
|---|---|
| **群聊（12 篇）** | [`design-group-chat.md`](design/drafts/design-group-chat.md)（首版，已实现并真机验收）、[`design-group-chat-next-phase.md`](design/drafts/design-group-chat-next-phase.md)（G01–G03 已实现）、[`g02-g04`](design/drafts/design-group-chat-g02-g04.md)、[`g05-g06`](design/drafts/design-group-chat-g05-g06.md)、[`g06-mcp`](design/drafts/design-group-chat-g06-mcp.md)、[`g06-shell`](design/drafts/design-group-chat-g06-shell.md)、[`g06-skills`](design/drafts/design-group-chat-g06-skills.md)、[`g06-workspace`](design/drafts/design-group-chat-g06-workspace.md)、[`g06-local-linux-prototype`](design/drafts/design-group-chat-g06-local-linux-prototype.md)、[`g06-linux-integration-preparation`](design/drafts/design-group-chat-g06-linux-integration-preparation.md)、[`g06-linux`](design/drafts/design-group-chat-g06-linux.md)、[`design-group-chat-g07.md`](design/drafts/design-group-chat-g07.md) |
| **主动消息 / 记忆视图（5 篇）** | [`design-companion-next-steps.md`](design/drafts/design-companion-next-steps.md)（后续扩展规划，未完成项总入口）、[`design-memory-star-map.md`](design/drafts/design-memory-star-map.md)（已实现）、[`design-memory-follow-up-loop.md`](design/drafts/design-memory-follow-up-loop.md)（已实现）、[`design-proactive-memory-extension-preparation.md`](design/drafts/design-proactive-memory-extension-preparation.md)、[`design-proactive-memory-extension.md`](design/drafts/design-proactive-memory-extension.md)（P01/P02/M01 已实现） |
| **备份 / 同步（1 篇）** | [`design-backup-overhaul-local-snapshot-lan-sync.md`](design/drafts/design-backup-overhaul-local-snapshot-lan-sync.md)（局域网双向同步 + 本地自动备份，已落地） |
| **压缩 / 上下文 / 工具（5 篇）** | [`design-compression-confirm.md`](design/drafts/design-compression-confirm.md)（已实现）、[`design-manual-compress-background.md`](design/drafts/design-manual-compress-background.md)（已实现）、[`design-tool-output-budget.md`](design/drafts/design-tool-output-budget.md)（阶段 1–3 已落地）、[`design-deepseek-deferred-tool-loading.md`](design/drafts/design-deepseek-deferred-tool-loading.md)（已实现 `559e1a1e16`，真机协议 9 例 6 过 3 败待收口）、[`design-history-tools-and-delta-emit.md`](design/drafts/design-history-tools-and-delta-emit.md)（草案，暂不实现） |
| **UI / 皮肤 / 导航（9 篇）** | [`design-ui-overhaul-research.md`](design/drafts/design-ui-overhaul-research.md)（调研底稿，已落地）、[`design-ui-round3-skins-geometry-motion.md`](design/drafts/design-ui-round3-skins-geometry-motion.md)（M1–M4 已实施）、[`design-skins-batch2-engineering-ios.md`](design/drafts/design-skins-batch2-engineering-ios.md)（M1–M3 已实施，M4 验收中）、[`design-skins-batch3-premium-dark.md`](design/drafts/design-skins-batch3-premium-dark.md)（M1–M3 已接入，M4 待验收）、[`design-saltui-spike.md`](design/drafts/design-saltui-spike.md)（隔离 spike 已实现）、[`design-skin-chat-binding.md`](design/drafts/design-skin-chat-binding.md)（M1+M2 已实施真机验证）、[`design-nav-stats.md`](design/drafts/design-nav-stats.md)（M1 已提交 + R8 keepnames 修复）、[`design-chat-config-consolidation.md`](design/drafts/design-chat-config-consolidation.md)（会话配置盒 P0–P4 已落，验收记录见 §十六）、[`design-ui-round4-chat-ia-visual-polish.md`](design/drafts/design-ui-round4-chat-ia-visual-polish.md)（第四轮 UI 改造 Batch A–D 规划定稿，含旧版生图退役门槛） |
| **工作区 / 权限 / Phone Use / 16 KB（5 篇）** | [`design-workspace-external-directories.md`](design/drafts/design-workspace-external-directories.md)（轻量共享存储挂载已落地，SAF/快照重方案留档）、[`design-session-permission-modes.md`](design/drafts/design-session-permission-modes.md)（待评审）、[`design-native-16kb-alignment.md`](design/drafts/design-native-16kb-alignment.md)（P1–P3 已实施，arm64 16 KB 终验待完成）、[`design-phoneuse-display-keepalive.md`](design/drafts/design-phoneuse-display-keepalive.md)（已实现 `89b52d053e`）、[`design-phoneuse-target-mode.md`](design/drafts/design-phoneuse-target-mode.md)（已实施，待真机验证） |
| **提示词 / 正则 / 世界书（2 篇）** | [`design-tavern-regex-parity.md`](design/drafts/design-tavern-regex-parity.md)（ST 正则语义对齐实施计划，P0–P3 与审查修复已提交，真机验证待收口）、[`design-worldbook-timing-state.md`](design/drafts/design-worldbook-timing-state.md)（世界书 sticky/cooldown 持久化与分支校正，已实施；4605 项 JVM 测试及 7 项同包真机迁移/备份验收通过） |
| **数据 / 导入 / 迁移（3 篇）** | [`design-deepseek-export-import.md`](design/drafts/design-deepseek-export-import.md)（已实现，待真机全量导入验证）、[`design-conversation-batch-assistant-migration.md`](design/drafts/design-conversation-batch-assistant-migration.md)（已实现 `19317bcd74`）、[`design-file-conversation-link.md`](design/drafts/design-file-conversation-link.md)（Phase A+B 已实施并真机验证） |
| **评估 / 未立项（4 篇）** | [`design-dshgo-kotlin-migration-assessment.md`](design/drafts/design-dshgo-kotlin-migration-assessment.md)（未立项）、[`design-minechat-round2-adoption.md`](design/drafts/design-minechat-round2-adoption.md)（draft 待实施）、[`design-interface-convergence-round2.md`](design/drafts/design-interface-convergence-round2.md)（三项已实施）、[`design-thinking-guard-rewrite-fix.md`](design/drafts/design-thinking-guard-rewrite-fix.md)（占位草稿） |

> 另：**DeepSeek Tool API 适配**整套已移入 [`design/completed/deepseek-tools-api-adapt/`](design/completed/deepseek-tools-api-adapt/README.md)（P0+P1+P1b+P2 已于 2026-11-14 落地；唯一挂账 = OCR DEEPSEEK 后端图片入口实弹闭环）。

### design/completed/（已落地归档，83 篇 + 1 套专题目录）

> 均已实施（多数含实施记录与验证链接）；此处按主题分组列索引，细节以各稿头部状态行为准。

**会话 / 消息**：[design-conversation-tree-branching](design/completed/design-conversation-tree-branching.md)（会话树形分支 P0–P3）、[design-auto-compaction](design/completed/design-auto-compaction.md)（自动压缩）、[design-compress-presets](design/completed/design-compress-presets.md)（压缩预设）、[design-conversation-import-export](design/completed/design-conversation-import-export.md)（导入导出）、[design-conversation-manual-order](design/completed/design-conversation-manual-order.md)（手动排序）、[design-partial-failure-draft](design/completed/design-partial-failure-draft.md)（半截回复保留）、[design-regenerate-scope](design/completed/design-regenerate-scope.md)（重生成范围）、[design-favorite-management](design/completed/design-favorite-management.md)（收藏管理）、[design-side-file-panel](design/completed/design-side-file-panel.md)（文件侧栏）、[design-whole-turn-folding](design/completed/design-whole-turn-folding.md)（整轮折叠）、[design-task-completion-wait-and-resume](design/completed/design-task-completion-wait-and-resume.md)、[design-task-handoff-and-immediate-message](design/completed/design-task-handoff-and-immediate-message.md)、[design-task-notice-inbox-and-proactive-sync](design/completed/design-task-notice-inbox-and-proactive-sync.md)（任务收尾三件套）

**记忆**：[design-memory-discipline](design/completed/design-memory-discipline.md)（写入纪律）、[design-memory-scoring](design/completed/design-memory-scoring.md)（打分+预算）、[design-memory-consolidation](design/completed/design-memory-consolidation.md)（做梦整理）、[design-memory-retrieval-and-consolidation](design/completed/design-memory-retrieval-and-consolidation.md)、[design-memory-retrieval-evaluation](design/completed/design-memory-retrieval-evaluation.md)、[design-memory-kinds](design/completed/design-memory-kinds.md)（记忆分类 A1/A2）、[design-memory-injection-tiering](design/completed/design-memory-injection-tiering.md)（注入分层）、[design-memory-manual-order](design/completed/design-memory-manual-order.md)（记忆手动排序）、[design-assistant-memory-modes](design/completed/design-assistant-memory-modes.md)（助手级双记忆模式）

**备份 / 存储**：[design-backup-workspace-files](design/completed/design-backup-workspace-files.md)、[design-backup-legacy-import](design/completed/design-backup-legacy-import.md)、[design-backup-manifest-and-safety](design/completed/design-backup-manifest-and-safety.md)、[design-backup-staged-restore](design/completed/design-backup-staged-restore.md)、[design-incremental-backup](design/completed/design-incremental-backup.md)（增量备份 P0–P2 + pack/多设备 GC）、[design-readonly-mount-snapshots](design/completed/design-readonly-mount-snapshots.md)、[design-export-retention](design/completed/design-export-retention.md)（导出留存 TTL）、[design-media-upload](design/completed/design-media-upload.md)（素材远端存储）

**工具 / 任务**：[design-tool-context-gate](design/completed/design-tool-context-gate.md)、[design-tool-timing-and-usage-fix](design/completed/design-tool-timing-and-usage-fix.md)、[design-deliverable-gate](design/completed/design-deliverable-gate.md)（交付物闸门）、[design-proactive-task-management](design/completed/design-proactive-task-management.md)、[design-agent-image-tool](design/completed/design-agent-image-tool.md)、[design-phone-use](design/completed/design-phone-use.md)（手机操控）、[design-rule-engine](design/completed/design-rule-engine.md)（规则插件）

**插件 / 调度**：[design-plugin-composable-runtime](design/completed/design-plugin-composable-runtime.md)（可组合插件运行时，2026-11-07 收官）、[design-plugin-dev-revision-channel](design/completed/design-plugin-dev-revision-channel.md)（修订通道 R1–R3）、[design-scheduled-ai-tasks](design/completed/design-scheduled-ai-tasks.md)（定时任务 P1–P3）、[design-scheduled-random-trigger-and-memory-sync](design/completed/design-scheduled-random-trigger-and-memory-sync.md)（随机窗口/记忆同步）、[deepseek-tools-api-adapt/](design/completed/deepseek-tools-api-adapt/README.md)（DeepSeek Tool API 适配全套：契约摘编/仓库审计/设计/计划与实施记录）

**提供商 / 网络**：[design-proxy-two-layer](design/completed/design-proxy-two-layer.md)（两层代理）、[design-provider-model-catalog-refresh](design/completed/design-provider-model-catalog-refresh.md)（模型目录刷新 A–E）、[design-upstream-oauth-port](design/completed/design-upstream-oauth-port.md)（OAuth 订阅登录移植）、[design-codex-subscription-login](design/completed/design-codex-subscription-login.md)（设备码路线，已被 OAuth 路线取代，历史存档）、[new-api-balance-design](design/completed/new-api-balance-design.md)（余额查询）、[design-usage-filter](design/completed/design-usage-filter.md)、[design-usage-stats](design/completed/design-usage-stats.md)

**UI / 外观**：[design-ui-yuihub-inspired](design/completed/design-ui-yuihub-inspired.md)、[design-custom-theme](design/completed/design-custom-theme.md)（自定义主题增强）、[design-light-personalization](design/completed/design-light-personalization.md)（轻量个性化）、[design-chat-appearance-contract](design/completed/design-chat-appearance-contract.md)（聊天外观契约）、[design-bubble-textures-and-layers](design/completed/design-bubble-textures-and-layers.md) / [design-bubble-shader-templates](design/completed/design-bubble-shader-templates.md)（气泡纹理/AGSL shader）、皮肤族六篇：[design-app-skin-foundation](design/completed/design-app-skin-foundation.md) / [design-app-skin-panels](design/completed/design-app-skin-panels.md) / [design-app-skin-embedded](design/completed/design-app-skin-embedded.md) / [design-app-skin-component-migration](design/completed/design-app-skin-component-migration.md) / [design-skin-packages](design/completed/design-skin-packages.md) / [design-skin-trials-and-rollback](design/completed/design-skin-trials-and-rollback.md)，验收三件：[design-skin-acceptance](design/completed/design-skin-acceptance.md) / [skin-acceptance-matrix](design/completed/skin-acceptance-matrix.md) / [app-skin-component-coverage](design/completed/app-skin-component-coverage.md)（后两份为脚本生成物）；[design-model-card-scale](design/completed/design-model-card-scale.md)（卡片连续缩放）、[design-settings-search](design/completed/design-settings-search.md)、[design-sketch-port](design/completed/design-sketch-port.md)、[design-ask-user-interrupt](design/completed/design-ask-user-interrupt.md)、[design-translation-history](design/completed/design-translation-history.md)、[design-media-generation](design/completed/design-media-generation.md)、[icon-design](design/completed/icon-design.md)

**工作区**：[design-ssh-workspace](design/completed/design-ssh-workspace.md)、[design-workspace-background-tasks](design/completed/design-workspace-background-tasks.md)、[design-workspace-multiselect-export](design/completed/design-workspace-multiselect-export.md)

**性能 / 工程**：[design-longfile-split-refactoring](design/completed/design-longfile-split-refactoring.md)（超长文件拆分批次 1–10 收官）、[design-tokenizer](design/completed/design-tokenizer.md)（真 tokenizer）、长文本五阶段：[longtext-p0-baseline](design/completed/longtext-p0-baseline.md) / [longtext-p2-display-document](design/completed/longtext-p2-display-document.md) / [longtext-p3-static-lazy](design/completed/longtext-p3-static-lazy.md) / [longtext-p4-streaming](design/completed/longtext-p4-streaming.md) / [longtext-p5-large-atoms](design/completed/longtext-p5-large-atoms.md)（验证记录见 [`design/verification/`](design/verification/)）、[prompt-preview-performance](design/completed/prompt-preview-performance.md)、[design-db-downgrade-rebuild](design/completed/design-db-downgrade-rebuild.md)（SCHEMA_VERSION 漂移根治 + 降级隔离重建）、[design-card-lorebook-import](design/completed/design-card-lorebook-import.md)（角色卡内嵌世界书）

## 规划 / 记录 / 调研

| 文档 | 内容 |
|---|---|
| [`roadmap.md`](roadmap.md) | 规划方向 + 「不做」决策与理由（§八 起为**日志索引**；逐日落地日志原按月存于 `changelog/`，该目录 **2026-12-05 已移除**，内容在 git 历史） |
| `changelog/`（**2026-12-05 已移除**） | **逐日落地日志**（2026-08-12 起，按月一文件、只追加）：做了什么 / 提交短哈希 / 验证状态 / 暂缓理由；现仅存于 git 历史（`git show c588a888d5^:docs/changelog/…`），检索方式见 roadmap §八 |
| [`handoff-2026-09-04.md`](handoff-2026-09-04.md) | 开发交接：**待办全量盘点（§三，最新真相源）**、现状快照、验证习惯、发布流程（§二.2 = 2026-10-22 起的「带资产发布」现行定式） |
| [`upstream-analysis.md`](upstream-analysis.md) | 上游逐条评估记录与「吸收 / 不吸收」结论 |
| [`ui-simplification-proposal.md`](ui-simplification-proposal.md) | UI 复杂度证据基线（**改前快照**；改后状态见 design-ui-yuihub-inspired §7） |
| [`peer-apps-benchmark.md`](peer-apps-benchmark.md) | 同类客户端 / 竞品调研：**索引 + 跨应用汇总**（落地状态表、五条通用判据、不做清单、章节号对照）；**每个应用的评估原文在 [`references/other projects/`](references/other%20projects/)**（18 个文件 / 20 个应用，2026-10-30 拆分；后续增量：11-03 全量、11-06 #15 dsh-Go、11-18 #16 OpenHands、11-25 #17/#18 Cuplivo+Kelivo、12-05 #19 L3Hub、12-06 #20 Eta） |
| [`peer-verdicts-2026-11-08.md`](peer-verdicts-2026-11-08.md) | peer 增量轮判决与判据总集（§一/§二 常设判据与教训；§六 起为 11-10 / 11-14 / 11-14 晚 / 11-17 / 11-18 / 11-28 / 12-05 / 12-06 各轮判决；§四 为挂账快照） |
| [`purrcat-analysis.md`](purrcat-analysis.md) | PurrCat（桌面 Python Agent 宿主）借鉴评估：**A1 收尾闸门 / A3 交付物契约 / A4.1 idle 门控 / A4.2 会话级目标已落地，A2 能力生产线未动工**（2026-11-03 回写）；含三项建议与去重清单 |
| [`tikz-rendering-tectonic-postmortem.md`](tikz-rendering-tectonic-postmortem.md) | TikZ 原生渲染链复盘（native Tectonic + mupdf SVG 桥、字体 bundle，**历史存档**）。原生链与配套 `tools/tex-poc/` 已在包 5（T1，#2475）移除；最后存在版本为 `eaa06c4ec1`，内容在 git 历史（恢复：`git checkout eaa06c4ec1 -- tools/tex-poc`） |
| [`PLUGIN_SYSTEM_DESIGN_DRAFT.md`](PLUGIN_SYSTEM_DESIGN_DRAFT.md) | 插件系统最初调研底稿（借鉴 BiliPai；**已落地，现行稿见 design/completed/design-plugin-composable-runtime.md**，本文不再维护） |
| [`bug-audit-2026-10-27.md`](bug-audit-2026-10-27.md) | bug 审计快照（已分 6 批落地修复，存档） |
| [`deepseek-endpoint-notes-2026-10-28.md`](deepseek-endpoint-notes-2026-10-28.md) | DeepSeek 端点行为实测记录（证据时效留档） |
| [`references/chat-generation-pipeline.md`](references/chat-generation-pipeline.md) | 上游：对话生成管线说明 |
| [`references/other projects/`](references/other%20projects/) | 同类应用评估**原文**（按应用一文件）：rikkahub-agent / SoLab / Yuihub / SillyTavern / senera / 华灯 / agentd / bigeye / billion-context / archify / NMoi-Agent / BiliPai / Miffan / dsh-Go / OpenHands / Cuplivo+Kelivo / L3Hub / Eta；索引入口见 `peer-apps-benchmark.md` |
| [`releases/`](releases/) | **发布说明存档**（按 tag 存 release 正文原文；`1.0.28-beta.7` 起带 arm64-v8a APK，含 SHA-256 与签名指纹；顶层只留最新一版存档，历史存档在 [`releases/legacy/`](releases/legacy/)，索引见 [`releases/README.md`](releases/README.md)） |
| [`design/verification/`](design/verification/) | **实施 / 真机验收记录**（47 篇，按 `主题-日期.md` 命名；设计稿状态行里的「验证」多指向此目录，含群聊 G01–G07、外置语言包、16 KB 对齐、会话拓扑等 2026-12 记录）。其中 [`longfile-audit-2026-12-05.md`](design/verification/longfile-audit-2026-12-05.md) 是**周度超长文件盘点**的首份基线（脚本 `scripts/audit_longfile.py`） |
| `icon.png` / `img/` / `sponsors/` / `donate.png` | 上游：README 用图与赞助素材 |

> 内部审计类记录 `docs/references/turbo-*` 已于 2026-10-11（`cbc6ef75a2`）移除，内容在 git 历史（`git show cbc6ef75a2^:docs/references/turbo-bugs-audit.md`）。

## 🕒 文档新鲜度（盘点待办前先看这里）

这几份文档是**混合体**：「已落地」与「规划中/未立项」写在同一篇里，正文还含大量**评估当时的原文存档**。
**不要按文档标题里的日期判断有效性**，按该文档的**状态行 / 待办表**取最新口径：

| 文档 | 待办/状态最新刷新 | 说明 |
|---|---|---|
| `handoff-2026-09-04.md` | **2026-12-05**（§〇 快照 → beta.27 (331)/DB 88） | **待办的第一真相源**，但 **§三.1 表最后逐项回核是 2026-11-17**，此后未见回写；11-19~12-05 的落地以 `design/` 各稿状态行 + `design/verification/` 为准（`changelog/` 仅记到 11-18），§三 顶部已加口径横幅 |
| `roadmap.md` | **2026-12-05**（头部快照刷新；§八 日志索引） | §八 只保留**日志索引 + 检索约定**（日志文件已于 2026-12-05 移除，最新条目用 `git show c588a888d5^:docs/changelog/2026-11.md` 取）；§一~§七 的规划判断**可能已被日志推翻**，冲突时以日志（git 历史）+ handoff §三 为准 |
| `changelog/2026-11.md`（已移除） | **2026-11-18**（最后一条） | 逐日落地日志（**只追加**），2026-11 共 44 条；2026-12-05 随 `c588a888d5` 整目录移除，**2026-12 从未建账**，12-01 起落地见 `design/` 各稿状态行与 `design/verification/` |
| `peer-apps-benchmark.md` | **2026-12-06**（新增 #20 Eta + 20 来源全量同步轮；§十一 11-28 判决 + 12-05 L3Hub #19/上游同步轮） | 本页**只剩索引与汇总**：落地状态看「§三」（唯一口径）；各应用评估原文已迁 `references/other projects/`；12-05 明细见 peer-verdicts §十二与 `l3hub.md`，12-06 Eta 见 §十三、全量同步见 §十四 |
| `upstream-analysis.md` | **2026-12-06**（同步点 `8dd1d5824`） | 已评估到上游 `8dd1d5824`（`496c6311d3` 之后 9 条）；Kimi 搜索 + 四条修复已落地，Thinking Machines 图标按用户要求跳过（逐条见「2026-12-06 同步」） |
| `purrcat-analysis.md` | **2026-11-03**（状态回写；原评估 2026-10-30） | 全篇为**评估原文**；**A1/A3/A4.1/A4.2 已落地，A2 仍空**；引用第三方项目的说法一律标注「自述」并附源码核验 |
| `design/verification/longfile-audit-*.md` | **每周一份**（最新 2026-12-05） | 周度超长文件盘点快照（阈值 800 行）；**行数只在当周有效**，现况一律以 `python scripts/audit_longfile.py` 为准，裁决记录在 `scripts/longfile_decisions.json` |

> **一条教训（2026-10-12）**：`handoff` §三 表头曾写「2026-10-05 复核」，但 10-05 之后落地的 4 项
> （`read_conversation`、记忆整理器、MCP schema 分层加载、启停抽象化）仍挂在表内，且与 `changelog/`（原 `roadmap` §八，现仅存于 git 历史）的
> 「已落地」记录**互相矛盾**。**盘点待办必须用代码事实（`git log -S` / 符号是否存在）逐项回核**，
> 不能照抄表头日期，也不能只看一处——同一份文档里两处可能一旧一新。
