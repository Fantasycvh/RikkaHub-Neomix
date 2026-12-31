# 同类应用借鉴评估（索引 + 汇总）

> **本仓说明**：本文写于私有开发仓的开发过程中，恢复时已按本仓实际改写——提交短哈希已重映射到本仓历史中的对应提交（映射不上的说明该提交未随本仓发布）；`<work>` / `<device>` / `<tmp>` 等尖括号串是路径与设备信息的占位符。本仓基线 = 上游 `2c980642`（RikkaHub `2.4.5`），此后对上游修复/功能按需**人工评估吸收**（不做 ff-only 同步、改动不回推上游）；包名 `app.androidrik.rikkahub`、显示名 **Neomix**、发布分支 `master`、**已发首个正式版 `v1.0.27`**（当前源码 `1.0.28-beta.27 (331)`（预发布）；**自 `beta.7` 起随 release 提供 arm64-v8a APK 资产**，更早版本仅 tag、无资产；tag 触发的 CI 发版流水线自 `beta.14` 起启用）。

> 生成时间：2026-08-28（Yuihub 记忆机制评估 2026-09-14 补，见 [`yuihub.md`](../references/other-projects/yuihub.md)）
> **2026-10-30 按应用拆分**：正文（每个应用的评估原文）迁至 [`docs/references/other-projects/`](../references/other-projects/)，本页只保留**索引、跨应用章节与汇总分析**。拆分只重排位置，正文逐字保留（仅 4 处链接按新位置修正了相对路径）；每个应用文件头部标注了它对应原 §几。
> 许可证结论：涉及的同类项目多为 AGPL-3.0（与本仓一致）/ MIT / Apache-2.0，**结论均为「不摘代码、只取设计」**（个别可独立移植的小件除外，文内已单独标注）。逐项许可多数写在应用文件头部，个别在正文（如 bigeye 标注其无 License、华灯为 AGPL），拿不准时以各项目 LICENSE 为准。

> **2026-11-03 增量同步**：对全部 14 个应用 + 上游做了一轮新增提交增量评估（各应用文件末新增「2026-11-03 增量」节；上游无新提交，同步点仍 `903e058b9`）。本轮判定 **吸收 9 / 候选 19 / 已有等价 27 / 补记判据 11 / 不适用约 130 组**；其中 **P1 八项已于同日实现**（`064a8b772` / `3254e33b0` / `90da13861` / `cf37a5292`）；**AMOLED 容器族、渐变节流已真机验证通过（2026-11-03）**，标题连点单飞与 R1 提醒措辞待验。其余未实施。需修正的既有结论：`nmoi-agent.md` §13.1⑤ D46 改判存疑、§13.1⑥ D148 已被作者撤回；`purrcat-analysis.md` §五 三项建议状态已回写（A1/A3/A4.1/A4.2 已落地，A2 仍空）。

> **2026-11-06 新增 #15 dsh-Go**：固定提交 `cf2f7c861e1098661a3a2039b3a4cb1633790102`（2026-11-06）正式评估，深度 文档+源码抽样；判定「不同架构、代码可移植 ≈ 0」，可借的是**运行时安装事务/更新契约、危险操作分级 +「问 AI」、协议/SDK 工程纪律**；插件协议已由设计稿 §十一 系统复盘，**不新增立项**。原文 [`dsh-go.md`](../references/other-projects/dsh-go.md)。

> **2026-11-10 增量同步**：对上游 + 8 个有新增提交的来源做了一轮增量评估——上游 `fe5a28f9a..8a837b27e`（16 提交 + issue #2305–#2310）、NMoi 32、BiliPai 35、PurrCat 61、Miffan 141（远端）、bigeye 1、billion-context 671（抽样）、dsh-Go 542（抽样）、archify 3；Yuihub / senera / rikkahub-agent / agentd / SillyTavern 核对为**无新提交**。本轮**只评不施**：**吸收 0 / 候选 32（P2×11、P3×21）**，其余为已有等价或判据记账。两项本仓实证发现已挂候选：**CI 零测试门禁**（PurrCat 判据，`.github/workflows` 只 `assembleRelease`）与 **3 个 bundled `.so` 未做 16 KB 页对齐**（dsh-Go 16 KB 适配引出，`libtex_poc`/`libpdf2svg_bridge`/`libgraphite2`）；**#2306 多图上传跳过图片编辑**确认为本仓同构 bug（`ChatFilesPickerSheet.kt:125`）。判决汇总见 [peer-verdicts §六](peer-verdicts-2026-11-08.md)，明细在各台账末节。

> **2026-11-14 增量同步**：上游 `90269e39d..64452581d`（5 提交，唯一吸收候选 c1c3c4d12 复合索引已落地 fork `0bf49eed4`）、NMoi 69（候选 3：压缩撤回/会话 tmp/命令询问，未拍板）、BiliPai 57（撤自研转场验证方向、剪贴板守卫候选）。判决汇总见 [peer-verdicts §七](peer-verdicts-2026-11-08.md)，明细在 [nmoi-agent.md §13.5](../references/other-projects/nmoi-agent.md)、[bilipai.md](../references/other-projects/bilipai.md) 与 [upstream-analysis 11-14 节](../planning/upstream-analysis.md)。

> **2026-11-14 晚全量克隆同步**：15 个来源全部复检（上游/bigeye/Yuihub/senera/SoLab/rikkahub-agent/agentd/SillyTavern 八源零新增；NMoi 2 / BiliPai 5 / PurrCat 24 / 华灯 96 / dsh-Go fp 311 / Miffan 远端 87 / billion-context 远端 ≥400 / archify 1）。**候选池 5 条（P3 为主）**，销上游 lastUsage 挂账一处；判决汇总见 [peer-verdicts §八](peer-verdicts-2026-11-08.md)，明细在各台账当日节。

> **2026-11-17 增量同步**：上游 `64452581d..bfac2440c`（14 提交 + tag **3.3.0**，候选 5：工作区共享存储挂载/安全模式清超大设置两件 P2 + DeepSeek TTS/ASR、段落拆气泡、Gemini trace 三件 P3；DeepSeek 导入与 thoughtSignature 兜底两件与 11-15 本仓独立实现正面互证判已有等价）；NMoi 24（超窗撤回重发 P2 + tool_call_* 覆写 P3）/ BiliPai ~50（v0.8.0–0.8.5，判据 3）/ PurrCat ~36（MCP Apps+GenUI 域外）/ dsh-Go ~80（v1.1.0，候选 1）/ 华灯 ~15 / SillyTavern ~30 / billion-context ~50 抽样（dispatch purpose 判据 P2 级）/ archify 7（GEO 营销线）；Miffan + 六源零新增。**吸收 0 / 候选 8 / 判据记账 ~10**。本轮起 https 代理全挂，**全部改走 SSH fetch**（不改各仓 remote 配置）。判决汇总见 [peer-verdicts §九](peer-verdicts-2026-11-08.md)，上游逐条见 [upstream-analysis 11-17 节](../planning/upstream-analysis.md)。

> **2026-11-18 增量同步**：本轮规模历来最小——上游 `bfac2440c..41d77f1ed`（2 提交，候选 2 均 P3：消息概览标压缩点、快速入门页需拍板）；NMoi 2（D339 产物路径域分离记账）/ BiliPai 6（v0.8.6，首帧预算记账）/ PurrCat 14（检索置信截止 + 出厂资产只读可恢复记账）/ dsh-Go 33（v1.2.0，记账 ~8：根因分类不兜底、确定性失败不扣预算、列表限额按新鲜度等）/ 华灯远端分支重建（实质 = 上游 3.3.0 搬运，候选 0）/ bigeye 1（补评 11-09 漏检）/ OpenHands 1（域外）；kelivo 9 备注级；Miffan/SillyTavern/billion-context/archify/Yuihub/senera/rikkahub-agent/solab 八源零新增，agentd 未复检。**吸收 0 / 候选 2 / 判据记账 ~25**；另沉淀同步方法论两条（merge-base 核验祖先、零新增须报锚点）。判决汇总见 [peer-verdicts §十](peer-verdicts-2026-11-08.md)，上游逐条见 [upstream-analysis 11-18 节](../planning/upstream-analysis.md)。

