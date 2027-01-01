# 文档索引与阅读约定

本目录按**用途 + 生命周期**组织。本页只做稳定导航与真相源约定，**不再逐篇复制设计稿的状态摘要和手工计数**——历次重归档（如 2026-12-31）已证明，在索引页抄写上百条状态行必然与稿件正文、目录位置互相矛盾。查找具体设计稿请直接进入对应目录按文件名检索，或用 IDE / `git grep` 搜索功能关键词。

## 一、真相源优先级（查状态与待办时先看这条）

当不同文档的说法冲突时，按以下优先级判定：

1. **代码与构建配置本身**（版本号看 `app/build.gradle.kts`，数据库版本看 `AppDatabase.SCHEMA_VERSION`，模块列表看 `settings.gradle.kts`）。
2. **设计稿头部状态行 + 对应验收记录**（`design/verification/`）。同一份稿件正文可能同时保留早期评估原文与后续回写段落，**以文件开头（前 20 行）的最新状态说明为准**。
3. **活跃的上游评估台账**（`planning/upstream-analysis.md` 的最新日期段落）。
4. **历史快照类交接文档**（如 `handoff-2026-09-04.md`、`handover-2026-12-27.md`）与 `roadmap.md` 中的早期规划段落：**仅供追溯，不作为现行待办清单**。`docs/features/unverified.md` 也只是部分显式未验证项的摘录，不是全量验证债账本。

## 二、使用、构建与贡献文档

