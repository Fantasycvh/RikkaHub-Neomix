# 致谢与借鉴

> 本文是原根 README「借鉴与参考的应用 / 项目」的完整明细；根 README 只保留项目与链接。

本仓的功能大量吸收了同类优秀项目的做法。**只在「核实过源码或文档、并确实据其改进自己实现」时才列在这里**；
每条都注明「借鉴了什么」，评估过程与逐条结论见 [`docs/research/peer-apps-benchmark.md`](../research/peer-apps-benchmark.md)。
致谢以下项目及其作者（排名大致按借鉴程度）。

| 项目 | 来源 | 借鉴了什么 |
|---|---|---|
| **RikkaHub** | [rikkahub/rikkahub](https://github.com/rikkahub/rikkahub) | 本仓的上游基线；上游修复与功能按需**人工逐条评估后选择性吸收**（不做 ff-only 同步，改动不回推上游） |
| **Yuihub** | [xiaoyuili/Yuihub](https://github.com/xiaoyuili/Yuihub) | 借鉴最多的一家：记忆打分校准 + 字符预算、被动提取管道的组织方式、整理器（先落库再删源 / 幂等）、工具结果投影无损回环校验。**其「记忆语义检索上线一天即整套删除」也被本仓引为「不做语义检索」的独立佐证**。另有一处**逐文件移植**（2026-10-31）：工作区镜像站两件套——rootfs 下载测速 + 包管理器一键换源（`PackageMirrors.kt` 系，仅改包名、品牌串与标记文件名；DB/Repository/UI/提示词接线为本仓适配），见 [`docs/references/other-projects/yuihub.md`](../references/other-projects/yuihub.md) §四.9 |
| **SillyTavern** | [SillyTavern/SillyTavern](https://github.com/SillyTavern/SillyTavern) | 世界书/提示词注入与预设体系（Tier A/B 系列落地）、ST 宏运行时移植；其余按需 |
| **bigeye**（Aria-EQ） | [suanrongqieqiezi/bigeye](https://github.com/suanrongqieqiezi/bigeye) | **记忆分层注入的原型**：`_anchors` 的「身份锚点、极小配额、恒在场」是 **L1 的原型**，`recall()` 的五因子工作集（relevance 作乘数）是 **L2 的由来**——本仓把「天生恒在场 / 天生每轮变」这套分层**显式映射到注入位置**；`recall_guaranteed` 的**确定性通道 + 禁 AI 自填**被照抄为锚点的入选与提拔纪律（`MemoryRepository` / `MemoryEntity` 内注明了出处行号）；免衰减免淘汰对应其 `IMPORTANCE_PIN_THRESHOLD`。**反面教训**：其 `MAX_OBS_PER_PAGE` 配置项零引用、与注释矛盾，被本仓引为「配置项必须有测试钉住」的对照。另有一条**已落地**（2026-10-16）：其「探索/落地二分」的循环守卫 —— 补的正是本仓 `ToolCallLoopGuard` 抓不到的那个维度（「重复 ≠ 无进展」）。落成「规则提醒」：三条规则（打转自查 / 缺计划催规划 / 预算 ≥80% 催收尾）在**对话尾部**注入提醒（默认开、三档可配、不落库）。设计与取舍见 [`docs/design/completed/design-rule-engine.md`](../design/completed/design-rule-engine.md) |
| **华灯**（rikkahub-sillytavern-android） | [MiaoWuNYA/rikkahub-sillytavern-android](https://github.com/MiaoWuNYA/rikkahub-sillytavern-android) | 工具输出「投影无损回环校验」原则、R8 序列化 keep 纪律等（另有一项 Jev 契约仍待评估） |
| **SoLab** | [MT 论坛开源帖](https://bbs.binmt.cc/forum.php?mod=viewthread&tid=171659)（基于 Kelivo 二次开发；仓库地址见该帖） | 世界书 seed 三重迁移、工具调用失控护栏（LoopGuard + forget）的理念 |
| **Cuplivo** | [cuplivo/cuplivo](https://github.com/cuplivo/cuplivo)（Kelivo 社区 fork） | **局域网同步的整套协议形态**（2026-11-25 落地）：自签证书 SHA-256 指纹即设备身份、PIN/二维码配对 + token 头、双方用同一套确定性规则各自算合并计划（无方向性、可收敛）、内容寻址 blob 只传差集、单次预算与断点续传、阶段化进度与同步报告。本仓落成 `data/sync/lan/`（AndroidKeyStore 自签证书 + JSSE 双向 TLS 服务端只绑局域网私有地址 + OkHttp 只 pin 证书指纹 + 纯函数 `planLanMerge`），并按本仓数据模型补了会话墓碑与冲突分支 |
| **Kelivo** | [Chevey339/kelivo](https://github.com/Chevey339/kelivo) | **本地副本的产品口径**（2026-11-25 落地）：应用启动/恢复后延迟检查、按天频率、保留 N 份 + 上周/上月各留一份、容量上限、「成功不必打扰、失败必须告知」，以及「备份包 = 数据库快照 + 设置 + 资产目录」的整包模型。本仓按 Android 平台改写为 SAF 目录 + 加密 zip（留存槽位算法见 `LocalSnapshotRetentionPolicy`）。注：SoLab 亦为其二次开发 |
| **senera** | [yuanplussfive/senera](https://github.com/yuanplussfive/senera) | MCP 工具 schema 动态分层加载（元工具桥、内容寻址缓存）的成熟参考实现 |
| **MineChat** | [Mr060805/MineChat](https://github.com/Mr060805/MineChat) | RAG-as-tool 知识库检索移植、输入侧正则与动态宏（st 宏运行时） |
| **agentd** | [hue913/agentd](https://github.com/hue913/agentd) | 经验记忆 + 信用记账（已接进记忆打分） |
| **rikkahub-pro**（Turbo） | [dcs666/rikkahub-pro](https://github.com/dcs666/rikkahub-pro) | R3.2 块级流式渲染、`setJob` 修复；其 80+ bug 清单被本仓用作 bug 审计对照表 |
| **RikkaHub Math+** | [test27818/rikkahub-math-plus](https://github.com/test27818/rikkahub-math-plus) | 早期 TikZ 渲染管线架构（检测 → preamble 生成 → 编译 → 三层缓存）与 `standalone[border]` 裁剪留白的作法（**原生 TikZ 链已于 beta.31 整体移除**，现由本地 HTML/SVG 绘图库接替） |
| **rikkahub-agent** | [ExTV/rikkahub-agent](https://github.com/ExTV/rikkahub-agent) | Agent 化的同类探索（与上游 `3a533a6a` 一并做过终端/工具链分析） |
| **BiliPai** | [jay3-yy/BiliPai](https://github.com/jay3-yy/BiliPai) | 主题引擎工程化的**实现参照**（源码级调研在档，见 [`docs/references/other-projects/bilipai.md`](../references/other-projects/bilipai.md)）：seed 优先管线、**角色覆写全局层**（覆写作用于任意色源基底 + 对比度预警）、主题 = 设置快照——对应本仓自定义主题增强三项（`userBubbleHex` 为本 fork 特有第五槽位，槽位空值语义更轻）；**液态玻璃**的「门控层 + 可读性 + 回归测试」防线参照；**插件体系仅借思路**（见下） |
| **Eta** | [Mangi-11/Eta](https://github.com/Mangi-11/Eta) | **运行时纪律**（2026-12 落地）：签名思考工具回合在签名上下文锁定期间禁止压缩（手动提示、自动静默跳过；后补强工具与最终答复同条合并时解锁）、定时任务改全局单一 PendingIntent 闹钟（按最早到期任务排程，避免请求数随任务线性增长）、关闭思考时剥离 custom body 思考覆盖键（后补强仅清理请求配置，保留结构化输出与工具参数）。产品轴相反，只借运行时纪律 |

**仅作设计参考、未采用其实现细节的**：`opencode` / `codex` / `Cherry Studio` —— 子代理与独立上下文设计稿只借其**思路**，
其实现细节本仓**未核实、也未抄**（见 [`docs/design/in-progress/design-subagent-context.md`](../design/in-progress/design-subagent-context.md)）。
**Claude 式文件记忆（Anthropic）** 同样是只借思路的一类：三类记忆只借「按用途分型」这个**维度**，
不借其文件形态（设计口径见 [`docs/design/completed/design-memory-kinds.md`](../design/completed/design-memory-kinds.md) §0.3）。
**BiliPai** 的**插件体系**仍属只借思路的一类：能力声明 + 授权
（声明 ∩ 用户批准、记录绑定插件 id）、「只做会真跑的东西」的取舍；本仓不做其「能解析能授权但不执行」的外部 Dex 形态
（见 [`docs/research/PLUGIN_SYSTEM_DESIGN_DRAFT.md`](../research/PLUGIN_SYSTEM_DESIGN_DRAFT.md)）——主题/液态玻璃部分则为源码级参照，见上表。
**橘瓣 OrangeChat**（[watermio123-droid/orangechat](https://github.com/watermio123-droid/orangechat) 的 `liquid-glass-ui` 分支）同样只借思路：
轻量个性化只借「用户想直接改哪几个颜色位」（背景/气泡/重点色）的需求洞察，实现不照抄，由自定义主题的角色覆写全量承接；
两者是**不同应用**（橘瓣 ≠ BiliPai，见 [`docs/design/completed/design-custom-theme.md`](../design/completed/design-custom-theme.md) §2.2）。
**Eta**（上表已列）自 2026-12-06 起作为常设跟踪源：首轮 5 项候选中 3 项已吸收（见上表），中断工具批次补桩本仓已有 `ToolResultBalancingTransformer` 等价，「敏感工具身份级瞬态化」经评估决定**跳过**；后续各轮判决见 [`docs/references/other-projects/eta.md`](../references/other-projects/eta.md)。

> **备注**：`SoLab` 的源码在 **MT 论坛**开源（上表已给帖链接），**没有 GitHub 仓库**，故不伪造 GitHub 链接。
> 若作者愿意提供正式仓库地址，欢迎到 [💬 Discussions](https://github.com/Fantasycvh/RikkaHub-Neomix/discussions) 留言或提 PR 补上。
>
> 以上项目各有其许可与版权；除 **Yuihub 的工作区镜像站两件套为逐文件移植**（同为 AGPL-3.0，出处与提交已注明）外，本仓仅在**思路与实现参考**层面借鉴并自行重写，未直接复制其代码；对上游 RikkaHub 则保留原
> `LICENSE` 与出处（见根 README 的 License 与仓库 [`LICENSE`](../../LICENSE)）。