> **2026-11-18 新增 #16 OpenHands**：双仓克隆固定基准 `9590adf0a`（前端）+ `06f643ca4`（software-agent-sdk）正式评估，深度 源码（双仓逐文件）；聚焦上下文管理/净化，判定「架构同构互证不搬」，可借三件防线——压缩边界原子单元守卫（P2，入 §三 #19）、溢出反应式压缩兜底（P2，入 §三 #20）、结构化摘要模板（P3 记账）；本轮**只评不施**。原文 [`openhands.md`](../references/other-projects/openhands.md)。

> **2026-11-25 新增 #17/#18 Cuplivo + Kelivo**：两者同源（Cuplivo 为 Kelivo 社区 fork），本轮围绕**备份 / 同步**单一域合并评估，故共用一份台账。判定为**源码级参照 + 已落地**：Cuplivo 提供局域网双向同步的协议形态（证书指纹身份、PIN 配对、对称确定性合并、内容寻址差集、续传预算），Kelivo 提供本地副本的产品口径（延迟检查、N+周+月留存、容量上限、整包备份模型）。本仓按 Android 平台与自身数据模型重写为 `data/sync/lan/` 与 `data/sync/localsnapshot/`，**未复制其 Dart 代码**。原文 [`cuplivo-kelivo.md`](../references/other-projects/cuplivo-kelivo.md)。

> **2026-11-28 全量克隆同步**：上游 5 提交（候选 6：P2 悬浮球 dropShadow 阴影缓存 OOM 在场活 bug + P3×5 KB 嵌入切换重建/shell description/锚定补白/NMoi 变更卡片/终端 IME 排查）；16 来源复检（NMoi 150/BiliPai 55/PurrCat 32/华灯 20/dsh-Go fp 260/OpenHands 134/SDK 112/kelivo 6/Miffan 12/ST 18/BC 829/archify 857 抽样；bigeye/Yuihub/senera/solab/rikkahub-agent/agentd 六源零新增）；已有等价 ~10（中途落库 2s 流式检查点强于上游 30s 工具边界、WebRequestSecurity 覆盖 DNS rebinding 防护等）；销账 7（前两轮复核项全清）。判决见 [peer-verdicts §十一](peer-verdicts-2026-11-08.md) 与 [upstream-analysis 11-28 节](../planning/upstream-analysis.md)。

> **2026-12-06 新增 #20 Eta**：Android 系统级 AI 助手 / 手机 Agent（GPL-3.0，HEAD `33be0314b`）。文档全量 + `agent/` 源码抽样首轮。判定**产品轴相反、只借运行时纪律**：候选 5 项（P2×4：中断工具批次补桩、敏感工具身份级瞬态化、签名工具回合禁止压缩、AlarmManager 单闹钟；P3×1：关闭思考后剥离 custom body 的 reasoning 覆盖键），另有 8 组设计参照（执行租约/停止队列、出站 tool_call ID 修复、MCP 目录冻结、压缩快照三量对账、摘要复用主调查前缀、GUI 控制权、终端三入口、Skills 恢复日志）；已有等价 20 类，不跟 8 类。本轮**只评不施**。原文 [`eta.md`](../references/other-projects/eta.md)。

> **2026-12-06 全量克隆同步（20 来源）**：零新增 7 源（rikkahub-agent / SoLab / Yuihub / senera / agentd / L3Hub / Eta，锚点见 [peer-verdicts §十四](peer-verdicts-2026-11-08.md)）；上游 `8dd1d5824` **+204 提交待另起上游同步轮**；有增量 10 源（NMoi 60 / BiliPai 411 / Miffan 2 / dsh-Go 3907 / OpenHands 212 + SDK 163 / billion-context 160 / archify 7 / Cuplivo 116 / Kelivo 243 / bigeye 1 旧账）；上游按**评估点口径**只有 9 条（`496c6311d3..8dd1d5824`，已在 12-06 同步轮逐条评估，见 [upstream-analysis](../planning/upstream-analysis.md)，此前记的「+204」是 fork 累计差异、非待评估量）。**吸收 0 / 新候选 P3×5 / 判据 4 / 已有等价 ~10**；SillyTavern remote 失效、华灯本地分支需重建，两源标未复检。明细见 peer-verdicts §十四（本轮为标题级证据，候选落地前须回源码）。

> **2026-12-05 新增 #19 L3Hub**：同源 fork 全量面首轮（增量 `e5f7e196..594e33367`，764 提交；相对上游 3.3.3 +12.3 万行）。候选 14 项（P2×2：Shell 命令分档免审批、多态列表逐条宽容解码；P3×12），已有等价 10 类，不跟 9 类；另记 10 条判据与 6 条负面样本（UI 框架两周四换后回滚、守卫加了又删、文档漂移）。权限三档与备份互通是本仓在审设计的对照件；子代理线沿用 11-02 决议。本轮**只评不施**。原文 [`l3hub.md`](../references/other-projects/l3hub.md)。

> **2026-12-20 全量克隆同步（23 克隆复检）**：上游 `077924ae2c..5ba2690245`（10 提交，仍 `3.4.0`；逐条见 [upstream-analysis 12-20 节](../planning/upstream-analysis.md)）：**候选 5（均 P3）**——强制 HTTP/1.1 开关、`/tmp` 粘滞位、proot 5.1.107.105、导出图片思考链字体缩放、Codex 0.177.4；**需拍板 1**——自研悬浮窗替换 FloatingX（新增 `:ui` 模块；本仓 5 处调用面，含 Phone Use 虚拟屏；**同日已以 `61d87656e3` 落地销账**）；**不跟 1**——砂糖酒馆推荐提供商。peer 侧 13 源有新增约 1816 条（L3Hub 235 / 华灯 14 / Eta 54 / Cuplivo 23 / Kelivo 45 / NMoi 94 / SillyTavern 131 / SDK 85 / OpenHands 119 / billion-context 333 / BiliPai 155 / archify 441 / dsh-Go 82 / Miffan 5）+ 9 源零新增（锚点见 [peer-verdicts §十六](peer-verdicts-2026-11-08.md)）；**peer 候选 3（P3）**——SavedState 体积闸门（L3Hub）、`usage.reasoning_tokens` 落库（NMoi）、瞬态错误文案扩展（Eta）；**需拍板 1**——出站敏感文本过滤 / 明文凭据原地脱敏（L3Hub / NMoi）；已有等价 9 类、判据 7 条。Cuplivo 锚点再次因历史重写失效（新链 `bbf714e47..64eb59606f`）。本轮**只评不施**，判决汇总见 [peer-verdicts §十六](peer-verdicts-2026-11-08.md)，明细见 [upstream-analysis 12-20 节](../planning/upstream-analysis.md)。