| 入口 | 内容 |
| --- | --- |
| 根 [`README.md`](../README.md) | 项目定位、版本与 Releases 入口、定制概览与致谢 |
| [`features/`](features/README.md) | 定制功能明细、继承上游能力、与上游关系与差异、部分未验证项 |
| [`guides/`](guides/README.md) | 版本与下载安装（[download-install.md](guides/download-install.md)）、构建指南（[build.md](guides/build.md)）、原生库说明（[native-libs.md](guides/native-libs.md)） |
| [`troubleshooting/`](troubleshooting/README.md) | 已知问题排查 Q/A（公式中文红 `\`、中转站 no effective pricing、上游询问栏长按崩溃的本仓排查） |
| [`acknowledgements/`](acknowledgements/README.md) | 借鉴项目、作者与出处明细 |
| 根 [`CONTRIBUTING.md`](../CONTRIBUTING.md) | PR 接受标准、Discussions 反馈规则、本地测试命令 |
| 根 [`AGENTS.md`](../AGENTS.md) | AI 代理与贡献者的架构、模块与反回归硬约束 |

子项目文档：`ai/README.md`、`terminal/README.md`、`app/baselineprofile/README.md`（各 README 说明各自模块职责与构建/测试方式）。BetterText 的 `text`/`markdown`/`latex`/`highlight` 已迁出为独立 fork [Fantasycvh/bettertext](https://github.com/Fantasycvh/bettertext)，定制说明见其 [Neomix 定制文档](https://github.com/Fantasycvh/bettertext/blob/main/docs/neomix-customizations.md)；本仓不再保留内嵌模块源码。`web-ui/` 的开发说明在 `web-ui/CLAUDE.md`（`web-ui/AGENTS.md` 为指向它的符号链接），前端入口 README 见 `web-ui/README.md`。

## 三、`design/` —— 设计文档生命周期

设计类文档按当前生命周期分四个目录（计数仅为整理时点参考）：

| 目录 | 定位 | 当前规模（2026-12-31） |
| --- | --- | --- |
| [`design/in-progress/`](design/in-progress/) | 仍有明确未实施主线、暂缓子阶段或关键真机验证缺口的设计稿 | 11 篇 |
| [`design/drafts/`](design/drafts/) | 待批准草案、占位问题记录、待立项评估，以及**主体已实施但仍有待收口验收或留档价值的稿子**——本目录**不等于「全部未实现」** | 25 篇 |
| [`design/completed/`](design/completed/) | 本稿声明的实施范围已落地的设计归档（部分稿仍注明后续扩展或外围真机实弹挂账） | 直属 132 篇 + 专题目录 `deepseek-tools-api-adapt/` |
| [`design/verification/`](design/verification/) | 实施记录、真机验收报告、审计快照与性能基线附件 | 85 篇 Markdown + 5 份 longtext JSON 汇总 |

### 归档与维护纪律

- **状态修改与移动要一起做**：把稿子从 `drafts/` 或 `in-progress/` 移入 `completed/` 时，必须先改稿内头部状态行（写明落地提交、验收记录与剩余边界），再同步更新指向旧目录的所有 Markdown 链接与源码注释路径。
- 准备稿（如 `*-preparation.md`）若已被后续正式实现稿取代，正文顶部必须写明「当前行为以哪份正式稿为准」；原稿只作当时差距清单与决策背景保留。
- 周度超长文件盘点、AppSkin 覆盖矩阵等带日期或脚本生成的报告是**时点快照**，行数/覆盖率现况一律以重新运行 `scripts/audit_longfile.py`、`scripts/audit_app_skin.py` 的结果为准。
- DeepSeek Tool API 适配有一套带子目录的专题目录：[`design/completed/deepseek-tools-api-adapt/README.md`](design/completed/deepseek-tools-api-adapt/README.md)。

### 当前 `design/in-progress/`（11 篇）速览

下表只列文件名与主线关注点，方便快速定位；准确未完条目以各稿头部状态行及正文中「未决/挂账」段为准：

| 文档 | 主线关注点 |
| --- | --- |
| [`design-agent-task-runtime.md`](design/in-progress/design-agent-task-runtime.md) | 任务运行时主体已落地，P2 嵌套派发待启动 |
| [`design-context-boundaries-and-overflow-recovery.md`](design/in-progress/design-context-boundaries-and-overflow-recovery.md) | 阶段一/二已实现，仅剩超窗场景真机验证挂账 |
| [`design-context-purification.md`](design/in-progress/design-context-purification.md) | P0 dry-run 已发布观察，P1 暂缓 |
| [`design-conversation-lazy-load.md`](design/in-progress/design-conversation-lazy-load.md) | 阶段 1–11 已实施，窗口预算与触底加载形态待决 |
| [`design-media-provider-expansion.md`](design/in-progress/design-media-provider-expansion.md) | 阶段 0–3b 已落地，厂商直连 3c 暂缓 |
| [`design-memory-consolidation-trigger.md`](design/in-progress/design-memory-consolidation-trigger.md) | P0/P1/cron 已落地，子代理执行缓做 |
| [`design-memory-recycle-bin.md`](design/in-progress/design-memory-recycle-bin.md) | 阶段 1/2/4 已落地，阶段 3 过期清理未实现 |
| [`design-multi-pass-compression.md`](design/in-progress/design-multi-pass-compression.md) | 二期主线已落地，语义分段暂缓与阈值标定待做 |
| [`design-storage-management.md`](design/in-progress/design-storage-management.md) | Phase 1/2 已验证，Phase 3 仅部分落地 |
| [`design-subagent-context.md`](design/in-progress/design-subagent-context.md) | Phase 1/2 已落地，后续阶段由任务运行时稿接续 |
| [`design-unified-media-generation.md`](design/in-progress/design-unified-media-generation.md) | 统一媒体链路主体已落地，部分厂商对账/真 Key 实弹挂账 |

## 四、`planning/` —— 路线图、历史交接与上游台账

| 文档 | 性质与用途 |
| --- | --- |
| [`upstream-analysis.md`](planning/upstream-analysis.md) | **持续追加的上游逐条评估台账**（数百 KB，按日期或上游 commit / issue 编号检索最新段落；不要按文件头旧日期判断进度） |
| [`roadmap.md`](planning/roadmap.md) | 早期借鉴取舍与历史规划方向（部分「不做」决策后来被推翻并已就地标注，如插件系统）；§八 仅保留已移除 `changelog/` 的索引与 `git show` 取回方式 |
| [`handoff-2026-09-04.md`](planning/handoff-2026-09-04.md) | **历史交接快照**（最后部分刷新 2026-12-05），保留当时落地摘要与假上游排障经验；**不是现行待办第一真相源** |
| [`handover-2026-12-27.md`](planning/handover-2026-12-27.md) | 12-27 上游吸收与多工作区/SIWC/mcp4k 专项交接快照；当晚未推送计数与部分待拍板项已被后续提交推进 |

## 五、`research/` —— 调研、评估与复盘

- [`peer-apps-benchmark.md`](research/peer-apps-benchmark.md)：同类客户端 benchmark 索引与跨应用汇总（落地状态口径看该稿汇总表与最新追加轮次）。
- [`peer-verdicts-2026-11-08.md`](research/peer-verdicts-2026-11-08.md)：各轮 peer 增量判决与判据记录（按轮次追加，注意看最新追加段落）。
- [`purrcat-analysis.md`](research/purrcat-analysis.md)、[`ui-simplification-proposal.md`](research/ui-simplification-proposal.md)：第三方借鉴评估与 UI 复杂度**改前**基线快照。
- [`tikz-tectonic 复盘`](research/tikz-rendering-tectonic-postmortem.md)：TikZ 原生编译链历史复盘（原生链已移除，本页仅为存档）。
- [`PLUGIN_SYSTEM_DESIGN_DRAFT.md`](research/PLUGIN_SYSTEM_DESIGN_DRAFT.md)：早期插件调研底稿（已被现行可组合插件运行时设计取代，不维护）。
- [`bug-audit-2026-10-27.md`](research/bug-audit-2026-10-27.md)、[`deepseek-endpoint-notes-2026-10-28.md`](research/deepseek-endpoint-notes-2026-10-28.md)：bug 审计快照与端点实测留档。

## 六、`references/`、`samples/`、`releases/` 与素材

| 目录 / 文件 | 说明 |
| --- | --- |
| [`references/chat-generation-pipeline.md`](references/chat-generation-pipeline.md) | 消息生成链路参考说明（源自上游的快照结构；页首已注明本仓后续拆分边界） |
| [`references/other-projects/`](references/other-projects/) | 各同类项目的评估原文（19 篇 Markdown，含 `cuplivo-kelivo.md` 合篇；仓库内转述他仓的路径按设计不走本仓 P 类校验） |
| [`samples/language-packs/README.md`](samples/language-packs/README.md)（[English](samples/language-packs/README.en.md)） | 外置语言包目录结构与示例（含增量补丁示例） |
| [`samples/plugin-rules/README.md`](samples/plugin-rules/README.md)、[`samples/js-plugins/README.md`](samples/js-plugins/README.md) | JSON 规则插件与 JS 单文件插件的可运行示例（`.json` / `.js` 样例文件也在对应目录内） |
| [`releases/`](releases/README.md) | 发布说明存档与登记表；顶层放最新版与 [`README.md`](releases/README.md)，历史版本在 [`releases/legacy/`](releases/legacy/) |
| `icon.png` 与 [`img/`](img/) | 本仓图标与验收记录引用的截图素材（上游赞助横幅与旧上游宣传图已随上游 README 快照副本一并清理） |

## 七、历史移除与特殊写法约定

1. **「文件缺失」不等于「从未存在」**：查引用路径是否曾在仓库出现过，先用 `git log --all --oneline -- <path>`。本仓两次著名的整目录移除：
   - `docs/changelog/`（逐日落地日志）：于 **2026-12-05 提交 `c588a888d5`** 移除（最后记录到 2026-11-18），内容在 git 历史。取回示例：`git show c588a888d5^:docs/changelog/2026-11.md`。
   - `docs/references/turbo-*`（内部审计）：于 **2026-10-11 提交 `cbc6ef75a2`** 移除。取回示例：`git show cbc6ef75a2^:docs/references/turbo-bugs-audit.md`。
   文中引用这两类路径按历史索引理解，当前工作树没有对应文件是预期状态（已在 `scripts/docs_status_ignore.json` 登记豁免）。
2. **提交短哈希**：本仓公开历史经过包名与提交身份重写；部分文档中的旧短哈希已映射到本仓对应提交，映射不上的说明该提交未随公开历史发布——请用提交信息关键词检索（`git log --grep=...`）。引用**上游** issue/PR 或 commit 时，去上游 [`rikkahub/rikkahub`](https://github.com/rikkahub/rikkahub) 查询。
3. **尖括号占位符**：`<work>`、`<device>`、`<tmp>`、`<serial>`、`<密码>` 等是路径、设备或参数占位符，不要当字面命令执行。
4. **私有仓发布记录**：早期文档里的 `v1.0.x` / `Latest` / `gh release` 手动流程属于私有仓时期记录；本仓现行发版流程由 `.github/workflows/release.yml`（tag 触发）与手动触发的 `daily-build.yml` 执行，安装说明见 [`guides/download-install.md`](guides/download-install.md)，发版操作规范见 `.agents/skills/publish-release/SKILL.md`。
5. **一致性体检**：运行 `python scripts/audit_docs_status.py`（`--strict` 在 L 或 N 非零时返回非零）与 `python scripts/test_audit_docs_status.py`。审计覆盖根目录、`docs/`、模块 README、`web-ui/` 等 Markdown 文档（排除第三方技能参考库与内置运行时技能资产）；豁免项只放在 `scripts/docs_status_ignore.json` 的「按设计不存在 / 转述他仓」规则里，绝不放「还没来得及修」的坏链。