> **2026-12-24 同步（上游 3.4.1 6 提交 + 23 克隆复检）**：上游 `00154fa00..3a6ee1224`（6 提交；tag `3.4.1` = `52656fa1f`；逐条见 [upstream-analysis 12-24 节](../planning/upstream-analysis.md)）：**候选 5**——**P1** `a09e4dc54` 数据库损坏不删库 + FTS 仅损坏重建（本仓 requery 工厂仍默认删库）；**P3×4** `8248807a0` S3 自定义存放路径（#2478）、`#2486` 透明度滑条小数逗号 locale、`#2484` Gemini function schema 剥离 `deprecated`、`411cda2ca`+`52656fa1f` web 文件夹滚轮 + 发送后置顶（#2433，web-ui 可选）；**已有等价 1** `3a6ee1224` OpenRouter admission 429 重试（Fixes #2477）；**不适用 2**。issue #2479–#2486：`#2482` 强化 P2 `#2464`，`#2480`/`#2481`/`#2483` 观察，`#2485` Ateve 搜索源不跟/待拍板。peer 23 克隆 15 源约 510 条（437 非合并）、8 源零新增；**无新 peer 候选**（L3Hub `d2e70bd65` 为 DB 同族旁证）。判决见 [peer-verdicts §十七](peer-verdicts-2026-11-08.md)。本轮只评不施。 **12-24 晚吸收（工作树未提交）**：P1 + S3 path + #2486 + #2484 已落地并验证（真机 DB 索引损坏恢复 OK(1)）；web 仅滚轮横向滚动与角色类型收窄，发送后置顶未移植（本仓无 `chatScrollMode`）。

> **2026-12-27 全量同步（上游 20 提交 + issue #2485–#2495 + 23 克隆复检）**：上游 `3a6ee1224..ad431bc5b`（仍 `3.4.1`）。新候选 **5**：P2 `ded60289b` DiffView 超长行崩溃截断（本仓 `DiffView.kt:80` `IntrinsicSize.Max` 同构）、P2 `#2494` Web 公式 `<` 被 remend 截断（本仓 remend 1.3.0 实测复现，`remend@1.5.3` 实测已修）、P2 `0fd273067` 子集 MCP 改服务器 URL 清 OAuth（本仓 `SettingMcpPage.kt:830` 保留旧 oauth 同构）、P3 Temperature/TopP 逗号小数输入（`b9d502933` 残件，本仓 opacity 已修）、P3 AnySearch 搜索源（`9c2afcaa0`）。需拍板 **4**（ChatGPT SIWC 三包 `52073b7f1`+`d02925f23`+`ee8079944` 更新 12-12 挂账、多工作区绑定 `ad431bc5b`、MCP 技能 SEP-2640 `abf370ac8`、工作区 API Key 保险库 `#2488`）；`#2469` 白名单拍板获 `#2492` `.eml` 强化。23 个 peer 中 10 源有增量（含 nmoi 历史重写 14 条新链）、13 源零新增：**peer 新候选 0**，已有等价（Eta 定时认领推进、SKILL 解析容错；Kelivo 重复工具调用拦截本仓已有 loopGuard 对应）+ 判据 6 条；BiliPai 的 R8 `VerifyError` 处理与 NMoi 历史重写重建锚点记档。本轮**只评不施**，明细见 [peer-verdicts §十八](peer-verdicts-2026-11-08.md) 与 [upstream-analysis](../planning/upstream-analysis.md)。

> **2026-12-29 全量同步（上游 14 提交 + issue #2496–#2505 + 23 克隆复检）**：上游 `ad431bc5b..4da52bd79`（仍 `3.4.1`）。新候选 **6**（P2×4：压缩流式化与错误卡常驻 `179cf36be`+`26c320077`、请求体流式 JSON 编码与节点分批写 `7b028a40c`、上传内容嗅探 `f9b7ba02c`（关闭 `#2469/#2492`）、长附件 `read_document` 按需读取 `194e83f1b`；P3×2：Google 工具 schema 白名单 `559c1dafc`、提供商类别筛选 `db68fa6d4`）；需拍板 **2**（云沙箱工作区 `439e2fd5e`+`a8857476b`、快速模型自动审批 `4da52bd79`）；不跟 1（新希望商业推荐位）；已有等价 1（skill-creator 远端规避）。peer 侧 12 源有新增共 423 条（374 非合并）、11 源零新增：**peer 新候选 1**（Kelivo `59739c507` 并行工具调用共享 stream index 隔离 P2），NMoi D630/D631/D641/D642 与 Eta MCP 图片展示主体已有等价，判据约 9 条（含 NMoi D629/D640 观察、BiliPai UI 性能、SillyTavern 过期保存/向量索引/重定向硬化）；Cuplivo 锚点再次失效已按 `59b564124b96` 重建。本轮**只评不施**，明细见 [peer-verdicts §十九](peer-verdicts-2026-11-08.md) 与 [upstream-analysis 12-29 节](../planning/upstream-analysis.md)。

> **2026-12-31 全量同步（上游 `d5ff9163d..80c0440ae` 2 提交 + issue `#2506–#2522` + 24 个 peer 克隆复检）**：上游 tip `80c0440ae`（`3.5.1`），代码 2 提交均为不适用（本仓无 STA1N 源），代码新候选 0；issue 侧新候选 **2**——P2 `#2522` 编辑历史消息覆盖未发送草稿且污染持久化草稿（本仓已核实同构）、P3 `#2517` 长文件按需读取增加开关；`#2518` 自定义 `LocalClipboard` 崩溃反向印证 12-30 不跟 `090f23017` 正确，`#2508` sticky/`#2520` 独立整理模型已有等价。peer 复检 24 克隆（常规 23 + 新增 `Rikkahub-DC`），9 源有增量、15 源零新增（Eta 链重排按 merge-base 后区间核对）；peer 新候选 **2**（P2 华灯 `b2dd7dea6` 流式/非流式 annotation 畸形字段容错、P3 搜索 `Call.await()` 取消联动），已有等价 3 类、判据约 10 条。判决汇总见 [peer-verdicts §二十](peer-verdicts-2026-11-08.md)，上游与 issue 明细见 [upstream-analysis 12-31 节](../planning/upstream-analysis.md)。本轮**只评不施**。
> **2026-12-31 晚台账销账回写**：12-31 四项新候选已全部实施并本地提交（`2ef669ff48`/`9773f8579d`/`9171484858`/`06f9678306`，文档 `5d090d8e5c`，均未 push）；另将历史台账中「标未实施但源码已落地」的条目（含 `#2497` DeepSeek 图片搜索 `c7bbbd7661`、`#2469`/`#2492` 内容嗅探白名单 `c099d38624`、Kelivo 并行工具 index 隔离 `bd67c360d6`、L3Hub SSH 凭据清理 `a67a95c89e`、Eta 首轮 #22/#23/#25/#26 等）统一回源码核实销账。当前剩余真候选与防误销清单见 [upstream-analysis 文首总回写](../planning/upstream-analysis.md) 与 [peer-verdicts §二十一](peer-verdicts-2026-11-08.md)。

**怎么读这份文档**：

1. 要**做事** → 直接看 §三「落地顺序与状态」（唯一口径的当前状态）。
2. 要**判断方向** → 看 §四「汇总分析」（跨应用反复出现的判据、已明确不做的清单）。
3. 要**读原文** → 按 §一 的表进对应应用文件；旧引用里的 `§6.2`、`§11.3 E`、`§四.7 D` 用 §五 的章节号对照表定位。

---

## 一、应用清单（索引）

**评估深度**：`源码` = 本地逐条读源码核验；`远端` = 仅远端仓库 / README / 论文与 CHANGELOG；`二手` = 转述他人或自己的笔记；`文档+源码抽样` = 全量读其文档、按源码目录抽样核对关键实现（本次 dsh-Go）。

| # | 应用 | 域 / 形态 | 深度 | 评估日期 | 结论一句话 | 文件 |
|---|---|---|---|---|---|---|
| 1 | rikkahub-agent | 同源 Kotlin，Agent 化改造成 80+ 设备工具 / 工作流 / Cron / 子 Agent | 源码 | 2026-08-28 | **摘取成本最低**；ContextBudgetPlanner / LoopGuard / AgentRun 账本 / 工具审批模型已陆续落地 | [rikkahub-agent.md](../references/other-projects/rikkahub-agent.md) |
| 2 | SoLab | Kelivo 二次开发，APK 逆向工作台（Flutter + Kotlin） | 源码 | 2026-08-28 / 08-31 | 逆向域无关；**客户端工程件**可取（工具 schema 三档、结果外置、previewToken 审批、保活四件套）；MCP host 未立项 | [solab.md](../references/other-projects/solab.md) |
| 3 | Yuihub | RikkaHub fork，仅 en/zh | 源码 | 2026-09-14 → 10-26（四批） | 记忆/备份/压缩三域**落地最多**：评分预算、提取整理器、工具循环上下文闸、备份 manifest + staged restore；2026-10-31 另**逐文件移植**其工作区镜像站两件套（§三 #18） | [yuihub.md](../references/other-projects/yuihub.md) |
| 4 | SillyTavern | 同域竞品，注入 / 预设 / 世界书 | 源码 | 2026-09-16 → 09-21 | 用户判断「后期堆面板」正确；**只借不是面板的那部分**（世界书激活质量 + 预设槽位序），已落地 6.8 / 6.11 / 6.12 多批 | [sillytavern.md](../references/other-projects/sillytavern.md) |
| 5 | senera | 宿主型 TS Agent 工作台，命题是「执行可审计」 | 远端 | 2026-10-02 / 10-26 | 动态工具检索 / 元工具桥的成熟参考；**schema 三档缩水版已落地** | [senera.md](../references/other-projects/senera.md) |
| 6 | 华灯（rikkahub-sillytavern-android） | 另一条 RikkaHub × ST 融合路线 | 源码 | 2026-10-05 / 10-14 | 价值在**待办命中**与提示词调试面（`PromptDebugCache` 借自它） | [huadeng.md](../references/other-projects/huadeng.md) |
| 7 | agentd | Python 自托管**运维** Agent（SSH / 浏览器 / 屏幕） | 远端 | 2026-10-08 | 不同源不同域；经验记忆 + 信用记账**只记账不立项** | [agentd.md](../references/other-projects/agentd.md) |
| 8 | bigeye | Python 桌面/服务端，「无限上下文」→ 服务「当下关注」 | 源码（逐模块精读） | 2026-10-14 / 10-16 / 10-26 | 记忆机制最有信息量：**反思回路不做、记忆网络不做网络、连续思维补「工作记忆」**；§11.3 E 判据度量是本仓记忆清单层的源码 | [bigeye.md](../references/other-projects/bigeye.md) |
| 9 | billion-context | TS 上下文压缩中间件（kernel + HTTP 代理） | 远端（含论文 / CHANGELOG） | 2026-10-18 | 证明本仓「单 checkpoint 替换式压缩」是**结构性反模式**：追加式块表 / 不可变头 / breakeven 模型；**未落地** | [billion-context.md](../references/other-projects/billion-context.md) |
| 10 | archify | JS 图表产物生成（84.1k★），不是同类 app | 远端 | 2026-10-16 | **抄契约、不抄运行时**：typed JSON IR + 交付前原子校验 + 修复清单；Node CLI 在 Android 跑不了 | [archify.md](../references/other-projects/archify.md) |
| 11 | NMoi-Agent | Rust 无头核心 + 原生 UI，stage 0「写了没接线」 | 源码 | 2026-10-26 | 思路与判据可借：**备份发布前自校验** + **内容级脱敏**（各 ~0.5 天，近期可做） | [nmoi-agent.md](../references/other-projects/nmoi-agent.md) |
| 12 | PurrCat（PurrPod/purrcat） | Python + Electron + Docker 的 local-first Agent 宿主（桌面） | 源码 | 2026-10-30 | 代码复用 ≈ 0、方法论价值高：**收尾闸门 / 能力生产线 / 子代理交付物契约** 三项建议，均未落地；含第三方文档偏差核验 | [purrcat-analysis.md](purrcat-analysis.md)（独立成文） |
| — | 上游 `3a533a6a` | 上游工作区终端后台运行 + 多 Tab | 源码 | 2026-08-28 | 多 Tab 底座以吸收上游为准（见 §二） | [upstream-analysis.md](../planning/upstream-analysis.md) |
| 13 | BiliPai | B 站第三方客户端，液态玻璃工程化参照系 | 源码 | 2026-10-31 | **门控层 + 可读性 + 回归测试**是本仓液态玻璃缺的防线；haze 2.0.1 / SDK 分级 / 前后台 gate / 51 个 UI 回归 | [bilipai.md](../references/other-projects/bilipai.md) |
| 14 | Miffan（Ayuilos/Miffan） | 同源 RikkaHub fork，划词翻译 / IM 模式 / 云电脑 | 源码 | 2026-10-31 | 跨应用划词翻译的**零权限正解**（PROCESS_TEXT 对话框 Activity）；本仓已有 90% 底层，缺口仅弹窗壳，半天级移植 | [miffan.md](../references/other-projects/miffan.md) |
| 15 | dsh-Go（ccch1mneyyy/dsh-Go） | DeepSeek Harness 的 Android 客户端：Flutter + 纯 Dart DSH 客户端 + PRoot 里跑 DSH 引擎（本机 / SSH / 中继三档主机） | 文档+源码抽样 | 2026-11-06 | **不同架构、代码可移植 ≈ 0**；可借运行时安装事务与更新契约、危险操作分级 +「问 AI」、协议工程纪律；插件协议已在设计稿 §十一，不新增立项 | [dsh-go.md](../references/other-projects/dsh-go.md) |
| 16 | OpenHands（OpenHands 主仓 + software-agent-sdk） | TS 前端 + Python SDK 的开源 Agent 宿主；本仓克隆专看**上下文管理 / 净化** | 源码（双仓） | 2026-11-18 | **架构同构互证不搬**（View/事件重放 ≈ 本仓检查点 + 稀疏加载）；可借三件防线：压缩边界原子单元守卫（P2）、溢出反应式压缩兜底（P2）、结构化摘要模板（P3） | [openhands.md](../references/other-projects/openhands.md) |
| 17 | Cuplivo | Kelivo 社区 fork（Flutter 多端 LLM 客户端）；本仓只看**局域网同步**与本地副本 | 源码 | 2026-11-25 | **双向对称同步的整套形态**：证书指纹即身份、PIN/二维码配对、确定性合并计划（无方向性）、内容寻址差集、分段续传与预算；**已落地** `data/sync/lan/`，另补了会话墓碑与冲突分支 | [cuplivo-kelivo.md](../references/other-projects/cuplivo-kelivo.md) |
| 18 | Kelivo | Flutter 多端 LLM 客户端（Cuplivo / SoLab 的上游） | 源码 | 2026-11-25 | **本地副本的产品口径**：resume 延迟检查、N 份 + 上周/上月留存、容量上限、整包备份模型；**已落地** `data/sync/localsnapshot/`（Android 侧改为 SAF 目录 + 加密 zip）。此前仅作「SoLab 底座」备注级跟踪，本轮升为正式台账源 | [cuplivo-kelivo.md](../references/other-projects/cuplivo-kelivo.md) |
| 19 | L3Hub（AndyerNotFound/L3Hub-RikkaHub-Fork-WFadnf） | 同源 RikkaHub fork，对外名 L3Hub，靠独立 applicationId 与原版共存；相对上游 3.3.3 +12.3 万行，本机不编译、Termux 直推 master | 源码（文档全量 + 候选项回 HEAD 源码核实） | 2026-12-05（子代理线另有 11-02 专项） | **同源 fork 里体量最大；真缺口不多但都在点上**：Shell 命令分档免审批（P2）、多态列表逐条宽容解码（P2）、拦截命令规则、SSH 写工具/后台命令、ProviderGuard、轮中引导；权限三档与备份互通是在审设计的对照件；UI 框架两周四换后回滚是负面样本 | [l3hub.md](../references/other-projects/l3hub.md) |
| 20 | Eta（Mangi-11/Eta） | Android 系统级 AI 助手 / 手机 Agent：Agent Runtime + 设备/个人上下文 + GUI/虚拟屏 + PRoot Linux | 文档+源码抽样 | 2026-12-06 | **产品轴相反、只借运行时纪律**：中断工具批次补桩（P2）、敏感工具身份级瞬态化（P2）、签名工具回合禁止压缩（P2）、AlarmManager 单闹钟（P2/P3）；执行租约/停止队列、Skills 恢复日志、GUI 控制权协调器为设计参照 | [eta.md](../references/other-projects/eta.md) |
| 21 | Rikkahub-DC（director4168/Rikkahub-DC） | 同源 RikkaHub fork（基底 `1792d746`，落后 `upstream/master` 5 提交），主打「主/审查/子 Agent」规划执行流群聊 | 源码 | 2026-12-29 | **整体借鉴价值偏低**：群聊架构/安全/预算本仓已显著领先，LLM 自动审批与并行共享工作区为负面样本；仅 `@` 补全全局缓存+变更失效、群聊模板/复制、折叠摘要/规划确认 UX 及崩溃元信息头等小件可取 | [rikkahub-dc.md](../references/other-projects/rikkahub-dc.md) |

> **2026-11-03 增量**：14 个应用全部做了一轮新增提交评估（各文件末新增「2026-11-03 增量」节，Miffan 为其首轮增量）；本轮判定吸收 9 / 候选 19 / 已有等价 27 / 补记判据 11；**P1 八项已实现**（2026-11-03），其余未动。
>
> 新增一个应用时按 §六 的约定加行、加文件、加章节号；**不要**把评估原文再塞回本页。

---

## 二、跨应用：结合上游 `3a533a6a` 的终端基线（原 §二）

`3a533a6a`（已在 master，特性分支待吸收）：`WorkspaceTerminalSessionManager` 提升为 AppScope 单例、会话生命周期与页面解耦、`SecondaryScrollableTabRow` 多 Tab、`closeWorkspace` 在 rootfs 替换前串行化创建任务。

rikkahub-agent 的终端（`WorkspaceTerminalSession.kt`，336 行）**仍是单会话**（proot rootfs + `/workspace`、`/skills` 绑定挂载 + RootfsPatcher 写 DNS），落后上游一代；且因 Termux `TerminalView` 无公开换绑 API，反编译版可见其直接跨包改内部字段（`mTermSession`/`mEmulator`），属脆弱写法。**结论：多 Tab 底座以吸收上游 3a533a6a 为准。**

其上有三个上游没有的增量值得补齐：

1. **终端内 URL 点击**（上游 7da69770 中 grep 为 0，直接可摘）：`getColumnAndRow` 定位 → `getLineWrap()` 上下扩展软换行还原长 URL（上限 50 行防全 transcript 遍历）→ 宽字符用 `[0, column]` 文本长度精确换算点击下标 → 尾部标点裁剪（`.,;:!?)]}'"`）→ `ACTION_VIEW` 打开。
2. **Agent shell 四重预算**：单命令超时（60s）+ 单轮总预算（600s）+ 最大步数（32）+ stdout/stderr 截断（8KB），配 `workspace_run_background / _status / _kill` 三工具 + `TailBuffer` 输出尾缓冲追踪后台进程。上游 3a533a6a 只解决"页面不杀会话"，未约束"Agent 跑命令失控"。
   - **本仓状态（2026-09-26）**：三工具 + `TailBuffer` **已落地（`7207a1a2`）**；与同源实现不同处：并发上限 4（超限拒绝不排队）、完成即淘汰保留 20、审批分档（run_background/kill 需审批、status 免审批）、LoopGuard 把状态查询加入轮询豁免。单轮字符/步数预算已另落地（`4a91f932` `WorkspaceTurnBudget`，口径=输出字符 + 步数）；**后台任务时长上限已落地**（09-26 收尾，30 分钟看门狗 + `TIMED_OUT` 状态 + 完整输出落盘 `.tasks/`）。详见 `design/design-workspace-background-tasks.md`。
3. **Termux 双路线失败归类**：内嵌 terminal 库之外有外部 `RUN_COMMAND Intent` 路线，探测命令 + 枚举失败原因（未安装 / 无权限 / `allow-external-apps` 未开 / 超时）。

---

## 三、落地顺序与状态（原 §五）

> 这是**唯一口径的落地状态表**。各应用文件里的「建议顺序 / 待排期」多为评估当时的原文存档，冲突时以本表为准。

> **2026-12-05 增量（L3Hub #19）**：本轮两项 P2 已当天落地——**Shell 命令分档免审批**（`80a7bf684b`：分档审批 + 命令阻止规则 + 双向路径脱敏）、**多态列表逐条宽容解码**（`2defc143d1`）；同批还落了 SSH 写工具/后台命令（`c700abf3d4`）、ProviderGuard 限流/锁与费用估算（`77a460298c`）、轮中引导与超窗自动压缩（`e8724fb8db`）。其余 P3 候选与判据只评不施，见 [`l3hub.md`](../references/other-projects/l3hub.md)。

> **落地状态（2026-10-02 复核，2026-10-12 更新）**：① 终端多 Tab **已落地**（`86cd6a70`）；② 的 **ContextBudgetPlanner 已落地**（`f821181c`），终端 URL 点击仍待做；③ LoopGuard/AgentRun 账本 **已落地**（`15a4dc8c`/`4adcda07`）；④ WifiLock **已落地**（`935f8b97`）+ LoopGuard 已落地；⑤ 的 seed 迁移 + dry-run 审批 **已落地**（`2d30c528`）、**schema 三档缩水版也已落地（`8bf348d0` + `05571808`，10-06）⇒ 本行「仍待排期」已过期**；⑥ MCP host 仍是真·未立项（其前置后台任务三件套已就绪）；⑦ 记忆打分已落地（`91d88551`）；⑧ **记忆提取管道 + 整理器已落地**（见 [`yuihub.md` §4.4](../references/other-projects/yuihub.md) 末复核），不再是「未立项」。

| # | 来源 | 内容 | 成本 |
|---|---|---|---|
| 1 | 上游 `3a533a6a` | 终端多 Tab 会话管理 | ~~低~~ ✅ **已落地**（`86cd6a70`） |
| 2 | rikkahub-agent | 终端 URL 点击（单文件）、~~ContextBudgetPlanner~~ ✅ 已落地（`f821181c`） | 低（剩 URL 点击） |
| 3 | rikkahub-agent | ~~LoopGuard~~ ✅（`15a4dc8c`）、~~AgentRun 账本~~ ✅（`4adcda07`）、工具审批模型（部分已落地） | ~~中~~ 基本收口 |
| 4 | SoLab | 保活补强（**WifiLock ✅ `935f8b97`** + specialUse 决策依据）、~~ToolCallLoopGuard~~ ✅（`15a4dc8c`）、工具结果外置 + 反翻页（部分由 .tasks/ 落盘替代） | ~~低-中~~ 基本收口 |
| 5 | SoLab | ~~世界书 seed 三重迁移、previewToken 审批~~ ✅（`2d30c528`）、~~schema 三档加载（缩水版）~~ ✅ **已落地（`8bf348d0` + `05571808`，10-06）** | 收口 |
| 6 | SoLab | MCP host 模式（手机当桌面 AI 工具箱） | 高，按需；**一旦立项即成为第 4 个工具装配方**（远程调用者需设备工具子集、复用审批/loop guard，见 `upstream-analysis.md`「注意点」第 9 条装配方盘点） |
| 7 | Yuihub | ~~记忆打分校准 + 字符预算~~ ✅ 已落地（`91d88551`，真机验证） | ~~低~~ 完成 |
| 8 | Yuihub | ~~记忆提取管道 + 整理器~~ ✅ **整理器已落地**（V1/V2/V3-b1~b3，`f4c2def2`…`63a92148`，10-09）；提取以 `memory_tool` 主动调用形态覆盖 | 收口 |
| 9 | Yuihub 3.0.0 | ~~**工具循环上下文闸**~~ ✅ **已落地（2026-10-26，`4d32eea84`+`abb2b0bc8`+`d5ef5a3be`）**：A per-call 动态限幅（65/80 分级+恒截断+能力三分支指引）/ B 85% 紧急卸载+90% 优雅停止（请求期投影，阈值比 Yuihub 收紧）/ C 聊天接入 ContextBudgetGuard；单测 11 项；真机验收待批次验收 | ~~中~~ 代码完成 |
| 10 | Yuihub 3.0.0 | ~~**MediaEncodingCache**~~ ✅ **已落地（2026-10-26，`7396efbc4`）**（8MB/2MB LRU，三 encodeBase64 挂缓存） | ~~小~~ 完成 |
| 11 | Yuihub 3.0.0 | ~~**ReadOnlyMountSnapshots**~~ ✅ **已落地（2026-10-26，设计稿 `design-readonly-mount-snapshots.md`）**：/upload 只读快照 bind（全局存储跨工作区复用、恒复用与 Yuihub 有意差异、runner require fail-fast）；单测 17 项；真机验收待批次验收 | ~~中~~ 代码完成 |
| 12 | Yuihub 3.0.0 | ~~**备份 manifest v2 + 双 SHA-256 + 恢复预览 + RestoreByteBudget**~~ ✅ **已落地（2026-10-26，设计稿 `design-backup-manifest-and-safety.md`）**：manifest 末条目、settings 缓冲校验后才写、单条 2GB/总 8GB 预算、预览卡（inspectBackup + BackupRestorePreviewDialog，3 语言）；纯函数校验 11 项单测；真机验收待批次验收 | ~~1 天~~ 代码完成 |
| 13 | Yuihub 3.0.0 | ~~**备份 A 档：恢复前自动安全备份**~~ ✅ **已落地（2026-10-26，同上）**：safety_backup/ 滚动 3 份、失败不阻断恢复、FileFolders 登记 + CoverageTest 钉豁免 | ~~0.5 天~~ 完成 |
| 14 | Yuihub 3.0.0 | ~~小件打包：**provider 日志脱敏**（正文 chars=N、结束事件保留 event 名）、**ToolSchemaCompactor**、**TodoTools `next`+无 in_progress 警告**~~ ✅ **已落地（2026-10-26）**：四 provider 请求体/SSE/错误体全部元数据化（`LogRedaction.kt`，println 清零）；ToolSchemaCompactor 移植 + Settings 三档（默认 OFF，设置→通用）；TodoTools next/警告同款 | ~~小~~ 完成 |
| 15 | Yuihub 3.0.0 | ~~（可选-高价值）**B 档 staged 换库 + 启动应用 + 失败回滚**~~ ✅ **已落地（2026-10-26，阶段 1+2：`ab0c16803`+`586955c20`，设计稿 `design-backup-staged-restore.md`）**：PendingRestoreStore 状态机（现库 rename 让位零拷贝，13 项 JVM 测试）+ 启动期换库（startKoin 推迟/StartupState/RouteActivity 全屏 gate/引擎 stage-only）；真机回归修三件（Stream Closed、gate/SafeMode 提前解析 Koin、重复退出提示）；**阶段 3 真机验收待做**（§9） | ~~2-3 天~~ 代码完成 |
| 16 | Yuihub 3.0.0 | 可选小件（记账不排期）：history_search/read、memory keywords、写入 Jaccard 去重、Skills 内联上限、增量 emit、整理事件流水、query≤128 校验、backup_rules 钉白名单 | 按需 |
| 17 | NMoi-Agent | 小件打包（近期可做）：**备份快照发布前自校验**（VACUUM 快照上跑 integrity_check，通过才进 zip）+ **内容级脱敏**（工具输出进历史时 6 类正则，见 [`nmoi-agent.md` §13.1](../references/other-projects/nmoi-agent.md)） | 各 ~0.5 天 |
| 18 | Yuihub 2.5.8+ | **工作区镜像站两件套**（rootfs 下载测速 + 包管理器一键换源）：`HttpProbe` / `AptSources` / `PackageMirrors` / `RootfsCatalog` / `RootfsMirrorSelector` **逐文件移植**（仅包名与标记文件名改名）；DB 57 `package_mirrors` + Repository 锁重试 / SSH 拒绝 + 三语 UI + 提示词注入为本仓接驳。✅ **已落地（2026-10-31，`9ec9ec79`）**，台账见 [`yuihub.md` §四.9](../references/other-projects/yuihub.md) | ~~低~~ 完成 |
| 19 | OpenHands SDK | **压缩边界原子单元守卫（守卫六）**：删除区间不得切开 tool call↔result 配对、推理签名块、多段拆分单元，边界实施前做「原子区间不相交」校验（仿 SDK `view/properties/manipulation_indices`，不必搬四性质全量） | 低-中，纯逻辑层可单测 |
| 20 | OpenHands SDK | **上下文溢出反应式兜底**：provider 报 context window exceeded / 长度类错误时自动触发一次压缩再重试（限一次，失败透传原错误；判据对照 SDK `agent.py` 溢出分支与触发链测试） | 低 |
| 21 | OpenHands #6 + NMoi 待办④ | **脱敏管线**（合并立项）：压缩 prompt 侧密钥脱敏（L1 已知密钥登记 + L2 高置信白名单 + L3 私钥块截断容忍）+ 导出/备份侧内容脱敏（仅导出/备份，默认开，备份 DATABASE 除外）——设计 [`design-redaction-pipeline.md`](../design/completed/design-redaction-pipeline.md)（2026-11-21 拍板全收，已实施） | 中，判定层纯函数可单测 |
| 22 | Eta | **中断工具批次补桩**：恢复时给「有 `tool_calls`、无对应 tool 结果」的调用补 `{ok:false, code:"TOOL_INTERRUPTED", 不要自动重放}` 结构化结果（纯函数 ~30 行）；本仓 `AgentRunReconciler` 目前只标 run `INTERRUPTED`，会话里留断口 | 低，纯逻辑可单测 |
| 23 | Eta | **签名工具回合禁止压缩**：Anthropic/Gemini 工具调用已发出、签名未回传时，自动压缩跳过、强制压缩报 `*_THINKING_CONTEXT_LOCKED`（`SignedToolContext`）；本仓压缩守卫只保 tool call↔result 配对，不含签名时序 | 低，纯逻辑可单测 |
| 24 | Eta | **敏感工具身份级瞬态化**：按工具名（含全部 `mcp_*`）声明原始参数/结果不入持久会话，落库时整条替换为操作摘要；与 #21 内容级脱敏互补（一个是身份白名单，一个是内容识别） | 中，需接落库 codec 与 UI 摘要 |
| 25 | Eta | **AlarmManager 单闹钟调度**：只向系统注册最近一个到期点（避免多任务抢 Doze 配额，实测 Android 17 `allow_while_idle_quota=72/h`），精确权限缺失时降级；本仓 WorkManager 下限 15 分钟，分钟级/整点 cron 不可达 | 低（~半天），取决于是否要分钟级任务 |
| 26 | 上游 RikkaHub `8dd1d5824` | **Kimi 搜索 provider**（2026-12-06 已落地）：`tools/search_pro` + `tools/fetch` 双接口、`sites`/`time_window` 映射、chunk 按 score 取正文、国内/海外双 base URL 可覆盖；新增 `KimiSearchService` + `KimiOptions` + 设置页编辑器 + 单测（本仓额外补 `withEnabled`/`withNextKey` 穷尽分支与多 key） | 已完成（`:search` 测试 + `:app` 编译通过） |
| 27 | 上游 RikkaHub `716288868`/`460ab5a9e`/`6a903da37`/`1faa51c3d` | **12-06 四条修复已落地**：落单代理字符防御（写入前替换、读取失败先还原再跳过）、音量键翻页实时读设置/内边距、移除 `battery_level` 占位符（前缀缓存）、`ling/ring` 图标匹配收紧 | 已完成（单测 + 编译 + IME/文档审计通过）；Thinking Machines 图标按用户要求跳过 |

**记忆机制结论（Yuihub，详见 [`yuihub.md`](../references/other-projects/yuihub.md)）**：值得借鉴的是**检索与写入的组织方式**（打分校准 / 提取管道 / 整理器），**不是语义向量**——Yuihub 上线语义检索后第二天整套删除（`a8c33b2d` → `fbd15331`），构成「记忆语义检索不做」的独立二次印证（与 `design-auto-compaction.md` §6.3 成本结论一致）。

**LoopGuard 移植提醒**：必须带 SoLab 2.3 的 `ToolCallLoopGuard.forget()` 补丁（失败调用移出指纹窗口，见 [`solab.md` §三](../references/other-projects/solab.md)）——否则网络恢复后相同参数的合理重试会被误判 `LOOP_DETECTED`。

---

## 四、汇总分析

### 4.1 跨应用反复出现的五条通用判据

这五条不是某一家的观点，而是**多个独立来源撞到同一结论**，所以可信度高于单篇评估：

| # | 判据 | 独立来源 | 本仓落点 |
|---|---|---|---|
| 1 | **语义检索不做** | Yuihub 上线语义检索后**第二天整套删除**（[§4.1](../references/other-projects/yuihub.md) 时间线）；`design-auto-compaction.md` §6.3 的三条独立证据（本仓迁移成本 / 云同步与隐私定位冲突 / Yuihub 实证） | 已定案：打分 + 预算 + 词元重叠（`MemoryRelevance.kt`） |
| 2 | **判据不是杠杆，预算才是；而「怎么压」比「压多少」更贵** | bigeye §11.3 E（清单层度量：判据换方向只值 +0.5 覆盖度）+ billion-context §11.4 D（5 次小折叠重付 2.29×/tok vs 1 次大折叠 0.032×/tok，差 ~70 倍） | 先定预算线（`memoryInjectBudgetTokens` / `ContextBudgetGuard`），再谈布局 |
| 3 | **失败路径要给「修复清单」，不是让模型重掷** | SoLab `previewToken` 指纹不匹配回 `expectedArguments`；rikkahub-agent Edit 三级匹配失败时错误文案即修复指令；archify `supportedFixes` 只许按清单修 | `ToolResultBalancingTransformer` 已管「配平」；**「可自修的错误载荷」仍是空白项** |
| 4 | **长工具输出一律「落盘 + 句柄 + 受限翻页」** | SoLab 16KB 预览 + `get_tool_result` 只准续读一次；senera 工具结果 → Artifact 投影；NMoi R4 重复读路由（未变→掩码占位）；billion-context 大输出到达即外置（CAS + 确定性占位符） | `.tasks/` 落盘 + 8KB 尾部 + `ReadFileWindow` 已有骨架；判据可直接补进 `design-tool-output-budget.md` |
| 5 | **后台 / 无头运行必须显式状态机 + 终态** | rikkahub-agent `AgentRun` 的 `awaiting_approval` 一等状态 + `process_lost` 终态；Yuihub `StartupState` + `PendingRestoreStore` 恢复状态机 | **本仓缺口**：后台任务表是内存态（见 `design-scheduled-ai-tasks.md` 的 Room 权威状态取向） |

### 4.2 评估方法论（本页真正的沉淀）

**三档证据，不混用**：

- `源码`：12 个（rikkahub-agent、SoLab、Yuihub、SillyTavern、华灯、bigeye、NMoi-Agent、PurrCat、OpenHands、Cuplivo、Kelivo、L3Hub —— 其中 bigeye 是逐模块精读 8410 行、Yuihub 是四批增量同步）。
- `远端`：4 个（senera、agentd、billion-context、archify）——**结论一律限定在「机制/判据」层面，不当实现细节依据**。
- `文档+源码抽样`：2 个（dsh-Go，2026-11-06；Eta，2026-12-06）——全量读其设计文档与用户指南，按源码目录核对关键实现；**未安装、未真机，运行期行为不背书**。
- `二手`：零星出现（如 `design-subagent-context.md` 里的 rikkahub-agent 子代理三层结构），文内已显式标「属二手，未逐行核对」。

**三条教训**：

1. **自述 ≠ 事实，先核验再记账。** billion-context 把「5×」标成 `[A]` 反事实、把「tier-3 从未被观测」写进 README，是这个清单里**最好的证据纪律榜样**；反例见 `docs/research/purrcat-analysis.md` §七（第三方 README 宣称的字段无消费方、示例写法照抄会崩）——**凡要移植的，先 grep 消费方**。
2. **评估一家的「缺点」往往比优点有用。** SillyTavern 的后期面板堆叠、bigeye 的「不建议生产」、NMoi 的「写了没接线」，都是免费拿到的负面样本。
3. **同名不同物要拆开算。** bigeye / billion-context / senera 三方在「上下文策略」和「自主性」上**互相不认同**（详见 [billion-context.md §I](../references/other-projects/billion-context.md)）——「自主」是产品取舍，不是技术收敛，不可当普适结论。

### 4.3 已明确「不做」的方向（跨应用汇总）

| 方向 | 出处 | 理由（一句话） |
|---|---|---|
| 语义检索 / 向量记忆（HNSW） | Yuihub §4.1、`design-auto-compaction.md` §6.3 | 上线次日删除 + 短文本区分度差 + 与云同步/隐私定位冲突 |
| 反思回路 / 记忆网络本体（图 / 向量） | bigeye §11.3 B/C | 反思产物平时不加载、**对行为零约束**且每轮烧 LLM；记忆网络**生产路径只有 1/3 真通电**（「抄一个 2/3 没通电的系统不划算」） |
| DAG / 思维链工具 | bigeye §11.3 D/F | 本仓「任务」就是一轮对话、轨迹已在 history 里；让模型自己写「思维步」是**与 history 冗余的 token 税** |
| 注入面板堆叠（ST 后期字段与面板） | SillyTavern §6.4 | 用户判断「花里胡哨」；ST 值得抄的恰好不是面板 |
| 代理式压缩（每轮全量重放 + wire 重写） | billion-context §11.4 F | 代理形态的必然，移动端带宽/耗电不划算 |
| 需要 Node 运行时的「技能」 | archify | Android 宿主无 Node，装上去就是「命令跑不通」的技能 |
| Android 壳层 / FFI 架构移植 | NMoi-Agent §13.2 | Rust 前置，且其 Android 壳是 stage 0 骨架 |
| MCP host 模式（手机当桌面工具箱） | SoLab ⑥ | 成本高、按需；一旦立项即成为**第 4 个工具装配方** |
| 内嵌 Linux/Node 引擎宿主（DSH 一类） | [dsh-go.md §三](../references/other-projects/dsh-go.md) | ~750 MB rootfs + 194 MB APK + `targetSdk 28` 规避 exec 限制；本仓 AI 层是 API 抽象，不宿主 Node |
| 手机操控（无障碍读屏 / 点按） | [dsh-go.md §三](../references/other-projects/dsh-go.md) | 无障碍 + 悬浮窗 + 系统权限，合规 / 风险边界不同；只借其披露与白名单判据，不立项 |
| 系统级 Agent 入口 / ROM 集成 / 个人上下文（通知、短信、相册、健康、账单） | [eta.md §四](../references/other-projects/eta.md) | 依赖 Xposed/LSPosed、厂商私有接口与高敏个人数据；本仓定位是本地优先的聊天工作台，不接系统入口 |

---

## 五、章节号对照（旧引用定位）

> **兼容性约定**：仓库里大量代码注释与设计稿仍写「见 `peer-apps-benchmark.md` §6.2」这类引用（约 40 处，含 `.kt` kdoc）。**不逐条改写代码注释**是为了让 diff 保持干净——按本表定位到新文件即可。新增引用请直接写新文件的路径。

| 原节号 | 内容 | 现文件 |
|---|---|---|
| 附录 | SoLab 2.3 增量分析（2026-08-31） | [solab.md §三](../references/other-projects/solab.md) |
| §一 | rikkahub-agent 与 SoLab 是什么 | 按来源拆到 [rikkahub-agent.md §一](../references/other-projects/rikkahub-agent.md) / [solab.md §一](../references/other-projects/solab.md) |
| §二（§二.2） | 结合上游 `3a533a6a` 的终端分析（含 `workspace_run_background` 三工具 / `TailBuffer`） | **本页 §二** |
| §三 | 值得借鉴的机制（源码级验证） | 按来源拆到 [rikkahub-agent.md §二](../references/other-projects/rikkahub-agent.md) / [solab.md §二](../references/other-projects/solab.md) |
| §四、§4.1–§4.4 | Yuihub 记忆机制评估（时间线 / 借鉴项 / 不照搬 / 建议顺序） | [yuihub.md](../references/other-projects/yuihub.md) |
| §四.5 | Yuihub 2.5.5 → 2.5.7 增量 | [yuihub.md §四.5](../references/other-projects/yuihub.md) |
| §四.6 | Yuihub 备份体系对照 | [yuihub.md §四.6](../references/other-projects/yuihub.md) |
| §四.7（A–D） | Yuihub 压缩 / 静默截断 / 检查点 / 自动续写 | [yuihub.md §四.7](../references/other-projects/yuihub.md) |
| §四.8（A–E） | Yuihub 2.5.8 → 3.0.0（workspace / ai / 记忆 / 备份 / 搜索 UI） | [yuihub.md §四.8](../references/other-projects/yuihub.md) |
| §五 | 落地顺序建议 + 落地状态 | **本页 §三**（唯一口径） |
| §六、§6.1–§6.12 | SillyTavern 注入 / 预设（世界书字段、借鉴项、导入器缺陷、不照搬、社区讨论、落地记录、预设中心化、拼装预览与 Tier 4） | [sillytavern.md](../references/other-projects/sillytavern.md) |
| §七、§7.1–§7.5 | senera（动态工具检索 / Artifact 投影 / 分层上下文 / 增量） | [senera.md](../references/other-projects/senera.md) |
| §八、§8.1（A–E） | 华灯（增量同步复评） | [huadeng.md](../references/other-projects/huadeng.md) |
| §九、§9.1–§9.3 | agentd（经验记忆 + 信用记账 / 委员会 / 小件） | [agentd.md](../references/other-projects/agentd.md) |
| §十一、§11.1–§11.3 | bigeye（结构与借鉴 / 记忆深评 / 逐模块精读 / 三件套判定与判据度量） | [bigeye.md](../references/other-projects/bigeye.md) |
| §十二 | archify | [archify.md](../references/other-projects/archify.md) |
| §11.4（A–I） | billion-context（追加式压缩 / 前缀缓存三规则 / breakeven / 三方综合对比） | [billion-context.md](../references/other-projects/billion-context.md) |
| §11.5 | 10-18 → 10-24 增量（bigeye） | [bigeye.md](../references/other-projects/bigeye.md) 末尾 |
| §13、§13.1–§13.2 | NMoi-Agent | [nmoi-agent.md](../references/other-projects/nmoi-agent.md) |
| —（按 §六 新约定直接入 §一 #14） | Miffan 划词翻译评估（2026-10-31） | [miffan.md](../references/other-projects/miffan.md) |
| —（按 §六 新约定直接入 §一 #15） | dsh-Go 评估（2026-11-06，固定提交 `cf2f7c86`） | [dsh-go.md](../references/other-projects/dsh-go.md) |
| —（按 §六 新约定直接入 §一 #16） | OpenHands 上下文管理/净化评估（2026-11-18，双仓基准 `9590adf0a` + `06f643ca4`） | [openhands.md](../references/other-projects/openhands.md) |
| —（按 §六 新约定直接入 §一 #19） | L3Hub 全量面评估（2026-12-05，HEAD `594e33367`；子代理线见 [design-agent-task-runtime §二](../design/in-progress/design-agent-task-runtime.md)） | [l3hub.md](../references/other-projects/l3hub.md) |
| —（按 §六 新约定直接入 §一 #20） | Eta 运行时纪律评估（2026-12-06，HEAD `33be0314b`） | [eta.md](../references/other-projects/eta.md) |
| —（按 §六 新约定直接入 §一 #21） | Rikkahub-DC 评估（2026-12-29，HEAD `3a1dfbd9`，基底 `1792d746`） | [rikkahub-dc.md](../references/other-projects/rikkahub-dc.md) |
| —（独立成文，未纳入本次拆分） | PurrCat 借鉴评估（2026-10-30） | [purrcat-analysis.md](purrcat-analysis.md) |

**编号为什么是乱的**：原文按评估时间追加，`§11.4` 是插进 bigeye 序列里的另一个应用、`§十` 从未存在、`§六`/`§七` 的小节号与 `§6.x`/`§7.x` 混用。拆分时**保留原编号**（便于旧引用与提交历史对账），不做重排。

---

## 六、新增一个应用的约定

1. 在 `references/other-projects/` 新建 `<app>.md`，头部 blockquote 四件套：**评估日期 / 许可证（没核实就写「未核」）/ 定位一句话 / 本地副本路径** + 「返回索引」链接；标注它对应原 §几（若有）。
2. 正文按「它是什么 → 值得借鉴（按价值）→ 不照搬 → 建议顺序 → 落地记录」写；**每条结论带源码路径**，远端调研的标 `远端`，自述标 `[自述]`。
3. 本页 §一 加一行（含深度与一句话结论）、§五 加章节号、§三 表按需加项。
4. 落地后回写两处：§三 表的状态单元格（划掉 + 提交短哈希）、各应用文件的落地记录小节。

> 拆分前的原文可从 git 历史取回：`git log --oneline -- docs/peer-apps-benchmark.md`。
